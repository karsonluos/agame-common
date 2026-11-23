package com.robining.games.miaozhi

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.robining.games.frame.common.RecommendedApp

/** Catalog of Miaozhi games used for cross-promotion and splash branding. */
enum class MiaozhiGame(
    @StringRes val nameResId: Int,
    @StringRes val introduceResId: Int,
    @DrawableRes val iconResId: Int,
    val packageName: String,
) {
    KLOTSKI(
        R.string.game_klotski,
        R.string.game_klotski_desc,
        R.mipmap.logo_klotski,
        MiaozhiBrand.PACKAGE_NAME_KLOTSKI,
    ),
    YUKON(
        R.string.game_yukon,
        R.string.game_yukon_desc,
        R.mipmap.logo_yukon,
        MiaozhiBrand.PACKAGE_NAME_YUKON,
    ),
    NUMBER_KLOTSKI(
        R.string.game_number_klotski,
        R.string.game_number_klotski_desc,
        R.mipmap.logo_number_klotski,
        MiaozhiBrand.PACKAGE_NAME_NUMBER_KLOTSKI,
    ),
    PUZZLE_LOVER(
        R.string.game_puzzle,
        R.string.game_puzzle_desc,
        R.mipmap.logo_puzzle_lover,
        MiaozhiBrand.PACKAGE_NAME_PUZZLE_LOVER,
    ),
    OATB(
        R.string.game_1a2b,
        R.string.game_1a2b_desc,
        R.mipmap.logo_1a2b,
        MiaozhiBrand.PACKAGE_NAME_1A2B,
    ),
    MATH24(
        R.string.game_number24,
        R.string.game_number24_desc,
        R.mipmap.logo_24_math,
        MiaozhiBrand.PACKAGE_NAME_MATH_24,
    ),
    MINESWEEPER(
        R.string.game_mine_sweeper,
        R.string.game_mine_sweeper_desc,
        R.mipmap.logo_minesweeper,
        MiaozhiBrand.PACKAGE_NAME_MINESWEEPER,
    ),
    MONTANA(
        R.string.game_montana,
        R.string.game_montana_desc,
        R.mipmap.logo_montana,
        MiaozhiBrand.PACKAGE_NAME_MONTANA,
    );

    fun toRecommendedApp(): RecommendedApp = RecommendedApp(
        nameResId = nameResId,
        introduceResId = introduceResId,
        iconResId = iconResId,
        packageName = packageName,
    )

    companion object {
        fun findByPackageName(packageName: String): MiaozhiGame? =
            entries.firstOrNull { it.packageName == packageName }

        fun allRecommendedApps(): List<RecommendedApp> =
            entries.map { it.toRecommendedApp() }
    }
}
