package com.resonance.app

import android.graphics.Paint
import android.os.Trace
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import java.util.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private const val ParticleStride = 11
private const val MainGrains = 1500
private const val LargeGrains = 320
private const val LooseGrains = 240
private const val SmallGrains = 230
private const val SineTableSize = 2048
internal const val ScreenGrainLimit = 2100
private const val FullGrains = MainGrains + LargeGrains + LooseGrains
private val sineTable = FloatArray(SineTableSize) { sin(2 * PI * it / SineTableSize).toFloat() }
private fun wave(cycles: Float): Float = sineTable[(cycles * SineTableSize).toInt() and (SineTableSize - 1)]

private class CachedPlate(val full: List<FloatArray>? = null, val small: List<FloatArray>? = null)

private val sandCache = LruCache<String, CachedPlate>(20)

internal val LocalSandBudget = staticCompositionLocalOf<SandBudget?> { null }

/** A visible board has priority over thumbnails. Each group shares its remaining slice. */
internal class SandBudget {
    private data class Request(val count: Int, val priority: Int)
    private val requests = linkedMapOf<Any, Request>()
    private val visibleGrants = mutableStateMapOf<Any, Int>()

    fun granted(id: Any): Int = visibleGrants[id] ?: 0

    fun place(id: Any, count: Int, priority: Int) {
        val request = Request(count, priority)
        if (requests[id] == request || (count == 0 && id !in requests)) return
        if (count == 0) requests.remove(id) else requests[id] = request
        Snapshot.withMutableSnapshot {
            if (count == 0) visibleGrants.remove(id)
            var remaining = ScreenGrainLimit
            requests.entries.groupBy { it.value.priority }.toSortedMap(reverseOrder()).values.forEach { group ->
                val demand = group.sumOf { it.value.count }
                val supply = remaining.coerceAtMost(demand)
                var assigned = 0
                var cumulative = 0
                group.forEach { entry ->
                    cumulative += entry.value.count
                    val total = (cumulative.toLong() * supply / demand).toInt()
                    visibleGrants[entry.key] = total - assigned
                    assigned = total
                }
                remaining -= supply
            }
        }
    }
}

internal class SandAnimation(
    val renderer: HomeSandRenderer, val ticker: FrameTicker, val visible: Boolean, val playing: Boolean,
    val match: Float = Motion.DefaultMatch, val cold: Boolean = false, val systemMotion: Boolean = true,
    val onFirstPattern: () -> Unit = {}, val priority: Int = 1,
    val liveClarity: Boolean = false, val sigmaDp: Float? = null, val needleOrigin: Offset? = null
)

private suspend fun loadSand(trackId: String, compact: Boolean): List<FloatArray> {
    val cached = sandCache.get(trackId)?.let { if (compact) it.small else it.full }
    if (cached != null) return cached
    return withContext(Dispatchers.Default) {
        generateSand(trackId, compact, coroutineContext).also { generated ->
            synchronized(sandCache) {
                val entry = sandCache.get(trackId)
                sandCache.put(trackId, if (compact) CachedPlate(entry?.full, generated) else CachedPlate(generated, entry?.small))
            }
        }
    }
}

@Composable
internal fun SandPlate(trackId: String, modifier: Modifier = Modifier,
    ticker: FrameTicker? = null, fadeStartedAt: Long? = null,
    density: Float = 1f, opacity: Float = 1f, animated: Boolean = false, animation: SandAnimation? = null,
    grainCount: Int? = null, background: Color = ResonancePalette.plate) {
    val max = if (animation == null) SmallGrains else FullGrains
    val requested = grainCount?.coerceIn(0, max) ?: (max * density.coerceIn(0f, 1f)).toInt()
    WithSandBudget(modifier, requested, animation?.priority ?: 0) { placed, granted ->
        if (animation != null) AnimatedSandPlate(trackId, animation, animated, granted, placed, background, opacity)
        else CompactSandPlate(trackId, placed, ticker, fadeStartedAt, opacity, background, granted)
    }
}

