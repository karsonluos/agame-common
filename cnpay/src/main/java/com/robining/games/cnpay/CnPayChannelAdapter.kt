package com.robining.games.cnpay

import android.app.Activity
import android.content.Context
import java.util.concurrent.ConcurrentHashMap

public sealed interface CnPayCashierResult {
    public data object Success : CnPayCashierResult
    public data class Pending(public val message: String? = null) : CnPayCashierResult
    public data object Cancelled : CnPayCashierResult
    public data class Failed(public val code: String, public val message: String) : CnPayCashierResult
}

public interface CnPayChannelAdapter {
    public val channel: CnPayChannel

    public fun isAvailable(context: Context): Boolean

    public suspend fun pay(activity: Activity, order: CnPayOrderDetail): CnPayCashierResult

    /** Optional foreground hook (e.g. WeChat user returns via system gesture without callback). */
    public fun onHostAppResumed() {}
}

public object CnPayChannelRegistry {
    private val adapters = ConcurrentHashMap<CnPayChannel, CnPayChannelAdapter>()

    public fun register(adapter: CnPayChannelAdapter) {
        adapters[adapter.channel] = adapter
    }

    public fun unregister(channel: CnPayChannel) {
        adapters.remove(channel)
    }

    public fun get(channel: CnPayChannel): CnPayChannelAdapter? = adapters[channel]

    public fun registeredChannels(): List<CnPayChannel> = adapters.keys.toList()

    public fun notifyHostAppResumed() {
        adapters.values.forEach { it.onHostAppResumed() }
    }

    internal fun clearForTest() {
        adapters.clear()
    }
}
