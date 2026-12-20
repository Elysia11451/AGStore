package com.galgame.store.data.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SynopsisMergeTest {

    private fun work(
        source: String,
        summary: String,
        summarySource: String? = null,
        vndbId: String? = null,
        pageUrl: String = "https://example.com/" + source,
    ) = SearchWork(
        id = "remote-" + source,
        title = "CLANNAD",
        summary = summary,
        summarySource = summarySource,
        vndbId = vndbId,
        pageUrl = pageUrl,
        externalId = source,
        sourceName = source,
    )

    @Test
    fun vndbSynopsisWinsOverResourceSiteIntro() {
        // R6.3：跨来源身份由 Matcher 建立；合并前两边都应带有同一个 vndbId。
        val kun = work("鲲 Galgame", "鲲站作品介绍", "鲲 Galgame", vndbId = "v4")
        val vndb = work("VNDB", "VNDB 的正式简介", "VNDB", vndbId = "v4")
        val merged = SearchMerge.merge(listOf(kun, vndb)).single()
        assertEquals("VNDB 的正式简介", merged.summary)
        assertEquals("VNDB", merged.summarySource)
    }

    @Test
    fun resourceSiteIntroSurvivesWhenVndbHasNothing() {
        val kun = work("鲲 Galgame", "鲲站作品介绍", "鲲 Galgame", vndbId = "v4")
        val vndb = work("VNDB", "", null, vndbId = "v4")
        val merged = SearchMerge.merge(listOf(kun, vndb)).single()
        assertEquals("鲲站作品介绍", merged.summary)
        assertEquals("鲲 Galgame", merged.summarySource)
    }

    @Test
    fun resourcePostsNeverBecomeSynopsisEvenWhenWorkHasNone() {
        val withResources = work("鲲 Galgame", "").copy(
            resources = listOf(
                com.galgame.store.data.resources.ResourceRecord(
                    id = "r1",
                    workId = "remote-鲲 Galgame",
                    provider = "鲲 Galgame",
                    providerId = "kun",
                    pageTitle = "CLANNAD 安卓版",
                    pageUrl = "https://www.kungal.com/topic/1",
                    access = com.galgame.store.data.resources.ResourceAccess.CLOUD,
                    postSummary = "解压密码 1234；先安装再覆盖补丁；夸克网盘下载后改后缀。",
                ),
            ),
        )
        val merged = SearchMerge.merge(listOf(withResources)).single()
        assertEquals("", merged.summary)
        assertEquals(null, merged.summarySource)
        // 资源说明原样留在资源记录里
        assertEquals(1, merged.resources.size)
        assertTrue(merged.resources.single().postSummary!!.contains("解压密码"))
    }

    @Test
    fun mergedWorkCarriesSynopsisSourceIntoGame() {
        val vndb = work("VNDB", "VNDB 的正式简介", "VNDB", vndbId = "v4")
        val merged = SearchMerge.merge(listOf(vndb)).single()
        val game = merged.toGame()
        assertEquals("VNDB 的正式简介", game.summary)
        assertEquals("VNDB", game.summarySource)
    }
}
