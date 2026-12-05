package com.yunshu.time.ui.login

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.TextUnit
import androidx.core.net.toUri
import com.yunshu.time.data.remote.AppEnvironment

/**
 * 登录页的协议入口。文案与协议页一一对应：
 * 用户协议 /link/yhxy.html，隐私政策 /link/yszc.html，均托管在官网同源目录下。
 */
private fun openLegalDoc(context: Context, url: String) {
    val opened = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }.isSuccess
    if (!opened) {
        Toast.makeText(context, "无法打开链接，请检查是否已安装浏览器", Toast.LENGTH_LONG).show()
    }
}

private fun legalLink(
    tag: String,
    url: String,
    style: SpanStyle,
    onClick: (String) -> Unit
): LinkAnnotation.Clickable = LinkAnnotation.Clickable(
    tag = tag,
    styles = TextLinkStyles(style = style),
    linkInteractionListener = { onClick(url) }
)

/** “登录即表示同意《用户协议》与《隐私政策》。”——两个书名号标题可点。 */
@Composable
internal fun LegalConsentHint(
    fontSize: TextUnit,
    weight: FontWeight,
    color: Color,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val linkStyle = SpanStyle(
        color = MaterialTheme.colorScheme.primary,
        fontWeight = weight,
        textDecoration = TextDecoration.Underline
    )
    val text = buildAnnotatedString {
        append("登录即表示同意")
        withLink(
            legalLink("user-agreement-hint", AppEnvironment.USER_AGREEMENT_URL, linkStyle) { url ->
                openLegalDoc(context, url)
            }
        ) { append("《用户协议》") }
        append("与")
        withLink(
            legalLink("privacy-policy-hint", AppEnvironment.PRIVACY_POLICY_URL, linkStyle) { url ->
                openLegalDoc(context, url)
            }
        ) { append("《隐私政策》") }
        append("。")
    }
    Text(
        text = text,
        fontSize = fontSize,
        fontWeight = weight,
        color = color,
        modifier = modifier
    )
}

/** “我已阅读并同意用户协议与隐私政策”——勾选框右侧的文案，两个标题可点。 */
@Composable
internal fun LegalConsentLabel(
    fontSize: TextUnit,
    weight: FontWeight,
    color: Color,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val linkStyle = SpanStyle(
        color = MaterialTheme.colorScheme.primary,
        fontWeight = weight,
        textDecoration = TextDecoration.Underline
    )
    val text = buildAnnotatedString {
        append("我已阅读并同意")
        withLink(
            legalLink("user-agreement-label", AppEnvironment.USER_AGREEMENT_URL, linkStyle) { url ->
                openLegalDoc(context, url)
            }
        ) { append("用户协议") }
        append("与")
        withLink(
            legalLink("privacy-policy-label", AppEnvironment.PRIVACY_POLICY_URL, linkStyle) { url ->
                openLegalDoc(context, url)
            }
        ) { append("隐私政策") }
    }
    Text(
        text = text,
        fontSize = fontSize,
        fontWeight = weight,
        color = color,
        modifier = modifier
    )
}
