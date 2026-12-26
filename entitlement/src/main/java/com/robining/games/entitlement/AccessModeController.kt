package com.robining.games.entitlement

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.concurrent.CopyOnWriteArraySet

/**
 * [AccessModeConfig] 的持久化存储接口。
 */
public interface AccessModeStore {
    public fun load(defaultConfig: AccessModeConfig): AccessModeConfig
    public fun save(config: AccessModeConfig)
}

/**
 * 基于 [SharedPreferences] 的默认持久化实现。
 */
public class SharedPreferencesAccessModeStore(
    context: Context,
    private val preferencesName: String = DEFAULT_PREFERENCES_NAME,
) : AccessModeStore {

    private val appContext: Context = context.applicationContext

    private fun safePrefs(): SharedPreferences? =
        runCatching { appContext.getSharedPreferences(preferencesName, Context.MODE_PRIVATE) }.getOrNull()

    override fun load(defaultConfig: AccessModeConfig): AccessModeConfig {
        val prefs = safePrefs() ?: return defaultConfig
        return runCatching {
            val rawMode = prefs.getString(KEY_MODE, null)
            val mode = when (rawMode) {
                AccessMode.STANDARD.name -> AccessMode.STANDARD
                AccessMode.CUSTOM.name -> AccessMode.CUSTOM
                else -> defaultConfig.mode
            }
            val vipFree = if (prefs.contains(KEY_VIP_FREE)) {
                prefs.getBoolean(KEY_VIP_FREE, defaultConfig.vipFree)
            } else {
                defaultConfig.vipFree
            }
            val adFree = if (prefs.contains(KEY_AD_FREE)) {
                prefs.getBoolean(KEY_AD_FREE, defaultConfig.adFree)
            } else {
                defaultConfig.adFree
            }
            AccessModeConfig(
                mode = mode,
                vipFree = vipFree,
                adFree = adFree,
            )
        }.getOrDefault(defaultConfig)
    }

    override fun save(config: AccessModeConfig) {
        runCatching {
            safePrefs()?.edit()
                ?.putString(KEY_MODE, config.mode.name)
                ?.putBoolean(KEY_VIP_FREE, config.vipFree)
                ?.putBoolean(KEY_AD_FREE, config.adFree)
                ?.apply()
        }
    }

    public companion object {
        public const val DEFAULT_PREFERENCES_NAME: String = "agame_entitlement_access_mode"
        private const val KEY_MODE = "access_mode"
        private const val KEY_VIP_FREE = "vip_free"
        private const val KEY_AD_FREE = "ad_free"
    }
}

/**
 * 纯内存存储实现，适用于单元测试或仅当前进程生效的场景。
 */
public class InMemoryAccessModeStore(
    initialConfig: AccessModeConfig? = null,
) : AccessModeStore {

    @Volatile
    private var saved: AccessModeConfig? = initialConfig

    override fun load(defaultConfig: AccessModeConfig): AccessModeConfig {
        return saved ?: defaultConfig
    }

    override fun save(config: AccessModeConfig) {
        saved = config
    }
}

/**
 * 动态权益与广告模式控制器。
 *
 * - 支持在「标准模式（跟随购买）」与「非标准模式（独立开关免会员 / 免广告）」之间实时切换；
 * - 任何修改都会立即持久化到 [AccessModeStore] 并同步刷新 [config] / [state]；
 * - 可通过 [updatePurchased] 或 [bindPurchasedFlow] 接入任意计费模块（如 `:ipay` 的 `NonConsumableEntitlementManager`）；
 * - 也提供 [addListener] 方便非 Compose / View / 广告管理器监听实时变化。
 */
