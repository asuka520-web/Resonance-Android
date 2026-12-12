package com.resonance.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset

// Let the artwork span the page while text keeps the same gutters as the list.
internal fun Modifier.edgeToEdgeArt() = layout { measurable, constraints ->
    val inset = Space.x5.roundToPx()
    val child = measurable.measure(constraints.offset(horizontal = inset * 2))
    layout(child.width - inset * 2, child.height) { child.place(-inset, 0) }
}

@Composable
internal fun TideBackdrop(cover: ArtworkLoad, modifier: Modifier, visible: Boolean) {
    val ink = ResonancePalette.ink
    Box(modifier.background(Brush.verticalGradient(listOf(
        ResonancePalette.fieldOuter, ResonancePalette.fieldCenter, ResonancePalette.signal,
        ResonancePalette.fieldCenter, ink
    )))) {
        ArtworkTransition(cover, Modifier.matchParentSize(), RectangleShape, visible = visible, focus = true)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to ink.copy(alpha = .82f), .32f to ink.copy(alpha = .20f),
            .54f to ink.copy(alpha = .15f), .81f to ink.copy(alpha = .88f), 1f to ink
        )))
    }
}

@Composable
internal fun TideDisc(
    cover: ArtworkLoad, visible: Boolean, playing: Boolean, modifier: Modifier,
    onPrevious: (() -> Unit)?, onNext: (() -> Unit)?, onExpand: (() -> Unit)? = null
) {
    val ticker = ResonanceEngine.clock
    val active = visible && LocalResonanceMotion.current && playing
    val interaction = remember { MutableInteractionSource() }
    val next by rememberUpdatedState(onNext)
    val previous by rememberUpdatedState(onPrevious)
    val tap = if (onExpand == null) Modifier else Modifier.clickable(
        interaction, indication = null, role = Role.Button, onClickLabel = "展开完整播放器", onClick = onExpand
    )
    val swipe = if (onNext == null) Modifier else Modifier.pointerInput(Unit) {
        var dx = 0f
        val threshold = Motion.SwipeDistanceDp.dp.toPx()
        detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = {
            if (dx < -threshold) next?.invoke() else if (dx > threshold) previous?.invoke()
        }) { change, distance -> change.consume(); dx += distance }
    }
    val light = ResonancePalette.sand
    val shade = ResonancePalette.ink
    val period = Motion.DiscPeriodMs * Motion.NanosPerMs
    // Only the optical layer turns. Text printed on the sleeve stays upright.
    val dial = remember { DiscAngle() }
    Box(modifier.clip(CircleShape).then(tap).then(swipe).resonancePress(interaction),
        contentAlignment = Alignment.Center) {
        ArtworkTransition(cover, Modifier.matchParentSize(), CircleShape, visible = visible, focus = true)
        Box(Modifier.matchParentSize().drawWithCache {
            val radius = size.minDimension / 2
            val groove = Stroke(Space.smallGrain.toPx(), pathEffect = PathEffect.dashPathEffect(
                floatArrayOf(Space.thin.toPx(), Space.focus.toPx())))
            val rim = Stroke(Space.thin.toPx())
            val fade = Brush.radialGradient(listOf(shade.copy(.28f), shade.copy(.06f), light.copy(.13f)))
            onDrawBehind {
                drawCircle(fade)
                repeat(40) { i ->
                    drawCircle(light.copy(if (i % 5 == 0) .72f else .48f), radius * (.408f + i * .0146f), style = groove)
                }
                drawCircle(light.copy(.85f), radius - rim.width / 2, style = rim)
            }
        })
        Box(Modifier.matchParentSize().graphicsLayer {
            rotationZ = dial.angle(if (active) ticker.sandTime else -1L, period)
        }.background(Brush.sweepGradient(listOf(light.copy(.05f), light.copy(.34f),
            Color.Transparent, shade.copy(.14f), light.copy(.05f), light.copy(.36f),
            Color.Transparent, shade.copy(.12f), light.copy(.05f))), CircleShape))
        Box(Modifier.fillMaxSize(.40f).clip(CircleShape).background(shade.copy(.22f))
            .border(Space.thin, light.copy(.55f), CircleShape), contentAlignment = Alignment.Center) {
            ArtworkTransition(cover, Modifier.matchParentSize().graphicsLayer { alpha = .65f }.blur(Space.frost), CircleShape, visible = visible)
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                listOf(light.copy(.42f), light.copy(.06f), ResonancePalette.signal.copy(.32f)))))
            Box(Modifier.fillMaxSize(.13f).background(shade.copy(.8f), CircleShape)
                .border(Space.thin, light, CircleShape))
        }
    }
}

private class DiscAngle {
    private var last = -1L
    private var elapsed = 0L
    fun angle(now: Long, period: Long): Float {
        val previous = last
        if (now >= 0 && previous >= 0) {
            val speed = .38f + ResonanceEngine.level * 1.18f
            elapsed = (elapsed + ((now - previous) * speed).toLong()) % period
        }
        last = now
        return 360f * elapsed / period
    }
}

@Composable
internal fun DiscoveryFeature(song: QqCatalogueTrack, onPlay: () -> Unit) {
    val cover = rememberArtworkLoad(song)
    val press = remember { MutableInteractionSource() }
    Box(Modifier.fillMaxWidth().aspectRatio(1.9f).resonancePress(press).clip(Corners.dock)
        .clickable(press, null, role = Role.Button, onClick = onPlay)
        .background(Brush.linearGradient(listOf(ResonancePalette.fieldCenter, ResonancePalette.fieldOuter)))) {
        if (cover.image == null) SandPlate(song.mid, Modifier.matchParentSize(), background = Color.Transparent)
        ArtworkTransition(cover, Modifier.matchParentSize(), Corners.dock)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            listOf(Color.Transparent, ResonancePalette.ink.copy(.95f)))))
        Row(Modifier.align(Alignment.BottomStart).padding(Space.x4), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                ResonanceText(song.name, TypeSize.song, weight = FontWeight.ExtraBold, english = true)
                ResonanceText(song.artist, TypeSize.body, english = true)
            }
            Box(Modifier.size(Space.favoriteDisk).background(ResonancePalette.sand, CircleShape),
                contentAlignment = Alignment.Center) { Glyph(ResonanceGlyph.PLAY, color = ResonancePalette.ink) }
        }
    }
}

@Composable
internal fun CollectionShelf(songs: List<QqCatalogueTrack>) {
    Box(Modifier.fillMaxWidth().height(Space.collectionHeight).clip(Corners.dock)
        .background(Brush.linearGradient(listOf(ResonancePalette.fieldCenter, ResonancePalette.surface)))
        .padding(horizontal = Space.x5), contentAlignment = Alignment.CenterStart) {
        Column(Modifier.fillMaxWidth(.45f)) {
            ResonanceText("${songs.size} 首", TypeSize.song, weight = FontWeight.ExtraBold, english = true)
            ResonanceText("喜欢的音乐", TypeSize.action)
        }
        for (i in minOf(songs.lastIndex, 2) downTo 0) {
            val art = rememberArtworkLoad(songs[i])
            Box(Modifier.align(Alignment.CenterEnd).offset(x = Space.x4 * (i - 2))
                .size(Space.touch * 2).graphicsLayer { rotationZ = i * 10f - 8f; shadowElevation = Space.x2.toPx()
                    shape = Corners.dockCover; clip = true }.background(ResonancePalette.plate)) {
                if (art.image == null) SandPlate(songs[i].mid, Modifier.matchParentSize())
                ArtworkTransition(art, Modifier.matchParentSize(), Corners.dockCover)
            }
        }
    }
}
