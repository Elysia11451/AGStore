package com.galgame.store.data.vndb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.runBlocking

class VndbClientTest {

    @Test
    fun postsIdAndMinimalFieldsToOfficialEndpoint() = runBlocking {
        val poster = RecordingJsonPoster(SAMPLE_VNDB_RESPONSE)
        val api = HttpVndbApi(poster)
        val metadata = api.fetchWork("v10")

        assertEquals("https://api.vndb.org/kana/vn", poster.lastUrl)
        assertEquals(1, poster.calls)
        val body = poster.lastBody.orEmpty()
        assertTrue(body.contains("\"filters\":[\"id\",\"=\",\"v10\"]"))
        assertFalse("VNDB 简单 id 过滤不使用嵌套数组", body.contains("[["))
        assertTrue(body.contains("developers{id,name}"))
        // R6.3：简介是详情页「简介」区块的首选来源，必须请求
        assertTrue("必须请求作品简介", body.contains("description"))
        assertFalse("仍然不请求封面", body.contains("image"))
        assertFalse("仍然不请求评分", body.contains("rating"))
        assertEquals("narcissu", metadata?.title)
    }

    @Test
    fun emptyResponseIsReportedAsNull() = runBlocking {
        val api = HttpVndbApi(RecordingJsonPoster("{\"results\":[]}"))
        assertNull(api.fetchWork("v999999"))
    }

    @Test
    fun malformedIdNeverCallsTheNetwork() = runBlocking {
        val poster = RecordingJsonPoster(SAMPLE_VNDB_RESPONSE)
        val api = HttpVndbApi(poster)
        assertThrows(VndbInvalidIdException::class.java) {
            runBlocking { api.fetchWork("not-an-id") }
        }
        assertEquals(0, poster.calls)
    }

    @Test
    fun providerTurnsEmptyResultIntoInvalidId() = runBlocking {
        val provider = VndbProvider(HttpVndbApi(RecordingJsonPoster("{\"results\":[]}")))
        assertThrows(VndbInvalidIdException::class.java) {
            runBlocking { provider.fetch("v999999") }
        }
        Unit
    }
}
