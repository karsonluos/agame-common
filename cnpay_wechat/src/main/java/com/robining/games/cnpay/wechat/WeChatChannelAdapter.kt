package com.robining.games.cnpay.wechat

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.startup.Initializer
import com.robining.games.cnpay.CnPay
import com.robining.games.cnpay.CnPayCashierResult
import com.robining.games.cnpay.CnPayChannel
import com.robining.games.cnpay.CnPayChannelAdapter
import com.robining.games.cnpay.CnPayChannelRegistry
import com.robining.games.cnpay.CnPayOrderDetail
import com.robining.games.cnpay.StartupContext
import com.tencent.mm.opensdk.constants.Build
import com.tencent.mm.opensdk.constants.ConstantsAPI
import com.tencent.mm.opensdk.modelbase.BaseReq
import com.tencent.mm.opensdk.modelbase.BaseResp
import com.tencent.mm.opensdk.modelpay.PayReq
import com.tencent.mm.opensdk.openapi.IWXAPI
import com.tencent.mm.opensdk.openapi.IWXAPIEventHandler
import com.tencent.mm.opensdk.openapi.WXAPIFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicReference

public object WeChatPayResultBus {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val pendingRef = AtomicReference<CompletableDeferred<CnPayCashierResult>?>(null)
    private val resumeGraceJobRef = AtomicReference<Job?>(null)
    @Volatile
    private var launchedAtMs: Long = 0L

    internal fun beginSession(): CompletableDeferred<CnPayCashierResult> {
        resumeGraceJobRef.getAndSet(null)?.cancel()
        launchedAtMs = System.currentTimeMillis()
        val deferred = CompletableDeferred<CnPayCashierResult>()
        pendingRef.getAndSet(deferred)?.complete(CnPayCashierResult.Cancelled)
        return deferred
    }

    internal fun clearSession(target: CompletableDeferred<CnPayCashierResult>) {
        if (pendingRef.compareAndSet(target, null)) {
            resumeGraceJobRef.getAndSet(null)?.cancel()
        }
    }

    /**
     * When user switches back to host app without triggering WXPayEntryActivity,
     * wait a short grace window (1.8s) for WX callback then resolve as Pending
     * so CnPay immediately queries backend order status instead of hanging.
     */
    internal fun onHostAppResumed(graceMs: Long = 1_800L) {
        val current = pendingRef.get() ?: return
        if (System.currentTimeMillis() - launchedAtMs < 500L) return
        val job = scope.launch {
            delay(graceMs)
            if (pendingRef.compareAndSet(current, null)) {
                current.complete(CnPayCashierResult.Pending("已返回应用，正在向服务端核对微信订单状态"))
            }
        }
        resumeGraceJobRef.getAndSet(job)?.cancel()
    }

    public fun dispatch(errCode: Int, errStr: String?) {
        resumeGraceJobRef.getAndSet(null)?.cancel()
        val result = when (errCode) {
            BaseResp.ErrCode.ERR_OK -> CnPayCashierResult.Success
            BaseResp.ErrCode.ERR_USER_CANCEL -> CnPayCashierResult.Cancelled
            else -> CnPayCashierResult.Failed(
                code = errCode.toString(),
                message = errStr?.takeIf { it.isNotBlank() } ?: "微信支付失败 ($errCode)",
            )
        }
        pendingRef.getAndSet(null)?.complete(result)
    }
}

/**
 * Base activity for host apps' `<applicationId>.wxapi.WXPayEntryActivity`.
 *
 * Manifest requirement (Android 13+):
 * Declare `android:exported="true"`, `android:launchMode="singleTop"`, and do NOT add
 * custom `<intent-filter>` entries so WeChat can return reliably to the host app.
 */
public abstract class BaseWXPayEntryActivity : Activity(), IWXAPIEventHandler {
    protected open fun wechatAppId(): String = CnPay.resolveWeChatAppId(this).orEmpty()

    /** Follows official WeChat OpenSDK recommendation (`true` in production). */
    protected open fun checkSignature(): Boolean = true

    private var wxApi: IWXAPI? = null

