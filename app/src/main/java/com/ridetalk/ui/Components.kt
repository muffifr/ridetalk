package com.ridetalk.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.ridetalk.pairing.PicIcon
import com.ridetalk.pairing.ProfilePic

/** The soft container and strong tone for a status kind. */
data class Tone(val container: Color, val onContainer: Color, val strong: Color)

@Composable
fun tone(kind: StatusKind): Tone {
    val c = LocalStatusColors.current
    return when (kind) {
        StatusKind.Ready -> Tone(c.ready, c.onReady, c.readyStrong)
        StatusKind.Busy -> Tone(c.busy, c.onBusy, c.busyStrong)
        StatusKind.Attention -> Tone(c.attention, c.onAttention, c.attentionStrong)
    }
}

/** A coloured card with an icon, title and explanation: a status worth reading, outside the home hero. */
@Composable
fun StatusCard(h: Headline, modifier: Modifier = Modifier) {
    val t = tone(h.kind)
    val icon = when (h.kind) {
        StatusKind.Ready -> Icons.Filled.CheckCircle
        StatusKind.Busy -> Icons.Filled.Info
        StatusKind.Attention -> Icons.Filled.Warning
    }
    Card(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = t.container, contentColor = t.onContainer),
    ) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = t.strong, modifier = Modifier.size(32.dp))
            Column(Modifier.padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(h.title, style = MaterialTheme.typography.titleLarge)
                Text(h.detail, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** A small rounded label with a dot: "Linked", "On the call", "Needs you". */
@Composable
fun StatusPill(label: String, kind: StatusKind, modifier: Modifier = Modifier) {
    val t = tone(kind)
    Row(
        modifier.clip(CircleShape).background(t.container).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(t.strong))
        Text(label, style = MaterialTheme.typography.labelLarge, color = t.onContainer, maxLines = 1)
    }
}

/** The icon drawn for each profile picture choice; null means the name's initial. */
fun PicIcon.vector(): ImageVector? = when (this) {
    PicIcon.Initial -> null
    PicIcon.Motorcycle -> RideIcons.Motorcycle
    PicIcon.Headset -> RideIcons.Headset
    PicIcon.Bolt -> RideIcons.Bolt
    PicIcon.Star -> Icons.Filled.Star
    PicIcon.Heart -> Icons.Filled.Favorite
    PicIcon.Flag -> RideIcons.Flag
    PicIcon.Mountain -> RideIcons.Mountain
    PicIcon.Music -> RideIcons.Music
    PicIcon.Face -> Icons.Filled.Face
    PicIcon.ThumbUp -> Icons.Filled.ThumbUp
    PicIcon.Wrench -> Icons.Filled.Build
    PicIcon.Pin -> Icons.Filled.LocationOn
    PicIcon.Helmet -> RideIcons.MSportsMotorsports
    PicIcon.Speedometer -> RideIcons.MSpeed
    PicIcon.Fuel -> RideIcons.MLocalGasStation
    PicIcon.Map -> RideIcons.MMap
    PicIcon.Compass -> RideIcons.MExplore
    PicIcon.Navigation -> RideIcons.MNavigation
    PicIcon.Fire -> RideIcons.MLocalFireDepartment
    PicIcon.Trophy -> RideIcons.MEmojiEvents
    PicIcon.Paw -> RideIcons.MPets
    PicIcon.Sun -> RideIcons.MWbSunny
    PicIcon.Moon -> RideIcons.MNightlight
    PicIcon.Cloud -> RideIcons.MCloud
    PicIcon.Snow -> RideIcons.MAcUnit
    PicIcon.Drop -> RideIcons.MWaterDrop
    PicIcon.Leaf -> RideIcons.MEco
    PicIcon.Coffee -> RideIcons.MLocalCafe
    PicIcon.Gamepad -> RideIcons.MSportsEsports
    PicIcon.Rocket -> RideIcons.MRocketLaunch
    PicIcon.Globe -> RideIcons.MPublic
    PicIcon.Shield -> RideIcons.MShield
    PicIcon.Diamond -> RideIcons.MDiamond
    PicIcon.Bicycle -> RideIcons.MDirectionsBike
    PicIcon.Car -> RideIcons.MDirectionsCar
    PicIcon.Camera -> RideIcons.MCameraAlt
    PicIcon.Smile -> RideIcons.MSentimentVerySatisfied
    PicIcon.Tree -> RideIcons.MPark
    PicIcon.Anchor -> RideIcons.MAnchor
}

/**
 * A rider's profile picture in a circle, like a contact photo in the phone app: their chosen icon on their
 * chosen colour, or their initial. Without a [pic], the theme's colours. An optional coloured ring shows the link.
 */
@Composable
fun Avatar(name: String, size: Dp, ring: Color? = null, modifier: Modifier = Modifier, pic: ProfilePic? = null) {
    val initial = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    val bg = pic?.let { Color(it.color.argb) } ?: MaterialTheme.colorScheme.primaryContainer
    val fg = when {
        pic == null -> MaterialTheme.colorScheme.onPrimaryContainer
        pic.color.isLight -> Color(0xFF1B1B1B)
        else -> Color.White
    }
    val vector = pic?.icon?.vector()
    val inner = @Composable {
        Box(
            Modifier.size(size).clip(CircleShape).background(bg),
            contentAlignment = Alignment.Center,
        ) {
            if (vector != null) {
                Icon(vector, contentDescription = null, tint = fg, modifier = Modifier.size(size * 0.55f))
            } else {
                Text(
                    initial,
                    color = fg,
                    style = if (size >= 96.dp) MaterialTheme.typography.displayMedium
                    else if (size >= 48.dp) MaterialTheme.typography.headlineMedium
                    else MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
    if (ring == null) Box(modifier) { inner() } else Box(
        modifier.border(2.dp, ring, CircleShape).padding(6.dp),
        contentAlignment = Alignment.Center,
    ) { inner() }
}

/** An icon in a tinted rounded square, the way Android's own Settings marks each row. */
@Composable
fun IconBadge(icon: ImageVector, container: Color, tint: Color, size: Dp = 40.dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size / 3.2f)).background(container),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.55f)) }
}

