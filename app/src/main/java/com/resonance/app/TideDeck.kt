package com.resonance.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.shadow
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
        ResonancePalette.fieldOuter, ResonancePalette.fieldCenter, LocalGlow.current,
        ResonancePalette.fieldCenter, ink
    )))) {
        ArtworkTransition(cover, Modifier.matchParentSize().blur(Space.x8), RectangleShape, visible = visible, focus = true)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to ink.copy(alpha = .82f), .32f to ink.copy(alpha = .20f),
            .54f to ink.copy(alpha = .15f), .81f to ink.copy(alpha = .88f), 1f to ink
        )))
    }
}

@Composable
internal fun Vinyl(cover: ArtworkLoad, visible: Boolean, playing: Boolean, modifier: Modifier) {
    val ticker = ResonanceEngine.clock
    val active = visible && LocalResonanceMotion.current && playing
    val light = ResonancePalette.sand
    val shade = ResonancePalette.vinyl
    val period = Motion.DiscPeriodMs * Motion.NanosPerMs
    val dial = remember { DiscAngle() }
    Box(modifier.shadow(Space.x3, CircleShape).clip(CircleShape).background(shade),
        contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().graphicsLayer {
            rotationZ = dial.angle(if (active) ticker.sandTime else -1L, period)
        }.background(Brush.sweepGradient(listOf(shade, light.copy(.26f), shade, light.copy(.08f),
            shade, light.copy(.22f), shade, light.copy(.06f), shade)), CircleShape)
            .drawWithCache {
                val stroke = Stroke(Space.smallGrain.toPx())
                val radius = size.minDimension / 2
                onDrawBehind {
                    repeat(42) { i ->
                        drawCircle(light.copy(if (i % 7 == 0) .23f else .11f),
                            radius * (.405f + i * .014f), style = stroke)
                    }
                    drawCircle(light.copy(.36f), radius - stroke.width, style = stroke)
                }
            })
        Box(Modifier.fillMaxSize(.38f).clip(CircleShape).background(LocalGlow.current),
            contentAlignment = Alignment.Center) {
            ArtworkTransition(cover, Modifier.matchParentSize(), CircleShape, visible = visible)
            Box(Modifier.fillMaxSize(.13f).background(shade, CircleShape).border(Space.thin, light, CircleShape))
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
internal fun CollectionShelf(songs: List<QqCatalogueTrack>, onPlay: (QqCatalogueTrack) -> Unit) {
    Box(Modifier.fillMaxWidth().height(Space.collectionHeight).clip(Corners.dock)
        .background(Brush.linearGradient(listOf(ResonancePalette.fieldCenter, ResonancePalette.surface)))
        .padding(horizontal = Space.x5), contentAlignment = Alignment.CenterStart) {
        Column(Modifier.fillMaxWidth(.45f)) {
            ResonanceText("${songs.size} 首", TypeSize.song, weight = FontWeight.ExtraBold, english = true)
            ResonanceText("喜欢的音乐", TypeSize.action)
        }
        var dealt by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { dealt = true }
        for (i in minOf(songs.lastIndex, 2) downTo 0) {
            val spread = resonanceAnimatedValue(if (dealt) 1f else 0f, Motion.SharedArtwork + i * Motion.Press, Motion.release, "sleeves")
            val art = rememberArtworkLoad(songs[i])
            Box(Modifier.align(Alignment.CenterEnd).offset(x = Space.x4 * (i - 2))
                .size(Space.touch * 2).clickable(onClickLabel = "播放" + songs[i].name) { onPlay(songs[i]) }.graphicsLayer { rotationZ = (i * 10f - 8f) * spread.value; translationX = (2-i) * Space.x4.toPx() * (1f - spread.value); shadowElevation = Space.x2.toPx()
                    shape = Corners.dockCover; clip = true }.background(ResonancePalette.plate)) {
                if (art.image == null) SandPlate(songs[i].mid, Modifier.matchParentSize())
                ArtworkTransition(art, Modifier.matchParentSize(), Corners.dockCover)
            }
        }
    }
}
