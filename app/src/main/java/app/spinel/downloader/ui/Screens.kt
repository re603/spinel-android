package app.spinel.downloader.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spinel.downloader.BuildConfig
import app.spinel.downloader.core.AudioFormat
import app.spinel.downloader.engine.Auth
import app.spinel.downloader.engine.DefaultResolution
import kotlinx.coroutines.launch

/**
 * A page above the main screen: the whole screen on a phone, a centred
 * card with the main screen dimmed behind it on a tablet.
 */
@Composable
fun Sheet(
    title: String,
    wide: Boolean,
    onClose: () -> Unit,
    scroll: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Ui.colors
    BackHandler(onBack = onClose)
    val body: @Composable ColumnScope.() -> Unit = {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (wide) Spacer(Modifier.width(16.dp)) else IconBtn(Icons.Back, "Back", onClose, tint = c.fg)
            Text(title, Modifier.weight(1f), color = c.fg, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (wide) IconBtn(Icons.Close, "Close", onClose)
        }
        Column(
            (if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier.weight(1f)).fillMaxWidth(),
            content = content,
        )
    }
    if (wide) {
        Box(
            Modifier
                .fillMaxSize()
                .background(c.scrim)
                .clickable(remember { MutableInteractionSource() }, null, onClick = onClose)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .widthIn(max = 560.dp)
                    // A page of text is as tall as it needs to be, up to the
                    // screen; the sign-in page has no height of its own.
                    .heightIn(max = if (scroll) Dp.Unspecified else 760.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(c.bg)
                    .border(1.dp, c.line, RoundedCornerShape(20.dp))
                    // Taps on the card must not fall through and close it.
                    .clickable(remember { MutableInteractionSource() }, null) {},
                content = body,
            )
        }
    } else {
        Column(
            Modifier
                .fillMaxSize()
                .background(c.bg)
                .clickable(remember { MutableInteractionSource() }, null) {}
                .windowInsetsPadding(WindowInsets.safeDrawing),
            content = body,
        )
    }
}

// ------------------------------------------------------------ settings

@Composable
fun SettingsSheet(model: MainModel, wide: Boolean) {
    val c = Ui.colors
    val settings by model.settings.collectAsStateWithLifecycle()
    val signedIn by model.signedIn.collectAsStateWithLifecycle()
    val account by model.account.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var versions by remember { mutableStateOf(model.versions()) }
    var checking by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf<String?>(null) }

    Sheet("Settings", wide, onClose = { model.showSettings = false }) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            Group("Appearance") {
                Segmented(
                    listOf(Appearance.System to "Automatic", Appearance.Light to "Light", Appearance.Dark to "Dark"),
                    settings.appearance, { v -> model.update { it.copy(appearance = v) } },
                    Modifier.fillMaxWidth(), fill = true,
                )
                Note("Automatic follows the device's own light or dark setting.")
            }

            Group("Quality offered first") {
                Segmented(
                    listOf(DefaultResolution.Highest to "The highest", DefaultResolution.Last to "The one I used last"),
                    settings.defaultResolution, { v -> model.update { it.copy(defaultResolution = v) } },
                    Modifier.fillMaxWidth(), fill = true,
                )
            }

            Group("HDR") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Download HDR when a video has it", color = c.fg, fontSize = 15.sp)
                        Note("HDR looks washed out on screens and in apps that do not support it.", top = 2)
                    }
                    Spacer(Modifier.width(12.dp))
                    Toggle(settings.hdr) { v -> model.update { it.copy(hdr = v) } }
                }
            }

            Group("Audio only saves as") {
                Segmented(
                    listOf(AudioFormat.Original to "Original", AudioFormat.Mp3 to "MP3", AudioFormat.Wav to "WAV"),
                    settings.audioFormat, { v -> model.update { it.copy(audioFormat = v) } },
                    Modifier.fillMaxWidth(), fill = true,
                )
                Note(
                    when (settings.audioFormat) {
                        AudioFormat.Original -> "YouTube's own audio, untouched: the best quality and the smallest file."
                        AudioFormat.Mp3 -> "Plays everywhere. Converted on this device after the download."
                        AudioFormat.Wav -> "Uncompressed, for editing. Large files."
                    },
                )
            }

            Group("Editor-friendly video saves as") {
                Segmented(
                    listOf(false to "H.264 (MP4)", true to "ProRes (MOV)"),
                    settings.prores, { v -> model.update { it.copy(prores = v) } },
                    Modifier.fillMaxWidth(), fill = true,
                )
                Note(
                    if (settings.prores) "ProRes 422 HQ. Every video is converted on this device, and the files are very large: about 1 GB a minute at 1080p."
                    else "Opens in every editor. Up to 1080p nothing is converted; above that the video is converted on this device.",
                )
            }

            Group("Downloads are saved in") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(model.downloadFolder(), Modifier.weight(1f), color = c.fg, fontSize = 15.sp)
                    QuietButton("Open folder", { model.showFolder() }, height = 40.dp)
                }
                Note("Playlists get a folder of their own inside it.")
            }

            Group("YouTube account") {
                if (signedIn) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val photo = account?.photo.orEmpty()
                        if (photo.isNotEmpty()) {
                            RemoteImage(photo, Modifier.size(40.dp), shape = CircleShape)
                            Spacer(Modifier.width(12.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                account?.name?.ifEmpty { null } ?: "Signed in",
                                color = c.fg, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            val email = account?.email.orEmpty()
                            if (email.isNotEmpty()) {
                                Text(email, color = c.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        QuietButton("Sign out", model::signOut, height = 40.dp)
                    }
                    Note("Downloading a lot while signed in can get an account flagged. A second account is the safer choice.")
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Not signed in", Modifier.weight(1f), color = c.fg, fontSize = 15.sp)
                        QuietButton("Sign in", { model.showSignIn = true }, height = 40.dp)
                    }
                    Note("Only needed when YouTube asks for it, or for private and members-only videos. The sign-in stays on this device.")
                }
            }

            Group("About") {
                Text("Spinel ${BuildConfig.VERSION_NAME}", color = c.fg, fontSize = 15.sp)
                Note("Download engine: yt-dlp ${versions.ytdlp}, ffmpeg ${versions.ffmpeg}, ${versions.runtime}", top = 2)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    QuietButton(
                        if (checking) "Checking…" else "Check for updates",
                        {
                            checking = true
                            checked = null
                            scope.launch {
                                checked = when (model.checkForUpdates()) {
                                    true -> "Download engine updated."
                                    false -> "The download engine is up to date."
                                    null -> "Could not check. Is there an internet connection?"
                                }
                                versions = model.versions()
                                checking = false
                            }
                        },
                        enabled = !checking, height = 40.dp,
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(checked.orEmpty(), Modifier.weight(1f), color = c.muted, fontSize = 13.sp, lineHeight = 17.sp)
                }
                Note("The download engine keeps itself up to date, because YouTube changes often.")
            }
        }
    }
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(
        title,
        Modifier.padding(start = 2.dp, top = 18.dp, bottom = 8.dp),
        color = Ui.colors.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
    )
    Panel(Modifier.fillMaxWidth(), content = content)
}

