package com.yunshu.time.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.yunshu.time.R
import com.yunshu.time.YunshuTimeApp
import com.yunshu.time.data.model.AppConfig
import com.yunshu.time.ui.theme.AppShapes
import kotlinx.coroutines.launch

val LocalAppConfig = staticCompositionLocalOf { AppConfig() }

/** 在所有 Activity 共同的主题入口提供配置，弹窗和子页面自然读取同一份状态。 */
@Composable
fun AppConfigProvider(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val repository = remember(context.applicationContext) {
        (context.applicationContext as? YunshuTimeApp)?.appConfigRepository
    }
    if (repository == null) {
        content()
        return
    }
    val config by repository.config.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    LifecycleEventEffect(Lifecycle.Event.ON_START) { scope.launch { repository.refresh() } }
    CompositionLocalProvider(LocalAppConfig provides config, content = content)
}

@Composable
fun AppLogo(modifier: Modifier = Modifier) {
    val fallback = painterResource(R.drawable.ic_launcher_foreground)
    Box(modifier.clip(AppShapes.card).background(colorResource(R.color.ic_launcher_background))) {
        AsyncImage(
            model = LocalAppConfig.current.logo.ifBlank { null },
            contentDescription = null,
            placeholder = fallback,
            fallback = fallback,
            error = fallback,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )
    }
}
