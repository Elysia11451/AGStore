package com.galgame.store.data.kun

import com.galgame.store.data.content.AgeSuitability
import com.galgame.store.data.resources.ResourceAccess
import com.galgame.store.data.resources.ResourceAvailability
import com.galgame.store.data.resources.ResourceContentRating
import com.galgame.store.data.resources.ResourceRecord
import com.galgame.store.data.resources.ResourceStatusSource
import com.galgame.store.data.resources.ResourceUrl
import com.galgame.store.data.resources.platformHintOf
import com.galgame.store.data.resources.platformLabels
import com.galgame.store.data.rules.SourceRule
import com.galgame.store.data.search.SearchMerge
import com.galgame.store.data.search.SearchWork
import com.galgame.store.data.sources.DownloadSourceKind
import com.galgame.store.data.sources.PlatformHint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.security.MessageDigest
import java.util.Locale

/**
 * 把鲲 Galgame 公开 API 转成 AG Store 的统一 SearchWork / ResourceRecord。
 *
 * 关键约束：
 * - 平台只写入 platformHint/platforms 用于展示，绝不按 Windows 标签过滤分享链接；
 * - 一个帖子可以换出多个网盘 URL，每个 URL 一条 ResourceRecord，但共享 postId；
 * - 网盘分享页永远不会被当成 APK 直链；
 * - reveal 失败时保留来源页记录，不丢掉整个来源。
 */
