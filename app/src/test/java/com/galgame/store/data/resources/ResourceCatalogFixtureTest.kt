package com.galgame.store.data.resources

import kotlinx.serialization.decodeFromString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ResourceCatalogFixtureTest {

    private fun file(): File {
        val candidates = listOf(
            File("src/test/resources/resource-catalog.json"),
            File("app/src/test/resources/resource-catalog.json"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("找不到 resource-catalog.json，工作目录=" + File(".").absolutePath)
    }

    private fun catalog(): ResourceCatalogFile =
        ResourceCatalogJson.decodeFromString<ResourceCatalogFile>(file().readText())

    @Test
    fun fixtureIsValidAndKeepsSourceMetadata() {
        val catalog = catalog()
        assertEquals(1, catalog.schemaVersion)
        assertTrue(catalog.provider.contains("鲲"))
        assertTrue(ResourceValidator.validate(catalog) is ResourceValidation.Valid)
        assertEquals(3, catalog.resources.size)
    }

    @Test
    fun directAndCloudRecordsAreSeparated() {
        val catalog = catalog()
        val direct = catalog.resources.single { it.access == ResourceAccess.DIRECT }
        val cloud = catalog.resources.filter { it.access == ResourceAccess.CLOUD }

        assertEquals("agstore-download-test", direct.id)
        assertEquals(2, cloud.size)
        assertTrue(direct.downloadUrl!!.startsWith("https://raw.githubusercontent.com/"))
        assertTrue(cloud.all { it.shareUrl == null || ResourceUrl.isCloudShare(it.shareUrl!!) })
        assertTrue(cloud.all { it.downloadUrl == null })
    }

    @Test
    fun sourceMetadataDoesNotOverclaimVerificationOrAvailability() {
        val catalog = catalog()
        catalog.resources.forEach { record ->
            assertFalse("来源没有给出已核验标记", record.sourceVerified)
            assertEquals(ResourceAvailability.UNKNOWN, record.availability)
            assertEquals(ResourceStatusSource.UNKNOWN, record.statusSource)
            assertNull("不能伪造最后核验时间", record.lastCheckedAtMillis)
            assertTrue(record.pageUrl.startsWith("https://"))
        }
    }

    @Test
    fun letmoeRecordKeepsMissingShareUrlEmpty() {
        val record = catalog().resources.single { it.id == "letmoe-8619" }
        assertEquals("summer-pockets", record.workId)
        assertNull("公开页面未给出分享 URL，不能猜", record.shareUrl)
        assertEquals(10_350_871_183L, record.fileSizeBytes)
        assertEquals(18L, record.downloadCount)
        assertTrue(record.shareHosts.contains("夸克网盘"))
        assertTrue(record.resourceUpdatedAtMillis!! > 0L)
    }

    @Test
    fun tutorialCloudShareIsValidCloudUrl() {
        val record = catalog().resources.single { it.id == "letmoe-9109-quark-tutorial" }
        assertEquals("https://pan.quark.cn/s/EXAMPLE_TUTORIAL", record.shareUrl)
        assertTrue(ResourceUrl.isCloudShare(record.shareUrl!!))
        assertTrue(record.note!!.contains("不是游戏本体"))
    }

    @Test
    fun directRecordWithHtmlUrlIsRejected() {
        val bad = ResourceCatalogFile(
            provider = "test",
            resources = listOf(
                ResourceRecord(
                    id = "bad",
                    workId = "w",
                    provider = "test",
                    pageTitle = "bad",
                    pageUrl = "https://example.com/",
                    access = ResourceAccess.DIRECT,
                    downloadUrl = "https://example.com/page.html",
                ),
            ),
        )
        assertTrue(ResourceValidator.validate(bad) is ResourceValidation.Invalid)
    }

    @Test
    fun cloudRecordWithNonCloudUrlIsRejected() {
        val bad = ResourceCatalogFile(
            provider = "test",
            resources = listOf(
                ResourceRecord(
                    id = "bad",
                    workId = "w",
                    provider = "test",
                    pageTitle = "bad",
                    pageUrl = "https://example.com/",
                    access = ResourceAccess.CLOUD,
                    shareUrl = "https://example.com/not-cloud",
                ),
            ),
        )
        assertTrue(ResourceValidator.validate(bad) is ResourceValidation.Invalid)
    }
}
