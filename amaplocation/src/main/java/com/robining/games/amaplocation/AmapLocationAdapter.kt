package com.robining.games.amaplocation

import android.content.Context
import com.amap.api.location.AMapLocationClient
import com.robining.games.location.LocationAdapter
import com.robining.games.location.api.LocationDiagnosticSnapshot
import com.robining.games.location.api.LocationDiagnostics
import com.robining.games.location.api.LocationProvider

internal object AmapLocationPrivacy {
    @Volatile
    var isConsentGranted: Boolean = false
        private set

    fun updateConsent(
        context: Context,
        privacyShown: Boolean,
        privacyAgreed: Boolean,
    ) {
        val appContext = context.applicationContext
        AMapLocationClient.updatePrivacyShow(appContext, privacyShown, privacyShown)
        AMapLocationClient.updatePrivacyAgree(appContext, privacyAgreed)
        isConsentGranted = privacyShown && privacyAgreed
    }
}

class AmapLocationAdapter : LocationAdapter {
    override val id: String = ID

    override fun updatePrivacyConsent(
        context: Context,
        privacyShown: Boolean,
        privacyAgreed: Boolean,
    ) {
        AmapLocationPrivacy.updateConsent(context, privacyShown, privacyAgreed)
    }

    override fun createProvider(context: Context): LocationProvider {
        return AmapLocationProvider(context)
    }

    override fun createDiagnostics(
        context: Context,
        onSnapshot: (LocationDiagnosticSnapshot) -> Unit,
    ): LocationDiagnostics {
        return AmapLocationDiagnostics(context, onSnapshot)
    }

    companion object {
        const val ID: String = "amap-location"
    }
}
