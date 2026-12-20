package com.galgame.store.data.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.galgame.store.data.catalog.DiscoveredCatalogStore
import com.galgame.store.data.matcher.MatcherStore
import com.galgame.store.data.matcher.WorkMatcher
import com.galgame.store.data.repository.RuleChannel
import com.galgame.store.data.repository.RuleRepositoryManager
import com.galgame.store.data.repository.UrlConnectionRepositoryHttp
import com.galgame.store.data.rules.SourceRuleStore
import com.galgame.store.data.vndb.HttpVndbSearchApi
import com.galgame.store.data.vndb.UrlConnectionJsonPoster
import java.io.File

/**
 * R6.4 后台同步：
 * 1. 读取已持久化的作品目录与匹配关系；
 * 2. 按指纹只核验「输入变化/从未匹配」的来源作品（人工确认与拒绝原样保留）；
 * 3. 检查已配置的社区规则仓库索引（只检查、不自动安装，避免未经同意改来源）；
 * 4. 原子写回目录与匹配关系；失败保留旧数据并退避重试。
 */
class CatalogSyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext
        val catalogStore = DiscoveredCatalogStore(File(app.filesDir, "r6-catalog/works.json"))
        val matcherStore = MatcherStore(File(app.filesDir, "r6-catalog/matcher.json"))
        val repositoryManager = RuleRepositoryManager(
            stateFile = File(app.filesDir, "r6-repo/state.json"),
            installedDir = File(app.filesDir, "r6-repo"),
            assetReader = { path ->
                runCatching { app.assets.open(path).bufferedReader().use { it.readText() } }.getOrNull()
            },
            http = UrlConnectionRepositoryHttp(),
            appVersionCode = com.galgame.store.BuildConfig.VERSION_CODE,
        )
        val ruleStore = SourceRuleStore(
            readBuiltIn = {
                app.assets.open(SourceRuleStore.ASSET_NAME).bufferedReader().use { it.readText() }
            },
            prefs = app.getSharedPreferences("r6_source_rules", Context.MODE_PRIVATE),
            installedRules = { repositoryManager.installedRules() },
        )

        RuleChannel.entries.forEach { channel ->
            if (repositoryManager.repositoryUrl(channel).isNotBlank()) {
                runCatching { repositoryManager.check(channel) }
            }
        }

        val works = catalogStore.load()
        if (works.isEmpty()) return Result.success()
        val matches = matcherStore.load()
        val versions = runCatching {
            ruleStore.load().file.rules.associate { it.id to it.version }
        }.getOrDefault(emptyMap())

        return try {
            val matcher = WorkMatcher(HttpVndbSearchApi(UrlConnectionJsonPoster()))
            val result = matcher.match(
                works = works,
                existing = matches,
                network = true,
                incremental = true,
                providerVersions = versions,
            )
            val saved = catalogStore.save(result.works) && matcherStore.save(result.state)
            if (saved) Result.success() else Result.retry()
        } catch (e: Exception) {
            // 保留旧目录与旧匹配关系，交给 WorkManager 指数退避。
            Result.retry()
        }
    }
}
