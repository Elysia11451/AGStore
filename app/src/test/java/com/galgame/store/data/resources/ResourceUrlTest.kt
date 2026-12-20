package com.galgame.store.data.resources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourceUrlTest {

    @Test
    fun directFileUrlsAreRecognized() {
        assertEquals(UrlKind.DIRECT_FILE, ResourceUrl.classify("https://example.com/game.zip"))
        assertEquals(UrlKind.DIRECT_FILE, ResourceUrl.classify("https://example.com/file.7z?x=1"))
        assertEquals(
            UrlKind.DIRECT_FILE,
            ResourceUrl.classify("https://raw.githubusercontent.com/a/b/main/games.json"),
        )
        assertEquals(
            UrlKind.DIRECT_FILE,
            ResourceUrl.classify("https://github.com/a/b/releases/download/v1/game.zip"),
        )
    }

    @Test
    fun cloudShareUrlsAreNotDirect() {
        assertEquals(UrlKind.CLOUD_SHARE, ResourceUrl.classify("https://pan.quark.cn/s/abc"))
        assertEquals(UrlKind.CLOUD_SHARE, ResourceUrl.classify("https://pan.baidu.com/s/1abc"))
        assertEquals(UrlKind.CLOUD_SHARE, ResourceUrl.classify("https://drive.uc.cn/s/abc"))
        assertEquals(UrlKind.CLOUD_SHARE, ResourceUrl.classify("https://abc.lanzou.com/s/abc"))
        assertFalse(ResourceUrl.isDirectFile("https://pan.quark.cn/s/abc"))
    }

    @Test
    fun webPagesAndUnknownUrlsAreNotDirect() {
        assertEquals(UrlKind.WEB_PAGE, ResourceUrl.classify("https://example.com/"))
        assertEquals(UrlKind.UNKNOWN, ResourceUrl.classify("https://example.com/page"))
        assertEquals(UrlKind.WEB_PAGE, ResourceUrl.classify("https://example.com/page.html"))
        assertEquals(UrlKind.UNKNOWN, ResourceUrl.classify("https://example.com/download/123"))
        assertFalse(ResourceUrl.isDirectFile("https://example.com/page"))
    }

    @Test
    fun nonHttpsAndInvalidUrlsAreRejected() {
        assertEquals(UrlKind.NON_HTTPS, ResourceUrl.classify("http://example.com/game.zip"))
        assertEquals(UrlKind.NON_HTTPS, ResourceUrl.classify("ftp://example.com/game.zip"))
        assertEquals(UrlKind.INVALID, ResourceUrl.classify("not a url"))
        assertFalse(ResourceUrl.isHttps("http://example.com/file.zip"))
    }

    @Test
    fun safeFileNameRemovesPathsAndTraversal() {
        assertEquals("game.zip", ResourceUrl.safeFileName("https://example.com/a/game.zip?token=1"))
        val traversal = ResourceUrl.safeFileName("https://example.com/%2e%2e%2fevil.zip")
        assertTrue(traversal.isNotBlank())
        assertFalse(traversal.contains("/"))
        assertFalse(traversal.contains("\\"))
        assertFalse(traversal == "." || traversal == "..")

        val preferred = ResourceUrl.safeFileName(
            "https://example.com/file.zip",
            "../../my game.zip",
        )
        assertFalse(preferred.contains("/"))
        assertFalse(preferred.startsWith(".."))
        assertTrue(preferred.endsWith(".zip"))
    }

    @Test
    fun longNamesAreBounded() {
        val name = ResourceUrl.safeFileName(
            "https://example.com/" + "a".repeat(300) + ".zip",
        )
        assertTrue(name.length <= 120)
        assertTrue(name.endsWith(".zip"))
    }
}