/**
 * The one big action on a screen: tall enough to hit with gloves on a moving bike
 * (Android for Cars asks for 76 dp targets), with an icon so it reads before the words do.
 */
@Composable
fun BigActionButton(
    text: String,
    icon: ImageVector?,
    onClick: () -> Unit,
    enabled: Boolean = true,
    danger: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        colors = if (danger) ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError)
        else ButtonDefaults.buttonColors(containerColor = BrandLime, contentColor = BrandInk),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 24.dp, vertical = 16.dp),
        modifier = modifier.fillMaxWidth().heightIn(min = 76.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(12.dp))
        }
        Text(text, style = MaterialTheme.typography.titleLarge, maxLines = 2, textAlign = TextAlign.Center)
    }
}

/** A titled group: a heading above a rounded block, like an inset grouped list on iPhone. */
@Composable
fun Section(title: String?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, top = 4.dp).semantics { heading() },
            )
        }
        Card(
            Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        ) {
            Column { content() }
        }
    }
}

/** A hairline between rows of a [Section], from the text to the edge. */
@Composable
fun RowDivider(indent: Dp = 72.dp) =
    HorizontalDivider(Modifier.padding(start = indent), thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)

/** Padding for plain content inside a [Section], matching the rows. */
val SectionPadding = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)

/**
 * One line in a [Section]: optional leading icon, title, explanation, and a trailing switch or arrow.
 * The whole row is the touch target (at least 64 dp tall).
 */
@Composable
fun SettingRow(
    title: String,
    detail: String? = null,
    icon: ImageVector? = null,
    iconTint: Color? = null,
    checked: Boolean? = null,
    enabled: Boolean = true,
    iconContainer: Color? = null,
    /** Drawn in place of [icon], e.g. a partner's avatar. */
    leading: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val click = when {
        // Says "disabled" to a screen reader; a row that never does anything isn't.
        !enabled -> Modifier.semantics(mergeDescendants = true) { if (onClick != null) disabled() }
        checked != null && onClick != null -> Modifier.toggleable(checked, role = Role.Switch) { onClick() }
        onClick != null -> Modifier.clickable(role = Role.Button, onClick = onClick)
        else -> Modifier
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).then(click).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
        } else if (icon != null) {
            IconBadge(icon, iconContainer ?: cs.surfaceContainerHigh, iconTint ?: cs.onSurfaceVariant)
        }
        Column(Modifier.weight(1f).padding(start = if (icon != null || leading != null) 16.dp else 0.dp, end = 8.dp)) {
            val alpha = if (enabled) 1f else 0.5f
            Text(title, style = MaterialTheme.typography.bodyLarge, color = cs.onSurface.copy(alpha = alpha))
            // Not faded with the title: it's what says why the row can't be used.
            if (detail != null) {
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            }
        }
        when {
            checked != null -> Toggle(checked, enabled)
            onClick != null && enabled -> Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = cs.outline,
            )
        }
    }
}

/** An iPhone-style switch: green when on, with a plain white knob. The row around it takes the tap. */
@Composable
private fun Toggle(on: Boolean, enabled: Boolean) {
    val knob by animateDpAsState(if (on) 22.dp else 2.dp, label = "knob")
    val track = if (on) LocalStatusColors.current.readyStrong else MaterialTheme.colorScheme.outline
    Box(Modifier.alpha(if (enabled) 1f else 0.5f).size(51.dp, 31.dp).clip(CircleShape).background(track)) {
        Box(Modifier.offset { IntOffset(knob.roundToPx(), 2.dp.roundToPx()) }.size(27.dp).clip(CircleShape).background(Color.White))
    }
}

/** The quieter button next to a main one: grey, no outline. */
@Composable
fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val cs = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = cs.surfaceContainerHigh, contentColor = cs.primary),
        modifier = modifier.heightIn(min = 44.dp),
    ) { Text(text) }
}