@Composable
internal fun WithSandBudget(modifier: Modifier, requested: Int, priority: Int,
    content: @Composable (Modifier, () -> Int) -> Unit) {
    val budget = LocalSandBudget.current
    val id = remember { Any() }
    DisposableEffect(id, budget) { onDispose { budget?.place(id, 0, 0) } }
    val placed = modifier.onGloballyPositioned { coordinates ->
        budget?.place(id, if (coordinates.boundsInWindow().isEmpty) 0 else requested, priority)
    }
    content(placed) { budget?.granted(id) ?: requested }
}

@Composable
private fun CompactSandPlate(trackId: String, modifier: Modifier,
    ticker: FrameTicker?, fadeStartedAt: Long?, opacity: Float, background: Color, granted: () -> Int) {
    var layers by remember(trackId) { mutableStateOf(sandCache.get(trackId)?.small) }
    LaunchedEffect(trackId) { if (layers == null) layers = loadSand(trackId, compact = true) }
    val points = remember { FloatArray(SmallGrains * 2) }
    val exitFade = if (LocalResonanceMotion.current && ticker != null && fadeStartedAt != null) Modifier.graphicsLayer {
        alpha = 1f - Motion.progress(ticker.age(fadeStartedAt), Motion.BatchExit)
    } else Modifier
    Canvas(
        modifier.then(exitFade).clip(Corners.cover).background(background)
            .drawWithCache {
                val jitter = Space.restJitter.toPx()
                val particles = layers?.single()
                val paint = sandPaint(Space.smallGrain.toPx(), (opacity.coerceIn(0f, 1f) * 255).toInt())
                if (particles != null) {
                    for (index in 0 until SmallGrains) {
                        val offset = index * ParticleStride
                        points[index * 2] = particles[offset] * size.width + particles[offset + 2] * jitter
                        points[index * 2 + 1] = particles[offset + 1] * size.height + particles[offset + 3] * jitter
                    }
                }
                onDrawBehind {
                    if (particles != null) {
                        val count = granted()
                        if (count > 0) drawContext.canvas.nativeCanvas.drawPoints(points, 0, count * 2, paint)
                    }
                }
            }
    ) {}
}

internal class HomeSandRenderer {
    // These buffers belong to the board, so replacing a track only changes its immutable target pattern.
    private class Buffer(count: Int) {
        val from = FloatArray(count * 2)
        val points = FloatArray(count * 2)
    }
    private data class Pattern(val trackId: String, val layers: List<FloatArray>, val began: Long?, val firstEntry: Boolean)

    private val buffers = arrayOf(Buffer(MainGrains), Buffer(LargeGrains), Buffer(LooseGrains))
    private var pattern by mutableStateOf<Pattern?>(null)
    private var lastSize = Size.Zero
    private var strikeAt by mutableStateOf<Long?>(null)
    private val clarity = MotionFloat(Motion.sigma(Motion.DefaultMatch))
    private val amplitude = MotionFloat(0f)
    private var playStartedAt by mutableStateOf(0L)
    private var pausedAt = 0L
    private var needleAt by mutableStateOf<Long?>(null)
    private var wasPlaying = false

    fun strike(ticker: FrameTicker) { strikeAt = ticker.request(Motion.Strike, sand = true) }

    fun update(playing: Boolean, match: Float, ticker: FrameTicker, animate: Boolean, liveClarity: Boolean,
        sigmaDp: Float?, needle: Boolean) {
        if (playing && !wasPlaying) playStartedAt += ticker.time - pausedAt
        if (!playing && wasPlaying) pausedAt = ticker.time
        if (needle && playing && animate && !wasPlaying) needleAt = ticker.request(Motion.Needle, sand = true)
        wasPlaying = playing
        amplitude.update(if (playing && animate) 1f else 0f, Motion.SandRest, Motion.settle, ticker, animate, sand = true)
        clarity.update(sigmaDp ?: Motion.sigma(match), Motion.Clarity, Motion.responsive, ticker, animate && !liveClarity, sand = true)
    }

