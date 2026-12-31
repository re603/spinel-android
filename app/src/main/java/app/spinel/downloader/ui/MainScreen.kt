package app.spinel.downloader.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spinel.downloader.R
import app.spinel.downloader.engine.Account
import app.spinel.downloader.engine.Job
import app.spinel.downloader.engine.JobState
import app.spinel.downloader.engine.Settings
import app.spinel.downloader.engine.Setup

/** Two panes side by side from this width on (tablets, and phones held sideways). */
private val WIDE = 840.dp

/** On a large tablet the two panes stay this wide together, centred, instead of stretching. */
private val WIDEST = 1280.dp

/** A playlist shows this much of its list on a phone: six videos. */
private val LIST_HEIGHT = 336.dp

/** Everything on screen around a playlist's list: header, link field, the rest of the card, margins. */
private val AROUND_LIST = 462.dp

@Composable
fun MainScreen(model: MainModel) {
    val c = Ui.colors
    val settings by model.settings.collectAsStateWithLifecycle()
    val signedIn by model.signedIn.collectAsStateWithLifecycle()
    val account by model.account.collectAsStateWithLifecycle()
    val setup by model.setup.collectAsStateWithLifecycle()
    val jobs by model.jobs.collectAsStateWithLifecycle()

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(c.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        val wide = maxWidth >= WIDE
        // The whole playlist card, down to its button, should fit the
        // screen. A tablet has room for more of the list; a phone shows six
        // videos, or a little less where its screen is too short for that.
        // Where not even four would fit (a phone held sideways) the card
        // scrolls anyway and keeps its six.
        val tablet = LocalConfiguration.current.smallestScreenWidthDp >= 600
        val room = maxHeight - AROUND_LIST
        val listHeight = when {
            tablet -> room.coerceIn(224.dp, 560.dp)
            room >= 224.dp -> minOf(room, LIST_HEIGHT)
            else -> LIST_HEIGHT
        }
        // A tablet held upright has its camera notch on a side edge. The
        // margin there is as wide as the notch already, so it is not added
        // to it: both sides of the screen keep the same margin.
        val insets = WindowInsets.safeDrawing.asPaddingValues()
        val direction = LocalLayoutDirection.current
        val edge = if (wide) 24.dp else 16.dp
        val startEdge = if (tablet) (edge - insets.calculateStartPadding(direction)).coerceAtLeast(0.dp) else edge
        val endEdge = if (tablet) (edge - insets.calculateEndPadding(direction)).coerceAtLeast(0.dp) else edge
        val cards: LazyListScope.() -> Unit = {
            cards(model, settings, signedIn, setup, tablet, listHeight)
        }
        // A new link's card is the first thing in the list: bring it into
        // view, wherever the list was scrolled to.
        val cardList = rememberLazyListState()
        val shown = model.preview?.url ?: model.list?.url
        LaunchedEffect(shown) {
            if (shown != null) cardList.animateScrollToItem(0)
        }
        if (wide) {
            Row(Modifier.align(Alignment.TopCenter).widthIn(max = WIDEST).fillMaxSize()) {
                Column(Modifier.weight(0.46f).fillMaxHeight().padding(start = startEdge, end = 12.dp)) {
                    Header(model, signedIn, account)
                    LinkField(model)
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        state = cardList,
                        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        cards()
                        if (model.preview == null && model.list == null && setup == Setup.Ready) {
                            item("hint") { ShareHint() }
                        }
                    }
                }
                Column(Modifier.weight(0.54f).fillMaxHeight().padding(start = 12.dp, end = endEdge)) {
                    Row(Modifier.height(56.dp).padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Downloads", color = c.fg, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    }
                    if (jobs.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Your downloads will appear here.", color = c.muted, fontSize = 14.sp)
                        }
                    } else {
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            queue(model, jobs, signedIn)
                        }
                    }
                }
            }
        } else {
            Column(
                Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = 680.dp)
                    .fillMaxSize()
                    .padding(start = startEdge, end = endEdge),
            ) {
                Header(model, signedIn, account)
                LinkField(model)
                val nothing = model.preview == null && model.list == null && jobs.isEmpty() &&
                    setup == Setup.Ready && !(signedIn && !settings.accountNoteSeen)
                if (nothing) {
                    Column(
                        Modifier.fillMaxSize().padding(bottom = 48.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("Your downloads will appear here.", color = c.muted, fontSize = 14.sp)
                        Spacer(Modifier.height(20.dp))
                        ShareHint()
                    }
                } else {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        state = cardList,
                        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        cards()
                        queue(model, jobs, signedIn)
                    }
                }
            }
        }
    }
}