class KunSourceProvider(
    private val api: KunApi,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val maxPostsPerWork: Int = 60,
) {
    suspend fun search(rule: SourceRule, query: String): List<SearchWork> {
        val summaries = api.searchWorks(query, rule.maxResults.coerceIn(1, 5))
        val works = mutableListOf<SearchWork>()
        var failures = 0
        for (summary in summaries) {
            val built = try {
                val detail = runCatching { api.workDetail(summary.id) }.getOrNull() ?: summary
                val posts = loadPosts(detail.id)
                if (posts.isEmpty()) null
                else {
                    // 搜索阶段先解析前几个帖子的网盘入口，其余帖子保留来源页；
                    // 打开获取下载页时再刷新全部，避免一次搜索把 30+ 个请求串起来。
                    val records = revealPosts(rule, detail, posts, revealLimit = 4)
                    if (records.isEmpty()) null else toSearchWork(rule, detail, records)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures += 1
                null
            }
            if (built != null) works += built
        }
        // 全部作品都读取失败才算来源失败；个别作品失败不影响其余结果。
        if (works.isEmpty() && failures > 0 && summaries.isNotEmpty()) {
            throw IllegalStateException("鲲 Galgame 资源读取失败（" + failures + " 部作品）")
        }
        return works
    }

    /** 结果页/详情页需要刷新时，可按 workId 重新拉取完整资源帖。 */
    suspend fun load(rule: SourceRule, workId: String): SearchWork? {
        val detail = api.workDetail(workId) ?: return null
        val posts = loadPosts(workId)
        if (posts.isEmpty()) return null
        val records = revealPosts(rule, detail, posts, revealLimit = 40)
        if (records.isEmpty()) return null
        return toSearchWork(rule, detail, records)
    }

    /**
     * 获取下载页打开时补全网盘入口：已解析的帖子直接复用，未解析的再请求。
     * 返回的 records 已按 canonical workId 重写，由 ViewModel 合并回目录。
     */
    suspend fun refresh(
        rule: SourceRule,
        workId: String,
        existing: List<ResourceRecord>,
    ): SearchWork? {
        val detail = api.workDetail(workId) ?: return null
        val posts = loadPosts(workId)
        if (posts.isEmpty()) return null
        val records = revealPosts(rule, detail, posts, existing = existing, revealLimit = 40)
        if (records.isEmpty()) return null
        return toSearchWork(rule, detail, records)
    }

    private suspend fun loadPosts(workId: String): List<KunResourcePost> {
        val first = api.resources(workId, page = 1, limit = 100)
        val posts = first.posts.distinctBy { it.id }.toMutableList()
        var page = 2
        while (posts.size < maxPostsPerWork && page <= 3 && first.total > posts.size) {
            val next = runCatching { api.resources(workId, page = page, limit = 100) }.getOrNull()
                ?: break
            val added = next.posts.distinctBy { it.id }.filter { newPost -> posts.none { it.id == newPost.id } }
            if (added.isEmpty()) break
            posts += added
            page += 1
        }
        return posts.take(maxPostsPerWork)
    }

    private suspend fun revealPosts(
        rule: SourceRule,
        work: KunWork,
        posts: List<KunResourcePost>,
        existing: List<ResourceRecord> = emptyList(),
        revealLimit: Int = Int.MAX_VALUE,
    ): List<ResourceRecord> = coroutineScope {
        val semaphore = Semaphore(4)
        val kept = existing
            .filter { it.effectiveSiteId == "kun" && it.isUsableDownloadEntry }
            .groupBy { it.effectivePostId }
        posts.mapIndexed { index, post ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    val already = kept[post.id]
                    when {
                        !already.isNullOrEmpty() -> already
                        index < revealLimit -> revealPost(rule, work, post)
                        else -> listOf(fallbackRecord(rule, work, post))
                    }
                }
            }
        }.awaitAll().flatten()
    }

    /** 只发现资源帖、尚未解析网盘链接时保留来源页，进入获取页后再补全。 */
    private fun fallbackRecord(
        rule: SourceRule,
        work: KunWork,
        post: KunResourcePost,
    ): ResourceRecord {
        val postTitle = post.title.ifBlank { work.displayName + " · 资源帖" }
        val postUrl = "https://www.kungal.com/galgame/resource/" + post.id
        return baseRecord(
            rule = rule,
            work = work,
            post = post,
            postTitle = postTitle,
            postUrl = postUrl,
            access = ResourceAccess.SOURCE_PAGE,
            targetUrl = null,
            shareCode = null,
            index = 0,
            note = "已发现资源帖；进入获取下载页后会继续解析网盘链接。" + platformCaveat(post),
        )
    }

    private suspend fun revealPost(
        rule: SourceRule,
        work: KunWork,
        post: KunResourcePost,
    ): List<ResourceRecord> {
        val reveal = try {
            api.reveal(post.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        val postTitle = post.title.ifBlank { work.displayName + " · 资源帖" }
        val postUrl = "https://www.kungal.com/galgame/resource/" + post.id
        if (reveal == null || reveal.urls.isEmpty()) {
            return listOf(
                baseRecord(
                    rule = rule,
                    work = work,
                    post = post,
                    postTitle = postTitle,
                    postUrl = postUrl,
                    access = ResourceAccess.SOURCE_PAGE,
                    targetUrl = null,
                    shareCode = null,
                    index = 0,
                    note = "暂时没有从公开接口换到网盘链接；保留来源页入口，可稍后重试。" +
                        platformCaveat(post),
                ),
            )
        }
        return reveal.urls.mapIndexed { index, url ->
            val access = when {
                ResourceUrl.isCloudShare(url) -> ResourceAccess.CLOUD
                url.endsWith(".apk", ignoreCase = true) && ResourceUrl.isDirectFile(url) -> ResourceAccess.DIRECT
                else -> ResourceAccess.SOURCE_PAGE
            }
            baseRecord(
                rule = rule,
                work = work,
                post = post,
                postTitle = postTitle,
                postUrl = postUrl,
                access = access,
                targetUrl = url,
                shareCode = reveal.extractionCode,
                index = index,
                note = buildNote(post, reveal, access),
            )
        }
    }

    private fun baseRecord(
        rule: SourceRule,
        work: KunWork,
        post: KunResourcePost,
        postTitle: String,
        postUrl: String,
        access: ResourceAccess,
        targetUrl: String?,
        shareCode: String?,
        index: Int,
        note: String,
    ): ResourceRecord {
        val hint = platformHintOf(post.platforms, post.runtimes)
        val platforms = platformLabels(post.platforms).ifEmpty {
            if (hint == PlatformHint.ANDROID) listOf("Android") else emptyList()
        }
        val host = targetUrl?.let { hostLabel(it) } ?: post.providerNames.firstOrNull()
        return ResourceRecord(
            id = "kun-" + post.id + "-" + index + "-" + shortHash(targetUrl ?: postUrl),
            workId = "",
            provider = "鲲 Galgame",
            providerId = "kun",
            pageTitle = postTitle,
            pageUrl = postUrl,
            languages = post.languages.map(::languageLabel),
            platforms = platforms,
            versionLabel = post.versionLabel,
            access = access,
            downloadUrl = targetUrl?.takeIf { access == ResourceAccess.DIRECT },
            shareUrl = targetUrl?.takeIf { access == ResourceAccess.CLOUD },
            shareCode = shareCode,
            shareHosts = listOfNotNull(host),
            fileSizeBytes = parseSize(post.sizeLabel),
            createdAtMillis = post.createdAtMillis,
            updatedAtMillis = post.updatedAtMillis,
            resourceUpdatedAtMillis = post.updatedAtMillis,
            downloadCount = post.downloadCount,
            availability = ResourceAvailability.UNKNOWN,
            statusSource = ResourceStatusSource.UNKNOWN,
            lastCheckedAtMillis = now(),
            contentRating = if (work.isNsfw) ResourceContentRating.NSFW else ResourceContentRating.SFW,
            note = note,
            sourceSiteId = "kun",
            sourceSiteName = "鲲 Galgame",
            sourceKind = DownloadSourceKind.RESOURCE_SITE,
            postId = post.id,
            postUrl = postUrl,
            postTitle = postTitle,
            postPublishedAtMillis = post.createdAtMillis,
            postSummary = post.contentText.take(500).takeIf { it.isNotBlank() },
            platformHint = hint,
        )
    }

    private fun toSearchWork(
        rule: SourceRule,
        work: KunWork,
        records: List<ResourceRecord>,
    ): SearchWork {
        val canonical = SearchMerge.stableId("kun", work.id, work.pageUrl)
        val originalTitle = work.localized["ja"]?.takeIf { it.isNotBlank() && it != work.displayName }
        val aliases = (listOf(work.displayName) + work.localized.values + work.aliases)
            .filter { it.isNotBlank() }.distinct()
        return SearchWork(
            id = canonical,
            title = work.displayName,
            originalTitle = originalTitle,
            aliases = aliases,
            developer = work.developer,
            // R6.3：简介只取作品对象上的介绍（作品级资料）。资源帖正文属于资源说明，
            // 即使作品没有介绍也不能拿来顶替——没有就留空，由详情页显示空状态。
            summary = work.summary.takeIf { it.isNotBlank() }.orEmpty(),
            summarySource = work.summary.takeIf { it.isNotBlank() }?.let { "鲲 Galgame" },
            releaseYear = work.releaseDate?.take(4)?.toIntOrNull(),
            coverUrl = work.coverUrl,
            pageUrl = work.pageUrl,
            externalId = work.id,
            sourceName = "鲲 Galgame",
            sourceExternalIds = mapOf("鲲 Galgame" to work.id),
            vndbId = work.vndbId,
            platforms = (platformLabels(work.platforms) + records.flatMap { it.platforms }).distinct(),
            languages = records.flatMap { it.languages }.distinct(),
            contentRating = if (work.isNsfw) "nsfw" else "sfw",
            // 鲲的搜索请求固定 include_nsfw=false；作品对象 is_nsfw=false 是来源声明，
            // 因此可以确认「非成人向」。它不等于用标题/封面猜测年龄。
            ageSuitability = if (work.isNsfw) AgeSuitability.ADULT else AgeSuitability.ALL_AGES,
            ageSuitabilitySource = "鲲 Galgame 作品标注 is_nsfw=" + work.isNsfw,
            resources = records.map { it.copy(workId = canonical) },
        )
    }

    private fun buildNote(
        post: KunResourcePost,
        reveal: KunDownloadReveal,
        access: ResourceAccess,
    ): String {
        val parts = mutableListOf<String>()
        parts += platformCaveat(post)
        when (access) {
            ResourceAccess.CLOUD -> parts += "网盘分享由鲲 Galgame 公开 downloads 接口换取；网盘目录内的文件由用户在云析中选择。"
            ResourceAccess.DIRECT -> parts += "已确认是 .apk 直链；应用内下载，不自动安装。"
            else -> parts += "未识别的下载地址；只保留来源页，不送入 APK 下载器。"
        }
        reveal.archivePassword?.takeIf { it.isNotBlank() }?.let { parts += "解压码：" + it }
        post.providerNames.takeIf { it.isNotEmpty() }?.let { parts += "来源标注网盘：" + it.joinToString(" / ") }
        return parts.joinToString("；")
    }

    private fun platformCaveat(post: KunResourcePost): String {
        val hint = platformHintOf(post.platforms, post.runtimes)
        return when (hint) {
            PlatformHint.WINDOWS_ANDROID ->
                "来源标注 Windows + Android 混合平台；完整分享链接保留，未在网盘目录内筛选。"
            PlatformHint.WINDOWS ->
                "来源标注 Windows；网盘目录可能同时包含 Android 文件，未在网盘目录内筛选，不因此丢弃入口。"
            PlatformHint.ANDROID -> "来源标注 Android。"
            PlatformHint.MULTI_PLATFORM -> "来源标注多平台；完整分享链接保留。"
            PlatformHint.UNKNOWN -> "来源未标注平台；完整分享链接保留。"
        }
    }

    private fun hostLabel(url: String): String {
        val host = ResourceUrl.hostOf(url).orEmpty()
        return when {
            host.contains("quark") -> "夸克网盘"
            host.contains("baidu") -> "百度网盘"
            host.contains("uc.cn") -> "UC 网盘"
            host.contains("xunlei") -> "迅雷云盘"
            host.contains("aliyun") || host.contains("alipan") -> "阿里云盘"
            host.contains("123pan") || host.contains("123865") -> "123 云盘"
            host.contains("139") || host.contains("caiyun") -> "移动云盘"
            host.contains("guangyapan") -> "光鸭云盘"
            host.contains("lanzou") -> "蓝奏云"
            host.contains("115") -> "115 网盘"
            else -> host.ifBlank { "网盘" }
        }
    }

    private fun languageLabel(code: String): String = when (code.lowercase(Locale.ROOT)) {
        "zh-cn", "zh-hans", "zh" -> "简体中文"
        "zh-tw", "zh-hant" -> "繁体中文"
        "ja", "ja-jp" -> "日语"
        "en", "en-us" -> "英语"
        "ko", "ko-kr" -> "韩语"
        else -> code
    }

    private fun parseSize(label: String?): Long? {
        val text = label?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val match = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*(B|KB|MB|GB|TB)", RegexOption.IGNORE_CASE)
            .find(text) ?: return null
        val value = match.groupValues[1].toDoubleOrNull() ?: return null
        val unit = match.groupValues[2].uppercase(Locale.US)
        val multiplier = when (unit) {
            "KB" -> 1024.0
            "MB" -> 1024.0 * 1024
            "GB" -> 1024.0 * 1024 * 1024
            "TB" -> 1024.0 * 1024 * 1024 * 1024
            else -> 1.0
        }
        return (value * multiplier).toLong()
    }

    private fun shortHash(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        return digest.take(5).joinToString("") { "%02x".format(it) }
    }
}
