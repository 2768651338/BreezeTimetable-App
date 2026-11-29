package com.yunshu.time.ui.settings

import android.content.Intent
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import com.yunshu.time.data.remote.AuthState
import com.yunshu.time.data.repo.CloudRepository
import com.yunshu.time.ui.components.SettingEntry
import com.yunshu.time.ui.login.CampusLoginActivity
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class CampusBindingViewModel @Inject constructor(val repository: CloudRepository) : ViewModel()

@Composable
internal fun CampusBindingEntry(auth: AuthState, vm: CampusBindingViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bound by remember(auth.uid, auth.token) { mutableStateOf<Boolean?>(null) }
    var message by remember(auth.uid, auth.token) { mutableStateOf("正在查询绑定状态…") }
    var busy by remember(auth.uid, auth.token) { mutableStateOf(false) }
    key(auth.uid, auth.token) {
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
            scope.launch {
                busy = true
                vm.repository.campusBindingStatus()
                    .onSuccess { bound = it; message = if (it) "已绑定，可通过云枢校园授权登录当前账号" else "绑定后可通过云枢校园授权登录当前账号" }
                    .onFailure { bound = null; message = it.message ?: "绑定状态查询失败，点按重试" }
                busy = false
            }
        }
    }
    SettingEntry(Icons.Rounded.Person, "云枢校园账号", message, onClick = if (busy || bound == true) null else ({
        if (bound == null) {
            scope.launch {
                busy = true
                vm.repository.campusBindingStatus()
                    .onSuccess { bound = it; message = if (it) "已绑定，可通过云枢校园授权登录当前账号" else "未绑定，点按前往云枢校园确认绑定" }
                    .onFailure { message = it.message ?: "查询失败，请重试" }
                busy = false
            }
        } else {
            try {
                context.startActivity(Intent(context, CampusLoginActivity::class.java).setAction(CampusLoginActivity.ACTION_BIND))
            } catch (_: android.content.ActivityNotFoundException) {
                Toast.makeText(context, "无法打开绑定页面，请稍后重试", Toast.LENGTH_LONG).show()
            } catch (_: SecurityException) {
                Toast.makeText(context, "系统未允许打开绑定页面", Toast.LENGTH_LONG).show()
            }
        }
    }))
}
