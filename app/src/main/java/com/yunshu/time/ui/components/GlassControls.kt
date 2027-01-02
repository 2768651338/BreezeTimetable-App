@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.yunshu.time.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.innerShadow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yunshu.time.ui.theme.LocalGlassBackdrop
import com.yunshu.time.ui.theme.LocalGlassContentBackdrop
import com.yunshu.time.ui.theme.LocalPerformanceMode
import com.yunshu.time.ui.theme.AppShapes
import com.yunshu.time.ui.theme.liquidGlass
import com.yunshu.time.ui.theme.nexioSurface

/** 保留系统抽屉的返回、拖动、焦点与键盘行为；仅导出材质层，避免玻璃递归采样。 */
@Composable
fun GlassBottomSheet(onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    // ModalBottomSheet 运行在独立窗口：先在其外部取得页面底衬，再显式传给窗口内的面板与控件。
    val pageBackdrop = LocalGlassBackdrop.current
    val pageContentBackdrop = LocalGlassContentBackdrop.current
    val sheetModifier = Modifier.fillMaxWidth().liquidGlass(
        shape = AppShapes.bottomSheet,
        tint = colors.surface.copy(alpha = 0.56f),
        blurRadius = 28.dp,
        refractionHeight = 20.dp
    // 先绘制满幅材质，再为内容留安全区；底部不露出透明空带。
    )
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = Modifier.fillMaxWidth(),
        sheetMaxWidth = Dp.Unspecified,
        shape = AppShapes.bottomSheet,
        containerColor = Color.Transparent,
        contentColor = colors.onSurface,
        tonalElevation = 0.dp,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0) },
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        scrimColor = Color(0xFF101C30).copy(alpha = 0.32f)
    ) {
        CompositionLocalProvider(
            LocalGlassBackdrop provides pageBackdrop,
            LocalGlassContentBackdrop provides pageContentBackdrop
        ) {
            Column(sheetModifier.windowInsetsPadding(WindowInsets.safeDrawing)) {
                Box(
                    Modifier.align(Alignment.CenterHorizontally)
                        .clickable(role = Role.Button, onClick = onDismissRequest)
                        .semantics { dismiss { onDismissRequest(); true } }
                ) {
                    androidx.compose.material3.BottomSheetDefaults.DragHandle(
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                    )
                }
                content()
            }
        }
    }
}

@Composable
fun GlassAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    wide: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    // Dialog 同样是独立窗口：在进入窗口前捕获页面底衬，窗口内的弹层、输入框与按钮继续使用同一采样源。
    val pageBackdrop = LocalGlassBackdrop.current
    val pageContentBackdrop = LocalGlassContentBackdrop.current
    val surfaceModifier = Modifier.liquidGlass(
        shape = AppShapes.sheet,
        tint = colors.surface.copy(alpha = 0.64f),
        blurRadius = 28.dp,
        refractionHeight = 20.dp
    )
    Dialog(onDismissRequest = onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = !wide)) {
        CompositionLocalProvider(
            LocalGlassBackdrop provides pageBackdrop,
            LocalGlassContentBackdrop provides pageContentBackdrop
        ) {
            Column(
                modifier.widthIn(max = 560.dp).then(if (wide) Modifier.padding(horizontal = 16.dp) else Modifier).fillMaxWidth()
                    .then(surfaceModifier).padding(if (wide) 8.dp else 22.dp)
            ) {
                CompositionLocalProvider(
                    LocalContentColor provides colors.onSurface
                ) {
                    if (title != null) {
                        androidx.compose.material3.ProvideTextStyle(MaterialTheme.typography.titleLarge) { title() }
                    }
                    if (text != null) {
                        Box(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 18.dp)) {
                            androidx.compose.material3.ProvideTextStyle(MaterialTheme.typography.bodyMedium) { text() }
                        }
                    }
                    androidx.compose.foundation.layout.FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        dismissButton?.invoke()
                        confirmButton()
                    }
                }
            }
        }
    }
}

@Composable
internal fun Modifier.glassPress(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    // 统一下沉倍率 0.94 与欠阻尼弹簧（0.8 / 600），松开时有轻微回弹。
    val scale by animateFloatAsState(
        if (pressed) 0.94f else 1f,
        spring(dampingRatio = 0.8f, stiffness = 600f),
        label = "nexioSink"
    )
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

@Composable
fun GlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = AppShapes.pill,
    tint: Color? = null,
    content: @Composable RowScope.() -> Unit
) {
    GlassAction(onClick, modifier, enabled, shape, filled = true, tint = tint, content = content)
}

@Composable
fun GlassOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = AppShapes.pill,
    tint: Color? = null,
    content: @Composable RowScope.() -> Unit
) {
    GlassAction(onClick, modifier, enabled, shape, filled = false, tint = tint, content = content)
}

