package com.galgame.store.data

import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * JSON 解码兼容性：
 * - 旧索引（没有 aliases / vndbId / sources）必须原样可读；
 * - 新索引的来源字段必须能完整解码；
 * - 可选字段缺失时使用「未知 / 空」默认值，而不是编造；
 * - 非法枚举值、缺少必填字段必须被拒绝。
 */
class SourceRecordDecodeTest {

    private val legacyJson = """
        {
          "schemaVersion": 1,
          "games": [
            {
              "id": "legacy-1",
              "title": "旧索引作品",
              "developer": "旧测试社",
              "releaseYear": 2023,
              "ageRating": "全年龄（12+）",
              "tagline": "旧 tagline",
              "summary": "旧 summary",
              "downloads": [
                { "kind": "direct_link", "label": "直链" },
                { "kind": "cloud_share", "label": "网盘" },
                { "kind": "source_page", "label": "来源页", "url": null, "available": false }
              ]
            }
          ]
        }
    """.trimIndent()

    private fun decode(text: String): GameIndex = GameIndexJson.decode(text)

    @Test
    fun legacyIndexWithoutNewFieldsStillDecodes() {
        val index = decode(legacyJson)
        val game = index.games.single()

        assertEquals("legacy-1", game.id)
        assertEquals(emptyList<String>(), game.aliases)
        assertNull(game.vndbId)
        assertTrue("旧索引没有 sources，必须解码为空集合", index.sources.isEmpty())
        assertEquals(3, game.downloads.size)
        assertEquals(DownloadKind.DIRECT_LINK, game.downloads.first().kind)
        assertEquals(DownloadKind.CLOUD_SHARE, game.downloads[1].kind)
        assertEquals(DownloadKind.SOURCE_PAGE, game.downloads[2].kind)
    }

    @Test
    fun newFieldsAndSourceRecordDecode() {
        val text = """
            {
              "schemaVersion": 1,
              "games": [
                {
                  "id": "g1",
                  "title": "星屑信箱",
                  "developer": "测试社",
                  "releaseYear": 2024,
                  "ageRating": "全年龄（12+）",
                  "tagline": "tagline",
                  "summary": "summary",
                  "aliases": ["星屑メールボックス", "Hoshikuzu Letter"],
                  "vndbId": "v17"
                }
              ],
              "sources": [
                {
                  "id": "s1",
                  "site": "dlsite",
                  "siteName": "DLsite 示例",
                  "pageUrl": "https://example.com/s1",
                  "pageTitle": "星屑信箱 示例页",
                  "workId": "g1",
                  "vndbId": "v17",
                  "languages": ["简体中文", "日本語"],
                  "platforms": ["Android"],
                  "versionLabel": "1.02",
                  "availability": "available",
                  "verificationBasis": "manual",
                  "checkedAtMillis": 1700000000000,
                  "note": "人工核对",
                  "matchMethod": "vndb_id",
                  "matchConfidence": "confirmed",
                  "candidateWorkIds": [],
                  "unknownFutureField": true
                }
              ]
            }
        """.trimIndent()

        val index = decode(text)
        val game = index.games.single()
        assertEquals(listOf("星屑メールボックス", "Hoshikuzu Letter"), game.aliases)
        assertEquals("v17", game.vndbId)

        val source = index.sources.single()
        assertEquals("s1", source.id)
        assertEquals(SourceSite.DLSITE, source.site)
        assertEquals("DLsite 示例", source.siteName)
        assertEquals("https://example.com/s1", source.pageUrl)
        assertEquals("星屑信箱 示例页", source.pageTitle)
        assertEquals("g1", source.workId)
        assertEquals("v17", source.vndbId)
        assertEquals(listOf("简体中文", "日本語"), source.languages)
        assertEquals(listOf("Android"), source.platforms)
        assertEquals("1.02", source.versionLabel)
        assertEquals(SourceAvailability.AVAILABLE, source.availability)
        assertEquals(VerificationBasis.MANUAL, source.verificationBasis)
        assertEquals(1700000000000L, source.checkedAtMillis)
        assertEquals("人工核对", source.note)
        assertEquals(MatchMethod.VNDB_ID, source.matchMethod)
        assertEquals(MatchConfidence.CONFIRMED, source.matchConfidence)
        assertTrue(source.candidateWorkIds.isEmpty())
    }

    @Test
    fun missingOptionalSourceFieldsUseHonestDefaults() {
        val text = """
            {
              "schemaVersion": 1,
              "games": [
                {
                  "id": "g1",
                  "title": "作品",
                  "developer": "测试社",
                  "releaseYear": 2024,
                  "ageRating": "全年龄（12+）",
                  "tagline": "tagline",
                  "summary": "summary"
                }
              ],
              "sources": [
                {
                  "id": "minimal",
                  "site": "other",
                  "pageUrl": "https://example.com/minimal",
                  "pageTitle": "只有必填字段"
                }
              ]
            }
        """.trimIndent()

        val source = decode(text).sources.single()
        assertNull("未匹配是合法状态", source.workId)
        assertTrue(source.languages.isEmpty())
        assertTrue(source.platforms.isEmpty())
        assertNull("来源没写版本就不能有版本", source.versionLabel)
        assertEquals(SourceAvailability.UNKNOWN, source.availability)
        assertEquals(VerificationBasis.UNVERIFIED, source.verificationBasis)
        assertNull("没有核验时间就不能伪造时间", source.checkedAtMillis)
        assertEquals(MatchMethod.NONE, source.matchMethod)
        assertEquals(MatchConfidence.NONE, source.matchConfidence)
        assertTrue(source.candidateWorkIds.isEmpty())
    }

    @Test
    fun invalidAvailabilityIsRejected() {
        assertRejected(legacyJson.replace("\"schemaVersion\": 1", "\"schemaVersion\": 1, \"sources\": [{\"id\":\"s\",\"site\":\"test\",\"pageUrl\":\"https://example.com\",\"pageTitle\":\"t\",\"availability\":\"maybe\"}]"))
    }

    @Test
    fun invalidMatchConfidenceIsRejected() {
        assertRejected(legacyJson.replace("\"schemaVersion\": 1", "\"schemaVersion\": 1, \"sources\": [{\"id\":\"s\",\"site\":\"test\",\"pageUrl\":\"https://example.com\",\"pageTitle\":\"t\",\"matchConfidence\":\"probably\"}]"))
    }

    @Test
    fun missingRequiredSourcePageUrlIsRejected() {
        assertRejected(legacyJson.replace("\"schemaVersion\": 1", "\"schemaVersion\": 1, \"sources\": [{\"id\":\"s\",\"site\":\"test\",\"pageTitle\":\"t\"}]"))
    }

    private fun assertRejected(json: String) {
        try {
            decode(json)
            fail("非法来源数据必须被解码器拒绝")
        } catch (expected: SerializationException) {
            assertTrue(expected.message != null)
        }
    }
}
