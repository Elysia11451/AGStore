package com.galgame.store.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 索引校验规则测试：结构、必要字段、id 唯一性与内容策略。 */
class GameIndexValidatorTest {

    private fun validate(index: GameIndex): IndexValidation = GameIndexValidator.validate(index)

    @Test
    fun minimalValidIndexPasses() {
        val validation = validate(testIndex(testGame("a")))
        assertTrue(validation is IndexValidation.Valid)
    }

    @Test
    fun unsupportedSchemaVersionFails() {
        val validation = validate(testIndex(testGame("a")).copy(schemaVersion = 2))
        assertTrue(validation is IndexValidation.Invalid)
        assertTrue((validation as IndexValidation.Invalid).message.contains("schemaVersion"))
    }

    @Test
    fun emptyGamesFails() {
        val validation = validate(testIndex())
        assertTrue(validation is IndexValidation.Invalid)
        assertTrue((validation as IndexValidation.Invalid).message.contains("games 为空"))
    }

    @Test
    fun blankTitleFails() {
        val validation = validate(testIndex(testGame("a", title = "  ")))
        assertTrue(validation is IndexValidation.Invalid)
        assertTrue((validation as IndexValidation.Invalid).message.contains("title"))
    }

    @Test
    fun blankIdFails() {
        val validation = validate(testIndex(testGame("")))
        assertTrue(validation is IndexValidation.Invalid)
        assertTrue((validation as IndexValidation.Invalid).message.contains("缺少 id"))
    }

    @Test
    fun duplicateIdFails() {
        val validation = validate(testIndex(testGame("same"), testGame("same")))
        assertTrue(validation is IndexValidation.Invalid)
        assertTrue((validation as IndexValidation.Invalid).message.contains("id 重复"))
    }

    @Test
    fun idWithRouteHostileCharactersFails() {
        val validation = validate(testIndex(testGame("a/b?c")))
        assertTrue(validation is IndexValidation.Invalid)
        assertTrue((validation as IndexValidation.Invalid).message.contains("非法字符"))
    }

    @Test
    fun downloadUrlWithUnknownSchemeFails() {
        val game = testGame(
            id = "a",
            downloads = listOf(
                DownloadEntry(kind = DownloadKind.DIRECT_LINK, label = "直链", url = "ftp://example.com/a.zip"),
            ),
        )
        val validation = validate(testIndex(game))
        assertTrue(validation is IndexValidation.Invalid)
        assertTrue((validation as IndexValidation.Invalid).message.contains("协议无效"))
    }

    @Test
    fun manyProblemsAreTruncatedForDisplay() {
        val broken = testIndex(*Array(12) { testGame("") })
        val validation = validate(broken)
        assertTrue(validation is IndexValidation.Invalid)
        assertTrue("校验失败信息不能无限长", (validation as IndexValidation.Invalid).reasons.size <= 8)
    }

    @Test
    fun adultRatingIsDetected() {
        assertTrue(GameIndexValidator.isAdult(testGame("a", ageRating = "R18")))
        assertTrue(GameIndexValidator.isAdult(testGame("a", ageRating = "18禁")))
        assertFalse(GameIndexValidator.isAdult(testGame("a", ageRating = "全年龄（12+）")))
        assertFalse(GameIndexValidator.isAdult(testGame("a", ageRating = "全年龄（15+）")))
    }

    @Test
    fun withoutAdultContentKeepsOrderAndReturnsSameInstanceWhenNothingDropped() {
        val safe = testIndex(testGame("a"), testGame("b"))
        assertTrue("没有受限条目时应返回原对象", GameIndexValidator.withoutAdultContent(safe) === safe)

        val mixed = testIndex(
            testGame("a"),
            testGame("adult", ageRating = "R18"),
            testGame("b"),
        )
        val filtered = GameIndexValidator.withoutAdultContent(mixed)
        assertEquals(listOf("a", "b"), filtered.games.map { it.id })
    }

    // ---------- 来源记录 ----------

    @Test
    fun sourceLinkedToExistingWorkPasses() {
        val index = testIndex(
            testGame("a"),
            sources = listOf(testSource("s1", workId = "a")),
        )
        assertTrue(validate(index) is IndexValidation.Valid)
    }

    @Test
    fun unmatchedSourceIsValid() {
        val index = testIndex(
            testGame("a"),
            sources = listOf(testSource("s-unmatched")),
        )
        assertTrue("未匹配来源是合法状态", validate(index) is IndexValidation.Valid)
    }

    @Test
    fun duplicateSourceIdFails() {
        val index = testIndex(
            testGame("a"),
            sources = listOf(testSource("same"), testSource("same")),
        )
        val validation = validate(index)
        assertTrue(validation is IndexValidation.Invalid)
        assertTrue((validation as IndexValidation.Invalid).message.contains("来源第"))
        assertTrue(validation.message.contains("id 重复"))
    }