/** Notices, set-up and the card for the link that was entered. */
private fun LazyListScope.cards(
    model: MainModel,
    settings: Settings,
    signedIn: Boolean,
    setup: Setup,
    tablet: Boolean,
    listHeight: Dp,
) {
    if (signedIn && !settings.accountNoteSeen) {
        item("account-note") {
            Panel {
                Text("You are signed in to YouTube.", color = Ui.colors.fg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Downloading a lot while signed in can get an account flagged. If you download often, a second " +
                        "account is the safer choice. You can sign out in settings.",
                    color = Ui.colors.muted, fontSize = 14.sp, lineHeight = 20.sp,
                )
                Spacer(Modifier.height(12.dp))
                QuietButton("Got it", { model.update { it.copy(accountNoteSeen = true) } }, Modifier.align(Alignment.End))
            }
        }
    }
    when (setup) {
        is Setup.Working -> item("setup") {
            Panel {
                Text("Setting up…", color = Ui.colors.fg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(setup.step, color = Ui.colors.muted, fontSize = 14.sp)
                Spacer(Modifier.height(12.dp))
                Bar(null)
            }
        }
        is Setup.Failed -> item("setup") {
            Panel {
                Text("Setting up did not finish.", color = Ui.colors.fg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text("${setup.message} Check your internet connection.", color = Ui.colors.muted, fontSize = 14.sp)
                Spacer(Modifier.height(12.dp))
                PrimaryButton("Try again", model::prepare, Modifier.align(Alignment.End), height = 44.dp)
            }
        }
        else -> Unit
    }
    val ready = setup == Setup.Ready
    model.preview?.let { p -> item("preview") { PreviewCard(model, p, settings, signedIn, ready, tablet) } }
    model.list?.let { l -> item("playlist") { PlaylistCard(model, l, settings, signedIn, ready, tablet, listHeight) } }
}

private fun LazyListScope.queue(model: MainModel, jobs: List<Job>, signedIn: Boolean) {
    val failed = jobs.count { it.state == JobState.Failed }
    val finished = jobs.count { it.finished }
    if (failed > 1 || finished > 1) {
        item("queue-tools") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                if (failed > 1) {
                    Text("$failed downloads failed", color = Ui.colors.accent, fontSize = 14.sp)
                    TextLink("Try them again", model::retryFailed)
                }
                Spacer(Modifier.weight(1f))
                if (finished > 1) TextLink("Clear finished", model::clearFinished)
            }
        }
    }
    items(jobs, key = { it.key }) { job -> JobRow(model, job, signedIn, Modifier.animateItem()) }
}

@Composable
private fun Header(model: MainModel, signedIn: Boolean, account: Account?) {
    val c = Ui.colors
    Row(Modifier.fillMaxWidth().height(56.dp).padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.ic_gem), null, Modifier.size(26.dp))
        Spacer(Modifier.width(8.dp))
        Text("Spinel", color = c.fg, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(12.dp))
        Text(
            model.note.orEmpty(),
            Modifier.weight(1f),
            color = c.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
        )
        if (signedIn) {
            Spacer(Modifier.width(8.dp))
            Row(
                Modifier
                    .clip(CircleShape)
                    .clickable { model.showSettings = true }
                    .semantics { contentDescription = "YouTube account" }
                    .padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val photo = account?.photo.orEmpty()
                if (photo.isNotEmpty()) {
                    RemoteImage(photo, Modifier.size(28.dp), shape = CircleShape)
                } else {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(c.ok))
                    Spacer(Modifier.width(6.dp))
                    Text("Signed in", color = c.muted, fontSize = 13.sp)
                }
            }
        }
        IconBtn(Icons.Settings, "Settings", { model.showSettings = true })
    }
}

@Composable
private fun LinkField(model: MainModel) {
    val c = Ui.colors
    val clipboard = LocalClipboardManager.current
    val focus = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    val problem = model.linkProblem
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(CardShape)
            .background(c.panel)
            .border(if (focused || problem != null) 1.5.dp else 1.dp, if (focused || problem != null) c.accent else c.line, CardShape)
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Link, null, Modifier.size(20.dp), tint = c.muted)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (model.link.isEmpty()) {
                Text("Paste a YouTube link", color = c.muted, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = model.link,
                onValueChange = { model.useLink(it.replace("\n", "")) },
                modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
                singleLine = true,
                textStyle = TextStyle(color = c.fg, fontSize = 16.sp),
                cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done,
                    autoCorrectEnabled = false,
                ),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            )
        }
        if (model.link.isEmpty()) {
            QuietButton(
                "Paste",
                {
                    clipboard.getText()?.text?.takeIf { it.isNotBlank() }?.let { model.useShared(it) }
                    focus.clearFocus()
                },
                height = 40.dp,
            )
            Spacer(Modifier.width(2.dp))
        } else {
            IconBtn(Icons.Close, "Clear", {
                model.reset()
                focus.clearFocus()
            })
        }
    }
    if (problem != null) {
        Text(problem, Modifier.padding(start = 6.dp, top = 6.dp), color = c.accent, fontSize = 14.sp)
    }
}

/** Shown while there is nothing else to show: the quickest way to get a link here. */
@Composable
private fun ShareHint() {
    val c = Ui.colors
    Row(
        Modifier
            .clip(ControlShape)
            .border(1.dp, c.line, ControlShape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Share, null, Modifier.size(18.dp), tint = c.muted)
        Spacer(Modifier.width(10.dp))
        Text(
            "Tip: in the YouTube app, tap Share and choose Spinel.",
            color = c.muted, fontSize = 14.sp, lineHeight = 20.sp,
        )
    }
}

/**
 * YouTube asked for sign-in: what happened and the button that fixes it.
 * `before` is whatever else the card offers; it goes above the button,
 * which stays the last thing in the card.
 */
@Composable
fun SignInNotice(
    what: String,
    signedIn: Boolean,
    before: (@Composable () -> Unit)? = null,
    onSignIn: () -> Unit,
) {
    val c = Ui.colors
    Column(Modifier.fillMaxWidth()) {
        Text(
            if (signedIn) "YouTube did not accept the saved sign-in for this $what. It may have run out: sign in again."
            else "YouTube wants you to sign in before it will show this $what.",
            color = c.fg, fontSize = 14.sp, lineHeight = 20.sp,
        )
        Spacer(Modifier.height(12.dp))
        if (before != null) {
            before()
            Spacer(Modifier.height(8.dp))
        }
        PrimaryButton(if (signedIn) "Sign in again" else "Sign in to YouTube", onSignIn, Modifier.fillMaxWidth())
    }
}
