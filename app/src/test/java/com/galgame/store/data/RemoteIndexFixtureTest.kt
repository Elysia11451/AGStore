package com.galgame.store.data

import com.galgame.store.data.vndb.VndbId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 直接校验 M2 待发布远程索引文件。
 *
 * 这不是网络测试：读取仓库里的候选 JSON，保证发布前结构与关联正确，
 * 避免「本地能看、远程刷新后来源消失」。
 */
class RemoteIndexFixtureTest {

    private fun fixture(): File {
        val candidates = listOf(
            File("src/test/resources/m2-games.json"),
            File("app/src/test/resources/m2-games.json"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("找不到测试夹具 m2-games.json，工作目录=" + File(".").absolutePath)
    }

    private fun load(): GameIndex = GameIndexJson.decode(fixture().readText())

    @Test
    fun remoteFixtureIsStructurallyValid() {
        val index = load()
        assertFalse(index.isDemoData)
        assertTrue(index.disclaimer.isNotBlank())
        val validation = GameIndexValidator.validate(index)
        assertTrue(validation is IndexValidation.Valid)
    }

    @Test
    fun remoteFixtureHasFiveRealWorksAndSixSources() {
        val index = load()
        assertEquals(5, index.games.size)
        assertEquals(6, index.sources.size)
        index.games.forEach { game ->
            assertFalse(game.isDemo)
            assertTrue("缺少合法 VNDB ID：" + game.id, VndbId.isValid(game.vndbId))
        }
        assertEquals(5, index.games.map { it.vndbId }.toSet().size)
    }

    @Test
    fun resolvedSourcesKeepFiveMatchedAndOneUnmatched() {
        val resolved = SourceMatcher.resolve(load())
        assertEquals(5, resolved.sources.count { !it.workId.isNullOrBlank() })
        val unmatched = resolved.sources.single { it.workId.isNullOrBlank() }
        assertEquals("CLANNAD Side Stories", unmatched.pageTitle)
        assertEquals("未匹配来源只能产生候选，不能自动确认", MatchConfidence.CANDIDATE, unmatched.matchConfidence)
        assertEquals(MatchMethod.TITLE_FUZZY, unmatched.matchMethod)
        assertTrue(unmatched.candidateWorkIds.contains("clannad"))
    }

    @Test
    fun sourcesDoNotOverclaimAvailabilityOrVerification() {
        load().sources.forEach { source ->
            assertTrue(source.pageUrl.startsWith("https://"))
            assertEquals(SourceAvailability.UNKNOWN, source.availability)
            assertEquals(VerificationBasis.HTTP_ONLY, source.verificationBasis)
            assertTrue((source.checkedAtMillis ?: 0L) > 0L)
            assertTrue(source.verificationBasis != VerificationBasis.MANUAL)
            assertTrue(source.verificationBasis != VerificationBasis.SOURCE_DECLARED)
        }
    }

    @Test
    fun workAndSourceIdentityIsConsistent() {
        val index = load()
        val gamesById = index.games.associateBy { it.id }

        assertEquals("作品 id 必须唯一", index.games.size, gamesById.size)
        assertEquals("VNDB ID 必须唯一", index.games.size, index.games.map { it.vndbId }.toSet().size)
        assertEquals("来源 id 必须唯一", index.sources.size, index.sources.map { it.id }.toSet().size)

        // 发布前把关键身份对写死，避免 JSON 手改后标题、VNDB ID 与来源错位。
        val expected = mapOf(
            "narcissu" to ("v10" to "Narcissu 1st & 2nd"),
            "planetarian" to ("v34" to "planetarian HD"),
            "harmonia" to ("v16510" to "Harmonia"),
            "clannad" to ("v4" to "CLANNAD"),
            "summer-pockets" to ("v20424" to "Summer Pockets"),
        )
        assertEquals(expected.keys, gamesById.keys)

        expected.forEach { (workId, pair) ->
            val (vndbId, sourceTitle) = pair
            val game = gamesById.getValue(workId)
            assertEquals(workId + " 的 VNDB ID 不一致", vndbId, game.vndbId)
            assertTrue(workId + " 的标题不能为空", game.title.isNotBlank())
            assertTrue(workId + " 的开发者不能为空", game.developer.isNotBlank())
            assertTrue(workId + " 的发行年份异常", game.releaseYear in 1990..2030)
            assertTrue(workId + " 不应带占位下载入口", game.downloads.isEmpty())

            val source = index.sources.single { it.workId == workId }
            assertEquals(workId + " 的来源标题不一致", sourceTitle, source.pageTitle)
            assertTrue(workId + " 的来源必须是 Steam HTTPS 页面", source.pageUrl.startsWith("https://store.steampowered.com/app/"))
            assertEquals(MatchMethod.MANUAL, source.matchMethod)
            assertEquals(MatchConfidence.CONFIRMED, source.matchConfidence)
        }

        val unmatched = index.sources.single { it.workId == null }
        assertEquals("CLANNAD Side Stories", unmatched.pageTitle)
        assertEquals(MatchMethod.NONE, unmatched.matchMethod)
        assertEquals(MatchConfidence.NONE, unmatched.matchConfidence)
    }
}
