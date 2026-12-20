package com.galgame.store.ui

import com.galgame.store.data.download.DownloadStatus
import com.galgame.store.data.download.DownloadTask
import com.galgame.store.data.resources.ResourceProviderState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourceFormatTest {

    @Test
    fun byteSizesAreReadable() {
        assertEquals("512 B", formatByteSize(512L))
        assertEquals("1.00 KB", formatByteSize(1024L))
        assertEquals("1.50 MB", formatByteSize(1024L * 1024L * 3L / 2L))
    }

    @Test
    fun providerStatesAreExplicit() {
        assertEquals("已返回资源", providerStateText(ResourceProviderState.READY))
        assertEquals("没有匹配资源", providerStateText(ResourceProviderState.EMPTY))
        assertEquals("来源不可用", providerStateText(ResourceProviderState.UNAVAILABLE))
        assertEquals("读取失败", providerStateText(ResourceProviderState.FAILED))
    }

    @Test
    fun downloadProgressAndStatusUseRealBytes() {
        val task = DownloadTask(
            id = "id",
            resourceId = "r",
            workId = "w",
            url = "https://example.com/a.zip",
            fileName = "a.zip",
            status = DownloadStatus.RUNNING,
            bytesReceived = 512L,
            totalBytes = 1024L,
        )
        assertEquals(0.5f, downloadProgress(task), 0.001f)
        assertTrue(downloadStatusText(task).contains("512 B"))
        assertTrue(downloadStatusText(task).contains("1.00 KB"))
    }
}
