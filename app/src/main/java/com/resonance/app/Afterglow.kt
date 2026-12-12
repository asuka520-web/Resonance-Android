package com.resonance.app

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.sin
import kotlin.random.Random

private val skies = intArrayOf(
    R.drawable.afterglow_0, R.drawable.afterglow_1, R.drawable.afterglow_2, R.drawable.afterglow_3,
    R.drawable.afterglow_4, R.drawable.afterglow_5, R.drawable.afterglow_6, R.drawable.afterglow_7
)
private val scenes = LruCache<Int, ImageBitmap>(2)
internal val LocalGlow = staticCompositionLocalOf { ResonancePalette.signal }

// Keep an initial sunset, then give every song a repeatable landscape.
@Composable
internal fun rememberSky(mid: String): Int {
    val first = remember { mutableStateOf("") }
    SideEffect { if (first.value.isEmpty() && mid.isNotEmpty()) first.value = mid }
    if (first.value.isEmpty() || mid.isEmpty() || mid == first.value) return 0
    return 1 + (mid.hashCode() and Int.MAX_VALUE) % (skies.size - 1)
}

internal fun Modifier.skipGesture(previous: () -> Unit, next: () -> Unit): Modifier = pointerInput(previous, next) {
    var dx = 0f
    detectHorizontalDragGestures(
        onDragStart = { dx = 0f },
        onDragEnd = {
            val limit = Motion.SwipeDistanceDp * density
            if (dx < -limit) next() else if (dx > limit) previous()
        }
    ) { change, delta -> change.consume(); dx += delta }
}

@Composable
internal fun AfterglowScene(sky: Int, visible: Boolean, playing: Boolean, strike: Long?, modifier: Modifier) {
    val resources = LocalContext.current.resources
    var image by remember { mutableStateOf(scenes.get(sky)) }
    LaunchedEffect(sky) {
        image = scenes.get(sky) ?: withContext(Dispatchers.Default) {
            BitmapFactory.decodeResource(resources, skies[sky]).asImageBitmap().also { scenes.put(sky, it) }
        }
    }
    val active = visible && LocalResonanceMotion.current
    val ticker = ResonanceEngine.clock
    val owner = remember { Any() }
    DisposableEffect(active) {
        if (active) ResonanceEngine.subscribe(owner, true)
        onDispose { ResonanceEngine.subscribe(owner, false) }
    }
    Box(modifier.clip(RectangleShape)) {
        AnimatedContent(image, Modifier.matchParentSize(), transitionSpec = {
            if (!active) EnterTransition.None togetherWith ExitTransition.None
            else (fadeIn(tween(Motion.SkyFade)) + scaleIn(tween(Motion.SkyFade, easing = Motion.settle), 1.075f)) togetherWith
                fadeOut(tween(Motion.SkyFade))
        }, label = "landscape") { bitmap ->
            if (bitmap != null) Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            else Box(Modifier.fillMaxSize().background(ResonancePalette.fieldOuter))
        }
        Canvas(Modifier.matchParentSize()) {
            val time = if (active) ticker.sandTime else 0L
            val phase = time / 1_000_000_000f
            val level = if (active && playing) ResonanceEngine.level else 0f
            val flash = if (active && strike != null) 1f - Motion.progress(ticker.age(strike, sand = true), Motion.Strike) else 0f
            val w = size.width
            val sun = Offset(w * .62f, w * .399f)
            val radius = w * .205f
            val light = ResonancePalette.sand
            drawCircle(light.copy(alpha = level * .13f + flash * .16f), radius * (1.01f + .065f * level + .2f * flash), sun)
            for (i in 0 until 40) {
                val x = sun.x + radius * (.05f + .19f * sin(i * 10f + phase))
                val y = w * (.65f + .049f * i / 40)
                drawLine(light.copy(alpha = .36f + level * .5f), Offset(x, y),
                    Offset(x + radius * (.08f + .065f * sin(i + phase * 2)), y), Space.smallGrain.toPx())
            }
            if (sky == 1 || sky == 4 || sky == 6) {
                repeat(3) { i ->
                    val t = (phase * .17f + i * .41f) % 1f
                    val pos = sun + Offset(2f - i * 1.85f - t * 1.4f, -1.7f + i * .18f + t * .79f) * radius
                    val glow = sin(t * 3.14159f)
                    drawLine(light.copy(alpha = glow * glow * glow * glow), pos,
                        pos + Offset(.25f, -.14f) * radius, Space.thin.toPx())
                }
            } else {
                repeat(9) { i ->
                    val wing = sin(i * 4.81f + phase * 5)
                    val v = Space.thin.toPx() * (.42f + i % 4 * .14f)
                    val pos = sun + Offset(-.66f - .184f * i + .18f * sin(phase * .28f + i * .35f),
                        -.02f + .41f * sin(i * .43f - 1.9f) + .055f * sin(phase * .76f + i)) * radius
                    drawLine(ResonancePalette.ink, pos, pos - Offset(8f, 3f + 3f * wing) * v, 1.5f * v, StrokeCap.Round)
                    drawLine(ResonancePalette.ink, pos, pos + Offset(8f, -5f - 3f * wing) * v, 1.5f * v, StrokeCap.Round)
                }
            }
        }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            .74f to Color.Transparent, 1f to ResonancePalette.ink)))
    }
}

