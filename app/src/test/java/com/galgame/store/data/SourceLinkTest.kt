package com.galgame.store.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceLinkTest {

    @Test
    fun acceptsHttpsUrlWithHost() {
        assertTrue(HttpsSourceLink.isOpenable("https://store.steampowered.com/app/264380/"))
    }

    @Test
    fun acceptsUppercaseScheme() {
        assertTrue(HttpsSourceLink.isOpenable("HTTPS://vndb.org/v10"))
    }

    @Test
    fun rejectsHttp() {
        assertFalse(HttpsSourceLink.isOpenable("http://example.com/page"))
    }

    @Test
    fun rejectsDangerousSchemes() {
        assertFalse(HttpsSourceLink.isOpenable("javascript:alert(1)"))
        assertFalse(HttpsSourceLink.isOpenable("file:///sdcard/secret"))
        assertFalse(HttpsSourceLink.isOpenable("data:text/html,hello"))
    }

    @Test
    fun rejectsHttpsWithoutHost() {
        assertFalse(HttpsSourceLink.isOpenable("https:///path"))
        assertFalse(HttpsSourceLink.isOpenable("https://"))
    }

    @Test
    fun rejectsMalformedUrls() {
        assertFalse(HttpsSourceLink.isOpenable("not a url"))
        assertFalse(HttpsSourceLink.isOpenable(""))
    }
}