    fun setPattern(trackId: String, layers: List<FloatArray>, cold: Boolean, ticker: FrameTicker, animate: Boolean) {
        val before = pattern
        if (before?.trackId == trackId && !(cold && animate && before.began == null)) return
        for (layer in buffers.indices) {
            val buffer = buffers[layer]
            val particles = layers[layer]
            for (index in 0 until buffer.from.size / 2) {
                val point = index * 2
                val offset = index * ParticleStride
                buffer.from[point] = when {
                    cold -> particles[offset + 7]
                    before != null && lastSize.width > 0f -> buffer.points[point] / lastSize.width
                    else -> particles[offset]
                }
                buffer.from[point + 1] = when {
                    cold -> 0f
                    before != null && lastSize.height > 0f -> buffer.points[point + 1] / lastSize.height
                    else -> particles[offset + 1]
                }
            }
        }
        pattern = Pattern(trackId, layers, if (animate && (cold || before != null))
            ticker.request(Motion.TrackChange, sand = true) else null, cold)
    }

    fun gatherStartedAt(trackId: String): Long? = pattern?.takeIf { it.trackId == trackId }?.began
    fun finishGather(trackId: String, startedAt: Long): Boolean {
        val current = pattern ?: return false
        if (current.trackId != trackId || current.began != startedAt) return false
        pattern = current.copy(began = null)
        return true
    }

    fun settle() {
        val current = pattern
        if (current?.began != null) pattern = current.copy(began = null)
        if (strikeAt != null) strikeAt = null
        if (needleAt != null) needleAt = null
    }

    fun draw(canvas: android.graphics.Canvas, size: Size, density: Float, ticker: FrameTicker,
        paints: Array<Paint>, animate: Boolean, limit: Int, live: Boolean, needleOrigin: Offset?, ring: Paint) {
        val current = pattern ?: return
        val begin = current.began
        val age = if (animate && begin != null) {
            ticker.age(begin, sand = true)
        } else Motion.TrackChange.toFloat()
        val scatter = if (age < Motion.Scatter) Motion.accelerate.transform(Motion.progress(age, Motion.Scatter)) else 1f
        val now = if (animate) ticker.sandTime else 0L
        val strike = strikeAt
        val displacement = if (animate && strike != null) Motion.knock(ticker.age(strike, sand = true)) * density else 0f
        val sigma = (if (animate) clarity.value(now) else clarity.value(Long.MAX_VALUE)) * density
        val playTime = ((if (wasPlaying) now else pausedAt) - playStartedAt).coerceAtLeast(0) / 1_000_000_000f
        val vibration = if (animate) {
            val audioAmplitude = if (live) Motion.mix(.4f, 2f, ResonanceEngine.level) else Motion.sandAmplitude(playTime)
            amplitude.value(now) * audioAmplitude * density
        } else 0f
        // The large record decks share the existing grain pool, scatter and settling physics.
        val tide = needleOrigin != null
        val swell = if (tide && animate) amplitude.value(now) * ResonanceEngine.level else 0f
        val reduce = animate && ticker.reducedQuality
        val waveStart = if (needleOrigin != null && animate) begin?.takeUnless { current.firstEntry } ?: needleAt else null
        val wavePhase = waveStart?.let { Motion.progress(ticker.age(it, sand = true), Motion.Needle) } ?: 1f
        val pulse = (1f - wavePhase) * (1f - wavePhase)
        val originX = (needleOrigin?.x ?: .5f) * size.width
        val originY = (needleOrigin?.y ?: .5f) * size.height
        val reachX = maxOf(originX, size.width - originX)
        val reachY = maxOf(originY, size.height - originY)
        val ringRadius = sqrt(reachX * reachX + reachY * reachY) * Motion.settle.transform(wavePhase)
        val band = (minOf(size.width, size.height) * .22f).coerceAtLeast(1f)
        if (pulse > .005f) {
            ring.alpha = (pulse * 190).toInt()
            canvas.drawCircle(originX, originY, ringRadius, ring)
        }
        lastSize = size

        for (layerIndex in buffers.indices) {
            val points = buffers[layerIndex].points
            val from = buffers[layerIndex].from
            val particles = current.layers[layerIndex]
            val count = ((points.size / 2) * minOf(limit, if (reduce) FullGrains / 2 else FullGrains)) / FullGrains
            for (index in 0 until count) {
                val offset = index * ParticleStride
                val point = index * 2
                val targetX = if (tide) particles[offset + 7] else particles[offset]
                val targetY = if (tide) {
                    val phase = targetX + layerIndex * .055f
                    val crest = wave(phase * 1.27f - playTime * .105f)
                    val foam = wave(phase * 2.6f + playTime * .16f)
                    val spread = (particles[offset + 1] - .5f) * (.09f + .15f * particles[offset + 5])
                    .52f + crest * (.10f + .075f * swell) + foam * .032f + spread * (1f + swell)
                } else particles[offset + 1]
                val scatteredX = particles[offset + 7]
                val scatteredY = particles[offset + 8]
                var x = targetX
                var y = targetY
                val shake = if (vibration > 0f) vibration * wave(particles[offset + 6] * playTime + particles[offset + 4]) else 0f
                var noise = 1f
                if (age < Motion.Scatter) {
                    x = Motion.mix(from[point], scatteredX, scatter)
                    val fall = if (current.firstEntry) Motion.progress(age, Motion.Scatter) else scatter
                    y = Motion.mix(from[point + 1], scatteredY, fall)
                    noise = 0f
                } else if (age < Motion.TrackChange) {
                    val distance = if (needleOrigin != null && !current.firstEntry) {
                        val dx = targetX - needleOrigin.x
                        val dy = targetY - needleOrigin.y
                        (.75f * sqrt(dx * dx + dy * dy) + .15f * particles[offset + 5]).coerceAtMost(1f)
                    } else particles[offset + 5]
                    val delay = distance * Motion.ParticleDelay
                    noise = Motion.settle.transform(Motion.progress(age - Motion.Scatter - delay, Motion.Gather))
                    x = Motion.mix(scatteredX, targetX, noise)
                    y = Motion.mix(scatteredY, targetY, noise)
                }
                val radialX = (x - .5f) * size.width
                val radialY = (y - .5f) * size.height
                val radial = if (displacement != 0f)
                    displacement / sqrt(radialX * radialX + radialY * radialY).coerceAtLeast(1f) else 0f
                val waveX = x * size.width - originX
                val waveY = y * size.height - originY
                val shift = if (pulse > .005f) {
                    val distance = sqrt(waveX * waveX + waveY * waveY).coerceAtLeast(1f)
                    val edge = (1f - abs(distance - ringRadius) / band).coerceAtLeast(0f)
                    22f * density * pulse * edge * edge / distance
                } else 0f
                points[point] = x * size.width + particles[offset + 2] * sigma * noise +
                    particles[offset + 9] * shake * noise + radialX * radial + waveX * shift
                points[point + 1] = y * size.height + particles[offset + 3] * sigma * noise +
                    particles[offset + 10] * shake * noise + radialY * radial + waveY * shift
            }
            canvas.drawPoints(points, 0, count * 2, paints[layerIndex])
        }
    }
}

