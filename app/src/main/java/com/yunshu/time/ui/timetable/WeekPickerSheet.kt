package com.yunshu.time.ui.timetable

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import com.yunshu.time.ui.components.GlassBottomSheet as ModalBottomSheet
import com.yunshu.time.ui.components.GlassSlider as Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yunshu.time.ui.theme.AppShapes
import com.yunshu.time.ui.theme.liquidGlass
import com.yunshu.time.ui.theme.glassSelectionTint
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/** 周数选择：滑块跟手 scrubbing + 数字网格快选。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeekPickerSheet(
    currentWeek: Int,
    currentTermWeek: Int,
    maxWeek: Int,
    weekDates: List<LocalDate>,
    preTerm: Boolean,
    postTerm: Boolean,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    var scrub by remember { mutableIntStateOf(currentWeek) }
    var sliderValue by remember { mutableFloatStateOf(currentWeek.toFloat()) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                "第 $scrub 周",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            if (preTerm) {
                Text("未开学 · 开学日期尚未到来", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.align(Alignment.CenterHorizontally))
            } else if (postTerm) {
                Text("本学期课程已结束", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.align(Alignment.CenterHorizontally))
            } else if (scrub == currentTermWeek) {
                Text("本周", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.align(Alignment.CenterHorizontally))
            }
            weekDates.firstOrNull()?.let { start ->
                Text(
                    "${start.format(DateTimeFormatter.ofPattern("M月d日"))} - ${start.plusDays(6).format(DateTimeFormatter.ofPattern("M月d日"))}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 2.dp)
                )
            }
            Slider(
                value = sliderValue,
                onValueChange = {
                    sliderValue = it
                    scrub = it.roundToInt().coerceIn(1, maxWeek)
                },
                onValueChangeFinished = { onSelect(scrub) },
                valueRange = 1f..maxOf(2, maxWeek).toFloat(),
                enabled = maxWeek > 1,
                steps = (maxWeek - 2).coerceAtLeast(0),
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp).semantics { contentDescription = "选择周次" }
            )
            Spacer(modifier = Modifier.height(8.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(6),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.height(((maxWeek / 6 + 1) * 46).dp.coerceAtMost(260.dp))
            ) {
                items((1..maxWeek).toList()) { w ->
                    val active = w == scrub
                    val isTermWeek = w == currentTermWeek
                    Box(
                        modifier = Modifier
                            .height(38.dp)
                            .liquidGlass(
                                shape = AppShapes.chip,
                                tint =
                                when {
                                    active -> glassSelectionTint()
                                    isTermWeek -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                    else -> MaterialTheme.colorScheme.surface.copy(alpha = 0.25f)
                                },
                                blurRadius = 8.dp,
                                refractionHeight = 6.dp
                            )
                            .clickable { onSelect(w) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "$w",
                            fontSize = 13.sp,
                            fontWeight = if (active || isTermWeek) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) androidx.compose.ui.graphics.Color.White else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}
