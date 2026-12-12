package com.robining.games.sportui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

/** Supply items in display order. Native IDs remain stable for navigation and accessibility. */
data class SportTabItem(val nativeIndex: Int, val label: String, val icon: Int)

data class SportTabBarStyle(
    val selectedColor: Color,
    val contentColor: Color,
    val selection: Color,
    val iconSize: Dp,
    val labelSize: TextUnit,
    val gap: Dp,
    val selectedWeight: FontWeight = FontWeight.SemiBold,
    val weight: FontWeight = FontWeight.Normal,
    val labelStyle: TextStyle? = null,
    val compactSelection: Boolean = false,
    val selectionBorder: Color? = null,
    val minLabelSize: TextUnit? = null,
    val ripple: Boolean = false,
)

/** The caller owns the glass surface, insets, selection and product side effects. */
@Composable
fun SportTabBar(
    items: List<SportTabItem>,
    selectedTab: Int,
    style: SportTabBarStyle,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            key(item.nativeIndex) {
                val selected = selectedTab == item.nativeIndex
                val color = if (selected) style.selectedColor else style.contentColor
                val click = { onSelect(item.nativeIndex) }
                val target = Modifier.weight(1f).fillMaxHeight()
                Box(
                    modifier = if (style.ripple) {
                        target.clip(RoundedCornerShape(50)).selectable(selected, role = Role.Tab, onClick = click)
                    } else {
                        target.selectable(
                            selected = selected,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Tab,
                            onClick = click,
                        )
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    val shape = RoundedCornerShape(50)
                    val highlight = if (selected) {
                        val fill = Modifier.background(style.selection, shape)
                        if (style.selectionBorder != null) fill.border(.8.dp, style.selectionBorder, shape) else fill
                    } else Modifier
                    val content = if (style.compactSelection) {
                        highlight.padding(horizontal = if (selected) 14.dp else 10.dp, vertical = 6.dp)
                    } else {
                        highlight.fillMaxSize()
                    }
                    Column(
                        modifier = content,
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(style.gap, Alignment.CenterVertically),
                    ) {
                        Icon(painterResource(item.icon), null, Modifier.size(style.iconSize), tint = color)
                        BasicText(
                            text = item.label,
                            style = (style.labelStyle ?: LocalTextStyle.current).copy(
                                color = color,
                                fontSize = style.labelSize,
                                fontWeight = if (selected) style.selectedWeight else style.weight,
                                textAlign = TextAlign.Center,
                            ),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            autoSize = style.minLabelSize?.let {
                                TextAutoSize.StepBased(minFontSize = it, maxFontSize = style.labelSize, stepSize = .5.sp)
                            },
                        )
                    }
                }
            }
        }
    }
}
