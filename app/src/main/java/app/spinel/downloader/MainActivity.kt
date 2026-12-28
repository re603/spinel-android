package app.spinel.downloader

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spinel.downloader.ui.EditorHelpSheet
import app.spinel.downloader.ui.MainModel
import app.spinel.downloader.ui.MainScreen
import app.spinel.downloader.ui.SettingsSheet
import app.spinel.downloader.ui.SignInSheet
import app.spinel.downloader.ui.SpinelTheme
import app.spinel.downloader.ui.Ui

class MainActivity : ComponentActivity() {
    private val model: MainModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) receive(intent)
        setContent {
            val settings by model.settings.collectAsStateWithLifecycle()
            SpinelTheme(settings.appearance) {
                // Clock and battery icons must stay readable on the app's background.
                val dark = Ui.colors.dark
                LaunchedEffect(dark) {
                    val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                    else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                }

                val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
                LaunchedEffect(model.askNotifications) {
                    if (!model.askNotifications) return@LaunchedEffect
                    model.askNotifications = false
                    model.update { it.copy(askedForNotifications = true) }
                    if (Build.VERSION.SDK_INT >= 33 &&
                        ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) !=
                        PackageManager.PERMISSION_GRANTED
                    ) {
                        ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }

                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val wide = maxWidth >= 700.dp && maxHeight >= 520.dp
                    MainScreen(model)
                    AnimatedVisibility(model.showSettings, enter = fadeIn(), exit = fadeOut()) { SettingsSheet(model, wide) }
                    AnimatedVisibility(model.editorHelp, enter = fadeIn(), exit = fadeOut()) { EditorHelpSheet(model, wide) }
                    AnimatedVisibility(model.showSignIn, enter = fadeIn(), exit = fadeOut()) { SignInSheet(model, wide) }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receive(intent)
    }

    /** A link shared from another app goes straight into the link field. */
    private fun receive(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() } ?: return
        model.showSettings = false
        model.editorHelp = false
        model.useShared(text)
    }

    override fun onStart() {
        super.onStart()
        (application as Spinel).visible = true
    }

    override fun onResume() {
        super.onResume()
        model.resumed()
    }

    override fun onStop() {
        (application as Spinel).visible = false
        super.onStop()
    }
}
