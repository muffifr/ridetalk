package com.ridetalk.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import com.ridetalk.pairing.Partner
import com.ridetalk.pairing.ProfilePic
import com.ridetalk.service.RideUiState
import com.ridetalk.service.Rider
import com.ridetalk.service.RiderLink
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** How a device around this phone is joined to it: a solid line, a dashed line, or none. */
enum class NodeLink { Linked, Searching, Off }

/** One device in the network picture: a rider in the group, a saved partner who isn't, or (neither) the helmet. */
data class NetNode(
    val id: String,
    val name: String,
    val link: NodeLink,
    val detail: String,
    val rider: Rider? = null,
    val partner: Partner? = null,
)

const val MAX_NETWORK_RIDERS = 6

/**
 * The devices drawn around this phone: riders in their saved order, then the helmet.
 * During a call ([busy]) only the group is drawn, and a solid line means the rider is in the ride.
 */
fun networkNodes(ride: RideUiState, partners: List<Partner>, linkOn: Boolean, helmet: Helmet?, busy: Boolean): List<NetNode> {
    val inRide = rideActive(ride.state)
    val group = if (linkOn || inRide) ride.riders else emptyList()
    val linked = group.map { r ->
        val solid = r.link == RiderLink.InRide || (r.link == RiderLink.Linked && !inRide)
        NetNode(r.id, r.name, if (solid) NodeLink.Linked else NodeLink.Searching, riderDetail(r, inRide), rider = r)
    }
    val others = if (busy) emptyList() else partners.filter { p -> group.none { it.id == p.deviceId } }
        .take(MAX_NETWORK_RIDERS - linked.size)
        .map { NetNode(it.deviceId, it.name, NodeLink.Off, "Not connected", partner = it) }
    // Saved order, so nobody jumps around when a link changes. Riders only the host has saved come last.
    val order = partners.withIndex().associate { (i, p) -> p.deviceId to i }
    val riders = (linked + others).sortedBy { order[it.id] ?: partners.size }
    val headset = helmet?.let {
        if (it.callAudio) NetNode("helmet", it.name, NodeLink.Linked, "Helmet, linked")
        else NetNode("helmet", it.name, NodeLink.Searching, "Helmet, music only")
    }
    return riders + listOfNotNull(headset)
}

/** Angles in radians, clockwise from the right: evenly spaced from the top, or left and right for two. */
fun slotAngles(count: Int): List<Double> {
    val start = if (count == 2) PI else -PI / 2
    return List(count) { start + 2 * PI * it / count }
}

private val NODE = 56.dp
private val ME = 72.dp
private val ME_RING = ME + 12.dp
private val LABEL_WIDTH = 88.dp

/** Linked devices sit closer to the middle than the rest, but far enough out for their line to show. */
private fun linkedDistance(radius: Dp) = max(radius * 0.8f, ME_RING / 2 + NODE / 2 + 14.dp)

/**
 * This phone in the middle with its devices around it, like Huawei's Super Device panel: linked ones move
 * in and are joined by a line. [onPartner] connects a partner who isn't linked, [onMute] (during a ride)
 * mutes a rider for everyone, [onMuteMic] this phone's own mic (a tap on the middle), and [onAdd] adds a new one.
 * [onMyPic] and [onHelmetPic] (between calls) change the picture of this phone and of the helmet.
 */
