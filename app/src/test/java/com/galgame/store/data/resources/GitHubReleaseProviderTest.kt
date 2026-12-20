package com.galgame.store.data.resources

import com.galgame.store.data.HttpStatusException
import com.galgame.store.data.HttpTextFetcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException

class GitHubReleaseProviderTest {

    private class FakeFetcher(
        private val text: String = "",
        private val error: Throwable? = null,
    ) : HttpTextFetcher {
        var calls = 0
        var lastUrl = ""

        override suspend fun fetch(url: String): String {
            calls += 1
            lastUrl = url
            error?.let { throw it }
            return text
        }
    }

    private val source = GitHubReleaseSource(
        repo = "DeXP/onemangaday",
        workId = "one-manga-day",
        licenseLabel = "GPL-3.0 / CC 4.0",
        languages = listOf("英语", "俄语", "波兰语"),
        note = "DeXP 官方仓库",
    )

    private val json = """
        [
          {
            "tag_name": "draft-release",
            "draft": true,
            "assets": []
          },
          {
            "tag_name": "2.0",
            "name": "One Manga Day 2.0",
            "html_url": "https://github.com/DeXP/onemangaday/releases/tag/2.0",
            "published_at": "2016-02-23T20:03:01Z",
            "prerelease": false,
            "unknown_field": "ignored",
            "assets": [
              {
                "id": 1,
                "name": "OneMangaDay-2.0-all.zip",
                "size": 76992854,
                "download_count": 576,
                "browser_download_url": "https://github.com/DeXP/onemangaday/releases/download/2.0/OneMangaDay-2.0-all.zip"
              },
              {
                "id": 2,
                "name": "OneMangaDay-2.0-release.apk",
                "size": 61899516,
                "download_count": 97,
                "content_type": "application/vnd.android.package-archive",
                "digest": "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                "created_at": "2016-02-24T09:00:20Z",
                "updated_at": "2016-02-24T09:20:44Z",
                "browser_download_url": "https://github.com/DeXP/onemangaday/releases/download/2.0/OneMangaDay-2.0-release.apk"
              },
              {
                "id": 3,
                "name": "evil.apk",
                "size": 1,
                "browser_download_url": "https://evil.example/evil.apk"
              },
              {
                "id": 4,
                "name": "notes.txt",
                "size": 12,
                "browser_download_url": "https://github.com/DeXP/onemangaday/releases/download/2.0/notes.txt"
              }
            ]
          }
        ]
    """.trimIndent()

    @Test
    fun parserKeepsOnlyHttpsReleaseApkAssets() {
        val release = GitHubReleaseParser.parse(json)
        assertTrue(release != null)
        release!!
        assertEquals("2.0", release.tag)
        assertEquals("One Manga Day 2.0", release.title)
        assertEquals(1, release.assets.size)
        val apk = release.assets.single()
        assertEquals("OneMangaDay-2.0-release.apk", apk.name)
        assertEquals(61899516L, apk.sizeBytes)
        assertEquals(97L, apk.downloadCount)
        assertEquals(
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            apk.checksumSha256,
        )
        assertEquals(1456257781000L, release.publishedAtMillis)
    }

    @Test
    fun parserRejectsMalformedJsonAndMissingRelease() {
        assertNull(GitHubReleaseParser.parse("not json"))
        assertNull(GitHubReleaseParser.parse("[]"))
        assertNull(GitHubReleaseParser.parse("""[{"draft":true}]"""))
    }

    @Test
    fun parserToleratesMissingOptionalFields() {
        val text = """
            [{
              "tag_name": "v1",
              "html_url": "https://github.com/a/b/releases/tag/v1",
              "assets": [{
                "id": 9,
                "name": "game.apk",
                "browser_download_url": "https://github.com/a/b/releases/download/v1/game.apk"
              }]
            }]
        """.trimIndent()
        val release = GitHubReleaseParser.parse(text)
        assertTrue(release != null)
        val apk = release!!.assets.single()
        assertNull(apk.sizeBytes)
        assertNull(apk.downloadCount)
        assertNull(apk.checksumSha256)
        assertNull(release.publishedAtMillis)
    }

