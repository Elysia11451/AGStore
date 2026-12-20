package com.galgame.store.data.matcher

import com.galgame.store.data.resources.ResourceRecord
import com.galgame.store.data.search.SearchWork
import com.galgame.store.data.vndb.VndbCandidate
import com.galgame.store.data.vndb.VndbId
import com.galgame.store.data.vndb.VndbSearchApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.URI
import java.util.Locale

/**
 * 独立的作品匹配器。
 *
 * 数据流：
 *   Canonical Work（SearchWork）→ ProviderWork → 候选（VNDB ID / 标题检索）
 *   → MatchingScorer → 最低分 + 分差 + 冲突保护 → WorkSourceMatch。
 *
 * 约束：
 * - 不删除、不重写不同 VNDB ID 的作品；
 * - 只把确认的 vndbId 写回作品，供详情页加载资料；
 * - 人工确认/拒绝永久优先，自动匹配不会覆盖；
 * - 网络失败时保留上次自动确认，避免一次超时把匹配打回未匹配；
 * - 标题相似度不够或候选太接近时停在待确认，不强行选第一个。
 */
class WorkMatcher(
    private val vndb: VndbSearchApi? = null,
    private val scorer: MatchingScorer = MatchingScorer(),
    private val config: MatcherConfig = MatcherConfig,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val delayMillis: suspend (Long) -> Unit = { delay(it) },
) {
    private val requestMutex = Mutex()
    private val candidateCache = mutableMapOf<String, CachedCandidates>()
    private var lastRequestAtMillis: Long? = null

    private data class CachedCandidates(val atMillis: Long, val candidates: List<VndbCandidate>)

    private companion object {
        val HEX_DIGITS = "0123456789abcdef".toCharArray()

        /** MessageDigest 不是线程安全的，按线程复用，避免每次指纹都重新查一次算法。 */
        val FINGERPRINT_DIGEST = ThreadLocal.withInitial {
            java.security.MessageDigest.getInstance("SHA-256")
        }
    }

    /**
     * @param incremental R6.4：为 true 时，指纹与算法版本都没变的持久化关系直接复用，
     *   不再重新做标题相似度评分/候选检索。人工确认与拒绝永远原样保留。
     * @param force 用户点「重新匹配」时为 true，忽略指纹强制重算自动关系（人工关系仍不覆盖）。
     * @param providerVersions 来源规则版本；规则包升级会改变指纹，只重算该来源的作品。
     */
    suspend fun match(
        works: List<SearchWork>,
        existing: MatcherState = MatcherState(),
        network: Boolean = true,
        incremental: Boolean = false,
        force: Boolean = false,
        providerVersions: Map<String, Int> = emptyMap(),
    ): MatcherRunResult = requestMutex.withLock {
        // 已确认的 key 预先建成集合：旧实现把「是否已确认」写成对全部匹配关系的线性扫描，
        // 排序比较器会调用 O(n log n) 次，在 2000 作品规模上是几十万次字符串比较（R6.4 基准里测到过）。
        val confirmedKeys = existing.matches
            .filter { it.matchStatus.isConfirmed }
            .mapTo(HashSet()) { it.key }
        val providerWorks = providerWorksOf(works).sortedWith(
            compareByDescending<ProviderWork> { work -> work.key !in confirmedKeys }
                .thenByDescending { work -> work.updatedAtMillis ?: 0L },
        )
        val existingByKey = existing.matches.associateBy { it.key }
        val results = mutableListOf<WorkSourceMatch>()
        val touched = HashSet<String>()
        var candidateQueries = 0
        var candidateWorks = 0
        var explicitVerifications = 0
        var degraded = false
        var reused = 0
        var evaluatedCount = 0

        val canonicalById = works.associateBy { it.id }

        for (provider in providerWorks) {
            touched += provider.key
            val old = existingByKey[provider.key]
            val canonical = canonicalById[provider.canonicalWorkId]
            val ruleVersion = providerVersions[provider.providerId] ?: 0
            val fingerprint = fingerprintOf(provider, canonical, ruleVersion)
            if (old != null && old.matchStatus.isManual) {
                // 人工结论是最高优先级；即使目录/标题变化也只更新定位信息。
                reused += 1
                results += old.copy(
                    canonicalWorkId = provider.canonicalWorkId,
                    providerWorkTitle = provider.providerWorkTitle,
                    providerRuleVersion = ruleVersion,
                    inputFingerprint = fingerprint,
                )
                continue
            }
            if (old != null && !force && incremental &&
                old.algorithmVersion == MatcherConfig.ALGORITHM_VERSION &&
                old.inputFingerprint == fingerprint
            ) {
                // 已经持久化且输入没变：直接读取，不再评分。这是 R6.4 搜索提速的核心。
                reused += 1
                results += old.copy(
                    canonicalWorkId = provider.canonicalWorkId,
                    providerWorkTitle = provider.providerWorkTitle,
                    providerRuleVersion = ruleVersion,
                )
                continue
            }

            evaluatedCount += 1
            val explicit = canonical?.vndbId?.trim()?.takeIf { VndbId.isValid(it) }?.lowercase(Locale.ROOT)
            val evaluated = if (explicit != null) {
                val (match, usedNetwork, failedNetwork) = evaluateExplicit(
                    provider = provider,
                    explicitId = explicit,
                    old = old,
                    network = network,
                    verificationsUsed = explicitVerifications,
                    fingerprint = fingerprint,
                    ruleVersion = ruleVersion,
                )
                if (usedNetwork) explicitVerifications += 1
                if (failedNetwork) degraded = true
                match
            } else if (network && vndb != null && candidateWorks < config.let { MatcherConfig.MAX_CANDIDATE_WORKS_PER_RUN }) {
                candidateWorks += 1
                val search = searchCandidates(provider, old)
                candidateQueries += search.requestCount
                if (search.degraded) degraded = true
                evaluateCandidates(provider, search.candidates, old, search.degraded, fingerprint, ruleVersion)
            } else {
                // 没有网络 / 没轮到候选检索：保留已确认结果，其余明确标成未匹配。
                val preserved = old?.takeIf { it.matchStatus.isConfirmed && it.vndbId.isNotBlank() }
                preserved?.copy(
                    canonicalWorkId = provider.canonicalWorkId,
                    providerRuleVersion = ruleVersion,
                    inputFingerprint = fingerprint,
                ) ?: unmatched(provider, old, "尚未执行候选检索", emptyList(), 0, 0, fingerprint, ruleVersion)
            }
            results += evaluated
        }

        // 人工关系即使暂时不在目录里也不能丢；自动关系随目录收敛，避免无限增长。
        existing.matches
            .filter { it.matchStatus.isManual && it.key !in touched }
            .forEach(results::add)
        existing.matches
            .filter { !it.matchStatus.isManual && it.key !in touched && it.matchStatus.isConfirmed }
            .take(200)
            .forEach(results::add)

        val deduped = guardCanonicalConflicts(
            results
                .groupBy { it.key }
                .map { (_, rows) -> rows.maxByOrNull { if (it.matchStatus.isManual) 1 else 0 } ?: rows.first() }
                .sortedBy { it.key },
        )

        val stats = MatcherStats(
            providerWorks = providerWorks.size,
            autoConfirmed = deduped.count { it.matchStatus == MatchStatus.AUTO_CONFIRMED },
            manualConfirmed = deduped.count { it.matchStatus == MatchStatus.MANUAL_CONFIRMED },
            reviewRequired = deduped.count { it.matchStatus == MatchStatus.REVIEW_REQUIRED },
            rejected = deduped.count { it.matchStatus == MatchStatus.REJECTED },
            unmatched = deduped.count { it.matchStatus == MatchStatus.UNMATCHED },
            candidateQueries = candidateQueries,
            degraded = degraded,
            reused = reused,
            evaluated = evaluatedCount,
        )
        val state = MatcherState(
            schemaVersion = 1,
            algorithmVersion = config.let { MatcherConfig.ALGORITHM_VERSION },
            updatedAtMillis = now(),
            matches = deduped,
            providerWorks = providerWorks.take(config.let { MatcherConfig.PROVIDER_WORK_LIMIT }),
        )
        MatcherRunResult(
            works = enrichWorks(works, deduped),
            state = state,
            stats = stats,
        )
    }

    /**
     * 同一 canonical 作品的不同来源如果指到不同 VNDB ID，说明之前的标题合并可能过度。
     * 不删除任何记录、不强行选一个 ID：自动确认降级为待确认，交给人工拆分/确认。
     */
    private fun guardCanonicalConflicts(matches: List<WorkSourceMatch>): List<WorkSourceMatch> {
        val conflicting = matches
            .filter { it.matchStatus.isConfirmed }
            .groupBy { it.canonicalWorkId }
            .filter { (_, rows) -> rows.map { it.vndbId.lowercase(Locale.ROOT) }.distinct().size > 1 }
            .keys
        if (conflicting.isEmpty()) return matches
        return matches.map { match ->
            if (match.canonicalWorkId in conflicting && match.matchStatus == MatchStatus.AUTO_CONFIRMED) {
                match.copy(
                    matchStatus = MatchStatus.REVIEW_REQUIRED,
                    confidenceScore = minOf(match.confidenceScore, MatcherConfig.REVIEW_SCORE + 10),
                    matchedEvidence = match.matchedEvidence +
                        "同一作品的不同来源指向不同 VNDB ID，已降级为待确认，需人工处理。",
                    confirmedAt = null,
                    updatedAt = now(),
                )
            } else {
                match
            }
        }
    }

    fun confirmMatch(matchId: String, state: MatcherState, atMillis: Long = now()): MatcherState {
        val matches = state.matches.map { match ->
            if (match.id != matchId) return@map match
            val vndbId = match.vndbId.takeIf { it.isNotBlank() }
                ?: match.candidateVndbIds.firstOrNull().orEmpty()
            if (vndbId.isBlank()) return@map match
            match.copy(
                vndbId = vndbId,
                matchStatus = MatchStatus.MANUAL_CONFIRMED,
                confidenceScore = maxOf(match.confidenceScore, MatcherConfig.AUTO_CONFIRM_SCORE),
                matchedEvidence = (match.matchedEvidence + "人工确认：由用户在作品匹配页确认。").distinct(),
                algorithmVersion = MatcherConfig.ALGORITHM_VERSION,
                updatedAt = atMillis,
                confirmedAt = atMillis,
            )
        }
        return state.copy(
            updatedAtMillis = atMillis,
            matches = matches,
        )
    }

    fun rejectMatch(matchId: String, state: MatcherState, atMillis: Long = now()): MatcherState {
        val matches = state.matches.map { match ->
            if (match.id != matchId) return@map match
            match.copy(
                matchStatus = MatchStatus.REJECTED,
                matchedEvidence = (match.matchedEvidence + "人工拒绝：该候选不被视为同一部作品。").distinct(),
                algorithmVersion = MatcherConfig.ALGORITHM_VERSION,
                updatedAt = atMillis,
                confirmedAt = null,
            )
        }
        return state.copy(
            updatedAtMillis = atMillis,
            matches = matches,
        )
    }

    private suspend fun evaluateExplicit(
        provider: ProviderWork,
        explicitId: String,
        old: WorkSourceMatch?,
        network: Boolean,
        verificationsUsed: Int,
        fingerprint: String,
        ruleVersion: Int,
    ): Triple<WorkSourceMatch, Boolean, Boolean> {
        var candidate: VndbCandidate? = null
        var usedNetwork = false
        var failedNetwork = false
        if (network && vndb != null && verificationsUsed < config.let { MatcherConfig.MAX_EXPLICIT_VERIFICATIONS_PER_RUN }) {
            usedNetwork = true
            candidate = try {
                throttle()
                vndb.fetch(explicitId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failedNetwork = true
                null
            }
        }

        val createdAt = old?.createdAt ?: now()
        val updatedAt = now()
        val evidence = mutableListOf<String>()
        var status = MatchStatus.AUTO_CONFIRMED
        var score = MatcherConfig.EXPLICIT_ID_SCORE
        var confirmedAt: Long? = old?.confirmedAt ?: updatedAt

        if (usedNetwork && candidate == null && !failedNetwork) {
            status = MatchStatus.REVIEW_REQUIRED
            score = 90
            confirmedAt = null
            evidence += "来源声明 VNDB ID " + explicitId + "，但 VNDB 未找到该 ID。"
        } else if (candidate != null) {
            val compatibility = scorer.titleCompatibility(provider, candidate)
            if (compatibility < config.let { MatcherConfig.EXPLICIT_TITLE_CONFLICT_THRESHOLD }) {
                status = MatchStatus.REVIEW_REQUIRED
                score = 90
                confirmedAt = null
                evidence += "来源声明 VNDB ID " + explicitId + "，但 VNDB 标题与来源作品名差异过大。"
                evidence += "标题兼容度 " + format(compatibility) + "；需要人工确认。"
            } else {
                evidence += "来源明确提供 VNDB ID " + explicitId + "，并与 VNDB 资料核对通过。"
                evidence += "VNDB 主标题：" + candidate.title
            }
        } else if (failedNetwork) {
            evidence += "来源明确提供 VNDB ID " + explicitId + "；本次在线核验失败，保留来源身份。"
        } else {
            evidence += "来源明确提供 VNDB ID " + explicitId + "（格式校验通过）。"
        }

        val match = WorkSourceMatch(
            id = old?.id ?: matchIdOf(provider.providerId, provider.providerWorkId),
            canonicalWorkId = provider.canonicalWorkId,
            vndbId = explicitId,
            providerId = provider.providerId,
            providerWorkId = provider.providerWorkId,
            confidenceScore = score.coerceIn(0, 100),
            matchStatus = status,
            matchedEvidence = evidence,
            algorithmVersion = MatcherConfig.ALGORITHM_VERSION,
            createdAt = createdAt,
            updatedAt = updatedAt,
            confirmedAt = confirmedAt,
            margin = 100,
            candidateVndbIds = listOf(explicitId),
            candidateVndbTitle = candidate?.title,
            providerWorkTitle = provider.providerWorkTitle,
            vndbRating = candidate?.rating,
            vndbVotecount = candidate?.votecount,
            inputFingerprint = fingerprint,
            providerRuleVersion = ruleVersion,
        )
        return Triple(match, usedNetwork, failedNetwork)
    }

    private suspend fun searchCandidates(
        provider: ProviderWork,
        old: WorkSourceMatch?,
    ): CandidateSearchResult {
        val api = vndb ?: return CandidateSearchResult(emptyList(), 0, false)
        val queries = (listOf(provider.providerWorkTitle) + listOfNotNull(provider.providerOriginalTitle) + provider.providerAliases)
            .map { it.trim() }
            .filter { it.length >= 2 }
            .distinctBy { TitleNormalizer.matchKey(it) }
            .take(config.let { MatcherConfig.MAX_QUERIES_PER_WORK })
        if (queries.isEmpty()) return CandidateSearchResult(emptyList(), 0, false)

        var requests = 0
        var degraded = false
        val collected = LinkedHashMap<String, VndbCandidate>()
        for (query in queries) {
            val key = query.lowercase(Locale.ROOT)
            val cached = candidateCache[key]
            val candidates = if (cached != null && now() - cached.atMillis <= MatcherConfig.CANDIDATE_CACHE_TTL_MILLIS) {
                cached.candidates
            } else {
                requests += 1
                try {
                    throttle()
                    val fresh = api.search(query, MatcherConfig.CANDIDATE_RESULTS)
                    candidateCache[key] = CachedCandidates(now(), fresh)
                    while (candidateCache.size > 100) {
                        candidateCache.remove(candidateCache.keys.first())
                    }
                    fresh
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    degraded = true
                    emptyList()
                }
            }
            candidates.forEach { candidate -> collected.putIfAbsent(candidate.vndbId, candidate) }
        }
        // 旧匹配的 VNDB 候选也并入候选集，避免候选接口波动时把已确认关系打回未匹配。
        old?.vndbId?.takeIf { it.isNotBlank() }?.let { id ->
            if (collected.keys.none { it.equals(id, true) }) {
                try {
                    throttle()
                    vndb?.fetch(id)?.let { collected.putIfAbsent(it.vndbId, it) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    degraded = true
                }
            }
        }
        return CandidateSearchResult(
            candidates = collected.values.take(30),
            requestCount = requests,
            degraded = degraded,
        )
    }

    private fun evaluateCandidates(
        provider: ProviderWork,
        candidates: List<VndbCandidate>,
        old: WorkSourceMatch?,
        degraded: Boolean,
        fingerprint: String,
        ruleVersion: Int,
    ): WorkSourceMatch {
        if (candidates.isEmpty()) {
            if (degraded) {
                old?.takeIf { it.matchStatus.isConfirmed }?.let {
                    return it.copy(
                        canonicalWorkId = provider.canonicalWorkId,
                        inputFingerprint = fingerprint,
                        providerRuleVersion = ruleVersion,
                    )
                }
            }
            return unmatched(provider, old, "没有检索到 VNDB 候选", emptyList(), 0, 0, fingerprint, ruleVersion)
        }
        val scored = candidates
            .map { candidate -> scorer.score(provider, candidate) }
            .sortedWith(
                compareByDescending<CandidateScore> { it.totalScore }
                    .thenByDescending { it.baseTitleScore }
                    .thenBy { it.candidate.vndbId },
            )
        val best = scored.first()
        val second = scored.getOrNull(1)
        val margin = best.totalScore - (second?.totalScore ?: 0)
        val candidateIds = scored.take(3).map { it.candidate.vndbId }

        // 旧自动确认仍成立且这次没有硬冲突时，不要因为候选集波动而反复改状态。
        if (old?.matchStatus == MatchStatus.AUTO_CONFIRMED &&
            !best.hasConflict &&
            best.candidate.vndbId.equals(old.vndbId, ignoreCase = true) &&
            best.totalScore >= MatcherConfig.REVIEW_SCORE
        ) {
            return old.copy(
                canonicalWorkId = provider.canonicalWorkId,
                confidenceScore = maxOf(old.confidenceScore, best.totalScore),
                updatedAt = now(),
                margin = margin,
                candidateVndbIds = candidateIds,
                candidateVndbTitle = best.candidate.title,
                providerWorkTitle = provider.providerWorkTitle,
                vndbRating = best.candidate.rating,
                vndbVotecount = best.candidate.votecount,
                inputFingerprint = fingerprint,
                providerRuleVersion = ruleVersion,
            )
        }

        val status = when {
            best.hasConflict -> MatchStatus.REVIEW_REQUIRED
            best.autoEligible && best.totalScore >= MatcherConfig.AUTO_CONFIRM_SCORE &&
                margin >= MatcherConfig.MIN_MARGIN -> MatchStatus.AUTO_CONFIRMED

            best.totalScore >= MatcherConfig.REVIEW_SCORE -> MatchStatus.REVIEW_REQUIRED
            else -> MatchStatus.UNMATCHED
        }
        val evidence = buildList {
            addAll(best.evidence)
            addAll(best.conflicts)
            if (second != null) {
                add("第二候选 " + second.candidate.vndbId + "（" + second.candidate.title + "）" +
                    second.totalScore + " 分；分差 " + margin + " 分。")
            }
            if (best.exactEvidence() && !best.hasConflict && margin < MatcherConfig.MIN_MARGIN) {
                add("第一、第二候选分差不足 " + MatcherConfig.MIN_MARGIN + " 分，不自动选择。")
            }
            if (status == MatchStatus.UNMATCHED) {
                add("最高候选低于 " + MatcherConfig.REVIEW_SCORE + " 分，不建立匹配关系。")
            }
        }
        val vndbId = if (status == MatchStatus.UNMATCHED) "" else best.candidate.vndbId
        val createdAt = old?.createdAt ?: now()
        val updatedAt = now()
        return WorkSourceMatch(
            id = old?.id ?: matchIdOf(provider.providerId, provider.providerWorkId),
            canonicalWorkId = provider.canonicalWorkId,
            vndbId = vndbId,
            providerId = provider.providerId,
            providerWorkId = provider.providerWorkId,
            confidenceScore = best.totalScore,
            matchStatus = status,
            matchedEvidence = evidence,
            algorithmVersion = MatcherConfig.ALGORITHM_VERSION,
            createdAt = createdAt,
            updatedAt = updatedAt,
            confirmedAt = if (status == MatchStatus.AUTO_CONFIRMED) old?.confirmedAt ?: updatedAt else null,
            margin = margin,
            candidateVndbIds = candidateIds,
            candidateVndbTitle = best.candidate.title,
            providerWorkTitle = provider.providerWorkTitle,
            vndbRating = best.candidate.rating,
            vndbVotecount = best.candidate.votecount,
            inputFingerprint = fingerprint,
            providerRuleVersion = ruleVersion,
        )
    }

    private fun unmatched(
        provider: ProviderWork,
        old: WorkSourceMatch?,
        reason: String,
        candidateIds: List<String>,
        score: Int,
        margin: Int,
        fingerprint: String = "",
        ruleVersion: Int = 0,
    ): WorkSourceMatch {
        val at = now()
        return WorkSourceMatch(
            id = old?.id ?: matchIdOf(provider.providerId, provider.providerWorkId),
            canonicalWorkId = provider.canonicalWorkId,
            vndbId = "",
            providerId = provider.providerId,
            providerWorkId = provider.providerWorkId,
            confidenceScore = score,
            matchStatus = MatchStatus.UNMATCHED,
            matchedEvidence = listOf(reason),
            algorithmVersion = MatcherConfig.ALGORITHM_VERSION,
            createdAt = old?.createdAt ?: at,
            updatedAt = at,
            confirmedAt = null,
            margin = margin,
            candidateVndbIds = candidateIds,
            candidateVndbTitle = null,
            providerWorkTitle = provider.providerWorkTitle,
            inputFingerprint = fingerprint,
            providerRuleVersion = ruleVersion,
        )
    }

    private suspend fun throttle() {
        val last = lastRequestAtMillis
        if (last != null) {
            val wait = MatcherConfig.VNDB_REQUEST_INTERVAL_MILLIS - (now() - last)
            if (wait > 0) delayMillis(wait)
        }
        lastRequestAtMillis = now()
    }

    private fun enrichWorks(works: List<SearchWork>, matches: List<WorkSourceMatch>): List<SearchWork> {
        val confirmedByCanonical = matches
            .filter { it.matchStatus.isConfirmed && it.vndbId.isNotBlank() }
            .groupBy { it.canonicalWorkId }
        return works.map { work ->
            val matchesForWork = confirmedByCanonical[work.id].orEmpty()
            val ids = matchesForWork.map { it.vndbId.lowercase(Locale.ROOT) }.distinct()
            if (ids.size != 1) return@map work
            val target = ids.single()
            val own = work.vndbId?.takeIf { it.isNotBlank() }?.lowercase(Locale.ROOT)
            when {
                own == null -> work.copy(vndbId = target)
                own == target -> work
                else -> work // 已有不同来源 ID：不覆盖，避免破坏来源声明
            }
        }
    }

    private data class CandidateSearchResult(
        val candidates: List<VndbCandidate>,
        val requestCount: Int,
        val degraded: Boolean,
    )

    private fun CandidateScore.exactEvidence(): Boolean =
        baseTitleScore >= MatcherConfig.AUTO_CONFIRM_SCORE && titleSimilarity >= 1.0

    private fun format(value: Double): String =
        String.format(Locale.ROOT, "%.2f", value)

    /** 从 canonical 作品里提取来源作品身份；不假设每个 Provider 都有作品目录。 */
    fun providerWorksOf(works: List<SearchWork>): List<ProviderWork> {
        val result = mutableListOf<ProviderWork>()
        for (work in works) {
            if (work.resources.isEmpty()) continue
            val groups = work.resources.groupBy { record ->
                record.effectiveSiteId.ifBlank { record.providerId.ifBlank { record.provider } }
            }
            for ((siteId, records) in groups) {
                if (siteId.isBlank()) continue
                val siteName = records.firstOrNull()?.effectiveSiteName.orEmpty()
                val external = work.sourceExternalIds.entries
                    .firstOrNull { (key, _) ->
                        key.equals(siteName, ignoreCase = true) ||
                            key.equals(siteId, ignoreCase = true)
                    }?.value
                val stableId = external?.trim()?.takeIf { it.isNotBlank() }
                val pageUrl = work.pageUrl.takeIf { it.startsWith("https://", ignoreCase = true) }
                    ?: records.firstOrNull()?.effectivePostUrl.orEmpty()
                val providerWorkId = stableId ?: normalizeUrl(pageUrl).ifBlank { siteId }
                val updated = records.mapNotNull { record ->
                    record.resourceUpdatedAtMillis ?: record.postPublishedAtMillis ?: record.updatedAtMillis
                }.maxOrNull()
                result += ProviderWork(
                    providerId = siteId,
                    providerWorkId = providerWorkId,
                    providerWorkTitle = work.title,
                    providerAliases = work.aliases,
                    providerOriginalTitle = work.originalTitle,
                    developer = work.developer,
                    releasedYear = work.releaseYear,
                    pageUrl = pageUrl,
                    updatedAtMillis = updated,
                    stableIdSource = if (stableId != null) "external_id" else "normalized_url",
                    canonicalWorkId = work.id,
                )
            }
        }
        return result.distinctBy { it.key }
    }


    /**
     * 匹配输入指纹：来源作品身份 + canonical 身份 + 规则版本 + 算法版本。
     * 任一变化都意味着「这次匹配需要考虑新的输入」，但未变化时绝不再评分。
     */
    private fun fingerprintOf(
        provider: ProviderWork,
        canonical: SearchWork?,
        ruleVersion: Int,
    ): String {
        val material = listOf(
            "algorithm=" + MatcherConfig.ALGORITHM_VERSION,
            "rule=" + ruleVersion,
            "provider=" + provider.providerId + "/" + provider.providerWorkId,
            "title=" + provider.providerWorkTitle,
            "original=" + provider.providerOriginalTitle.orEmpty(),
            "aliases=" + provider.providerAliases.sorted().joinToString("~"),
            "developer=" + provider.developer,
            "year=" + (provider.releasedYear ?: 0),
            "url=" + provider.pageUrl,
            "vndb=" + canonical?.vndbId.orEmpty(),
            "canonicalTitle=" + canonical?.title.orEmpty(),
            "canonicalOriginal=" + canonical?.originalTitle.orEmpty(),
            "canonicalAliases=" + canonical?.aliases?.sorted()?.joinToString("~").orEmpty(),
        ).joinToString("|")
        val digest = FINGERPRINT_DIGEST.get()!!
            .apply { reset() }
            .digest(material.toByteArray(Charsets.UTF_8))
        // 手写十六进制：`"%02x".format(it)` 每个字节一次 String.format，
        // 667 个来源作品 × 20 字节 = 1.3 万次格式化，在低端机上就是几百毫秒（R6.4 基准实测到）。
        val hex = CharArray(40)
        for (i in 0 until 20) {
            val value = digest[i].toInt() and 0xFF
            hex[i * 2] = HEX_DIGITS[value ushr 4]
            hex[i * 2 + 1] = HEX_DIGITS[value and 0x0F]
        }
        return String(hex)
    }

    private fun normalizeUrl(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return ""
        return runCatching {
            val uri = URI(text)
            val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: "https"
            val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
            if (host.isBlank()) return@runCatching text.lowercase(Locale.ROOT)
            val path = uri.path.orEmpty().trimEnd('/')
            scheme + "://" + host + path
        }.getOrDefault(text.lowercase(Locale.ROOT))
    }
}
