package com.yunshu.time.push

import android.content.Context
import android.util.Log
import com.igexin.sdk.GTIntentService
import com.igexin.sdk.message.GTTransmitMessage

/** 个推 CID、在线状态和透传消息回调入口。 */
class GetuiPushIntentService : GTIntentService() {
    override fun onReceiveServicePid(context: Context, pid: Int) {
        Log.d("GetuiPush", "onReceiveServicePid pid=$pid")
    }

    override fun onReceiveClientId(context: Context, clientId: String) {
        GetuiPush.onClientId(context, clientId)
    }

    override fun onReceiveOnlineState(context: Context, online: Boolean) {
        GetuiPush.onOnline(context, online)
    }

    override fun onReceiveMessageData(context: Context, message: GTTransmitMessage) {
        GetuiPush.notifyMessage(context, message.payload, message.messageId.orEmpty())
    }
}
