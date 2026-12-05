@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.yunshu.time.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.innerShadow
import androidx.compose.ui.graphics.shadow.Shadow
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
import com.yunshu.time.ui.theme.rememberGlassLayerBackdrop
import com.yunshu.time.ui.theme.LocalPerformanceMode
import com.yunshu.time.ui.theme.AppShapes
import com.yunshu.time.ui.theme.LocalGlassBackdrop
import com.yunshu.time.ui.theme.LocalGlassBackdropWindow
import com.yunshu.time.ui.theme.liquidGlass
import com.yunshu.time.ui.theme.glassSelectionTint

/** 保留系统抽屉的返回、拖动、焦点与键盘行为；仅导出材质层，避免玻璃递归采样。 */
@Composable
fun GlassBottomSheet(onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val surfaceBackdrop = rememberGlassLayerBackdrop()
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = Modifier.fillMaxWidth(),
        sheetMaxWidth = Dp.Unspecified,
        shape = AppShapes.bottomSheet,
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0) },
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        scrimColor = Color(0xFF101C30).copy(alpha = 0.32f)
    ) {
        Column(
            Modifier.fillMaxWidth().liquidGlass(
                shape = AppShapes.bottomSheet,
                tint = MaterialTheme.colorScheme.surface.copy(alpha = 0.68f),
                blurRadius = 28.dp,
                refractionHeight = 20.dp,
                exportedBackdrop = surfaceBackdrop
            // 先绘制满幅材质，再为内容留安全区；底部不露出透明空带。
            ).windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            CompositionLocalProvider(LocalGlassBackdrop provides surfaceBackdrop, LocalGlassBackdropWindow provides LocalView.current) {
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
    val surfaceBackdrop = rememberGlassLayerBackdrop()
    Dialog(onDismissRequest = onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = !wide)) {
        Column(
            modifier.widthIn(max = 560.dp).then(if (wide) Modifier.padding(horizontal = 16.dp) else Modifier).fillMaxWidth().liquidGlass(
                shape = AppShapes.sheet,
                tint = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                blurRadius = 28.dp,
                refractionHeight = 20.dp,
                exportedBackdrop = surfaceBackdrop
            ).padding(if (wide) 8.dp else 22.dp)
        ) {
            CompositionLocalProvider(
                LocalGlassBackdrop provides surfaceBackdrop,
                LocalGlassBackdropWindow provides LocalView.current,
                LocalContentColor provides MaterialTheme.colorScheme.onSurface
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

@Composable
private fun Modifier.glassPress(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, spring(dampingRatio = 1f, stiffness = 650f), label = "glassPress")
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
    if (LocalPerformanceMode.current) {
        if (filled) {
            androidx.compose.material3.Button(
                onClick = onClick, modifier = modifier, enabled = enabled, shape = shape,
                elevation = null, content = content
            )
        } else {
            androidx.compose.material3.Button(
                onClick = onClick, modifier = modifier, enabled = enabled, shape = shape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.primary
                ),
                elevation = null, content = content
            )
        }
        return
    }
    val source = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    // tint 允许调用方覆盖玻璃底色（默认沿用主题选中色），用于个别页面的品牌强调。
    val surfaceTint = if (!enabled) colors.onSurface.copy(alpha = 0.06f)
        else if (filled) (tint ?: glassSelectionTint())
        else colors.surface.copy(alpha = 0.25f)
    androidx.compose.material3.Button(
        onClick = onClick,
        modifier = modifier.glassPress(source).liquidGlass(shape, surfaceTint, blurRadius = 12.dp),
        enabled = enabled,
        shape = shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            contentColor = if (filled) colors.onPrimary else colors.primary,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = colors.onSurface.copy(alpha = 0.38f)
        ),
        elevation = null,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
        interactionSource = source,
        content = content
    )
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
            color = focusColor.copy(alpha = 0.04f + 0.18f * focus))
    )
    // 辅助文字在材质区域外绘制，错误提示不会被圆角裁掉。
    Column(modifier.padding(vertical = 6.dp)) {
        androidx.compose.material3.OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().then(outer).liquidGlass(
                AppShapes.cardSmall,
                colors.surface.copy(alpha = 0.32f),
                blurRadius = 10.dp,
                refractionHeight = 7.dp
            ).then(if (simple) Modifier else Modifier.innerShadow(
                AppShapes.cardSmall,
                Shadow(radius = 4.dp + 2.dp * focus, spread = 1.dp,
                    offset = DpOffset(0.dp, 1.dp),
                    color = focusColor.copy(alpha = 0.05f + 0.22f * focus))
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
                errorContainerColor = colors.error.copy(alpha = 0.05f),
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
    val trackBackdrop = rememberGlassLayerBackdrop()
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
                if (checked) colors.primary.copy(alpha = 0.76f) else colors.onSurface.copy(alpha = 0.10f),
                blurRadius = 8.dp,
                refractionHeight = 8.dp,
                exportedBackdrop = trackBackdrop
            )
        ) {
            CompositionLocalProvider(LocalGlassBackdrop provides trackBackdrop) {
                Box(Modifier.align(Alignment.CenterStart).offset { IntOffset(thumbOffset.roundToPx(), 0) }.size(28.dp).liquidGlass(
                    CircleShape, Color.White.copy(alpha = 0.68f), blurRadius = 3.dp, refractionHeight = 8.dp
                ))
            }
        }
    }
}
