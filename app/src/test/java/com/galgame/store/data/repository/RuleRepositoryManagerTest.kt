package com.galgame.store.data.repository

import com.galgame.store.data.rules.SourceRule
import com.galgame.store.data.rules.SourceRuleFile
import com.galgame.store.data.rules.SourceRuleJson
import com.galgame.store.data.rules.SourceRuleType
import com.galgame.store.data.sources.DownloadSourceKind
import com.galgame.store.data.sources.ProviderCapability
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

/**
 * R6.4 双规则仓库：分类隔离、哈希校验、路径安全、版本与安装/卸载。
 * 只使用声明式 JSON，测试里没有任何可执行代码。
 */
class RuleRepositoryManagerTest {

    private val json = Json { encodeDefaults = true; prettyPrint = false }

    private fun rule(
        id: String,
        capability: ProviderCapability = ProviderCapability.DOWNLOAD,
        version: Int = 1,
    ) = SourceRule(
        id = id,
        name = id,
        version = version,
        type = SourceRuleType.PUBLIC_JSON,
        sourceUrl = "https://example.org/",
        searchUrlTemplate = "https://example.org/search?q={query}",
        capabilities = listOf(capability),
        sourceKind = if (capability == ProviderCapability.DOWNLOAD) DownloadSourceKind.RESOURCE_SITE else null,
        access = com.galgame.store.data.rules.RuleAccess.SOURCE_PAGE,
    )

    private fun packageText(rule: SourceRule): String =
        SourceRuleJson.encode(SourceRuleFile(schemaVersion = 1, rules = listOf(rule)))

