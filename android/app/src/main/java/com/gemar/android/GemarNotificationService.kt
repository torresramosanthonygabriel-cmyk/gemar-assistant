package com.gemar.android

import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class GemarNotificationService : NotificationListenerService() {
    private val latest = mutableMapOf<String, StatusBarNotification>()

    override fun onListenerConnected() {
        GemarBridge.notificationService = this
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        latest[sbn.packageName.lowercase()] = sbn
        val title = sbn.notification.extras.getCharSequence("android.title")?.toString().orEmpty()
        val text = sbn.notification.extras.getCharSequence("android.text")?.toString().orEmpty()
        val appName = when (sbn.packageName) {
            "com.whatsapp" -> "WhatsApp"
            "com.google.android.gm" -> "Gmail"
            "com.google.android.apps.messaging" -> "Mensajes"
            else -> sbn.packageName
        }
        val message = buildString {
            append(appName)
            if (title.isNotBlank()) append(", $title")
            if (text.isNotBlank()) append(", $text")
        }
        GemarBridge.notificationTextListener?.invoke(message)
    }

    fun reply(packageName: String, text: String): Boolean {
        val sbn = latest[packageName.lowercase()] ?: return false
        sbn.notification.actions.orEmpty().forEach { action ->
            val inputs = action.remoteInputs ?: return@forEach
            val intent = Intent()
            val bundle = Bundle()
            inputs.forEach { bundle.putCharSequence(it.resultKey, text) }
            RemoteInput.addResultsToIntent(inputs, intent, bundle)
            return try {
                action.actionIntent.send(this, 0, intent)
                true
            } catch (_: Exception) {
                false
            }
        }
        return false
    }

    override fun onListenerDisconnected() {
        if (GemarBridge.notificationService == this) GemarBridge.notificationService = null
    }
}
