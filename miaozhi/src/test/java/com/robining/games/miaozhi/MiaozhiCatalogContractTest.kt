package com.robining.games.miaozhi

import com.robining.games.frame.common.GameCenter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MiaozhiCatalogContractTest {
    @After
    fun tearDown() {
        GameCenter.configure(
            privacyPolicyUrl = null,
            termsOfServiceUrl = null,
            contactUsUrl = null,
            appStoreUrl = null,
            recommendedApps = emptyList(),
            onFeedbackClick = null,
        )
    }

    @Test
    fun allMiaozhiGamesHaveUniquePackagesAndLookupWorks() {
        val packages = MiaozhiGame.entries.map { it.packageName }
        assertEquals(8, packages.size)
        assertEquals(packages.size, packages.distinct().size)
        assertTrue(packages.all { it.isNotBlank() })

        MiaozhiGame.entries.forEach { game ->
            assertEquals(game, MiaozhiGame.findByPackageName(game.packageName))
        }
        assertNull(MiaozhiGame.findByPackageName("com.unknown.app"))
    }

    @Test
    fun applyToFrameConfiguresBrandAndCatalog() {
        Miaozhi.applyToFrame(context = null, includeRecommendedApps = true, autoSetSplashLogo = false)
        assertEquals(MiaozhiBrand.URL_PRIVACY_POLICY, GameCenter.privacyPolicyUrl)
        assertEquals(MiaozhiBrand.URL_TERMS_SERVICE, GameCenter.termsOfServiceUrl)
        assertEquals(MiaozhiBrand.URL_CONTACT_US, GameCenter.contactUsUrl)
        assertEquals(MiaozhiBrand.URL_APP_STORE, GameCenter.appStoreUrl)
        assertEquals(8, GameCenter.recommendedApps.size)
        assertNotNull(GameCenter.recommendedApps.first().packageName)

        Miaozhi.applyToFrame(context = null, includeRecommendedApps = false, autoSetSplashLogo = false)
        assertTrue(GameCenter.recommendedApps.isEmpty())
    }
}
