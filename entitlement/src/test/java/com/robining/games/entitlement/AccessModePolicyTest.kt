package com.robining.games.entitlement

import com.robining.games.ads.IAds
import com.robining.games.ipay.IPayManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AccessModePolicyTest {

    @Before
    fun setUp() {
        IAds.reset()
        IPayManager.reset()
        AccessModeManager.resetForTest()
    }

    @After
    fun tearDown() {
        AccessModeManager.resetForTest()
        IAds.reset()
        IPayManager.reset()
    }

    @Test
    fun standardModeStrictlyFollowsPurchaseStateAndIgnoresCustomFlags() {
        val config = AccessModeConfig(
            mode = AccessMode.STANDARD,
            vipFree = true,
            adFree = true,
        )

        val unpurchased = AccessModePolicy.resolve(config, purchasedVip = false, purchasedAdFree = false)
        assertTrue(unpurchased.isStandardMode)
        assertFalse(unpurchased.isCustomMode)
        assertFalse(unpurchased.hasVip)
        assertFalse(unpurchased.isAdFree)
        assertTrue(unpurchased.shouldShowAds)
        assertFalse(unpurchased.vipGrantedByOverride)
        assertFalse(unpurchased.adFreeGrantedByOverride)

        val purchasedVipOnly = AccessModePolicy.resolve(config, purchasedVip = true, purchasedAdFree = false)
        assertTrue(purchasedVipOnly.hasVip)
        assertFalse(purchasedVipOnly.isAdFree)
        assertTrue(purchasedVipOnly.shouldShowAds)

        val purchasedBoth = AccessModePolicy.resolve(config, purchasedVip = true, purchasedAdFree = true)
        assertTrue(purchasedBoth.hasVip)
        assertTrue(purchasedBoth.isAdFree)
        assertFalse(purchasedBoth.shouldShowAds)
    }

    @Test
    fun customModeSupportsIndependentVipFreeAndAdFreeToggles() {
        val vipOnly = AccessModePolicy.resolve(
            config = AccessModeConfig(mode = AccessMode.CUSTOM, vipFree = true, adFree = false),
            purchasedVip = false,
            purchasedAdFree = false,
        )
        assertTrue(vipOnly.isCustomMode)
        assertTrue(vipOnly.hasVip)
        assertTrue(vipOnly.vipGrantedByOverride)
        assertFalse(vipOnly.isAdFree)
        assertTrue(vipOnly.shouldShowAds)
        assertFalse(vipOnly.adFreeGrantedByOverride)

        val adFreeOnly = AccessModePolicy.resolve(
            config = AccessModeConfig(mode = AccessMode.CUSTOM, vipFree = false, adFree = true),
            purchasedVip = false,
            purchasedAdFree = false,
        )
        assertFalse(adFreeOnly.hasVip)
        assertFalse(adFreeOnly.vipGrantedByOverride)
        assertTrue(adFreeOnly.isAdFree)
        assertFalse(adFreeOnly.shouldShowAds)
        assertTrue(adFreeOnly.adFreeGrantedByOverride)

        val bothFree = AccessModePolicy.resolve(
            config = AccessModeConfig(mode = AccessMode.CUSTOM, vipFree = true, adFree = true),
            purchasedVip = false,
            purchasedAdFree = false,
        )
        assertTrue(bothFree.hasVip)
        assertTrue(bothFree.isAdFree)
        assertFalse(bothFree.shouldShowAds)

        val neitherFree = AccessModePolicy.resolve(
            config = AccessModeConfig(mode = AccessMode.CUSTOM, vipFree = false, adFree = false),
            purchasedVip = false,
            purchasedAdFree = false,
        )
        assertFalse(neitherFree.hasVip)
        assertFalse(neitherFree.isAdFree)
        assertTrue(neitherFree.shouldShowAds)
    }

    @Test
    fun customModeCompletelyOverridesExistingPurchaseState() {
        val bothOff = AccessModePolicy.resolve(
            config = AccessModeConfig(mode = AccessMode.CUSTOM, vipFree = false, adFree = false),
            purchasedVip = true,
            purchasedAdFree = true,
        )
        assertFalse(bothOff.hasVip)
        assertFalse(bothOff.isAdFree)
        assertTrue(bothOff.shouldShowAds)
        assertFalse(bothOff.vipGrantedByOverride)
        assertFalse(bothOff.adFreeGrantedByOverride)

        val vipOnly = AccessModePolicy.resolve(
            config = AccessModeConfig(mode = AccessMode.CUSTOM, vipFree = true, adFree = false),
            purchasedVip = false,
            purchasedAdFree = true,
        )
        assertTrue(vipOnly.hasVip)
        assertFalse(vipOnly.isAdFree)
        assertTrue(vipOnly.shouldShowAds)
        assertTrue(vipOnly.vipGrantedByOverride)
        assertFalse(vipOnly.adFreeGrantedByOverride)
    }

    @Test
    fun controllerPersistsChangesAndPreservesCustomSwitchesAcrossStandardSwitch() {
        val store = InMemoryAccessModeStore()
        val controller = AccessModeController(store = store)

        assertEquals(AccessMode.STANDARD, controller.currentConfig.mode)
        assertFalse(controller.hasVip)
        assertTrue(controller.shouldShowAds)

        controller.setCustomMode(vipFree = true, adFree = false)
        assertTrue(controller.hasVip)
        assertTrue(controller.shouldShowAds)

        controller.setAdFree(true)
        assertTrue(controller.hasVip)
        assertTrue(controller.isAdFree)
        assertFalse(controller.shouldShowAds)

        // Switching to STANDARD disables overrides while remembering prior switches
        controller.setStandardMode()
        assertFalse(controller.hasVip)
        assertFalse(controller.isAdFree)
        assertTrue(controller.shouldShowAds)
        assertTrue(controller.currentConfig.vipFree)
        assertTrue(controller.currentConfig.adFree)

        // Reload from store verifies persistence
        val reloaded = AccessModeController(store = store)
        assertEquals(AccessMode.STANDARD, reloaded.currentConfig.mode)
        assertTrue(reloaded.currentConfig.vipFree)
        assertTrue(reloaded.currentConfig.adFree)

        // Switching back to CUSTOM restores remembered switches
        reloaded.setMode(AccessMode.CUSTOM)
        assertTrue(reloaded.hasVip)
        assertTrue(reloaded.isAdFree)

        // Reset clears everything
        reloaded.resetToStandard()
        assertEquals(AccessModeConfig(), reloaded.currentConfig)
        assertFalse(reloaded.hasVip)
        assertTrue(reloaded.shouldShowAds)
    }

    @Test
    fun controllerBindsPurchasedFlowsAndReplacesPriorBinding() = runBlocking {
        val store = InMemoryAccessModeStore()
        val controller = AccessModeController(store = store)
        val vipFlow1 = MutableStateFlow(false)
        val adFreeFlow1 = MutableStateFlow(false)
        val vipFlow2 = MutableStateFlow(false)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val job1 = controller.bindPurchasedFlow(
                scope = scope,
                purchasedVip = vipFlow1,
                purchasedAdFree = adFreeFlow1,
            )
            assertFalse(controller.hasVip)
            assertTrue(controller.shouldShowAds)

            vipFlow1.value = true
            assertTrue(controller.hasVip)
            assertTrue(controller.shouldShowAds)

            adFreeFlow1.value = true
            assertTrue(controller.hasVip)
            assertTrue(controller.isAdFree)
            assertFalse(controller.shouldShowAds)

            // Re-binding replaces previous binding automatically
            val job2 = controller.bindPurchasedFlow(
                scope = scope,
                purchasedVip = vipFlow2,
            )
            assertTrue(job1.isCancelled)
            assertFalse(controller.hasVip)
            assertFalse(controller.isAdFree)

            // Old flow updates must no longer affect controller
            vipFlow1.value = false
            adFreeFlow1.value = false
            vipFlow2.value = true
            assertTrue(controller.hasVip)
            assertTrue(controller.isAdFree)

            job2.cancel()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun controllerListenersReceiveStateUpdatesAndSupportUnsubscribe() {
        val controller = AccessModeController(store = InMemoryAccessModeStore())
        val received = mutableListOf<EffectiveAccessState>()

        val remove = controller.addListener(emitCurrent = true) { state ->
            received.add(state)
        }
        assertEquals(1, received.size)
        assertFalse(received.last().hasVip)

        controller.setCustomMode(vipFree = true, adFree = false)
        assertEquals(2, received.size)
        assertTrue(received.last().hasVip)

        // Setting the exact same config must not trigger redundant notification
        controller.setCustomMode(vipFree = true, adFree = false)
        assertEquals(2, received.size)

        remove()
        controller.setAdFree(true)
        assertEquals(2, received.size)
        assertTrue(controller.isAdFree)
    }

    @Test
    fun throwingListenerAndFailingStoreNeverBreakStateOrOtherListeners() {
        val failingStore = object : AccessModeStore {
            override fun load(defaultConfig: AccessModeConfig): AccessModeConfig = defaultConfig
            override fun save(config: AccessModeConfig) {
                throw IllegalStateException("storage locked")
            }
        }
        val controller = AccessModeController(store = failingStore)
        var healthyCount = 0

        controller.addListener(emitCurrent = true) { throw RuntimeException("bad listener") }
        controller.addListener(emitCurrent = false) { healthyCount++ }

        controller.setCustomMode(vipFree = true, adFree = false)
        assertTrue(controller.hasVip)
        assertEquals(1, healthyCount)

        controller.updatePurchased(vip = true, adFree = true)
        assertFalse(controller.isAdFree)
        assertTrue(controller.state.value.purchasedAdFree)
        assertEquals(2, healthyCount)
    }

    @Test
    fun managerSingletonDelegatesCorrectly() {
        AccessModeManager.resetForTest()
        assertFalse(AccessModeManager.isInitialized)

        val controller = AccessModeController(store = InMemoryAccessModeStore())
        AccessModeManager.install(controller)
        assertTrue(AccessModeManager.isInitialized)

        AccessModeManager.setCustomMode(vipFree = false, adFree = true)
        assertFalse(AccessModeManager.hasVip)
        assertTrue(AccessModeManager.isAdFree)
        assertFalse(AccessModeManager.shouldShowAds)

        AccessModeManager.updatePurchased(vip = true, adFree = false)
        assertFalse(AccessModeManager.hasVip)
        assertTrue(AccessModeManager.isAdFree)

        AccessModeManager.setStandardMode()
        assertTrue(AccessModeManager.hasVip)
        assertFalse(AccessModeManager.isAdFree)

        AccessModeManager.resetForTest()
    }

    @Test
    fun autoBridgeLinksIPayProductMappingsAndIAdsGateWithoutAppBoilerplate() {
        val controller = AccessModeController(
            store = InMemoryAccessModeStore(),
            vipProductIds = setOf("vip_monthly", "vip_lifetime"),
            adFreeProductIds = setOf("vip_monthly", "vip_lifetime", "remove_ads"),
            autoSyncIAds = true,
            autoSyncIPay = true,
            grantRewardWhenAdFree = false,
        )
        try {
            assertTrue(IAds.adsEnabled)
            assertEquals(IAds.RewardAdSuppressionPolicy.PASS_THROUGH, IAds.rewardAdSuppressionPolicy)
            assertNull(IPayManager.vipOverride.value)
            assertEquals(setOf("vip_monthly", "vip_lifetime"), IPayManager.vipProductIds.value)

            // Non-VIP / non-ad-free product must NEVER count as VIP or ad-free
            IPayManager.reportLocalPurchaseState("skin_pack", true)
            assertFalse(controller.hasVip)
            assertFalse(controller.isAdFree)
            assertTrue(IAds.adsEnabled)

            // Standalone remove_ads SKU disables ads without granting VIP
            IPayManager.reportLocalPurchaseState("remove_ads", true)
            assertFalse(controller.hasVip)
            assertTrue(controller.isAdFree)
            assertFalse(IAds.adsEnabled)
            assertEquals(IAds.RewardAdSuppressionPolicy.PASS_THROUGH, IAds.rewardAdSuppressionPolicy)

            // VIP SKU grants both VIP and ad-free in STANDARD mode
            IPayManager.reportLocalPurchaseState("remove_ads", false)
            IPayManager.reportLocalPurchaseState("vip_monthly", true)
            assertTrue(controller.hasVip)
            assertTrue(controller.isAdFree)
            assertFalse(IAds.adsEnabled)

            // CUSTOM: vipFree=false, adFree=false overrides even a purchased VIP account for testing,
            // while purchased non-VIP products ("skin_pack") remain untouched
            controller.setCustomMode(vipFree = false, adFree = false)
            assertEquals(false, IPayManager.vipOverride.value)
            assertFalse(IPayManager.isEffectiveEntitled("vip_monthly"))
            assertTrue(IPayManager.isEffectiveEntitled("skin_pack"))
            assertTrue(IAds.adsEnabled)

            // Back to STANDARD -> clears override (null) and restores purchased VIP + ad-free
            controller.setStandardMode()
            assertNull(IPayManager.vipOverride.value)
            assertTrue(IPayManager.isEffectiveEntitled("vip_monthly"))
            assertFalse(IAds.adsEnabled)

            // Revoking VIP restores ads in standard mode
            IPayManager.reportLocalPurchaseState("vip_monthly", false)
            assertFalse(controller.hasVip)
            assertFalse(controller.isAdFree)
            assertTrue(IAds.adsEnabled)

            // CUSTOM: vipFree=true, adFree=false -> unlocks VIP SKUs only, does NOT unlock unpurchased non-VIP SKUs
            controller.setCustomMode(vipFree = true, adFree = false)
            assertEquals(true, IPayManager.vipOverride.value)
            assertTrue(IPayManager.isEffectiveEntitled("vip_monthly"))
            assertFalse(IPayManager.isEffectiveEntitled("unpurchased_theme_pack"))
            assertTrue(IAds.adsEnabled)

            // CUSTOM: adFree=true -> suppresses passive ads while keeping reward ads PASS_THROUGH
            controller.setAdFree(true)
            assertFalse(IAds.adsEnabled)
            assertEquals(IAds.RewardAdSuppressionPolicy.PASS_THROUGH, IAds.rewardAdSuppressionPolicy)

            // Back to STANDARD -> clears VIP override and restores ads
            controller.setStandardMode()
            assertNull(IPayManager.vipOverride.value)
            assertTrue(IAds.adsEnabled)
        } finally {
            controller.close()
        }
    }

    @Test
    fun externalUpdatePurchasedDrivesIAdsGateEvenWithoutIPayMappings() {
        val controller = AccessModeController(
            store = InMemoryAccessModeStore(),
            autoSyncIAds = true,
            autoSyncIPay = true,
        )
        try {
            assertTrue(IAds.adsEnabled)
            controller.updatePurchased(vip = true, adFree = true)
            assertTrue(controller.hasVip)
            assertTrue(controller.isAdFree)
            assertFalse(IAds.adsEnabled)

            controller.updatePurchased(vip = false, adFree = false)
            assertFalse(controller.hasVip)
            assertTrue(IAds.adsEnabled)
        } finally {
            controller.close()
        }
    }
}