@Composable
internal fun SleeveTitle(name: String, large: Boolean) {
    val font = when {
        name.length > 16 -> TypeSize.song
        name.length > 8 -> TypeSize.deckTitle
        large -> TypeSize.sunTitle
        else -> TypeSize.companionNumber
    }
    Text(name, color = ResonancePalette.sand, fontSize = font, lineHeight = font * 1.06f,
        fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, letterSpacing = TypeSize.logoTracking,
        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = Space.x2))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SoundTimeline(song: QqCatalogueTrack, clock: State<PlaybackClock>, total: Long, seek: (Float) -> Unit) {
    var drag by remember(song.mid) { mutableStateOf<Float?>(null) }
    val position = clock.value.takeIf { it.mid == song.mid }?.positionMs ?: 0L
    val duration = total.coerceAtLeast(0)
    val progress = drag ?: (position.toFloat() / duration.coerceAtLeast(1)).coerceIn(0f, 1f)
    val bars = remember(song.mid) {
        val random = Random(song.mid.hashCode())
        FloatArray(76) { i -> .10f + (.57f + .28f * sin(i * .3f)) * random.nextFloat() }
    }
    val accent = LocalGlow.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
        ResonanceText(formatPlaybackTime((duration * progress).toLong()), TypeSize.secondary, english = true)
        Slider(progress, onValueChange = { drag = it }, onValueChangeFinished = { drag?.let(seek); drag = null },
            modifier = Modifier.weight(1f).height(Space.touch), enabled = duration > 0,
            thumb = { Box(Modifier.size(Space.logoStroke, Space.navPillHeight).background(accent, CircleShape)) },
            track = { state ->
                Canvas(Modifier.fillMaxWidth().height(Space.x8)) {
                    bars.forEachIndexed { i, h ->
                        val x = size.width * i / bars.size
                        val dy = center.y * h
                        drawLine(if (x < state.value * size.width) accent else ResonancePalette.sand.copy(.48f),
                            Offset(x, center.y - dy), Offset(x, center.y + dy), Space.focus.toPx(), StrokeCap.Round)
                    }
                }
            })
        ResonanceText(formatPlaybackTime(duration), TypeSize.secondary, english = true)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RecommendationSleeve(song: QqCatalogueTrack, reason: String, unfamiliar: Boolean,
    onPlay: () -> Unit, details: () -> Unit) {
    val cover = rememberArtworkLoad(song)
    val interaction = remember { MutableInteractionSource() }
    Column(Modifier.width(Space.sleeve).combinedClickable(interaction, null, role = Role.Button,
        onClick = onPlay, onLongClick = details, onLongClickLabel = "歌曲详情").resonancePress(interaction),
        verticalArrangement = Arrangement.spacedBy(Space.x1)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(Corners.cover)) {
            if (cover.image == null) SandPlate(song.mid, Modifier.matchParentSize())
            ArtworkTransition(cover, Modifier.matchParentSize(), Corners.cover)
        }
        ResonanceText(song.name, TypeSize.track, weight = androidx.compose.ui.text.font.FontWeight.Bold, english = true)
        ResonanceText(if (unfamiliar) "新歌候选 · " + song.artist else song.artist,
            TypeSize.secondary, color = ResonancePalette.muted, english = true)
        if (reason.isNotBlank()) ResonanceText(reason, TypeSize.secondary, color = LocalGlow.current, lines = 2)
    }
}