@Composable
private fun AnimatedSandPlate(trackId: String, animation: SandAnimation, live: Boolean, granted: () -> Int,
    modifier: Modifier, background: Color, opacity: Float) {
    val renderer = animation.renderer
    val ticker = animation.ticker
    val visible = animation.visible
    val playing = if (live) ResonanceEngine.isPlaying else animation.playing
    val match = animation.match
    val cold = animation.cold
    val systemMotion = animation.systemMotion
    val onFirstPattern = animation.onFirstPattern
    val view = LocalView.current
    val animate = LocalResonanceMotion.current && visible
    val owner = remember { Any() }
    DisposableEffect(owner, live, animate) {
        if (live && animate) ResonanceEngine.subscribe(owner, true)
        onDispose { if (live && animate) ResonanceEngine.subscribe(owner, false) }
    }
    var loaded by remember(trackId) { mutableStateOf(sandCache.get(trackId)?.full) }
    LaunchedEffect(trackId) { if (loaded == null) loaded = loadSand(trackId, compact = false) }
    LaunchedEffect(trackId, loaded, animate, cold, systemMotion) {
        loaded?.let { layers ->
            renderer.setPattern(trackId, layers, cold, ticker, animate)
            if (cold && (animate || !systemMotion)) onFirstPattern()
        }
    }
    LaunchedEffect(playing, match, animate, animation.liveClarity, animation.sigmaDp, animation.needleOrigin) {
        if (!animate) {
            renderer.settle()
        }
        renderer.update(playing, match, ticker, animate, animation.liveClarity, animation.sigmaDp, animation.needleOrigin != null)
    }
    val gatherStarted = renderer.gatherStartedAt(trackId)
    LaunchedEffect(trackId, gatherStarted, live, animate, view) {
        if (!live || !animate || gatherStarted == null) return@LaunchedEffect
        snapshotFlow { ticker.age(gatherStarted, sand = true) >= Motion.TrackChange }.first { it }
        if (renderer.finishGather(trackId, gatherStarted)) view.resonanceHaptic(confirmation = true)
    }
    Canvas(modifier.clip(Corners.plate).background(background).drawWithCache {
        val paints = arrayOf(sandPaint(Space.mainGrain.toPx(), (255 * opacity).toInt()),
            sandPaint(Space.largeGrain.toPx(), (255 * opacity).toInt()), sandPaint(Space.looseGrain.toPx(), (89 * opacity).toInt()))
        val scale = density
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ResonancePalette.signal.toArgb()
            style = Paint.Style.STROKE
            strokeWidth = Space.focus.toPx()
        }
        onDrawBehind {
            val limit = granted()
            if (limit == 0) return@onDrawBehind
            if (animate) {
                val startedAt = System.nanoTime()
                Trace.beginSection("ResonanceSandPlate")
                try {
                    renderer.draw(drawContext.canvas.nativeCanvas, size, scale, ticker, paints, true, limit, live,
                        animation.needleOrigin, ring)
                } finally {
                    Trace.endSection()
                }
                ticker.reportFrame(System.nanoTime() - startedAt)
            } else {
                renderer.draw(drawContext.canvas.nativeCanvas, size, scale, ticker, paints, false, limit, live,
                    animation.needleOrigin, ring)
            }
        }
    }) {}
}

