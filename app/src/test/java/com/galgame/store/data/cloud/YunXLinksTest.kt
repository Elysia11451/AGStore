package com.galgame.store.data.cloud

import com.galgame.store.data.resources.ResourceUrl
import java.net.URLDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YunXLinksTest {

    @Test
    fun resolveUriEncodesShareUrlAndPassword() {
        val uri = YunXLinks.resolveUri("https://pan.quark.cn/s/abc?x=1", "a b")
        assertTrue(uri.startsWith("yunx://resolve?url="))
        assertTrue(uri.contains("https%3A%2F%2Fpan.quark.cn%2Fs%2Fabc%3Fx%3D1"))
        assertTrue(uri.contains("&pwd=a%20b"))
        // 空格必须是 %20（RFC 3986 查询值），不能用表单编码的 +
        assertFalse(uri.contains("+"))
    }

    @Test
    fun shareTextIncludesPasswordOnlyWhenPresent() {
        assertEquals("https://pan.quark.cn/s/abc", YunXLinks.shareText("https://pan.quark.cn/s/abc"))
        assertEquals(
            "https://pan.quark.cn/s/abc 提取码: 1234",
            YunXLinks.shareText("https://pan.quark.cn/s/abc", "1234"),
        )
    }

    @Test
    fun omitsPasswordParameterWhenAbsent() {
        val uri = YunXLinks.resolveUri("https://pan.baidu.com/s/abc")
        assertFalse(uri.contains("pwd="))
        assertEquals("yunx://resolve?url=https%3A%2F%2Fpan.baidu.com%2Fs%2Fabc", uri)
    }

    @Test
    fun installUrlPointsToOfficialReleasePage() {
        assertEquals("https://github.com/CYQawa/YunX/releases", YunXLinks.INSTALL_URL)
    }

    @Test
    fun encodesChineseAndReservedCharacters() {
        val uri = YunXLinks.resolveUri("https://pan.quark.cn/s/a&b", "提取 码")
        assertTrue(uri.contains("a%26b"))
        assertTrue(uri.contains("pwd=%E6%8F%90%E5%8F%96%20%E7%A0%81"))
    }

    @Test
    fun encodesHashPlusEqualsAndQuestionMark() {
        val share = "https://pan.quark.cn/s/a+b=c#frag?d=1&e=2"
        val uri = YunXLinks.resolveUri(share, "a+b=c#d")
        val encodedUrl = uri.substringAfter("url=").substringBefore("&pwd=")
        assertFalse(encodedUrl.contains("#"))
        assertFalse(encodedUrl.contains("+"))
        assertFalse(encodedUrl.contains("="))
        assertEquals(share, URLDecoder.decode(encodedUrl, "UTF-8"))
        val encodedPwd = uri.substringAfter("&pwd=")
        assertFalse(encodedPwd.contains("+"))
        assertEquals("a+b=c#d", URLDecoder.decode(encodedPwd, "UTF-8"))
    }

    @Test
    fun longUrlIsNotTruncated() {
        val tail = "b".repeat(1500)
        val share = "https://pan.quark.cn/s/" + tail
        val uri = YunXLinks.resolveUri(share, "9z9z")
        val encodedUrl = uri.substringAfter("url=").substringBefore("&pwd=")
        assertEquals(share.length, URLDecoder.decode(encodedUrl, "UTF-8").length)
        assertEquals(share, URLDecoder.decode(encodedUrl, "UTF-8"))
    }

    @Test
    fun sharePageUriAppendsPasswordWithCorrectSeparator() {
        assertEquals(
            "https://pan.quark.cn/s/abc?pwd=1234",
            YunXLinks.sharePageUri("https://pan.quark.cn/s/abc", "1234"),
        )
        assertEquals(
            "https://pan.quark.cn/s/abc?from=app&pwd=1234",
            YunXLinks.sharePageUri("https://pan.quark.cn/s/abc?from=app", "1234"),
        )
        assertEquals(
            "https://pan.quark.cn/s/abc",
            YunXLinks.sharePageUri("https://pan.quark.cn/s/abc"),
        )
    }

    @Test
    fun sharePageUriDoesNotDuplicatePasswordAlreadyPresent() {
        assertEquals(
            "https://pan.quark.cn/s/abc?pwd=old",
            YunXLinks.sharePageUri("https://pan.quark.cn/s/abc?pwd=old", "new"),
        )
    }

    @Test
    fun sharePageUriEncodesChinesePassword() {
        assertEquals(
            "https://pan.quark.cn/s/abc?pwd=%E6%8F%90%E5%8F%96",
            YunXLinks.sharePageUri("https://pan.quark.cn/s/abc", "提取"),
        )
    }

    @Test
    fun encodeLeavesUnreservedCharactersUntouched() {
        assertEquals("A-z_0.9~", YunXLinks.encode("A-z_0.9~"))
        assertEquals("%20", YunXLinks.encode(" "))
        assertEquals("%E4%B8%AD", YunXLinks.encode("中"))
    }

    @Test
    fun onlyRecognizedCloudHostsUseYunXPath() {
        assertTrue(ResourceUrl.isCloudShare("https://pan.quark.cn/s/abc"))
        assertFalse(ResourceUrl.isCloudShare("https://example.com/page"))
        assertFalse(ResourceUrl.isHttps("http://pan.quark.cn/s/abc"))
    }
}
