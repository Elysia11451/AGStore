package com.galgame.store.data.resources

import com.galgame.store.data.HttpTextFetcher

/**
 * 1.1.0 起，GitHub 泛搜索与个人同人作品规则被移除。
 *
 * 应用不再硬编码 GitHub 个人仓库作为下载来源；资源入口统一来自内置规则仓库中的
 * 可核验来源（鲲 Galgame、LetMoe 等）。这里保留空清单，避免旧作品继续从代码里冒出来。
 */
object AndroidApkSources {
    val all: List<GitHubReleaseSource> = emptyList()

    fun providers(fetcher: HttpTextFetcher): List<ResourceCatalogProvider> =
        all.map { source -> GitHubReleaseResourceProvider(source, fetcher) }
}
