package com.yunshu.time.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yunshu.time.BuildConfig
import com.yunshu.time.R
import com.yunshu.time.ui.components.SettingEntry
import com.yunshu.time.ui.theme.AppShapes
import com.yunshu.time.ui.theme.LocalGlassDark

@Composable
internal fun AboutPage() {
    val context = LocalContext.current
    val appName = stringResource(R.string.app_name)
    val version = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
    val dark = LocalGlassDark.current
    val normalWeight = FontWeight(if (dark) 360 else 400)

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(96.dp).clip(AppShapes.card)
                .background(colorResource(R.color.ic_launcher_background))
        ) {
            Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.fillMaxSize())
        }
        Text(
            appName,
            modifier = Modifier.fillMaxWidth().padding(top = 18.dp).semantics { heading() },
            textAlign = TextAlign.Center,
            fontSize = 24.sp,
            fontWeight = FontWeight(if (dark) 660 else 700),
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            "课程与考试安排助手",
            modifier = Modifier.padding(top = 6.dp),
            fontSize = 13.sp,
            fontWeight = normalWeight,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    SettingEntry(Icons.Rounded.ContentCopy, "版本信息", "$version · 点按复制") {
        val copied = runCatching {
            val clipboard = checkNotNull(context.getSystemService(ClipboardManager::class.java))
            clipboard.setPrimaryClip(ClipData.newPlainText("版本信息", "$appName $version"))
        }.isSuccess
        Toast.makeText(context, if (copied) "已复制版本信息" else "复制失败，请重试", Toast.LENGTH_SHORT).show()
    }

    Spacer(Modifier.height(16.dp))
    Column(
        Modifier.fillMaxWidth().clip(AppShapes.cardSmall)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.025f)).padding(20.dp)
    ) {
        Text(
            "应用简介",
            modifier = Modifier.semantics { heading() },
            fontSize = 15.sp,
            fontWeight = FontWeight(if (dark) 460 else 500),
            color = MaterialTheme.colorScheme.onSurface
        )
        SelectionContainer {
            Text(
                "云枢课表帮助你管理课程与考试，支持教务导入、课表分享、云端备份与恢复，并提供课前提醒、桌面小组件和课程时钟。",
                modifier = Modifier.padding(top = 10.dp),
                fontSize = 13.sp,
                lineHeight = 23.sp,
                fontWeight = normalWeight,
                style = TextStyle(lineBreak = LineBreak.Paragraph),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
