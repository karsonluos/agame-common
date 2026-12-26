package com.robining.games.entitlement

import com.robining.games.ads.IAds
import com.robining.games.ipay.IPayManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Optional runtime bridges to `:iads` and `:ipay` via `compileOnly` dependencies.
 *
 * Each target lives in its own nested object so ART/JVM class verification never fails when a host
 * app integrates `:entitlement` without `:iads` or `:ipay`.
 */
internal object EntitlementBridge {

    fun syncIAds(adsEnabled: Boolean, grantRewardWhenAdFree: Boolean) {
        try {
            IAdsBridgeImpl.sync(adsEnabled = adsEnabled, grantRewardWhenAdFree = grantRewardWhenAdFree)
        } catch (_: LinkageError) {
            // Host app does not include :iads — safely ignore.
        } catch (_: Throwable) {
            // Never let optional bridging disrupt host stability.
        }
    }

    fun syncIPayVipProducts(vipProductIds: Set<String>) {
        try {
            IPayBridgeImpl.setVipProductIds(vipProductIds)
        } catch (_: LinkageError) {
            // Host app does not include :ipay — safely ignore.
        } catch (_: Throwable) {
            // Ignore
        }
    }

    fun syncIPayVipOverride(override: Boolean?) {
        try {
            IPayBridgeImpl.setVipOverride(override)
        } catch (_: LinkageError) {
            // Host app does not include :ipay — safely ignore.
        } catch (_: Throwable) {
            // Ignore
        }
    }

    fun currentIPayOwnedProducts(): Set<String> {
        return try {
            IPayBridgeImpl.currentOwnedProducts()
        } catch (_: LinkageError) {
            emptySet()
        } catch (_: Throwable) {
            emptySet()
        }
    }

    fun observeIPayOwnedProducts(
        scope: CoroutineScope,
        onOwnedChanged: (Set<String>) -> Unit,
    ): Job? {
        return try {
            IPayBridgeImpl.observeOwnedProducts(scope, onOwnedChanged)
        } catch (_: LinkageError) {
            null
        } catch (_: Throwable) {
            null
        }
    }

    private object IAdsBridgeImpl {
        fun sync(adsEnabled: Boolean, grantRewardWhenAdFree: Boolean) {
            val policy = if (grantRewardWhenAdFree) {
                IAds.RewardAdSuppressionPolicy.GRANT_REWARD
            } else {
                IAds.RewardAdSuppressionPolicy.PASS_THROUGH
            }
            IAds.setAdsEnabled(enabled = adsEnabled, rewardPolicy = policy)
        }
    }

    private object IPayBridgeImpl {
        fun setVipProductIds(vipProductIds: Set<String>) {
            IPayManager.setVipProductIds(vipProductIds)
        }

        fun setVipOverride(override: Boolean?) {
            IPayManager.setVipOverride(override)
        }

        fun currentOwnedProducts(): Set<String> = IPayManager.ownedProductIds.value

        fun observeOwnedProducts(
            scope: CoroutineScope,
            onOwnedChanged: (Set<String>) -> Unit,
        ): Job {
            return scope.launch {
                IPayManager.ownedProductIds.collect { owned ->
                    onOwnedChanged(owned)
                }
            }
        }
    }
}