public class AccessModeController(
    private val store: AccessModeStore,
    defaultConfig: AccessModeConfig = AccessModeConfig(),
    initialPurchasedVip: Boolean = false,
    initialPurchasedAdFree: Boolean = initialPurchasedVip,
) {
    public constructor(
        context: Context,
        preferencesName: String = SharedPreferencesAccessModeStore.DEFAULT_PREFERENCES_NAME,
        defaultConfig: AccessModeConfig = AccessModeConfig(),
        initialPurchasedVip: Boolean = false,
        initialPurchasedAdFree: Boolean = initialPurchasedVip,
    ) : this(
        store = SharedPreferencesAccessModeStore(context, preferencesName),
        defaultConfig = defaultConfig,
        initialPurchasedVip = initialPurchasedVip,
        initialPurchasedAdFree = initialPurchasedAdFree,
    )

    private val lock = Any()
    private var purchasedVip: Boolean = initialPurchasedVip
    private var purchasedAdFree: Boolean = initialPurchasedAdFree
    private var boundPurchasedJob: Job? = null
    private val listeners = CopyOnWriteArraySet<(EffectiveAccessState) -> Unit>()

    private val _config = MutableStateFlow(store.load(defaultConfig))
    private val _state = MutableStateFlow(
        AccessModePolicy.resolve(
            config = _config.value,
            purchasedVip = purchasedVip,
            purchasedAdFree = purchasedAdFree,
        ),
    )

    public val config: StateFlow<AccessModeConfig> = _config.asStateFlow()
    public val state: StateFlow<EffectiveAccessState> = _state.asStateFlow()

    public val currentConfig: AccessModeConfig
        get() = _config.value

    public val currentState: EffectiveAccessState
        get() = _state.value

    public val hasVip: Boolean
        get() = _state.value.hasVip

    public val isAdFree: Boolean
        get() = _state.value.isAdFree

    public val shouldShowAds: Boolean
        get() = _state.value.shouldShowAds

    /**
     * 注册生效状态变化监听器，返回取消注册函数。
     * 若 [emitCurrent] 为 `true`，注册后会立即用当前状态回调一次。
     */
    public fun addListener(
        emitCurrent: Boolean = false,
        listener: (EffectiveAccessState) -> Unit,
    ): () -> Unit {
        listeners.add(listener)
        if (emitCurrent) {
            runCatching { listener(_state.value) }
        }
        return { listeners.remove(listener) }
    }

    /**
     * 切换运行模式（标准模式 / 非标准模式）。
     */
    public fun setMode(mode: AccessMode) {
        updateAndNotify {
            applyConfigLocked(_config.value.copy(mode = mode))
        }
    }

    /**
     * 切换到标准模式（跟随购买），保留非标准模式的子开关记忆值。
     */
    public fun setStandardMode() {
        setMode(AccessMode.STANDARD)
    }

    /**
     * 切换到非标准模式，并可同时指定免会员与免广告开关。
     */
    public fun setCustomMode(
        vipFree: Boolean = currentConfig.vipFree,
        adFree: Boolean = currentConfig.adFree,
    ) {
        updateAndNotify {
            applyConfigLocked(
                AccessModeConfig(
                    mode = AccessMode.CUSTOM,
                    vipFree = vipFree,
                    adFree = adFree,
                ),
            )
        }
    }

    /**
     * 更新「免会员」开关（仅在 [AccessMode.CUSTOM] 下影响最终权益）。
     */
    public fun setVipFree(enabled: Boolean) {
        updateAndNotify {
            applyConfigLocked(_config.value.copy(vipFree = enabled))
        }
    }

    /**
     * 更新「免广告」开关（仅在 [AccessMode.CUSTOM] 下影响最终权益）。
     */
    public fun setAdFree(enabled: Boolean) {
        updateAndNotify {
            applyConfigLocked(_config.value.copy(adFree = enabled))
        }
    }

    /**
     * 原子更新完整模式配置。
     */
    public fun updateConfig(newConfig: AccessModeConfig) {
        updateAndNotify {
            applyConfigLocked(newConfig)
        }
    }

    /**
     * 重置为标准模式并清空免会员/免广告开关。
     */
    public fun resetToStandard() {
        updateAndNotify {
            applyConfigLocked(AccessModeConfig(mode = AccessMode.STANDARD, vipFree = false, adFree = false))
        }
    }

    /**
     * 更新来自计费系统的真实购买状态。
     */
    public fun updatePurchased(
        vip: Boolean,
        adFree: Boolean = vip,
    ) {
        updateAndNotify {
            if (purchasedVip == vip && purchasedAdFree == adFree) return@updateAndNotify null
            purchasedVip = vip
            purchasedAdFree = adFree
            recomputeStateLocked()
        }
    }

    /**
     * 绑定外部购买状态流（例如 `:ipay` 的 `NonConsumableEntitlementManager.isEntitled`）。
     * 默认 [replaceExisting] 为 `true`，重复调用会自动取消上一次绑定，避免重复订阅。
     */
    public fun bindPurchasedFlow(
        scope: CoroutineScope,
        purchasedVip: Flow<Boolean>,
        purchasedAdFree: Flow<Boolean> = purchasedVip,
        replaceExisting: Boolean = true,
    ): Job {
        if (replaceExisting) {
            synchronized(lock) {
                boundPurchasedJob?.cancel()
                boundPurchasedJob = null
            }
        }
        val job = scope.launch {
            if (purchasedVip === purchasedAdFree) {
                purchasedVip.collect { entitled ->
                    updatePurchased(vip = entitled, adFree = entitled)
                }
            } else {
                combine(purchasedVip, purchasedAdFree) { vip, adFree -> vip to adFree }
                    .collect { (vip, adFree) ->
                        updatePurchased(vip = vip, adFree = adFree)
                    }
            }
        }
        synchronized(lock) {
            if (replaceExisting) {
                boundPurchasedJob?.cancel()
            }
            boundPurchasedJob = job
        }
        return job
    }

    private inline fun updateAndNotify(block: () -> EffectiveAccessState?) {
        val updatedState = synchronized(lock) { block() } ?: return
        for (listener in listeners) {
            runCatching { listener(updatedState) }
        }
    }

    private fun applyConfigLocked(newConfig: AccessModeConfig): EffectiveAccessState? {
        if (_config.value == newConfig) return null
        runCatching { store.save(newConfig) }
        _config.value = newConfig
        return recomputeStateLocked()
    }

    private fun recomputeStateLocked(): EffectiveAccessState? {
        val next = AccessModePolicy.resolve(
            config = _config.value,
            purchasedVip = purchasedVip,
            purchasedAdFree = purchasedAdFree,
        )
        if (_state.value == next) return null
        _state.value = next
        return next
    }
}

