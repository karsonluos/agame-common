package com.robining.games.location

import android.content.Context
import android.content.ContextWrapper
import com.robining.games.location.api.LastLocationStore
import com.robining.games.location.api.LocationDiagnosticSnapshot
import com.robining.games.location.api.LocationDiagnostics
import com.robining.games.location.api.LocationErrorCode
import com.robining.games.location.api.LocationPriority
import com.robining.games.location.api.LocationProvider
import com.robining.games.location.api.LocationRequestOptions
import com.robining.games.location.api.LocationTraceLog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LocationModuleContractTest {
    @Before
    fun setUp() {
        LocationModule.reset()
        LocationModule.configure(enableTraceLog = false, enableLastLocationCache = true)
    }

    @After
    fun tearDown() {
        LocationModule.reset()
        LocationModule.configure(enableTraceLog = false, enableLastLocationCache = true)
    }

    @Test
    fun traceLogIsDisabledByDefaultAndConfigurable() {
        assertFalse(LocationTraceLog.isEnabled)
        assertTrue(LastLocationStore.isEnabled)

        LocationModule.configure(enableTraceLog = true, enableLastLocationCache = false)
        assertTrue(LocationTraceLog.isEnabled)
        assertFalse(LastLocationStore.isEnabled)
    }

    @Test
    fun requestOptionsDefaultToNoBearingSensorAndValidateIntervals() {
        val options = LocationRequestOptions()
        assertEquals(LocationPriority.HIGH_ACCURACY, options.priority)
        assertEquals(1_000L, options.intervalMillis)
        assertEquals(500L, options.minUpdateIntervalMillis)
        assertFalse(options.enableBearingUpdates)
    }

    @Test(expected = IllegalArgumentException::class)
    fun requestOptionsRejectNonPositiveInterval() {
        LocationRequestOptions(intervalMillis = 0L)
    }

    @Test
    fun registerSelectAndResetWorkAsExpected() {
        val fake = FakeLocationAdapter("fake-location")
        LocationModule.register(fake, select = true)
        assertEquals("fake-location", LocationModule.adapterId)
        assertTrue("fake-location" in LocationModule.availableAdapterIds)

        LocationModule.reset()
        assertNull(LocationModule.selectedAdapterIdOrNull)
    }

    @Test
    fun updatePrivacyConsentForwardsToSelectedAndTargetedAdapters() {
        val first = FakeLocationAdapter("loc-1")
        val second = FakeLocationAdapter("loc-2")
        LocationModule.register(first, select = true)
        LocationModule.register(second, select = false)
        val context = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
        }

        LocationModule.updatePrivacyConsent(context, privacyShown = true, privacyAgreed = true)
        assertTrue(first.privacyShown && first.privacyAgreed)
        assertFalse(second.privacyShown || second.privacyAgreed)

        LocationModule.updatePrivacyConsent(context, "loc-2", privacyShown = true, privacyAgreed = false)
        assertTrue(second.privacyShown)
        assertFalse(second.privacyAgreed)
    }

    @Test(expected = IllegalArgumentException::class)
    fun selectUnknownAdapterThrows() {
        LocationModule.select("unknown-location")
    }

    private class FakeLocationAdapter(override val id: String) : LocationAdapter {
        var privacyShown: Boolean = false
        var privacyAgreed: Boolean = false

        override fun updatePrivacyConsent(context: Context, privacyShown: Boolean, privacyAgreed: Boolean) {
            this.privacyShown = privacyShown
            this.privacyAgreed = privacyAgreed
        }

        override fun createProvider(context: Context): LocationProvider =
            object : LocationProvider {
                override val id: String = this@FakeLocationAdapter.id
                override val displayName: String = "Fake"
                override fun start(
                    listener: LocationProvider.Listener,
                    options: LocationRequestOptions,
                ): Boolean {
                    listener.onError(LocationErrorCode.PROVIDER_UNAVAILABLE, "Unavailable")
                    return false
                }

                override fun stop() = Unit
            }

        override fun createDiagnostics(
            context: Context,
            onSnapshot: (LocationDiagnosticSnapshot) -> Unit,
        ): LocationDiagnostics? = null
    }
}
