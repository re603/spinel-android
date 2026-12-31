package app.spinel.downloader.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.spinel.downloader.engine.Web
import kotlinx.coroutines.delay

val CardShape = RoundedCornerShape(16.dp)
val ControlShape = RoundedCornerShape(12.dp)

/** A card: the app's one kind of raised surface. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(14.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Ui.colors
    Column(
        modifier
            .clip(CardShape)
            .background(c.panel)
            .border(1.dp, c.line, CardShape)
            .padding(padding),
        content = content,
    )
}

/** The one filled, red button of a card. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    height: Dp = 50.dp,
) {
    val c = Ui.colors
    Row(
        modifier
            .height(height)
            .alpha(if (enabled) 1f else 0.5f)
            .clip(ControlShape)
            .background(c.accent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(20.dp), tint = c.accentFg)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = c.accentFg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/**
 * A plain button for secondary actions. While `busy` it shows that its
 * work is running and cannot be tapped again.
 */
@Composable
fun QuietButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 44.dp,
    icon: ImageVector? = null,
    iconTint: Color = Ui.colors.muted,
    busy: Boolean = false,
) {
    val c = Ui.colors
    Row(
        modifier
            .height(height)
            .alpha(if (enabled) 1f else 0.5f)
            .clip(ControlShape)
            .background(c.panel2)
            .border(1.dp, c.line, ControlShape)
            .clickable(enabled = enabled && !busy, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) {
            Spinner(size = 16.dp)
            Spacer(Modifier.width(10.dp))
        } else if (icon != null) {
            Icon(icon, null, Modifier.size(18.dp), tint = iconTint)
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text,
            Modifier.weight(1f, fill = false),
            color = c.fg, fontSize = 14.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Underlined words that act like a link. */
@Composable
fun TextLink(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Ui.colors.fg,
    enabled: Boolean = true,
) {
    Box(
        modifier
            .defaultMinSize(minHeight = 40.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = TextStyle(
                color = if (enabled) color else Ui.colors.muted,
                fontSize = 14.sp,
                textDecoration = if (enabled) TextDecoration.Underline else TextDecoration.None,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** An icon that can be tapped; the touch area is always finger-sized. */
@Composable
fun IconBtn(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Ui.colors.muted,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(iconSize), tint = tint)
    }
}

/** An on/off choice shown as a pill. */
@Composable
fun ToggleChip(text: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val c = Ui.colors
    val shape = RoundedCornerShape(50)
    Row(
        modifier
            .height(40.dp)
            .clip(shape)
            .background(if (checked) c.accent.copy(alpha = if (c.dark) 0.22f else 0.12f) else c.panel2)
            .border(1.dp, if (checked) c.accent else c.line, shape)
            .clickable(role = Role.Checkbox) { onChange(!checked) }
            .padding(start = if (checked) 10.dp else 14.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (checked) {
            Icon(Icons.Check, null, Modifier.size(16.dp), tint = c.accent)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text,
            color = c.fg,
            fontSize = 14.sp,
            fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

/** Two or three choices side by side, one of them selected. */
@Composable
fun <T> Segmented(
    options: List<Pair<T, String>>,
    value: T,
    onChange: (T) -> Unit,
    modifier: Modifier = Modifier,
    fill: Boolean = false,
) {
    val c = Ui.colors
    Row(
        modifier
            .height(44.dp)
            .clip(ControlShape)
            .background(c.panel2)
            .border(1.dp, c.line, ControlShape)
            .padding(3.dp),
    ) {
        for ((option, label) in options) {
            val on = option == value
            val shape = RoundedCornerShape(9.dp)
            Box(
                Modifier
                    .fillMaxHeight()
                    .then(if (fill) Modifier.weight(1f) else Modifier)
                    .clip(shape)
                    .background(if (on) c.panel else Color.Transparent)
                    .then(if (on) Modifier.border(1.dp, c.line, shape) else Modifier)
                    .clickable(role = Role.RadioButton) { onChange(option) }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (on) c.fg else c.muted,
                    fontSize = 14.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                )
            }
        }
    }
}

/** A thin progress line. `null` shows that something is happening without saying how far it is. */
@Composable
fun Bar(fraction: Float?, modifier: Modifier = Modifier) {
    val c = Ui.colors
    val shown by animateFloatAsState(fraction ?: 0f, tween(250, easing = LinearEasing), label = "bar")
    val slide = if (fraction == null) {
        val transition = rememberInfiniteTransition(label = "busy")
        transition.animateFloat(
            -0.35f, 1f,
            infiniteRepeatable(tween(1100), RepeatMode.Restart),
            label = "slide",
        ).value
    } else 0f
    Box(
        modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(c.panel2)
            .drawBehind {
                val radius = CornerRadius(size.height / 2)
                if (fraction == null) {
                    drawRoundRect(c.accent, Offset(size.width * slide, 0f), Size(size.width * 0.35f, size.height), radius)
                } else {
                    drawRoundRect(c.accent, Offset.Zero, Size(size.width * shown.coerceIn(0f, 1f), size.height), radius)
                }
            },
    )
}

@Composable
fun Spinner(modifier: Modifier = Modifier, size: Dp = 18.dp) {
    CircularProgressIndicator(
        modifier.size(size),
        color = Ui.colors.accent,
        trackColor = Ui.colors.line,
        strokeWidth = 2.dp,
    )
}

/** A small label: "1080p", "Audio". */
@Composable
fun Chip(text: String) {
    val c = Ui.colors
    Text(
        text,
        Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(c.panel2)
            .padding(horizontal = 6.dp, vertical = 1.dp),
        color = c.fg,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
    )
}

/** A picture from the web; a quiet grey box until it has arrived. */
@Composable
fun RemoteImage(
    url: String?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(10.dp),
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val context = LocalContext.current.applicationContext
    var image by remember(url) { mutableStateOf(url?.let(Web::cached)) }
    LaunchedEffect(url) {
        if (url.isNullOrEmpty()) return@LaunchedEffect
        // A picture that did not arrive is asked for again for as long as
        // its place is on screen: the connection may have come back.
        var pause = 2_000L
        while (image == null) {
            image = Web.picture(context, url)
            if (image == null) {
                delay(pause)
                pause = (pause * 2).coerceAtMost(30_000L)
            }
        }
    }
    Box(modifier.clip(shape).background(Ui.colors.panel2)) {
        image?.let {
            Image(bitmap = it, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        overlay()
    }
}