/**
 * 应用级全局入口，方便各宿主在 `Application.onCreate` 初始化后随处读取或绑定面板。
 */
public object AccessModeManager {

    private val lock = Any()

    @Volatile
    private var instance: AccessModeController? = null

    public val isInitialized: Boolean
        get() = instance != null

    /**
     * 初始化全局控制器；若已初始化则默认复用原实例，传入 `forceRecreate = true` 可重新构建。
     */
    public fun init(
        context: Context,
        preferencesName: String = SharedPreferencesAccessModeStore.DEFAULT_PREFERENCES_NAME,
        defaultConfig: AccessModeConfig = AccessModeConfig(),
        initialPurchasedVip: Boolean = false,
        initialPurchasedAdFree: Boolean = initialPurchasedVip,
        forceRecreate: Boolean = false,
    ): AccessModeController {
        synchronized(lock) {
            val existing = instance
            if (existing != null && !forceRecreate) {
                return existing
            }
            val created = AccessModeController(
                context = context.applicationContext,
                preferencesName = preferencesName,
                defaultConfig = defaultConfig,
                initialPurchasedVip = initialPurchasedVip,
                initialPurchasedAdFree = initialPurchasedAdFree,
            )
            instance = created
            return created
        }
    }

    /**
     * 获取已初始化的全局控制器；若尚未初始化则自动以 [context] 初始化并返回。
     */
    public fun getOrInit(
        context: Context,
        preferencesName: String = SharedPreferencesAccessModeStore.DEFAULT_PREFERENCES_NAME,
        defaultConfig: AccessModeConfig = AccessModeConfig(),
    ): AccessModeController {
        instance?.let { return it }
        return init(
            context = context.applicationContext,
            preferencesName = preferencesName,
            defaultConfig = defaultConfig,
        )
    }

    /**
     * 注入自定义 [AccessModeController]（例如测试环境或自定义持久化后端）。
     */
    public fun install(controller: AccessModeController) {
        synchronized(lock) {
            instance = controller
        }
    }

    /**
     * 清除全局实例（仅建议用于测试重置）。
     */
    public fun resetForTest() {
        synchronized(lock) {
            instance = null
        }
    }

    public fun requireController(): AccessModeController {
        return instance ?: error(
            "AccessModeManager is not initialized. Call AccessModeManager.init(context) first.",
        )
    }

    public val config: StateFlow<AccessModeConfig>
        get() = requireController().config

    public val state: StateFlow<EffectiveAccessState>
        get() = requireController().state

    public val hasVip: Boolean
        get() = requireController().hasVip

    public val isAdFree: Boolean
        get() = requireController().isAdFree

    public val shouldShowAds: Boolean
        get() = requireController().shouldShowAds

    public fun addListener(
        emitCurrent: Boolean = false,
        listener: (EffectiveAccessState) -> Unit,
    ): () -> Unit = requireController().addListener(emitCurrent = emitCurrent, listener = listener)

    public fun setMode(mode: AccessMode) {
        requireController().setMode(mode)
    }

    public fun setStandardMode() {
        requireController().setStandardMode()
    }

    public fun setCustomMode(
        vipFree: Boolean = requireController().currentConfig.vipFree,
        adFree: Boolean = requireController().currentConfig.adFree,
    ) {
        requireController().setCustomMode(vipFree = vipFree, adFree = adFree)
    }

    public fun setVipFree(enabled: Boolean) {
        requireController().setVipFree(enabled)
    }

    public fun setAdFree(enabled: Boolean) {
        requireController().setAdFree(enabled)
    }

    public fun updateConfig(config: AccessModeConfig) {
        requireController().updateConfig(config)
    }

    public fun resetToStandard() {
        requireController().resetToStandard()
    }

    public fun updatePurchased(vip: Boolean, adFree: Boolean = vip) {
        requireController().updatePurchased(vip = vip, adFree = adFree)
    }

    public fun bindPurchasedFlow(
        scope: CoroutineScope,
        purchasedVip: Flow<Boolean>,
        purchasedAdFree: Flow<Boolean> = purchasedVip,
        replaceExisting: Boolean = true,
    ): Job = requireController().bindPurchasedFlow(
        scope = scope,
        purchasedVip = purchasedVip,
        purchasedAdFree = purchasedAdFree,
        replaceExisting = replaceExisting,
    )
}
