package app.spinel.downloader.engine

import android.content.Context
import app.spinel.downloader.core.AudioFormat
import app.spinel.downloader.core.PlanSettings
import app.spinel.downloader.ui.Appearance
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

enum class DefaultResolution { Highest, Last }

@Serializable
data class Settings(
    val appearance: Appearance = Appearance.System,
    val defaultResolution: DefaultResolution = DefaultResolution.Highest,
    val lastResolution: Int? = null,
    val hdr: Boolean = false,
    val audioFormat: AudioFormat = AudioFormat.Original,
    val prores: Boolean = false,
    val editor: Boolean = false,
    val audioOnly: Boolean = false,
    /** The one-time note about downloading while signed in has been read. */
    val accountNoteSeen: Boolean = false,
    /** The app has asked once whether it may show notifications. */
    val askedForNotifications: Boolean = false,
) {
    val plan get() = PlanSettings(hdr = hdr, prores = prores, audioFormat = audioFormat)
}

/** The user's choices, kept in a small file in the app's own storage. */
class SettingsStore(context: Context) {
    private val file = File(context.filesDir, "settings.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val state = MutableStateFlow(load())

    val flow: StateFlow<Settings> = state.asStateFlow()
    val value: Settings get() = state.value

    private fun load(): Settings = try {
        json.decodeFromString<Settings>(file.readText())
    } catch (_: Exception) {
        Settings()
    }

    fun update(change: (Settings) -> Settings) {
        state.update(change)
        val text = json.encodeToString(Settings.serializer(), state.value)
        try {
            val tmp = File(file.path + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(file)) file.writeText(text)
        } catch (_: Exception) {
            // Not being able to save a setting is not worth interrupting anyone for.
        }
    }
}
