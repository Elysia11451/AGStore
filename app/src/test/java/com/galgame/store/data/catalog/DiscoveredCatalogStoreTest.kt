package com.galgame.store.data.catalog

import com.galgame.store.data.resources.ResourceAccess
import com.galgame.store.data.resources.ResourceRecord
import com.galgame.store.data.search.SearchWork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DiscoveredCatalogStoreTest {

    @Test
    fun roundTripsWorksAndResources() {
        val dir = Files.createTempDirectory("r6-catalog").toFile()
        try {
            val file = File(dir, "works.json")
            val store = DiscoveredCatalogStore(file)
            val record = ResourceRecord(
                id = "letmoe-8369-cloud",
                workId = "vndb:v4",
                provider = "LetMoe",
                pageTitle = "CLANNAD",
                pageUrl = "https://www.letmoe.com/resource/8369",
                access = ResourceAccess.CLOUD,
                shareUrl = "https://pan.quark.cn/s/EXAMPLE_DISCOVERED",
                shareCode = "TEST4",
            )
            val work = SearchWork(
                id = "vndb:v4",
                title = "CLANNAD",
                pageUrl = "https://vndb.org/v4",
                externalId = "v4",
                sourceName = "VNDB",
                vndbId = "v4",
                resources = listOf(record),
            )
            assertTrue(store.save(listOf(work)))
            val loaded = store.load()
            assertEquals(1, loaded.size)
            assertEquals("vndb:v4", loaded.single().id)
            assertEquals("CLANNAD", loaded.single().title)
            assertEquals(1, loaded.single().resources.size)
            assertEquals(ResourceAccess.CLOUD, loaded.single().resources.single().access)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun corruptCacheIsIgnored() {
        val dir = Files.createTempDirectory("r6-catalog").toFile()
        try {
            val file = File(dir, "works.json")
            file.writeText("not-json")
            assertTrue(DiscoveredCatalogStore(file).load().isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }
}