@Composable
fun RiderNetwork(
    me: String,
    myPic: ProfilePic?,
    nodes: List<NetNode>,
    onPartner: (Partner) -> Unit,
    onMute: ((Rider, Boolean) -> Unit)?,
    onAdd: (() -> Unit)?,
    modifier: Modifier = Modifier,
    micMuted: Boolean = false,
    onMuteMic: ((Boolean) -> Unit)? = null,
    onMyPic: (() -> Unit)? = null,
    helmetPic: ProfilePic? = null,
    onHelmetPic: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val linkedColor = LocalStatusColors.current.readyStrong
    val searchingColor = LocalStatusColors.current.busyStrong
    val labelHeight = 22.dp * LocalDensity.current.fontScale
    // Moves the dashes towards the phone being looked for. Compose stops it when animations are turned off.
    val march = if (nodes.any { it.rider?.link == RiderLink.Searching }) {
        rememberInfiniteTransition(label = "search")
            .animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "dashes")
    } else {
        remember { mutableFloatStateOf(0f) }
    }

    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val radius = min((maxWidth - NODE) / 2, 124.dp)
        val near = linkedDistance(radius)
        val angles = slotAngles(nodes.size + if (onAdd != null) 1 else 0)
        val tallest = angles.maxOfOrNull { abs(sin(it)) }?.toFloat() ?: 0f
        val height = (radius * tallest + NODE / 2 + labelHeight + 4.dp) * 2
        val reach = nodes.map { n ->
            key(n.id) { animateDpAsState(if (n.link == NodeLink.Off) radius else near, spring(dampingRatio = 0.7f, stiffness = 200f), label = "reach") }
        }

        Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize()) {
                // With devices only at the sides the picture is too low for whole circles.
                if (tallest > 0.5f) for (r in listOf(near, radius)) drawCircle(cs.outlineVariant, r.toPx(), style = Stroke(1.dp.toPx()))
                nodes.forEachIndexed { i, n ->
                    if (n.link == NodeLink.Off) return@forEachIndexed
                    val d = reach[i].value.toPx()
                    val end = center + Offset((cos(angles[i]) * d).toFloat(), (sin(angles[i]) * d).toFloat())
                    val dash = 8.dp.toPx()
                    drawLine(
                        if (n.link == NodeLink.Linked) linkedColor else searchingColor,
                        center, end, strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round,
                        pathEffect = if (n.link == NodeLink.Linked) null
                        else PathEffect.dashPathEffect(floatArrayOf(dash, dash), -march.value * dash * 2),
                    )
                }
            }
            nodes.forEachIndexed { i, n ->
                key(n.id) {
                    val muted = n.rider?.muted == true
                    val isHelmet = n.rider == null && n.partner == null
                    val tap: (() -> Unit)? = when {
                        isHelmet -> onHelmetPic
                        n.partner != null -> ({ onPartner(n.partner) })
                        n.rider?.canMute == true && onMute != null -> ({ onMute(n.rider, !muted) })
                        else -> null
                    }
                    val action = if (isHelmet) "Change icon" else if (n.partner != null) "Connect" else if (muted) "Unmute" else "Mute"
                    val badge = @Composable { if (isHelmet) EditBadge() else MicBadge(muted) }
                    NetworkSpot(
                        n.name, "${n.name}, ${n.detail}", angles[i], { reach[i].value }, labelHeight, tap, action,
                        dim = n.link == NodeLink.Off, badge = badge.takeIf { (isHelmet && onHelmetPic != null) || muted || (onMute != null && n.rider?.canMute == true) },
                    ) {
                        val ring = when (n.link) {
                            NodeLink.Linked -> linkedColor
                            NodeLink.Searching -> searchingColor
                            NodeLink.Off -> cs.outlineVariant
                        }
                        Box(Modifier.size(NODE).border(3.dp, ring, CircleShape), contentAlignment = Alignment.Center) {
                            if (n.rider != null || n.partner != null) {
                                Avatar(
                                    n.name, 46.dp, pic = n.rider?.pic ?: n.partner?.pic,
                                    modifier = Modifier.alpha(if (n.link == NodeLink.Off) 0.55f else 1f),
                                )
                            } else if (helmetPic != null) {
                                Avatar(n.name, 46.dp, pic = helmetPic)
                            } else {
                                Icon(RideIcons.Headset, contentDescription = null, tint = cs.onSurface, modifier = Modifier.size(28.dp))
                            }
                        }
                    }
                }
            }
            if (onAdd != null) {
                NetworkSpot("Add rider", "Add rider", angles.last(), { radius }, labelHeight, onAdd, "Pair a new partner", dim = true) {
                    Box(Modifier.size(NODE).background(cs.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Add, contentDescription = null, tint = cs.primary, modifier = Modifier.size(28.dp))
                    }
                }
            }
            Box(
                Modifier.clip(CircleShape).background(cs.surfaceContainer)
                    .then(
                        when {
                            onMuteMic != null -> Modifier.clickable(onClickLabel = if (micMuted) "Unmute me" else "Mute me", role = Role.Button) { onMuteMic(!micMuted) }
                            onMyPic != null -> Modifier.clickable(onClickLabel = "Change your picture", role = Role.Button, onClick = onMyPic)
                            else -> Modifier
                        },
                    )
                    .semantics(mergeDescendants = true) { contentDescription = "This phone, $me" + if (micMuted) ", muted" else "" },
            ) { Avatar(me, ME, ring = if (micMuted) cs.error else cs.primary, pic = myPic) }
            if (onMuteMic != null) Box(Modifier.offset(30.dp, 30.dp)) { MicBadge(micMuted, 32.dp) }
            else if (onMyPic != null) Box(Modifier.offset(30.dp, 30.dp)) { EditBadge() }
        }
    }
}

/** Shows that a tap on the picture mutes, and whether that mic is off. */
@Composable
private fun MicBadge(muted: Boolean, size: Dp = 24.dp) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.size(size).background(cs.surfaceContainer, CircleShape).padding(2.dp)
            .background(if (muted) cs.error else cs.surfaceContainerHigh, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (muted) RideIcons.MicOff else RideIcons.Mic, contentDescription = null,
            tint = if (muted) cs.onError else cs.onSurface, modifier = Modifier.size(size * 0.6f),
        )
    }
}

/** Shows that a tap on the picture changes it. */
@Composable
private fun EditBadge() {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.size(24.dp).background(cs.surfaceContainer, CircleShape).padding(2.dp).background(cs.surfaceContainerHigh, CircleShape),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Filled.Edit, contentDescription = null, tint = cs.onSurface, modifier = Modifier.size(13.dp)) }
}

/** A round picture at [angle] and [distance] from the middle, with its name on the side away from the middle. */
@Composable
private fun NetworkSpot(
    name: String,
    description: String,
    angle: Double,
    distance: () -> Dp,
    labelHeight: Dp,
    onClick: (() -> Unit)?,
    clickLabel: String,
    dim: Boolean = false,
    badge: (@Composable () -> Unit)? = null,
    picture: @Composable () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val above = sin(angle) < -0.3
    fun Modifier.at(extraY: Dp) = offset {
        val d = distance().toPx()
        IntOffset((cos(angle) * d).roundToInt(), (sin(angle) * d + extraY.toPx()).roundToInt())
    }
    Box(
        Modifier.at(0.dp).clip(CircleShape).background(cs.surfaceContainer)
            .then(if (onClick != null) Modifier.clickable(onClickLabel = clickLabel, role = Role.Button, onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) { contentDescription = description },
    ) { picture() }
    if (badge != null) Box(Modifier.at(20.dp).padding(start = 40.dp)) { badge() }
    val gap = NODE / 2 + labelHeight / 2 + 2.dp
    Text(
        name,
        style = MaterialTheme.typography.labelMedium,
        color = if (dim) cs.onSurfaceVariant else cs.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
        // The picture already says the name to a screen reader.
        modifier = Modifier.at(if (above) -gap else gap).width(LABEL_WIDTH).clearAndSetSemantics { },
    )
}
