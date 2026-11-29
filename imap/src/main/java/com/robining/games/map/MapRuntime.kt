package com.robining.games.map

import android.content.Context

public object MapRuntime {
    /**
     * Reports user privacy consent status to the active (or specified [adapterId]) map SDK.
     * Hosts integrating privacy-gated SDKs (such as AMap) must invoke this after obtaining
     * genuine user consent and before calling [initialize].
     */
    public fun updatePrivacyConsent(
        context: Context,
        privacyShown: Boolean,
        privacyAgreed: Boolean,
        adapterId: String? = null,
    ): Unit = MapModule.adapter(adapterId).updatePrivacyConsent(
        context = context.applicationContext,
        privacyShown = privacyShown,
        privacyAgreed = privacyAgreed,
    )

    public fun initialize(
        context: Context,
        adapterId: String? = null,
    ): Unit = MapModule.adapter(adapterId).initialize(context.applicationContext)

    /** Clears cached tiles/styles for the active or specified [adapterId] map engine. */
    public fun clearCache(
        context: Context,
        adapterId: String? = null,
        onComplete: (Boolean) -> Unit = {},
    ): Unit = MapModule.adapter(adapterId).clearCache(context.applicationContext, onComplete)
}
