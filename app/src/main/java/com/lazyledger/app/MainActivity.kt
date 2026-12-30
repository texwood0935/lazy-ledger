package com.lazyledger.app

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lazyledger.app.service.ReportNotificationHelper
import com.lazyledger.app.ui.LazyLedgerApp
import com.lazyledger.app.ui.LazyLedgerViewModel
import com.lazyledger.app.ui.theme.LazyLedgerTheme
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private val deepLinkTaskId = MutableStateFlow<Long?>(null)
    private val sharedScreenshotUri = MutableStateFlow<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        extractIncomingIntent(intent)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                Color.parseColor("#F8F4EE"),
                Color.parseColor("#F8F4EE")
            ),
            navigationBarStyle = SystemBarStyle.light(
                Color.parseColor("#F8F4EE"),
                Color.parseColor("#F8F4EE")
            )
        )

        val app = application as LazyLedgerApplication
        setContent {
            LazyLedgerTheme {
                val vm: LazyLedgerViewModel = viewModel(
                    factory = LazyLedgerViewModel.Factory(
                        appContext = app,
                        transactionDao = app.database.transactionDao(),
                        taskDao = app.database.aiScheduledTaskDao(),
                        captureLogDao = app.database.captureLogDao(),
                        prefsRepo = app.preferencesRepository,
                        secretStore = app.secretStore,
                        aiClient = app.aiGatewayClient,
                        exchangeRateClient = app.exchangeRateClient,
                        ingestionCoordinator = app.ingestionCoordinator
                    )
                )
                val openTaskId = deepLinkTaskId.collectAsStateWithLifecycle().value
                val incomingImageUri = sharedScreenshotUri.collectAsStateWithLifecycle().value
                LazyLedgerApp(
                    viewModel = vm,
                    pendingReportTaskId = openTaskId,
                    onConsumePendingReportTask = { deepLinkTaskId.value = null },
                    pendingSharedImageUri = incomingImageUri,
                    onConsumePendingSharedImage = { sharedScreenshotUri.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractIncomingIntent(intent)
    }

    private fun extractIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val taskId = intent.getLongExtra(ReportNotificationHelper.EXTRA_OPEN_TASK_ID, -1L)
        if (taskId > 0L) {
            deepLinkTaskId.value = taskId
        }
        if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("image/") == true) {
            val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            val clipUri = intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            val uri = streamUri ?: clipUri
            if (uri != null) {
                sharedScreenshotUri.value = uri
            }
        }
    }
}