    @Test
    fun sourceUrlMustBeHttps() {
        val index = testIndex(
            testGame("a"),
            sources = listOf(testSource("s1", pageUrl = "http://example.com/source")),
        )
        val validation = validate(index)
        assertTrue(validation is IndexValidation.Invalid)
        assertTrue((validation as IndexValidation.Invalid).message.contains("HTTPS"))
    }

    @Test
    fun sourceWorkIdMustPointToExistingWork() {
        val index = testIndex(
            testGame("a"),
            sources = listOf(testSource("s1", workId = "missing")),
        )
        val validation = validate(index)
        assertTrue(validation is IndexValidation.Invalid)
        assertTrue((validation as IndexValidation.Invalid).message.contains("不存在的作品"))
    }

    @Test
    fun sourceIdUsesSameRouteSafeRules() {
        val index = testIndex(
            testGame("a"),
            sources = listOf(testSource("s/1")),
        )
        val validation = validate(index)
        assertTrue(validation is IndexValidation.Invalid)
        assertTrue((validation as IndexValidation.Invalid).message.contains("非法字符"))
    }

    @Test
    fun blankSourcePageTitleFails() {
        val index = testIndex(
            testGame("a"),
            sources = listOf(testSource("s1", pageTitle = "  ")),
        )
        val validation = validate(index)
        assertTrue(validation is IndexValidation.Invalid)
        assertTrue((validation as IndexValidation.Invalid).message.contains("pageTitle"))
    }

    @Test
    fun adultFilteringDropsSourcesOfRemovedWorksAndPrunesCandidates() {
        val sources = listOf(
            testSource("s-safe", workId = "safe"),
            testSource("s-adult", workId = "adult"),
            testSource(
                "s-candidate",
                candidateWorkIds = listOf("safe", "adult"),
                matchMethod = MatchMethod.TITLE_EXACT,
                matchConfidence = MatchConfidence.CANDIDATE,
            ),
        )
        val index = testIndex(
            testGame("safe"),
            testGame("adult", ageRating = "R18"),
            sources = sources,
        )

        val filtered = GameIndexValidator.withoutAdultContent(index)
        assertEquals(listOf("s-safe", "s-candidate"), filtered.sources.map { it.id })
        assertEquals(listOf("safe"), filtered.sources[1].candidateWorkIds)
        assertEquals(MatchMethod.TITLE_EXACT, filtered.sources[1].matchMethod)
        assertEquals(MatchConfidence.CANDIDATE, filtered.sources[1].matchConfidence)
    }

    @Test
    fun adultFilteringWithoutChangesKeepsSameInstance() {
        val index = testIndex(
            testGame("a"),
            sources = listOf(testSource("s1", workId = "a")),
        )
        assertTrue(GameIndexValidator.withoutAdultContent(index) === index)
    }

    @Test
    fun validVndbIdsOnGamesAndSourcesAreAccepted() {
        val validation = validate(
            testIndex(
                testGame("g1", vndbId = "v10"),
                sources = listOf(testSource("s1", workId = "g1", vndbId = "V10")),
            ),
        )
        assertTrue(validation is IndexValidation.Valid)
    }

    @Test
    fun invalidGameVndbIdIsRejected() {
        val validation = validate(testIndex(testGame("g1", vndbId = "10")))
        assertTrue(validation is IndexValidation.Invalid)
        assertTrue((validation as IndexValidation.Invalid).message.contains("vndbId"))
    }

    @Test
    fun invalidSourceVndbIdIsRejected() {
        val validation = validate(
            testIndex(
                testGame("g1"),
                sources = listOf(testSource("s1", workId = "g1", vndbId = "vndb:10")),
            ),
        )
        assertTrue(validation is IndexValidation.Invalid)
        assertTrue((validation as IndexValidation.Invalid).message.contains("vndbId"))
    }

    @Test
    fun coverAssetMustBeBundledUnderCoversDirectory() {
        val valid = validate(testIndex(testGame("g1", coverAsset = "covers/g1.jpg")))
        assertTrue(valid is IndexValidation.Valid)

        val traversal = validate(testIndex(testGame("g1", coverAsset = "covers/../secret.jpg")))
        assertTrue(traversal is IndexValidation.Invalid)
        assertTrue((traversal as IndexValidation.Invalid).message.contains("coverAsset"))

        val remote = validate(testIndex(testGame("g1", coverAsset = "https://example.com/a.jpg")))
        assertTrue(remote is IndexValidation.Invalid)
    }
}
