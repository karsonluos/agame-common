package com.robining.games.googlelocation

import android.content.Context
import com.robining.games.googlelocation.diagnostics.GoogleLocationDiagnostics
import com.robining.games.googlelocation.hybrid.GoogleHybridLocationProvider
import com.robining.games.location.LocationAdapter
import com.robining.games.location.api.LocationDiagnosticSnapshot
import com.robining.games.location.api.LocationDiagnostics
import com.robining.games.location.api.LocationProvider

class GoogleLocationAdapter : LocationAdapter {
    override val id: String = ID

    override fun createProvider(context: Context): LocationProvider =
        GoogleHybridLocationProvider(context)

    override fun createDiagnostics(
        context: Context,
        onSnapshot: (LocationDiagnosticSnapshot) -> Unit,
    ): LocationDiagnostics = GoogleLocationDiagnostics(context, onSnapshot)

    companion object {
        const val ID: String = "google-fused-android-fallback"
    }
}
