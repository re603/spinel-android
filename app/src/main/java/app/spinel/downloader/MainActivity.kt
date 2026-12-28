package app.spinel.downloader

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.spinel.downloader.ui.Appearance
import app.spinel.downloader.ui.SpinelTheme
import app.spinel.downloader.ui.Ui

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            SpinelTheme(Appearance.System) {
                Surface(Modifier.fillMaxSize(), color = Ui.colors.bg) {
                    Box(contentAlignment = Alignment.Center) { Text("Spinel") }
                }
            }
        }
    }
}
