package com.robining.games.sportui.picker

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.sportui.R
import com.robining.games.sportui.glass.SportGlassWindow
import com.robining.games.sportui.theme.LocalSportHazeState
import com.robining.games.sportui.theme.LocalSportPalette
import dev.chrisbanes.haze.HazeState
import kotlin.math.abs

data class SportWheelColumn(
    val id: String,
    val items: List<String>,
    val initialIndex: Int = 0,
    val weight: Float = 1f,
)

/**
 * Multi-column snapping wheel picker presented in a frosted-glass bottom sheet
 * with real Android 12+ cross-window backdrop blur.
 */
@Composable
fun SportWheelPickerSheet(
    columns: List<SportWheelColumn>,
    onDismiss: () -> Unit,
    onConfirm: (List<Int>) -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    cancelLabel: String = stringResource(R.string.sportui_cancel),
    confirmLabel: String = stringResource(R.string.sportui_done),
    hazeState: HazeState? = LocalSportHazeState.current,
    onSelectionChanged: ((columnIndex: Int, itemIndex: Int) -> Unit)? = null,
) {
    val palette = LocalSportPalette.current
    val selectedIndexes = remember(columns.size) {
        mutableStateListOf<Int>().apply {
            columns.forEach { col ->
                add(col.initialIndex.coerceIn(0, (col.items.size - 1).coerceAtLeast(0)))
            }
        }
    }

    SportGlassWindow(bottom = true, onDismissRequest = onDismiss, hazeState = hazeState) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(top = 10.dp, bottom = 24.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(palette.onSurface.copy(alpha = 0.25f)),
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(onClick = onDismiss) {
                    Text(cancelLabel, color = palette.onSurfaceSecondary, fontSize = 15.sp)
                }
                if (!title.isNullOrBlank()) {
                    Text(title, color = palette.onSurface, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(palette.accent)
                        .clickable {
                            onConfirm(selectedIndexes.toList())
                            onDismiss()
                        }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(confirmLabel, color = palette.onAccent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(Modifier.height(10.dp))
            SportWheelBody(
                columns = columns,
                onColumnSelected = { colIdx, itemIdx ->
                    if (colIdx in selectedIndexes.indices) selectedIndexes[colIdx] = itemIdx
                    onSelectionChanged?.invoke(colIdx, itemIdx)
                },
            )
        }
    }
}

/**
 * Centered liquid-glass popup variant of the multi-column wheel picker with real backdrop blur.
 */
@Composable
fun SportWheelPickerPopup(
    columns: List<SportWheelColumn>,
    onDismiss: () -> Unit,
    onConfirm: (List<Int>) -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    cancelLabel: String = stringResource(R.string.sportui_cancel),
    confirmLabel: String = stringResource(R.string.sportui_done),
    hazeState: HazeState? = LocalSportHazeState.current,
) {
    val palette = LocalSportPalette.current
    val selectedIndexes = remember(columns.size) {
        mutableStateListOf<Int>().apply {
            columns.forEach { col ->
                add(col.initialIndex.coerceIn(0, (col.items.size - 1).coerceAtLeast(0)))
            }
        }
    }
    SportGlassWindow(bottom = false, onDismissRequest = onDismiss, hazeState = hazeState) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(20.dp),
        ) {
            if (!title.isNullOrBlank()) {
                Text(
                    text = title,
                    color = palette.onSurface,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
            }
            SportWheelBody(
                columns = columns,
                onColumnSelected = { colIdx, itemIdx ->
                    if (colIdx in selectedIndexes.indices) selectedIndexes[colIdx] = itemIdx
                },
            )
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.onSurface.copy(alpha = 0.10f)),
                ) {
                    Text(cancelLabel, color = palette.onSurface, fontSize = 15.sp)
                }
                Button(
                    onClick = {
                        onConfirm(selectedIndexes.toList())
                        onDismiss()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                ) {
                    Text(confirmLabel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/**
 * Year / Month / Day wheel picker sheet with automatic leap-year & month-day count clamping.
 */
@Composable
fun SportDateWheelPickerSheet(
    initialYear: Int,
    initialMonth: Int,
    initialDay: Int,
    onDismiss: () -> Unit,
    onConfirm: (year: Int, month: Int, day: Int) -> Unit,
    modifier: Modifier = Modifier,
    minYear: Int = 1940,
    maxYear: Int = 2035,
    title: String = stringResource(R.string.sportui_picker_date_title),
    yearSuffix: String = stringResource(R.string.sportui_picker_year_suffix),
    monthSuffix: String = stringResource(R.string.sportui_picker_month_suffix),
    daySuffix: String = stringResource(R.string.sportui_picker_day_suffix),
    cancelLabel: String = stringResource(R.string.sportui_cancel),
    confirmLabel: String = stringResource(R.string.sportui_done),
) {
    val safeMinYear = minYear.coerceAtMost(maxYear)
    val safeMaxYear = maxYear.coerceAtLeast(minYear)
    val years = remember(safeMinYear, safeMaxYear) { (safeMinYear..safeMaxYear).toList() }
    val months = remember { (1..12).toList() }

    var selectedYear by remember { mutableIntStateOf(initialYear.coerceIn(safeMinYear, safeMaxYear)) }
    var selectedMonth by remember { mutableIntStateOf(initialMonth.coerceIn(1, 12)) }
    var selectedDay by remember {
        mutableIntStateOf(initialDay.coerceIn(1, daysInMonth(selectedYear, selectedMonth)))
    }

    val maxDays = daysInMonth(selectedYear, selectedMonth)
    val days = remember(maxDays) { (1..maxDays).toList() }

    val columns = remember(years, months, days, yearSuffix, monthSuffix, daySuffix) {
        listOf(
            SportWheelColumn(
                id = "year",
                items = years.map { "$it$yearSuffix" },
                initialIndex = (selectedYear - safeMinYear).coerceIn(0, years.lastIndex),
                weight = 1.2f,
            ),
            SportWheelColumn(
                id = "month",
                items = months.map { "$it$monthSuffix" },
                initialIndex = (selectedMonth - 1).coerceIn(0, months.lastIndex),
                weight = 1f,
            ),
            SportWheelColumn(
                id = "day",
                items = days.map { "$it$daySuffix" },
                initialIndex = (selectedDay - 1).coerceIn(0, days.lastIndex),
                weight = 1f,
            ),
        )
    }

    SportWheelPickerSheet(
        columns = columns,
        title = title,
        cancelLabel = cancelLabel,
        confirmLabel = confirmLabel,
        modifier = modifier,
        onDismiss = onDismiss,
        onSelectionChanged = { colIdx, itemIdx ->
            when (colIdx) {
                0 -> selectedYear = years.getOrElse(itemIdx) { selectedYear }
                1 -> selectedMonth = months.getOrElse(itemIdx) { selectedMonth }
                2 -> selectedDay = days.getOrElse(itemIdx) { selectedDay }
            }
            val clampedMax = daysInMonth(selectedYear, selectedMonth)
            if (selectedDay > clampedMax) selectedDay = clampedMax
        },
        onConfirm = { indices ->
            val y = years.getOrElse(indices.getOrElse(0) { 0 }) { selectedYear }
            val m = months.getOrElse(indices.getOrElse(1) { 0 }) { selectedMonth }
            val d = (indices.getOrElse(2) { 0 } + 1).coerceIn(1, daysInMonth(y, m))
            onConfirm(y, m, d)
        },
    )
}

/**
 * Single-column age wheel picker sheet with configurable min/max range and unit suffix.
 */
@Composable
fun SportAgePickerSheet(
    initialAge: Int,
    onDismiss: () -> Unit,
    onConfirm: (age: Int) -> Unit,
    modifier: Modifier = Modifier,
    minAge: Int = 10,
    maxAge: Int = 100,
    title: String = stringResource(R.string.sportui_picker_age_title),
    unitSuffix: String = stringResource(R.string.sportui_picker_age_suffix),
    cancelLabel: String = stringResource(R.string.sportui_cancel),
    confirmLabel: String = stringResource(R.string.sportui_done),
) {
    val safeMin = minAge.coerceAtMost(maxAge)
    val safeMax = maxAge.coerceAtLeast(minAge)
    val ages = remember(safeMin, safeMax) { (safeMin..safeMax).toList() }
    val initialIdx = (initialAge.coerceIn(safeMin, safeMax) - safeMin).coerceIn(0, ages.lastIndex)

    SportWheelPickerSheet(
        columns = listOf(
            SportWheelColumn(
                id = "age",
                items = ages.map { "$it$unitSuffix" },
                initialIndex = initialIdx,
            ),
        ),
        title = title,
        cancelLabel = cancelLabel,
        confirmLabel = confirmLabel,
        modifier = modifier,
        onDismiss = onDismiss,
        onConfirm = { indices ->
            val age = ages.getOrElse(indices.firstOrNull() ?: initialIdx) { initialAge }
            onConfirm(age)
        },
    )
}

internal fun daysInMonth(year: Int, month: Int): Int = when (month) {
    1, 3, 5, 7, 8, 10, 12 -> 31
    4, 6, 9, 11 -> 30
    2 -> if ((year % 4 == 0 && year % 100 != 0) || year % 400 == 0) 29 else 28
    else -> 30
}

@Composable
private fun SportWheelBody(
    columns: List<SportWheelColumn>,
    onColumnSelected: (columnIndex: Int, itemIndex: Int) -> Unit,
) {
    val palette = LocalSportPalette.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp)
            .padding(horizontal = 8.dp),
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(palette.onSurface.copy(alpha = if (palette.isLight) 0.08f else 0.14f)),
        )
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            columns.forEachIndexed { colIdx, column ->
                SportWheelColumnView(
                    column = column,
                    modifier = Modifier.weight(column.weight),
                    onSelected = { itemIdx -> onColumnSelected(colIdx, itemIdx) },
                )
            }
        }
    }
}

@Composable
private fun SportWheelColumnView(
    column: SportWheelColumn,
    modifier: Modifier,
    onSelected: (Int) -> Unit,
) {
    val palette = LocalSportPalette.current
    val itemHeight = 44.dp
    val safeInitial = column.initialIndex.coerceIn(0, (column.items.size - 1).coerceAtLeast(0))
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = safeInitial)
    val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState)

    val selectedIndex by remember(column.items.size) {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val visible = layoutInfo.visibleItemsInfo
            if (visible.isEmpty()) {
                safeInitial
            } else {
                val center = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2
                visible.minByOrNull { abs((it.offset + it.size / 2) - center) }?.index ?: safeInitial
            }
        }
    }

    LaunchedEffect(selectedIndex, column.items.size) {
        onSelected(selectedIndex.coerceIn(0, (column.items.size - 1).coerceAtLeast(0)))
    }

    LazyColumn(
        modifier = modifier.height(220.dp),
        state = listState,
        flingBehavior = flingBehavior,
        contentPadding = PaddingValues(vertical = 88.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(count = column.items.size, key = { "${column.id}_$it" }) { index ->
            val isSelected = index == selectedIndex
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(itemHeight),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = column.items[index],
                    color = if (isSelected) palette.onSurface else palette.onSurfaceSecondary.copy(alpha = 0.65f),
                    fontSize = if (isSelected) 19.sp else 15.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
