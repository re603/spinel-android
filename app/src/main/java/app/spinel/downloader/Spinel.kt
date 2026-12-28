package app.spinel.downloader

import android.app.Application
import app.spinel.downloader.engine.Analyzer
import app.spinel.downloader.engine.Auth
import app.spinel.downloader.engine.DownloadQueue
import app.spinel.downloader.engine.Engine
import app.spinel.downloader.engine.SettingsStore
import app.spinel.downloader.engine.Storage
import app.spinel.downloader.engine.Web
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** The app's long-lived parts, shared by the screen and the download service. */
class Spinel : Application() {
    /** Work that must outlive any one screen: downloads keep going when the app is in the background. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val settings by lazy { SettingsStore(this) }
    val auth by lazy { Auth(this) }
    val storage by lazy { Storage(this) }
    val engine by lazy { Engine(this, auth) }
    val analyzer by lazy { Analyzer(engine) }
    val queue by lazy { DownloadQueue(this, analyzer).apply { onWork = { DownloadService.start(this@Spinel) } } }

    /** True while the app's screen is in front of the user. */
    @Volatile
    var visible = false

    override fun onCreate() {
        super.onCreate()
        scope.launch(Dispatchers.IO) {
            // Whatever an earlier run left unfinished is of no use any more.
            storage.clearWork()
            Web.trimPictures(this@Spinel)
        }
    }
}
