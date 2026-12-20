package com.galgame.store.data.resources

import com.galgame.store.data.HttpTextFetcher
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidApkSourcesTest {

    private object NoopFetcher : HttpTextFetcher {
        override suspend fun fetch(url: String): String = ""
    }

    @Test
    fun hardcodedGithubFanSourcesAreRemoved() {
        assertTrue(AndroidApkSources.all.isEmpty())
    }

    @Test
    fun noGithubProvidersAreRegistered() {
        val providers = AndroidApkSources.providers(NoopFetcher)
        assertTrue(providers.isEmpty())
    }
}