    private fun sha(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun indexText(
        category: RuleChannel,
        entries: List<RepositoryEntry>,
    ): String = json.encodeToString(
        RepositoryIndex.serializer(),
        RepositoryIndex(repository = "test-repo", category = category, updatedAt = "2026-10-30", rules = entries),
    )

    private fun entry(id: String, text: String, version: Int = 1, capability: ProviderCapability = ProviderCapability.DOWNLOAD) =
        RepositoryEntry(
            id = id,
            name = id,
            version = version,
            file = id + ".json",
            sha256 = sha(text),
            capabilities = listOf(capability),
            sourceKind = if (capability == ProviderCapability.DOWNLOAD) DownloadSourceKind.RESOURCE_SITE else null,
            minAppVersionCode = 14,
        )

    private fun manager(
        assets: MutableMap<String, String>,
        dir: File,
        http: RepositoryHttp = object : RepositoryHttp {
            override suspend fun get(url: String): String = "{}"
        },
    ) = RuleRepositoryManager(
        stateFile = File(dir, "state.json"),
        installedDir = File(dir, "installed"),
        assetReader = { assets[it] },
        http = http,
        appVersionCode = 14,
        now = { 1_000L },
    )

    @Test
    fun installsReadyPackageAndUninstalls() = runBlocking {
        val dir = Files.createTempDirectory("repo-test").toFile()
        val pkg = packageText(rule("provider-a"))
        val assets = mutableMapOf(
            "source-repository/download-sources/index.json" to
                indexText(RuleChannel.DOWNLOAD, listOf(entry("provider-a", pkg))),
            "source-repository/download-sources/provider-a.json" to pkg,
        )
        val mgr = manager(assets, dir)
        val check = mgr.check(RuleChannel.DOWNLOAD)
        assertTrue(check is RepositoryCheck.Ready)
        assertEquals(1, (check as RepositoryCheck.Ready).entries.size)

        val install = mgr.install(RuleChannel.DOWNLOAD, check.entries.single())
        assertTrue(install is PackageInstall.Installed)
        assertEquals(1, mgr.installedRules().size)
        assertTrue(File(dir, "installed/download-sources/provider-a.json").isFile)

        assertTrue(mgr.uninstall(RuleChannel.DOWNLOAD, "provider-a"))
        assertTrue(mgr.installedRules().isEmpty())
    }

    @Test
    fun hashMismatchDoesNotOverwriteInstalledVersion() = runBlocking {
        val dir = Files.createTempDirectory("repo-test").toFile()
        val v1 = packageText(rule("provider-a", version = 1))
        val v2 = packageText(rule("provider-a", version = 2))
        val assets = mutableMapOf(
            "source-repository/download-sources/provider-a.json" to v1,
        )
        val mgr = manager(assets, dir)
        val first = entry("provider-a", v1, version = 1)
        assets["source-repository/download-sources/index.json"] = indexText(RuleChannel.DOWNLOAD, listOf(first))
        assertTrue(mgr.install(RuleChannel.DOWNLOAD, first) is PackageInstall.Installed)

        // 索引声称 v2，但包内容仍是 v1：SHA 不符必须拒绝，且保留 v1。
        val tampered = entry("provider-a", v2, version = 2).copy(sha256 = sha(v2))
        val rejected = mgr.install(RuleChannel.DOWNLOAD, tampered)
        assertTrue(rejected is PackageInstall.Rejected)
        assertEquals(1, mgr.installedVersion(RuleChannel.DOWNLOAD, "provider-a"))
        assertEquals(v1, File(dir, "installed/download-sources/provider-a.json").readText())
    }

    @Test
    fun rejectsUnsafePathAndChannelMixing() = runBlocking {
        val dir = Files.createTempDirectory("repo-test").toFile()
        val mgr = manager(mutableMapOf(), dir)
        val unsafe = entry("provider-a", packageText(rule("provider-a"))).copy(file = "../evil.json")
        assertTrue(mgr.check(RuleChannel.DOWNLOAD) is RepositoryCheck.Failed)
        val okIndex = indexText(RuleChannel.DOWNLOAD, listOf(unsafe))
        val mgr2 = manager(mutableMapOf("source-repository/download-sources/index.json" to okIndex), dir)
        assertTrue(mgr2.check(RuleChannel.DOWNLOAD) is RepositoryCheck.Failed)

        val metadataPackage = packageText(rule("meta", capability = ProviderCapability.METADATA))
        val mixed = entry("meta", metadataPackage, capability = ProviderCapability.METADATA)
            .copy(capabilities = listOf(ProviderCapability.METADATA, ProviderCapability.DOWNLOAD))
        val mixedIndex = indexText(RuleChannel.METADATA, listOf(mixed))
        val mgr3 = manager(
            mutableMapOf("source-repository/metadata-sources/index.json" to mixedIndex),
            dir,
        )
        assertTrue(mgr3.check(RuleChannel.METADATA) is RepositoryCheck.Failed)
    }

    @Test
    fun refusesDowngrade() = runBlocking {
        val dir = Files.createTempDirectory("repo-test").toFile()
        val v2 = packageText(rule("provider-a", version = 2))
        val assets = mutableMapOf("source-repository/download-sources/provider-a.json" to v2)
        val mgr = manager(assets, dir)
        val first = entry("provider-a", v2, version = 2)
        assets["source-repository/download-sources/index.json"] = indexText(RuleChannel.DOWNLOAD, listOf(first))
        assertTrue(mgr.install(RuleChannel.DOWNLOAD, first) is PackageInstall.Installed)

        val downgrade = entry("provider-a", v2, version = 1)
        val rejected = mgr.install(RuleChannel.DOWNLOAD, downgrade)
        assertTrue(rejected is PackageInstall.Rejected)
        assertTrue((rejected as PackageInstall.Rejected).message.contains("降级"))
    }

    @Test
    fun customHttpsRepositoryIsUsed() = runBlocking {
        val dir = Files.createTempDirectory("repo-test").toFile()
        val pkg = packageText(rule("remote"))
        val index = indexText(RuleChannel.DOWNLOAD, listOf(entry("remote", pkg)))
        val http = object : RepositoryHttp {
            override suspend fun get(url: String): String = when {
                url.endsWith("/index.json") -> index
                url.endsWith("/remote.json") -> pkg
                else -> error("unexpected url " + url)
            }
        }
        val mgr = manager(mutableMapOf(), dir, http)
        assertEquals(null, mgr.setRepositoryUrl(RuleChannel.DOWNLOAD, "https://repo.example/download-sources/index.json"))
        val check = mgr.check(RuleChannel.DOWNLOAD)
        assertTrue(check is RepositoryCheck.Ready)
        assertFalse((check as RepositoryCheck.Ready).fromBuiltIn)
        assertTrue(mgr.install(RuleChannel.DOWNLOAD, check.entries.single()) is PackageInstall.Installed)
        assertNotNull(mgr.installedRules().firstOrNull())
    }
}
