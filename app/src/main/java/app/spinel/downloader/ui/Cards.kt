package app.spinel.downloader.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.spinel.downloader.core.Links
import app.spinel.downloader.core.formatClock
import app.spinel.downloader.core.formatSize
import app.spinel.downloader.core.joinDots
import app.spinel.downloader.engine.Job
import app.spinel.downloader.engine.JobState
import app.spinel.downloader.engine.Settings
import kotlin.math.roundToInt

// ------------------------------------------------------------ one video

@Composable
fun PreviewCard(model: MainModel, p: Preview, settings: Settings, signedIn: Boolean, ready: Boolean, tablet: Boolean) {
    val c = Ui.colors
    val analysis = p.analysis
    Panel {
        Row(verticalAlignment = Alignment.Top) {
            RemoteImage(Links.thumbnail(p.id), Modifier.width(132.dp).aspectRatio(16f / 9f)) {
                val length = formatClock(analysis?.duration)
                if (length.isNotEmpty()) {
                    Text(
                        length,
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xCC000000))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                        color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    p.title.ifEmpty { "YouTube video" },
                    color = c.fg, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 3, overflow = TextOverflow.Ellipsis,
                )
                if (p.channel.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(p.channel, color = c.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        when {
            p.needsSignIn -> SignInNotice("video", signedIn) { model.showSignIn = true }
            p.error != null -> {
                Text(p.error, color = c.fg, fontSize = 14.sp, lineHeight = 20.sp)
                Spacer(Modifier.height(12.dp))
                QuietButton("Try again", model::retryAnalysis, Modifier.fillMaxWidth())
            }
            analysis == null -> {
                Text(
                    if (ready) "Looking for the available qualities…" else "Waiting for set-up to finish…",
                    color = c.muted, fontSize = 14.sp,
                )
                Spacer(Modifier.height(10.dp))
                Bar(null)
            }
            else -> {
                val offers = model.offers(settings)
                val chosen = model.chosen(offers)
                val audio = model.audioOffer(settings)
                if (settings.audioOnly) {
                    Field("Audio", joinDots(audio?.detail ?: "No audio stream", formatSize(audio?.size)), null)
                } else {
                    QualityField(
                        chosen?.let { "${it.resolution}p" } ?: "Quality",
                        chosen?.let { joinDots(it.detail, formatSize(it.size)) } ?: "No video stream",
                        rows = offers.map { Triple(it.resolution, "${it.resolution}p", joinDots(it.detail, formatSize(it.size))) },
                        selected = chosen?.resolution,
                        onPick = { model.resolution = it },
                        tablet = tablet,
                    )
                    if (chosen?.converts == true) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Converted on this device after the download. That takes a while and uses battery.",
                            color = c.muted, fontSize = 13.sp, lineHeight = 18.sp,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Options(model, settings)
                Spacer(Modifier.height(14.dp))
                // Download closes the card; saving only the picture sits just above it.
                ThumbnailButton(model, p.thumb)
                Spacer(Modifier.height(8.dp))
                PrimaryButton(
                    "Download",
                    model::startDownload,
                    Modifier.fillMaxWidth(),
                    icon = Icons.Download,
                    enabled = if (settings.audioOnly) audio != null else chosen != null,
                )
            }
        }

        // The picture needs no analysis and no sign-in, so it can be saved
        // even when the video cannot be downloaded.
        val downloadable = analysis != null && !p.needsSignIn && p.error == null
        if (!downloadable) {
            // Under a button it sits close; under the "looking for qualities" line it needs air.
            val waiting = analysis == null && !p.needsSignIn && p.error == null
            Spacer(Modifier.height(if (waiting) 14.dp else 8.dp))
            ThumbnailButton(model, p.thumb)
        }
        if (p.playlist != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TextLink("This video is in a playlist. Show the playlist", { model.openPlaylist(p.playlist) }, color = c.muted)
            }
        }
    }
}

/** Saves the video's picture alone, and says how that went. */
@Composable
private fun ThumbnailButton(model: MainModel, t: ThumbState) {
    val c = Ui.colors
    QuietButton(
        when (t) {
            ThumbState.Saving -> "Saving the thumbnail…"
            is ThumbState.Saved -> "Thumbnail saved · Open it"
            else -> "Save only the thumbnail"
        },
        model::saveThumbnail,
        Modifier.fillMaxWidth(),
        icon = if (t is ThumbState.Saved) Icons.Check else Icons.Picture,
        iconTint = if (t is ThumbState.Saved) c.ok else c.muted,
        busy = t == ThumbState.Saving,
    )
    if (t is ThumbState.Failed) ThumbnailProblem(t.message)
}

/** Why the picture could not be saved, under the button that saves it. */
@Composable
private fun ThumbnailProblem(message: String) {
    Spacer(Modifier.height(8.dp))
    Text(message, color = Ui.colors.accent, fontSize = 13.sp, lineHeight = 18.sp)
}

/** The two switches every download shares. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Options(model: MainModel, settings: Settings) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ToggleChip("Audio only", settings.audioOnly, { on -> model.update { it.copy(audioOnly = on) } })
        // The question mark belongs to Editor-friendly, so the two stay on one line.
        Row(verticalAlignment = Alignment.CenterVertically) {
            ToggleChip("Editor-friendly", settings.editor, { on -> model.update { it.copy(editor = on) } })
            IconBtn(Icons.Help, "What is Editor-friendly?", { model.editorHelp = true }, size = 40.dp, iconSize = 20.dp)
        }
    }
}

/** A boxed value with a bold name; opens a list of choices when it can be tapped. */
@Composable
private fun Field(name: String, value: String, onClick: (() -> Unit)?) {
    val c = Ui.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(ControlShape)
            .background(c.panel2)
            .border(1.dp, c.line, ControlShape)
            .then(if (onClick != null) Modifier.clickable(role = Role.DropdownList, onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, color = c.fg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Spacer(Modifier.width(10.dp))
        Text(
            value, Modifier.weight(1f),
            color = c.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        if (onClick != null) {
            Spacer(Modifier.width(6.dp))
            Icon(Icons.ChevronDown, null, Modifier.size(20.dp), tint = c.muted)
        }
    }
}

/**
 * The quality field with its list of choices. On a phone the list slides up
 * from the bottom edge, where the thumb is; on a tablet that edge is far
 * away, so the list opens right under the field.
 */
@Composable
private fun <T> QualityField(
    name: String,
    value: String,
    rows: List<Triple<T, String, String>>,
    selected: T?,
    onPick: (T) -> Unit,
    tablet: Boolean,
) {
    val c = Ui.colors
    var open by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        Field(name, value, onClick = if (rows.size > 1) ({ open = true }) else null)
        if (tablet) {
            DropdownMenu(
                expanded = open,
                onDismissRequest = { open = false },
                modifier = Modifier.width(maxWidth).heightIn(max = 480.dp),
                offset = DpOffset(0.dp, 6.dp),
                shape = ControlShape,
                containerColor = c.panel,
                tonalElevation = 0.dp,
                shadowElevation = 12.dp,
                border = BorderStroke(1.dp, c.line),
            ) {
                for ((choice, label, detail) in rows) {
                    QualityRow(label, detail, choice == selected, 14.dp) {
                        onPick(choice)
                        open = false
                    }
                }
            }
        }
    }
    if (open && !tablet) {
        QualitySheet(
            rows = rows,
            selected = selected,
            onPick = {
                onPick(it)
                open = false
            },
            onDismiss = { open = false },
        )
    }
}

@Composable
private fun QualityRow(name: String, detail: String, on: Boolean, side: Dp, onClick: () -> Unit) {
    val c = Ui.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .background(if (on) c.panel2 else Color.Transparent)
            .padding(horizontal = side, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, Modifier.width(92.dp), color = c.fg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Text(detail, Modifier.weight(1f), color = c.muted, fontSize = 14.sp, lineHeight = 18.sp)
        if (on) Icon(Icons.Check, null, Modifier.size(20.dp), tint = c.accent)
    }
}

/** The list of qualities, sliding up from the bottom edge where the thumb is. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> QualitySheet(
    rows: List<Triple<T, String, String>>,
    selected: T?,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Ui.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.panel,
        contentColor = c.fg,
        scrimColor = c.scrim,
    ) {
        Text(
            "Quality",
            Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp),
            color = c.fg, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
        )
        LazyColumn(Modifier.navigationBarsPadding(), contentPadding = PaddingValues(bottom = 12.dp)) {
            itemsIndexed(rows) { _, (value, name, detail) ->
                QualityRow(name, detail, value == selected, 20.dp) { onPick(value) }
            }
        }
    }
}

// ------------------------------------------------------------ playlists

@Composable
fun PlaylistCard(
    model: MainModel,
    l: PlaylistView,
    settings: Settings,
    signedIn: Boolean,
    ready: Boolean,
    tablet: Boolean,
    listHeight: Dp,
) {
    val c = Ui.colors
    val data = l.data
    Panel(padding = PaddingValues(0.dp)) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp)) {
            Text(
                data?.title ?: "Playlist",
                color = c.fg, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            when {
                l.needsSignIn -> {
                    Spacer(Modifier.height(10.dp))
                    SignInNotice("playlist", signedIn) { model.showSignIn = true }
                    Spacer(Modifier.height(14.dp))
                }
                l.error != null -> {
                    Spacer(Modifier.height(8.dp))
                    Text(l.error, color = c.fg, fontSize = 14.sp, lineHeight = 20.sp)
                    Spacer(Modifier.height(12.dp))
                    QuietButton("Try again", model::retryAnalysis, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(14.dp))
                }
                data == null -> {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (ready) "Reading the playlist…" else "Waiting for set-up to finish…",
                        color = c.muted, fontSize = 14.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    Bar(null)
                    Spacer(Modifier.height(14.dp))
                }
                else -> {
                    val all = l.pickedCount == data.entries.size
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${l.pickedCount} of ${data.entries.size} selected",
                            Modifier.weight(1f), color = c.muted, fontSize = 13.sp,
                        )
                        TextLink(if (all) "Select none" else "Select all", { model.pickAll(!all) })
                    }
                }
            }
        }
        if (data != null && !l.needsSignIn && l.error == null) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = listHeight)) {
                itemsIndexed(data.entries, key = { _, e -> e.id }) { i, e ->
                    val on = e.id in l.picked
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clickable(role = Role.Checkbox) { model.togglePick(e.id) }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CheckMark(on)
                        Spacer(Modifier.width(12.dp))
                        RemoteImage(Links.thumbnail(e.id), Modifier.width(64.dp).aspectRatio(16f / 9f), shape = RoundedCornerShape(6.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                e.title,
                                color = if (on) c.fg else c.muted, fontSize = 14.sp, lineHeight = 18.sp,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                            Text(joinDots("${i + 1}", formatClock(e.duration)), color = c.muted, fontSize = 12.sp)
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
            Column(Modifier.padding(14.dp)) {
                if (!settings.audioOnly) {
                    QualityField(
                        qualityName(model.listQuality),
                        if (model.listQuality == 0) "The best each video has"
                        else "Videos without it get their best below it",
                        rows = PLAYLIST_QUALITIES.map {
                            Triple(it, qualityName(it), if (it == 0) "The best each video has" else "")
                        },
                        selected = model.listQuality,
                        onPick = { model.listQuality = it },
                        tablet = tablet,
                    )
                    Spacer(Modifier.height(12.dp))
                }
                Options(model, settings)
                Spacer(Modifier.height(14.dp))
                val n = l.pickedCount
                val t = model.listThumbs
                val saved = (t as? ListThumbs.Saved)?.saved ?: 0
                QuietButton(
                    when {
                        t is ListThumbs.Saving -> "Saving thumbnails… ${t.done} of ${t.total}"
                        t is ListThumbs.Saved && saved > 0 && saved < t.total -> "${t.saved} of ${t.total} saved · Show them"
                        saved == 1 -> "1 thumbnail saved · Show it"
                        saved > 0 -> "$saved thumbnails saved · Show them"
                        else -> "Save only the thumbnails"
                    },
                    model::saveListThumbnails,
                    Modifier.fillMaxWidth(),
                    enabled = n > 0 || saved > 0 || t is ListThumbs.Saving,
                    icon = if (saved > 0) Icons.Check else Icons.Picture,
                    iconTint = if (saved > 0) c.ok else c.muted,
                    busy = t is ListThumbs.Saving,
                )
                if (t is ListThumbs.Saved && saved == 0) {
                    ThumbnailProblem(t.message.ifEmpty { "Could not save the thumbnails." })
                }
                Spacer(Modifier.height(8.dp))
                PrimaryButton(
                    when {
                        n == 0 -> "Nothing selected"
                        settings.audioOnly -> if (n == 1) "Download 1 audio file" else "Download $n audio files"
                        else -> if (n == 1) "Download 1 video" else "Download $n videos"
                    },
                    model::startPlaylist,
                    Modifier.fillMaxWidth(),
                    icon = Icons.Download,
                    enabled = n > 0,
                )
            }
        }
    }
}

private fun qualityName(resolution: Int) = if (resolution == 0) "Best" else "${resolution}p"

@Composable
private fun CheckMark(on: Boolean) {
    val c = Ui.colors
    val shape = RoundedCornerShape(6.dp)
    Box(
        Modifier
            .size(22.dp)
            .clip(shape)
            .background(if (on) c.accent else Color.Transparent)
            .border(1.5.dp, if (on) c.accent else c.muted, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (on) Icon(Icons.Check, null, Modifier.size(16.dp), tint = c.accentFg)
    }
}

// ------------------------------------------------------------ the queue

@Composable
fun JobRow(model: MainModel, job: Job, signedIn: Boolean, modifier: Modifier = Modifier) {
    val c = Ui.colors
    val file = job.file
    Panel(
        modifier
            .fillMaxWidth()
            .then(if (file != null) Modifier.clip(CardShape).clickable { model.play(file) } else Modifier),
        padding = PaddingValues(start = 12.dp, top = 12.dp, end = 4.dp, bottom = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            RemoteImage(Links.thumbnail(job.request.id), Modifier.width(96.dp).aspectRatio(16f / 9f), shape = RoundedCornerShape(8.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).padding(top = 1.dp)) {
                Text(
                    job.title.ifEmpty { "YouTube video" },
                    color = c.fg, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                // Quality and size on one line, the technical details below:
                // a phone is too narrow for all of it side by side.
                val size = formatSize(file?.size ?: job.total)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Chip(job.label)
                    if (size.isNotEmpty()) {
                        Spacer(Modifier.width(6.dp))
                        Text(size, color = c.fg, fontSize = 12.sp, maxLines = 1)
                    }
                }
                if (job.detail.isNotEmpty()) {
                    Spacer(Modifier.height(3.dp))
                    Text(job.detail, color = c.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (job.active) {
                IconBtn(Icons.Close, "Cancel", { model.cancel(job.key) })
            } else {
                IconBtn(Icons.Close, "Remove from the list", { model.remove(job.key) })
            }
        }

        when (job.state) {
            JobState.Done -> if (file != null) {
                Row(Modifier.padding(top = 6.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Check, null, Modifier.size(16.dp), tint = c.ok)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Saved in ${file.displayPath.substringBeforeLast('/')}",
                        Modifier.weight(1f), color = c.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    IconBtn(Icons.Play, "Play", { model.play(file) }, tint = c.fg)
                    IconBtn(Icons.Share, "Share", { model.share(file) }, tint = c.fg)
                    IconBtn(Icons.Folder, "Show in folder", { model.showFolder(job.request.folder) }, tint = c.fg)
                }
            }
            JobState.Failed -> {
                Text(
                    job.error ?: "Something went wrong.",
                    Modifier.padding(top = 10.dp, end = 8.dp),
                    color = c.accent, fontSize = 13.sp, lineHeight = 18.sp,
                )
                Row(Modifier.padding(top = 8.dp, end = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (job.needsSignIn) {
                        PrimaryButton(if (signedIn) "Sign in again" else "Sign in", { model.showSignIn = true }, height = 40.dp)
                    }
                    QuietButton("Try again", { model.retry(job.key) }, height = 40.dp)
                }
            }
            JobState.Cancelled -> Row(Modifier.padding(top = 6.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Cancelled", Modifier.weight(1f), color = c.muted, fontSize = 13.sp)
                QuietButton("Download again", { model.retry(job.key) }, height = 40.dp)
            }
            else -> {
                val fraction: Float? = when (job.state) {
                    JobState.Downloading -> (job.fetch ?: job.total)?.takeIf { it > 0 }?.let { (job.downloaded.toDouble() / it).toFloat() }
                    JobState.Converting -> job.fraction?.toFloat()
                    else -> null
                }
                val percent = fraction?.let { "${(it * 100).roundToInt().coerceIn(0, 100)}%" }
                val status = when (job.state) {
                    JobState.Queued -> "Waiting for its turn"
                    JobState.Preparing -> "Getting ready…"
                    JobState.Downloading -> joinDots(
                        percent,
                        job.speed?.takeIf { it > 0 }?.let { "${formatSize(it.toLong())}/s" },
                        job.eta?.takeIf { it > 0 }?.let { "${formatClock(it)} left" },
                    ).ifEmpty { "Downloading…" }
                    JobState.Merging -> "Finishing…"
                    JobState.Converting -> joinDots("Converting for editors", percent)
                    else -> ""
                }
                Spacer(Modifier.height(10.dp))
                Bar(if (job.state == JobState.Queued) 0f else fraction, Modifier.padding(end = 8.dp))
                Spacer(Modifier.height(6.dp))
                Text(status, color = c.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
