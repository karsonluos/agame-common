package com.robining.games.entitlement

/**
 * 会员与广告运行模式。
 */
public enum class AccessMode {
    /**
     * 标准模式（跟随购买）：会员与免广告状态完全由真实购买状态决定。
     */
    STANDARD,

    /**
     * 非标准模式（自定义开关）：完全以「免会员」与「免广告」两个开关为准，覆盖真实购买状态。
     */
    CUSTOM,
}

/**
 * 持久化与面板编辑使用的模式配置。
 *
 * 切回 [AccessMode.STANDARD] 时保留 [vipFree] / [adFree] 记忆值，
 * 但解析最终生效状态时严格忽略这两项，仅在 [AccessMode.CUSTOM] 下生效。
 */
public data class AccessModeConfig(
    public val mode: AccessMode = AccessMode.STANDARD,
    public val vipFree: Boolean = false,
    public val adFree: Boolean = false,
)

/**
 * 结合模式配置与真实购买状态计算得到的最终生效权益。
 */
public data class EffectiveAccessState(
    public val config: AccessModeConfig,
    public val purchasedVip: Boolean,
    public val purchasedAdFree: Boolean,
    public val hasVip: Boolean,
    public val isAdFree: Boolean,
) {
    /**
     * 是否应当展示广告（等价于 `!isAdFree`）。
     */
    public val shouldShowAds: Boolean
        get() = !isAdFree

    /**
     * 当前是否处于标准模式（跟随购买）。
     */
    public val isStandardMode: Boolean
        get() = config.mode == AccessMode.STANDARD

    /**
     * 当前是否处于非标准模式（自定义开关）。
     */
    public val isCustomMode: Boolean
        get() = config.mode == AccessMode.CUSTOM

    /**
     * 当前会员权益是否由非标准模式的「免会员」开关豁免生效。
     */
    public val vipGrantedByOverride: Boolean
        get() = config.mode == AccessMode.CUSTOM && config.vipFree

    /**
     * 当前免广告是否由非标准模式的「免广告」开关豁免生效。
     */
    public val adFreeGrantedByOverride: Boolean
        get() = config.mode == AccessMode.CUSTOM && config.adFree
}

/**
 * 纯函数权益解析策略，便于单元测试与多端复用。
 */
public object AccessModePolicy {

    /**
     * 根据当前 [config] 与真实购买状态计算最终生效状态：
     * - [AccessMode.STANDARD]：`hasVip = purchasedVip`，`isAdFree = purchasedAdFree`
     * - [AccessMode.CUSTOM]：`hasVip = config.vipFree`，`isAdFree = config.adFree`（完全覆盖真实购买状态）
     */
    public fun resolve(
        config: AccessModeConfig,
        purchasedVip: Boolean,
        purchasedAdFree: Boolean = purchasedVip,
    ): EffectiveAccessState {
        val hasVip = when (config.mode) {
            AccessMode.STANDARD -> purchasedVip
            AccessMode.CUSTOM -> config.vipFree
        }
        val isAdFree = when (config.mode) {
            AccessMode.STANDARD -> purchasedAdFree
            AccessMode.CUSTOM -> config.adFree
        }
        return EffectiveAccessState(
            config = config,
            purchasedVip = purchasedVip,
            purchasedAdFree = purchasedAdFree,
            hasVip = hasVip,
            isAdFree = isAdFree,
        )
    }
}
