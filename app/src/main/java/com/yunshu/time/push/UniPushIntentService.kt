package com.yunshu.time.push

import android.content.Context
import com.igexin.sdk.GTIntentService
import com.igexin.sdk.message.GTTransmitMessage

class UniPushIntentService : GTIntentService() {
    override fun onReceiveClientId(context: Context, clientId: String) {
        UniPush.onClientId(context, clientId)
    }

    override fun onReceiveOnlineState(context: Context, online: Boolean) {
        UniPush.onOnline(context, online)
    }

    override fun onReceiveMessageData(context: Context, message: GTTransmitMessage) {
        UniPush.notifyMessage(context, message.payload, message.messageId.orEmpty())
    }
}
