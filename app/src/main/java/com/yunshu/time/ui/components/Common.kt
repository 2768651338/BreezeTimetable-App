package com.yunshu.time.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalTextStyle
import com.yunshu.time.ui.components.GlassSwitch as Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.haooz.softglass.backdrop.GlassBackdrop
import com.yunshu.time.ui.theme.AppIcons
import com.yunshu.time.ui.theme.AppShapes
import com.yunshu.time.ui.theme.GlassColors
import com.yunshu.time.ui.theme.liquidGlass
import com.yunshu.time.ui.theme.LocalGlassDark
import com.yunshu.time.ui.theme.LocalUiStyle
import com.yunshu.time.ui.theme.nexioSurface
import com.yunshu.time.data.datastore.AppUiStyle

/** 仅设置页面启用简洁表面，其它调用位置保持各自的样式。 */
val LocalPlainSettings = staticCompositionLocalOf { false }

@Composable
private fun Modifier.settingsSurface(): Modifier =
    // Nexio：设置条目是采样极光底衬的液态玻璃卡片，配极轻投影。
    if (LocalUiStyle.current == AppUiStyle.NEXIO) nexioSurface(AppShapes.cardSmall, elevation = 1.dp)
    else if (LocalPlainSettings.current) clip(AppShapes.cardSmall).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.025f))
    else liquidGlass(shape = AppShapes.cardSmall)

@Composable
private fun settingsWeight(weight: FontWeight): FontWeight =
    if (LocalPlainSettings.current && LocalGlassDark.current) FontWeight(weight.weight - 40) else weight

/**
 * 胶囊分段控件：共享玻璃透镜在选项间连续流动。
 *
 * [icons] 与 [options] 一一对应；元素为空的项只显示文字。图标默认 16dp，
 * 由控件内部跟随选中态换成白色，调用方不需要关心反色。
 */
@Composable
fun GlassSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    showPressFeedback: Boolean = true,
    icons: List<ImageVector?> = emptyList(),
    backdrop: GlassBackdrop? = null
) {
    LiquidSegmentedControl(options, selectedIndex, onSelect, modifier, showPressFeedback, icons, backdrop)
}

/**
 * 设置行图标块的墨色。浅色用 primary；深色单独提亮到 #7FA8EA，
 * 因为 primaryDark 在 14% 透明底上只有 3.3:1，19dp 的图标看着发闷。
 */
@Composable
private fun settingsIconTint(): Color =
    if (LocalUiStyle.current == AppUiStyle.NEXIO) MaterialTheme.colorScheme.primary
    else if (LocalGlassDark.current) GlassColors.iconTintDark else GlassColors.iconTintLight

/** 设置行：图标 + 标题 + 副标题 + 右侧内容。 */
@Composable
fun SettingEntry(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    SettingEntryContent(icon, title, subtitle = subtitle, trailing = trailing, onClick = onClick)
}

@Composable
private fun SettingEntryContent(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    val nexio = LocalUiStyle.current == AppUiStyle.NEXIO
    val pressSource = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            // Nexio：整张设置卡按压下沉并以欠阻尼弹簧回弹，叠层高光由 LocalIndication 提供。
            // 缩放必须位于圆角裁剪之外：若先裁剪再缩放，缩小后的按压色块会露出方形四角。
            .then(if (nexio) Modifier.glassPress(pressSource) else Modifier)
            .settingsSurface()
            .clickable(
                interactionSource = pressSource,
                indication = LocalIndication.current,
                enabled = onClick != null
            ) { onClick?.invoke() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .background(settingsIconTint().copy(alpha = 0.14f), AppShapes.chip),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = title, tint = settingsIconTint(), modifier = Modifier.size(19.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = settingsWeight(FontWeight.Medium), color = MaterialTheme.colorScheme.onSurface)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, fontSize = 11.sp, fontWeight = if (LocalPlainSettings.current) settingsWeight(FontWeight.Normal) else null,
                    style = if (LocalPlainSettings.current) LocalTextStyle.current.copy(lineBreak = LineBreak.Paragraph) else LocalTextStyle.current,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        trailing?.invoke()
    }
}

/** 开关设置行。 */
@Composable
fun ToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    SettingEntryContent(
        icon = icon,
        title = title,
        subtitle = subtitle,
        trailing = {
            Switch(checked = checked, onCheckedChange = null)
        },
        onClick = { onChange(!checked) },
        modifier = Modifier.semantics(mergeDescendants = true) {
            role = Role.Switch
            toggleableState = ToggleableState(checked)
        }
    )
}

/** 区块标题。 */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        fontSize = 12.sp,
        fontWeight = settingsWeight(FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 6.dp, top = 14.dp, bottom = 6.dp)
    )
}

/** 带左右箭头的数值步进。 */
@Composable
fun StepperRow(
    label: String,
    value: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .settingsSurface()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 14.sp, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
        IconButton(onClick = onMinus) {
            Icon(AppIcons.chevronLeft, contentDescription = "减少", tint = MaterialTheme.colorScheme.primary)
        }
        Text(value, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
        IconButton(onClick = onPlus) {
            Icon(AppIcons.chevronRight, contentDescription = "增加", tint = MaterialTheme.colorScheme.primary)
        }
    }
}
