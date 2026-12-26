package com.robining.games.cnpay.alipay

import android.app.Activity
import android.content.Context
import androidx.startup.Initializer
import com.alipay.sdk.app.PayTask
import com.robining.games.cnpay.CnPayCashierResult
import com.robining.games.cnpay.CnPayChannel
import com.robining.games.cnpay.CnPayChannelAdapter
import com.robining.games.cnpay.CnPayChannelRegistry
import com.robining.games.cnpay.CnPayOrderDetail
import com.robining.games.cnpay.StartupContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

public class AlipayChannelAdapter : CnPayChannelAdapter {
    override val channel: CnPayChannel = CnPayChannel.ALIPAY

    override fun isAvailable(context: Context): Boolean = true

    override suspend fun pay(activity: Activity, order: CnPayOrderDetail): CnPayCashierResult {
        val orderInfo = order.payPayload.alipay?.orderInfo?.takeIf { it.isNotBlank() }
            ?: return CnPayCashierResult.Failed("MISSING_PAYLOAD", "Alipay orderInfo is empty")
        val rawResult: Map<String, String> = withContext(Dispatchers.IO) {
            PayTask(activity).payV2(orderInfo, true)
        }
        val status = rawResult["resultStatus"].orEmpty()
        val memo = rawResult["memo"].orEmpty()
        return when (status) {
            "9000" -> CnPayCashierResult.Success
            "8000", "6004", "6002" -> CnPayCashierResult.Pending(memo.ifBlank { "支付结果确认中" })
            "6001" -> CnPayCashierResult.Cancelled
            else -> CnPayCashierResult.Failed(
                code = status.ifBlank { "ALIPAY_ERROR" },
                message = memo.ifBlank { "支付宝支付失败 ($status)" },
            )
        }
    }
}

public class AlipayStartupInitializer : Initializer<Unit> {
    override fun create(context: Context) {
        CnPayChannelRegistry.register(AlipayChannelAdapter())
    }

    override fun dependencies(): MutableList<Class<out Initializer<*>>> {
        return mutableListOf(StartupContext::class.java)
    }
}
