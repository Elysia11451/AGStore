package com.galgame.store.ui

import com.galgame.store.data.rules.SourceRule
import com.galgame.store.data.rules.SourceRuleType
import com.galgame.store.data.sources.DownloadSourceKind
import com.galgame.store.data.sources.ProviderCapability
import com.galgame.store.data.sources.SourceVerification
import org.junit.Assert.assertEquals
import org.junit.Test

class SourceStatsTest {

    private fun rule(
        id: String,
        capabilities: List<ProviderCapability>,
        kind: DownloadSourceKind? = null,
        verification: SourceVerification = SourceVerification.VERIFIED,
        enabled: Boolean = true,
    ) = SourceRule(
        id = id,
        name = id,
        type = SourceRuleType.PUBLIC_JSON,
        sourceUrl = "https://example.com",
        searchUrlTemplate = "https://example.com?q={query}",
        capabilities = capabilities,
        sourceKind = kind,
        verification = verification,
        enabled = enabled,
    )

    @Test
    fun downloadAndMetadataSourcesAreCountedSeparately() {
        val stats = SourceStats.from(
            listOf(
                rule("kun", listOf(ProviderCapability.DOWNLOAD), DownloadSourceKind.RESOURCE_SITE),
                rule("official", listOf(ProviderCapability.DOWNLOAD), DownloadSourceKind.OFFICIAL_SITE),
                rule("vndb", listOf(ProviderCapability.METADATA)),
                rule("suspended", listOf(ProviderCapability.DOWNLOAD), DownloadSourceKind.RESOURCE_SITE, SourceVerification.SUSPENDED, false),
            ),
        )
        assertEquals(2, stats.downloadSources)
        assertEquals(1, stats.resourceSites)
        assertEquals(1, stats.officialSites)
        assertEquals(1, stats.metadataSources)
    }
}
