package com.robining.games.sportui.navigation

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.res.stringResource
import com.robining.games.sportui.R
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Shared window insets, layout, icon alignment and typography. Hosts supply their own glass surface. */
@Composable
fun SportBasicTopBar(
    title: String,
    @DrawableRes backIcon: Int,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    showBack: Boolean = true,
    @DrawableRes menuIcon: Int? = null,
    onMenu: () -> Unit = {},
    contentColor: Color = Color.White,
    extendIntoStatusBar: Boolean = false,
    backgroundColor: Color = Color.Transparent,
    titleSize: TextUnit = 17.sp,
    button: @Composable (Modifier, () -> Unit, @Composable BoxScope.() -> Unit) -> Unit,
) {
    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val containerModifier = if (extendIntoStatusBar) {
        modifier
            .fillMaxWidth()
            .height(statusBarHeight + 64.dp)
            .background(backgroundColor)
            .padding(top = statusBarHeight + 8.dp, start = 18.dp, end = 18.dp)
    } else {
        modifier
            .padding(top = statusBarHeight + 8.dp, start = 18.dp, end = 18.dp)
            .fillMaxWidth()
            .height(56.dp)
    }

    Box(modifier = containerModifier) {
        if (showBack) {
            button(Modifier.size(40.dp).align(Alignment.CenterStart), onBack) {
                Image(
                    painter = painterResource(backIcon),
                    contentDescription = stringResource(R.string.sportui_back),
                    contentScale = ContentScale.Fit,
                    colorFilter = ColorFilter.tint(contentColor),
                    modifier = Modifier.size(20.dp).offset(x = (-2).dp),
                )
            }
        }
        Text(
            text = title,
            modifier = Modifier.align(Alignment.Center),
            color = contentColor,
            fontSize = titleSize,
            fontWeight = FontWeight.Bold,
            style = LocalTextStyle.current.copy(platformStyle = PlatformTextStyle(includeFontPadding = false)),
        )
        if (menuIcon != null) {
            button(Modifier.size(40.dp).align(Alignment.CenterEnd), onMenu) {
                Image(
                    painter = painterResource(menuIcon),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    colorFilter = ColorFilter.tint(contentColor),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