internal fun sandPaint(radius: Float, opacity: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = ResonancePalette.sand.toArgb()
    alpha = opacity
    strokeWidth = radius * 2
    strokeCap = Paint.Cap.ROUND
}

internal fun chladniMode(seed: String): Pair<Int, Int> {
    val hash = seed.hashCode() and Int.MAX_VALUE
    val n = 1 + hash % 5
    val candidate = 1 + (hash shr 8) % 6
    return n to if (candidate == n) candidate % 6 + 1 else candidate
}

private fun generateSand(trackId: String, compact: Boolean, context: CoroutineContext): List<FloatArray> {
    val hash = trackId.hashCode() and Int.MAX_VALUE
    val (n, m) = chladniMode(trackId)
    val random = Random(hash.toLong())
    val dynamics = Random(hash.toLong() xor 0x517cc1b7L)
    val nPi = n * PI
    val mPi = m * PI

    fun layer(count: Int, epsilon: Double?): FloatArray {
        val particles = FloatArray(count * ParticleStride)
        for (index in 0 until count) {
            if (index % 128 == 0) context.ensureActive()
            var x: Double
            var y: Double
            do {
                x = random.nextDouble()
                y = random.nextDouble()
            } while (epsilon != null &&
                abs(cos(nPi * x) * cos(mPi * y) - cos(mPi * x) * cos(nPi * y)) >= epsilon * random.nextDouble())
            val offset = index * ParticleStride
            particles[offset] = x.toFloat()
            particles[offset + 1] = y.toFloat()
            // Offsets in standard deviations, phase in cycles, and normalized delay.
            particles[offset + 2] = random.nextGaussian().toFloat()
            particles[offset + 3] = random.nextGaussian().toFloat()
            particles[offset + 4] = random.nextDouble().toFloat()
            particles[offset + 5] = random.nextFloat()
            particles[offset + 6] = 6f + 3f * dynamics.nextFloat()
            particles[offset + 7] = dynamics.nextFloat()
            particles[offset + 8] = dynamics.nextFloat()
            val direction = 2 * PI * dynamics.nextDouble()
            particles[offset + 9] = cos(direction).toFloat()
            particles[offset + 10] = sin(direction).toFloat()
        }
        return particles
    }

    return if (compact) listOf(layer(SmallGrains, .40)) else listOf(
        layer(MainGrains, .40),
        layer(LargeGrains, .12),
        layer(LooseGrains, null)
    )
}
