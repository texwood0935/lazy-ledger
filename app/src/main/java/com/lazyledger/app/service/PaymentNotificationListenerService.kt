package com.lazyledger.app.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.lazyledger.app.LazyLedgerApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Real-device Android NotificationListenerService that silently observes payment
 * notifications from PayPay, WeChat Pay, Alipay, credit card apps, and Mobile Suica/PASMO.
 */
class PaymentNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        super.onListenerConnected()
        _isConnected.value = true
        Log.i(TAG, "NotificationListener connected")
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        _isConnected.value = false
        Log.i(TAG, "NotificationListener disconnected")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return

        val notification = sbn.notification ?: return
        val flags = notification.flags
        // Ignore ongoing background/live notifications and Android group summary containers
        if ((flags and Notification.FLAG_ONGOING_EVENT) != 0) return
        if ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val shortText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        val body = when {
            !bigText.isNullOrBlank() -> bigText
            !shortText.isNullOrBlank() -> shortText
            else -> notification.tickerText?.toString()
        }

        if (title.isNullOrBlank() && body.isNullOrBlank() && subText.isNullOrBlank()) return

        val app = application as? LazyLedgerApplication ?: return
        val postTime = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()
        val notifKey = sbn.key

        serviceScope.launch {
            runCatching {
                app.ingestionCoordinator.ingestSystemNotification(
                    packageName = pkg,
                    title = title,
                    body = body,
                    postTimeMs = postTime,
                    subText = subText,
                    notificationKey = notifKey
                )
            }.onFailure { err ->
                Log.w(TAG, "Failed to process notification from $pkg", err)
            }
        }
    }

    override fun onDestroy() {
        _isConnected.value = false
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "LazyLedgerNLS"

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        fun requestServiceRebind(context: Context) {
            runCatching {
                val component = ComponentName(context, PaymentNotificationListenerService::class.java)
                requestRebind(component)
            }
        }
    }
}
