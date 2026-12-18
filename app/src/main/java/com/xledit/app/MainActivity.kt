package com.xledit.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.rememberNavController
import com.xledit.app.core.result.AppResult
import com.xledit.app.data.google.GoogleAuthClient
import com.xledit.app.data.google.SheetsLinkParser
import com.xledit.app.domain.model.AppSettings
import com.xledit.app.domain.usecase.ImportFromUriUseCase
import com.xledit.app.domain.usecase.ObserveSettingsUseCase
import com.xledit.app.presentation.navigation.AppNavHost
import com.xledit.app.presentation.navigation.WorkbookRoute
import com.xledit.app.presentation.theme.XleditTheme
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

class MainActivity : ComponentActivity() {

    private val googleAuthClient: GoogleAuthClient by inject()
    private val observeSettings: ObserveSettingsUseCase by inject()
    private val importFromUri: ImportFromUriUseCase by inject()

    private var prefilledGoogleLink by mutableStateOf<String?>(null)
    private var pendingNavigateProjectId by mutableStateOf<String?>(null)

    private val authConsentLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        googleAuthClient.onActivityResult(result.resultCode, result.data)
    }

    private val intentHandler = CoroutineExceptionHandler { _, _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        lifecycleScope.launch(intentHandler) {
            googleAuthClient.pendingConsent.collect { intentSender ->
                runCatching {
                    val req = IntentSenderRequest.Builder(intentSender).build()
                    authConsentLauncher.launch(req)
                }
            }
        }

        handleIncomingIntent(intent)

        setContent {
            val settings by observeSettings().collectAsStateWithLifecycle(initialValue = AppSettings())
            val navController = rememberNavController()

            LaunchedEffect(pendingNavigateProjectId) {
                val pid = pendingNavigateProjectId
                if (pid != null) {
                    pendingNavigateProjectId = null
                    navController.navigate(WorkbookRoute(pid))
                }
            }

            XleditTheme(
                themePreference = settings.theme,
                dynamicColor = settings.dynamicColor
            ) {
                AppNavHost(
                    navController = navController,
                    prefilledGoogleLink = prefilledGoogleLink,
                    onClearPrefilledGoogleLink = { prefilledGoogleLink = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action
        if (action != Intent.ACTION_VIEW && action != Intent.ACTION_SEND) return

        // Check for shared/viewed Google Sheets URL in text/plain or data URI
        val dataUri = intent.data
        if (dataUri != null && dataUri.host?.contains("docs.google.com", ignoreCase = true) == true) {
            prefilledGoogleLink = dataUri.toString()
            return
        }

        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
        if (!sharedText.isNullOrBlank()) {
            val url = SheetsLinkParser.containsGoogleSheetsUrl(sharedText)
            if (url != null) {
                prefilledGoogleLink = url
                return
            }
        }

        val streamUri: Uri? = if (action == Intent.ACTION_SEND) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
        } else {
            dataUri
        }

        if (streamUri != null) {
            lifecycleScope.launch(intentHandler) {
                val res = importFromUri(streamUri.toString())
                if (res is AppResult.Success) {
                    pendingNavigateProjectId = res.data.first.id
                }
            }
        }
    }
}