    @Test
    fun providerMapsOnlyApkToDirectRecords() = runBlocking {
        val fetcher = FakeFetcher(json)
        val provider = GitHubReleaseResourceProvider(source, fetcher) { 999L }
        assertTrue(provider.supports("one-manga-day"))
        assertFalse(provider.supports("other"))

        val result = provider.load("one-manga-day")
        assertTrue(result is ResourceCatalogResult.Success)
        val success = result as ResourceCatalogResult.Success
        assertEquals(1, success.records.size)
        val record = success.records.single()
        assertEquals("one-manga-day", record.workId)
        assertEquals(ResourceAccess.DIRECT, record.access)
        assertEquals("OneMangaDay-2.0-release.apk", record.fileName)
        assertEquals(61899516L, record.fileSizeBytes)
        assertEquals(97L, record.downloadCount)
        assertEquals(listOf("Android"), record.platforms)
        assertEquals(ResourceContentRating.SFW, record.contentRating)
        assertEquals(ResourceAvailability.UNKNOWN, record.availability)
        assertEquals(ResourceStatusSource.UNKNOWN, record.statusSource)
        assertFalse("GitHub Release 不是 AG Store 人工核验", record.sourceVerified)
        assertEquals(999L, success.capturedAtMillis)
        assertTrue(record.note!!.contains("GPL-3.0"))
        assertEquals(
            "https://api.github.com/repos/DeXP/onemangaday/releases?per_page=5",
            fetcher.lastUrl,
        )
    }

    @Test
    fun unsupportedWorkReturnsEmptyWithoutFetching() = runBlocking {
        val fetcher = FakeFetcher(json)
        val result = GitHubReleaseResourceProvider(source, fetcher).load("other")
        assertTrue(result is ResourceCatalogResult.Success)
        assertTrue((result as ResourceCatalogResult.Success).records.isEmpty())
        assertEquals(0, fetcher.calls)
    }

    @Test
    fun noApkInReleaseIsEmptyNotReady() = runBlocking {
        val noApk = """
            [{"tag_name":"v1","html_url":"https://github.com/a/b/releases/tag/v1",
              "assets":[{"id":1,"name":"game.zip","browser_download_url":"https://github.com/a/b/releases/download/v1/game.zip"}]}]
        """.trimIndent()
        val result = GitHubReleaseResourceProvider(source, FakeFetcher(noApk)).load("one-manga-day")
        assertTrue(result is ResourceCatalogResult.Success)
        val success = result as ResourceCatalogResult.Success
        assertTrue(success.records.isEmpty())
        assertTrue(success.note.contains("没有 Android APK"))
    }

    @Test
    fun httpAndTimeoutErrorsAreReportedAsFailures() = runBlocking {
        val limited = GitHubReleaseResourceProvider(
            source,
            FakeFetcher(error = HttpStatusException(403, "https://api.github.com")),
        ).load("one-manga-day")
        assertTrue(limited is ResourceCatalogResult.Failure)
        assertTrue((limited as ResourceCatalogResult.Failure).message.contains("限流"))

        val timeout = GitHubReleaseResourceProvider(
            source,
            FakeFetcher(error = SocketTimeoutException("timeout")),
        ).load("one-manga-day")
        assertTrue(timeout is ResourceCatalogResult.Failure)
        assertTrue((timeout as ResourceCatalogResult.Failure).message.contains("超时"))
    }

    @Test
    fun malformedResponseIsFailureNotFakeEmpty() = runBlocking {
        val result = GitHubReleaseResourceProvider(source, FakeFetcher("<html>")).load("one-manga-day")
        assertTrue(result is ResourceCatalogResult.Failure)
    }

    @Test
    fun githubTimeParserHandlesFractionsAndRejectsGarbage() {
        assertEquals(1456257781000L, GitHubReleaseParser.parseGitHubTime("2016-02-23T20:03:01Z"))
        assertEquals(1456257781000L, GitHubReleaseParser.parseGitHubTime("2016-02-23T20:03:01.000Z"))
        assertNull(GitHubReleaseParser.parseGitHubTime(""))
        assertNull(GitHubReleaseParser.parseGitHubTime("not a date"))
    }
}
