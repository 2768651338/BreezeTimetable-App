package com.yunshu.time.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.yunshu.time.BuildConfig
import com.yunshu.time.ui.components.AppLogo
import com.yunshu.time.ui.components.LocalAppConfig
import com.yunshu.time.ui.components.SettingEntry
import com.yunshu.time.ui.theme.AppShapes
import com.yunshu.time.ui.theme.LocalGlassDark

@Composable
internal fun AboutPage() {
    val context = LocalContext.current
    val config = LocalAppConfig.current
    val appName = config.name
    val version = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
    val dark = LocalGlassDark.current
    val normalWeight = FontWeight(if (dark) 360 else 400)

    fun openLink(url: String) {
        val opened = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }.isSuccess
        if (!opened) Toast.makeText(context, "无法打开链接，请检查是否已安装浏览器或邮件应用", Toast.LENGTH_LONG).show()
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AppLogo(Modifier.size(96.dp))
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
    AppUpdateEntry()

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
                config.description,
                modifier = Modifier.padding(top = 10.dp),
                fontSize = 13.sp,
                lineHeight = 23.sp,
                fontWeight = normalWeight,
                style = TextStyle(lineBreak = LineBreak.Paragraph),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    Spacer(Modifier.height(16.dp))
    SettingEntry(Icons.Rounded.Language, "官方网站", config.website) { openLink(config.website) }
    config.links.forEach { link ->
        SettingEntry(Icons.Rounded.Language, link.name, link.url) { openLink(link.url) }
    }
    if (config.mail.isNotBlank()) {
        SettingEntry(Icons.Rounded.MailOutline, "联系邮箱", config.mail) {
            openLink(Uri.fromParts("mailto", config.mail, null).toString())
        }
    }
    if (config.partners.isNotEmpty()) {
        Spacer(Modifier.height(16.dp))
        Text("合作伙伴", Modifier.padding(horizontal = 14.dp, vertical = 8.dp).semantics { heading() },
            fontWeight = FontWeight(if (dark) 460 else 500), color = MaterialTheme.colorScheme.onSurface)
        config.partners.forEach { partner ->
            SettingEntry(Icons.Rounded.Language, partner.name, partner.url.ifBlank { null },
                onClick = partner.url.takeIf { it.isNotBlank() }?.let { { openLink(it) } })
        }
    }
    config.notices.forEach { notice ->
        SelectionContainer {
            Text(notice, Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                fontSize = 12.sp, lineHeight = 20.sp, fontWeight = normalWeight,
                style = TextStyle(lineBreak = LineBreak.Paragraph), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
