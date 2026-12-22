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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** How a device around this phone is joined to it: a solid line, a dashed line, or none. */
enum class NodeLink { Linked, Searching, Off }

/** One device in the network picture: a saved partner's phone, or the helmet when [partner] is null. */
data class NetNode(val id: String, val name: String, val link: NodeLink, val detail: String, val partner: Partner? = null)

const val MAX_NETWORK_RIDERS = 6

/**
 * The devices drawn around this phone: partners in their saved order, then the helmet.
 * During a call ([busy]) partners who aren't part of it are left out.
 */
fun networkNodes(
    partners: List<Partner>,
    currentId: String?,
    linkOn: Boolean,
    linkUp: Boolean,
    helmet: Helmet?,
    busy: Boolean,
): List<NetNode> {
    // With many partners the current one always stays in the picture; the list below it has everyone.
    val shown = partners.sortedBy { it.deviceId != currentId }.take(MAX_NETWORK_RIDERS).toSet()
    val riders = partners.filter { it in shown }.map { p ->
        val current = linkOn && p.deviceId == currentId
        val link = when {
            current && linkUp -> NodeLink.Linked
            current -> NodeLink.Searching
            else -> NodeLink.Off
        }
        NetNode(p.deviceId, p.name, link, partnerRowDetail(current, linkUp), p)
    }.filter { !busy || it.link != NodeLink.Off }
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
 * in and are joined by a line. Tap a partner that isn't linked to connect; [onAdd] adds a new one.
 */
@Composable
fun RiderNetwork(
    me: String,
    myPic: ProfilePic?,
    nodes: List<NetNode>,
    onRider: (Partner) -> Unit,
    onAdd: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val linkedColor = LocalStatusColors.current.readyStrong
    val searchingColor = LocalStatusColors.current.busyStrong
    val labelHeight = 22.dp * LocalDensity.current.fontScale
    // Moves the dashes towards the phone being looked for. Compose stops it when animations are turned off.
    val march = if (nodes.any { it.link == NodeLink.Searching && it.partner != null }) {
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
                    val tap = n.partner?.takeIf { n.link == NodeLink.Off }?.let { p -> { onRider(p) } }
                    NetworkSpot(n.name, "${n.name}, ${n.detail}", angles[i], { reach[i].value }, labelHeight, tap) {
                        val ring = when (n.link) {
                            NodeLink.Linked -> linkedColor
                            NodeLink.Searching -> searchingColor
                            NodeLink.Off -> cs.outlineVariant
                        }
                        Box(Modifier.size(NODE).border(3.dp, ring, CircleShape), contentAlignment = Alignment.Center) {
                            if (n.partner != null) {
                                Avatar(n.name, 46.dp, pic = n.partner.pic, modifier = Modifier.alpha(if (n.link == NodeLink.Off) 0.55f else 1f))
                            } else {
                                Icon(RideIcons.Headset, contentDescription = null, tint = cs.onSurface, modifier = Modifier.size(28.dp))
                            }
                        }
                    }
                }
            }
            if (onAdd != null) {
                NetworkSpot("Add rider", "Add rider", angles.last(), { radius }, labelHeight, onAdd) {
                    Box(Modifier.size(NODE).background(cs.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Add, contentDescription = null, tint = cs.primary, modifier = Modifier.size(28.dp))
                    }
                }
            }
            Box(
                Modifier.clip(CircleShape).background(cs.surfaceContainer).semantics { contentDescription = "This phone, $me" },
            ) { Avatar(me, ME, ring = cs.primary, pic = myPic) }
        }
    }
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
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) { contentDescription = description },
    ) { picture() }
    val gap = NODE / 2 + labelHeight / 2 + 2.dp
    Text(
        name,
        style = MaterialTheme.typography.labelMedium,
        color = if (onClick == null) cs.onSurface else cs.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
        // The picture already says the name to a screen reader.
        modifier = Modifier.at(if (above) -gap else gap).width(LABEL_WIDTH).clearAndSetSemantics { },
    )
}