@Composable
private fun Note(text: String, top: Int = 8) {
    Text(text, Modifier.padding(top = top.dp), color = Ui.colors.muted, fontSize = 13.sp, lineHeight = 18.sp)
}

/** An on/off switch. */
@Composable
private fun Toggle(checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = Ui.colors
    Box(
        Modifier
            .size(width = 50.dp, height = 30.dp)
            .clip(CircleShape)
            .background(if (checked) c.accent else c.panel2)
            .border(1.dp, if (checked) c.accent else c.line, CircleShape)
            .clickable(role = androidx.compose.ui.semantics.Role.Switch) { onChange(!checked) }
            .padding(3.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(Modifier.size(22.dp).clip(CircleShape).background(if (checked) c.accentFg else c.muted))
    }
}

// ------------------------------------------------------------ what Editor-friendly means

@Composable
fun EditorHelpSheet(model: MainModel, wide: Boolean) {
    val c = Ui.colors
    Sheet("Editor-friendly", wide, onClose = { model.editorHelp = false }) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            val paragraphs = listOf(
                "YouTube's best quality comes in formats made for watching (AV1 and VP9). Many video editors open " +
                    "them badly or not at all.",
                "With Editor-friendly switched on, you get a file editors such as Premiere Pro, DaVinci Resolve, " +
                    "Final Cut and CapCut open without trouble: H.264 video with AAC audio, as an MP4.",
                "Up to 1080p YouTube already has that file, so nothing is converted and nothing is lost. Above " +
                    "1080p the video is converted on this device after the download. That keeps the quality but " +
                    "takes a while and uses battery.",
                "Audio only: saved as M4A (AAC), or as WAV when the video has no AAC audio.",
                "Leave it off for videos you only want to watch: the files are smaller and look the same.",
            )
            for (text in paragraphs) {
                Text(text, Modifier.padding(top = 10.dp), color = c.fg, fontSize = 15.sp, lineHeight = 22.sp)
            }
            Text(
                "ProRes instead of H.264 can be chosen in settings.",
                Modifier.padding(top = 10.dp), color = c.muted, fontSize = 14.sp, lineHeight = 20.sp,
            )
        }
    }
}

// ------------------------------------------------------------ sign-in

/**
 * Google's own sign-in page, shown inside the app. The app never sees the
 * password: it only reads the session cookies once YouTube has opened.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SignInSheet(model: MainModel, wide: Boolean) {
    val c = Ui.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var finishing by remember { mutableStateOf(false) }

    val web = remember {
        WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            // Google refuses to sign in inside an app's web view unless it
            // says it is the device's ordinary browser, which it is built on.
            settings.userAgentString = settings.userAgentString
                .replace("; wv", "")
                .replace(Regex("""Version/\d+\.\d+\s"""), "")
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                    loading = true
                }

                override fun onPageFinished(view: WebView, url: String) {
                    loading = false
                    val host = runCatching { android.net.Uri.parse(url).host }.getOrNull().orEmpty()
                    if (host != "youtube.com" && !host.endsWith(".youtube.com")) return
                    if (finishing) return
                    finishing = true
                    scope.launch {
                        if (model.captureSignIn()) model.signedInNow() else finishing = false
                    }
                }
            }
            loadUrl(Auth.SIGN_IN_URL)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            web.stopLoading()
            web.destroy()
        }
    }
    BackHandler {
        if (web.canGoBack()) web.goBack() else model.showSignIn = false
    }

    Sheet("Sign in to YouTube", wide, onClose = { model.showSignIn = false }, scroll = false) {
        if (loading || finishing) Bar(null) else Spacer(Modifier.height(4.dp))
        Box(Modifier.fillMaxWidth().weight(1f)) {
            AndroidView({ web }, Modifier.fillMaxSize())
            if (finishing) {
                Box(Modifier.fillMaxSize().background(c.bg), contentAlignment = Alignment.Center) {
                    Text("Signed in. One moment…", color = c.muted, fontSize = 15.sp)
                }
            }
        }
    }
}
