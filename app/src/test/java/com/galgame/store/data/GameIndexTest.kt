package com.galgame.store.data

import com.galgame.store.data.vndb.VndbId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 直接读取真实的 assets/games.json 做校验：
 * M2 后内置目录是一小批经 VNDB 核对的全年龄真实作品，不再是虚构演示数据。
 * 这里用机器可验证的方式守住「真实身份、全年龄、无占位下载、来源不夸大」。
 */
class GameIndexTest {

    @Test
    fun legacyM2CatalogIsNotInProductionAssets() {
        assertFalse(File("src/main/assets/games.json").exists())
        assertFalse(File("app/src/main/assets/games.json").exists())
        assertTrue(indexFile().isFile)
    }

    private fun indexFile(): File {
        val candidates = listOf(
            File("src/test/resources/games.json"),
            File("app/src/test/resources/games.json"),
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("找不到测试 fixtures/games.json，工作目录=" + File(".").absolutePath)
    }

    private fun loadIndex(): GameIndex = GameIndexJson.decode(indexFile().readText())

    @Test
    fun indexParsesWithExpectedSchema() {
        val index = loadIndex()
        assertEquals(1, index.schemaVersion)
        assertFalse("M2 内置目录不是演示索引", index.isDemoData)
        assertTrue("免责声明不能为空", index.disclaimer.isNotBlank())
    }

    @Test
    fun hasAtLeastFiveVndbLinkedWorksPlusAndroidApkWorks() {
        val index = loadIndex()
        assertTrue("至少需要 5 部真实作品，实际=" + index.games.size, index.games.size >= 5)
        index.games.forEach { game ->
            assertFalse(game.id + " 不应标记为演示作品", game.isDemo)
        }
        val vndbLinked = index.games.filter { VndbId.isValid(it.vndbId) }
        assertTrue("至少保留 5 部有 VNDB ID 的作品", vndbLinked.size >= 5)
        assertTrue(
            "至少要有 Android APK 直装作品",
            index.games.any { it.id == "one-manga-day" } &&
                index.games.any { it.id == "shenhai-huixiang" } &&
                index.games.any { it.id == "sen-to-man-ken" },
        )
    }

    @Test
    fun ageRatingIsExplicit() {
        loadIndex().games.forEach { game ->
            assertTrue(game.id + " 缺少内容分级", game.ageRating.isNotBlank())
            assertFalse(game.id + " 的内容分级不能是未知占位", game.ageRating.contains("未知"))
        }
    }

    @Test
    fun ageRatingKeepsLocalProvenance() {
        loadIndex().games.forEach { game ->
            assertTrue(
                game.id + " 的分级必须保留来源语义，实际=" + game.ageRating,
                game.ageRating.contains("本地标注") ||
                    game.ageRating.contains("来源标注") ||
                    game.ageRating.contains("来源未提供"),
            )
        }
    }

    @Test
    fun realWorksDoNotAdvertiseUnimplementedDownloads() {
        loadIndex().games.forEach { game ->
            assertTrue(
                game.id + " 不应再携带未实现的下载入口",
                game.downloads.isEmpty(),
            )
        }
    }

    @Test
    fun noDownloadEntriesClaimAvailability() {
        loadIndex().games.forEach { game ->
            game.downloads.forEach { entry ->
                assertTrue(
                    game.id + " 的 " + entry.kind + " 入口不能有真实地址",
                    entry.url == null,
                )
                assertFalse(
                    game.id + " 的 " + entry.kind + " 入口不能标记为可用",
                    entry.available,
                )
            }
        }
    }

    @Test
    fun idsAreUnique() {
        val ids = loadIndex().games.map { it.id }
        assertEquals("游戏 id 不能重复", ids.size, ids.toSet().size)
    }

    // ---------- M2-A / M2 来源记录 ----------

    @Test
    fun sourcesAreHttpsAndDoNotOverClaim() {
        val sources = loadIndex().sources
        assertTrue("内置索引应包含来源记录", sources.isNotEmpty())
        sources.forEach { source ->
            assertTrue(source.id + " 的来源页必须是 HTTPS", source.pageUrl.startsWith("https://"))
            assertTrue(
                source.id + " 不能声称资源可用",
                source.availability != SourceAvailability.AVAILABLE,
            )
            assertTrue(
                source.id + " 不能声称 AG Store 已人工核验",
                source.verificationBasis != VerificationBasis.MANUAL,
            )
            assertTrue(
                source.id + " 不能把来源方声明当作我们的核验",
                source.verificationBasis != VerificationBasis.SOURCE_DECLARED,
            )
        }
    }

    @Test
    fun sourcesPointToExistingGamesWhenLinked() {
        val index = loadIndex()
        val ids = index.games.map { it.id }.toSet()
        index.sources.forEach { source ->
            source.workId?.let { workId ->
                assertTrue(source.id + " 指向不存在的作品 " + workId, ids.contains(workId))
            }
        }
        assertTrue("至少应有一条已关联来源", index.sources.any { it.workId != null })
    }

    @Test
    fun unmatchedSourceIsRetained() {
        assertTrue(
            "未匹配来源应作为合法数据保留",
            loadIndex().sources.any { it.workId == null },
        )
    }

    @Test
    fun catalogExercisesAliases() {
        assertTrue(
            "内置目录应展示 aliases 字段",
            loadIndex().games.any { it.aliases.isNotEmpty() },
        )
    }

    @Test
    fun coverPathsAreValidAndBundledFilesAreOptional() {
        loadIndex().games.forEach { game ->
            val path = game.coverAsset ?: return@forEach
            assertTrue(game.id + " 封面必须是 covers/ 图片", path.startsWith("covers/"))
            assertTrue(
                game.id + " 封面路径不合法：" + path,
                Regex("^covers/[A-Za-z0-9][A-Za-z0-9._-]{0,80}\\.(jpg|jpeg|png|webp)$", RegexOption.IGNORE_CASE)
                    .matches(path),
            )
        }
    }
}