    private fun ensureApi(): IWXAPI? {
        wxApi?.let { return it }
        val appId = wechatAppId()
        if (appId.isBlank()) return null
        return WXAPIFactory.createWXAPI(this, appId, checkSignature()).also { wxApi = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ensureApi()?.handleIntent(intent, this)
        finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        ensureApi()?.handleIntent(intent, this)
        finish()
    }

    override fun onReq(req: BaseReq) = Unit

    override fun onResp(resp: BaseResp) {
        if (resp.type == ConstantsAPI.COMMAND_PAY_BY_WX) {
            WeChatPayResultBus.dispatch(resp.errCode, resp.errStr)
        }
    }
}

public class WeChatChannelAdapter(
    private val appIdProvider: () -> String? = { CnPay.wechatAppId },
    private val checkSignature: Boolean = true,
    private val waitTimeoutMs: Long = 10 * 60 * 1000L,
) : CnPayChannelAdapter {
    override val channel: CnPayChannel = CnPayChannel.WECHAT

    override fun isAvailable(context: Context): Boolean {
        val appId = appIdProvider()?.takeIf { it.isNotBlank() }
            ?: CnPay.resolveWeChatAppId(context)?.takeIf { it.isNotBlank() }
            ?: return false
        return runCatching {
            val api = WXAPIFactory.createWXAPI(context.applicationContext, appId, checkSignature)
            api.isWXAppInstalled && api.wxAppSupportAPI >= Build.PAY_SUPPORTED_SDK_INT
        }.getOrDefault(false)
    }

    override fun onHostAppResumed() {
        WeChatPayResultBus.onHostAppResumed()
    }

    override suspend fun pay(activity: Activity, order: CnPayOrderDetail): CnPayCashierResult {
        val payload = order.payPayload.wechat
            ?: return CnPayCashierResult.Failed("MISSING_PAYLOAD", "WeChat payPayload is empty")
        val appId = payload.appId.ifBlank {
            appIdProvider().orEmpty().ifBlank { CnPay.resolveWeChatAppId(activity).orEmpty() }
        }
        if (appId.isBlank()) {
            return CnPayCashierResult.Failed("MISSING_APP_ID", "WeChat appId is not configured")
        }
        val api = WXAPIFactory.createWXAPI(activity.applicationContext, appId, checkSignature)
        if (!api.isWXAppInstalled) {
            return CnPayCashierResult.Failed("WECHAT_NOT_INSTALLED", "未检测到微信客户端")
        }
        if (api.wxAppSupportAPI < Build.PAY_SUPPORTED_SDK_INT) {
            return CnPayCashierResult.Failed("WECHAT_VERSION_UNSUPPORTED", "当前微信版本过低，不支持微信支付")
        }
        val req = PayReq().apply {
            this.appId = appId
            partnerId = payload.partnerId
            prepayId = payload.prepayId
            packageValue = payload.packageValue
            nonceStr = payload.nonceStr
            timeStamp = payload.timeStamp
            sign = payload.sign
        }
        if (!req.checkArgs()) {
            return CnPayCashierResult.Failed("INVALID_PAY_REQ", "微信支付参数不完整")
        }
        val deferred = WeChatPayResultBus.beginSession()
        val sent = withContext(Dispatchers.Main) {
            api.registerApp(appId)
            api.sendReq(req)
        }
        if (!sent) {
            WeChatPayResultBus.clearSession(deferred)
            return CnPayCashierResult.Failed("SEND_REQ_FAILED", "无法拉起微信支付")
        }
        return try {
            withTimeoutOrNull(waitTimeoutMs) { deferred.await() }
                ?: CnPayCashierResult.Pending("微信支付回调超时，正在核对订单状态")
        } finally {
            WeChatPayResultBus.clearSession(deferred)
        }
    }
}

public class WeChatStartupInitializer : Initializer<Unit> {
    override fun create(context: Context) {
        CnPayChannelRegistry.register(WeChatChannelAdapter())
    }

    override fun dependencies(): MutableList<Class<out Initializer<*>>> {
        return mutableListOf(StartupContext::class.java)
    }
}