@Composable
private fun GlassAction(
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    shape: Shape,
    filled: Boolean,
    tint: Color? = null,
    content: @Composable RowScope.() -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    // 主操作是着色液态玻璃，次操作是中性玻璃；自绘可点击容器以移除 Material 水波纹，
    // 取 LocalIndication（按压高光）+ 下沉弹簧；禁用态退回低对比实色并保留无障碍语义。
    val resolved = tint ?: colors.primary
    val container = when {
        !enabled -> colors.onSurface.copy(alpha = 0.10f)
        filled -> resolved
        tint != null -> resolved
        else -> colors.secondaryContainer
    }
    val contentColor = when {
        filled || tint != null -> if (resolved.luminance() > 0.5f) Color(0xFF131313) else Color.White
        else -> colors.onSurface
    }
    val disabledContent = colors.onSurface.copy(alpha = 0.38f)
    Box(
        modifier.minimumInteractiveComponentSize()
            .glassPress(source)
            .then(
                if (!enabled) {
                    Modifier.clip(shape).background(container)
                } else {
                    val buttonTint = when {
                        filled -> tint ?: colors.primary
                        tint != null -> resolved
                        else -> Color.Unspecified
                    }
                    Modifier.nexioSurface(shape, tint = buttonTint, elevation = 2.dp)
                }
            )
            .clickable(
                interactionSource = source,
                indication = LocalIndication.current,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides if (enabled) contentColor else disabledContent) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge) {
                Row(
                    modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                        .padding(PaddingValues(horizontal = 18.dp, vertical = 10.dp)),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                    content = content
                )
            }
        }
    }
}

@Composable
fun GlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    singleLine: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default
) {
    val colors = MaterialTheme.colorScheme
    val simple = LocalPerformanceMode.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val focus by animateFloatAsState(
        if (enabled && focused) 1f else 0f,
        spring(dampingRatio = 1f, stiffness = 650f), label = "glassInputFocus"
    )
    val focusColor = if (isError) colors.error else colors.primary
    // 阴影不参与测量；预留外晕空间，避免滚动容器或相邻表面裁切键盘焦点。
    val outer = if (simple) Modifier else Modifier.dropShadow(
        AppShapes.cardSmall,
        Shadow(radius = 5.dp + 3.dp * focus, spread = 1.dp,
            color = focusColor.copy(alpha = 0.06f + 0.20f * focus))
    )
    // 正常模式是薄液态玻璃；性能模式退回不透明实色，并与同色系的弹层/抽屉保持可辨的明度差。
    val fieldSurface = if (simple) {
        Modifier.clip(AppShapes.cardSmall).background(colors.surfaceVariant)
    } else {
        Modifier.nexioSurface(
            shape = AppShapes.cardSmall,
            tint = colors.surface.copy(alpha = 0.36f),
            elevation = 1.dp,
            rimAlpha = 0.55f
        )
    }
    val ringColor = focusColor.copy(alpha = (if (isError) 0.24f else 0.12f) + 0.30f * focus)
    // 辅助文字在材质区域外绘制，错误提示不会被圆角裁掉。
    Column(modifier.padding(vertical = 6.dp)) {
        androidx.compose.material3.OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().then(outer).then(fieldSurface).then(if (simple) Modifier else Modifier.innerShadow(
                AppShapes.cardSmall,
                Shadow(radius = 4.dp + 2.dp * focus, spread = 1.dp,
                    offset = DpOffset(0.dp, 1.dp),
                    color = ringColor)
            )),
            enabled = enabled,
            label = label,
            isError = isError,
            singleLine = singleLine,
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            interactionSource = source,
            shape = AppShapes.cardSmall,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = if (simple) colors.primary.copy(alpha = 0.08f) else Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                errorContainerColor = Color.Transparent,
                focusedBorderColor = if (simple) focusColor else Color.Transparent,
                unfocusedBorderColor = Color.Transparent,
                disabledBorderColor = Color.Transparent,
                errorBorderColor = if (simple) colors.error else Color.Transparent
            )
        )
        if (supportingText != null) {
            CompositionLocalProvider(LocalContentColor provides if (isError) colors.error else colors.onSurfaceVariant) {
                Box(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) { supportingText() }
            }
        }
    }
}

@Composable
fun GlassSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?) {
    if (LocalPerformanceMode.current) {
        androidx.compose.material3.Switch(
            checked = checked, onCheckedChange = onCheckedChange,
            colors = androidx.compose.material3.SwitchDefaults.colors(
                checkedBorderColor = Color.Transparent, uncheckedBorderColor = Color.Transparent
            )
        )
        return
    }
    val colors = MaterialTheme.colorScheme
    val thumbOffset by animateDpAsState(if (checked) 24.dp else 4.dp, spring(dampingRatio = 1f, stiffness = 650f), label = "glassSwitch")
    Box(
        Modifier.size(width = 56.dp, height = 48.dp).then(
            if (onCheckedChange != null) Modifier.toggleable(checked, role = Role.Switch, onValueChange = onCheckedChange)
            else Modifier
        ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(width = 56.dp, height = 32.dp).liquidGlass(
                AppShapes.pill,
                if (checked) colors.primary.copy(alpha = 0.94f)
                else colors.onSurface.copy(alpha = 0.10f),
                blurRadius = 8.dp,
                refractionHeight = 8.dp
            )
        ) {
            Box(Modifier.align(Alignment.CenterStart).offset { IntOffset(thumbOffset.roundToPx(), 0) }.size(28.dp).liquidGlass(
                CircleShape, Color.White.copy(alpha = 0.68f), blurRadius = 3.dp, refractionHeight = 8.dp
            ))
        }
    }
}
