package com.resonance.app

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer

@UnstableApi
internal class AudioProbeRenderers(context: Context, private val probe: PlaybackAudioProbe) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink? =
        super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)?.let { PlaybackAudioProbeSink(it, probe) }
}

@UnstableApi
private class PlaybackAudioProbeSink(sink: AudioSink, private val probe: PlaybackAudioProbe) : ForwardingAudioSink(sink) {
    private var rate = 0
    private var channels = 0
    private var streamOffsetUs = C.TIME_UNSET
    private var pending: ByteBuffer? = null
    private var bufferStart = 0

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
        val supported = inputFormat.sampleMimeType == MimeTypes.AUDIO_RAW && inputFormat.pcmEncoding == C.ENCODING_PCM_16BIT
        rate = if (supported) inputFormat.sampleRate.coerceAtLeast(0) else 0
        channels = if (supported) inputFormat.channelCount.coerceAtLeast(0) else 0
        probe.clearWindows()
    }

    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
        super.setOutputStreamOffsetUs(outputStreamOffsetUs)
        if (streamOffsetUs != outputStreamOffsetUs) probe.clearWindows()
        streamOffsetUs = outputStreamOffsetUs
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        val start = buffer.position()
        if (buffer !== pending) bufferStart = start
        val finished = super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        pending = if (finished) null else buffer
        val end = buffer.position()
        if (TideMeter.visible && rate > 0 && channels > 0 && end > start) {
            TideMeter.sample(buffer, start, end, channels)
        }
        if (probe.active && rate > 0 && channels > 0 && end > start &&
            streamOffsetUs != C.TIME_UNSET && presentationTimeUs != C.TIME_UNSET
        ) {
            val frameBytes = channels * 2
            val skippedFrames = (start - bufferStart + frameBytes - 1) / frameBytes
            val alignedStart = bufferStart + skippedFrames * frameBytes
            val positionUs = presentationTimeUs - streamOffsetUs + skippedFrames * 1_000_000L / rate
            probe.consume(buffer, alignedStart, end, positionUs, rate, channels)
        }
        return finished
    }

    override fun flush() {
        TideMeter.clear()
        pending = null
        probe.clearWindows()
        super.flush()
    }

    override fun reset() {
        TideMeter.clear()
        pending = null
        rate = 0
        channels = 0
        streamOffsetUs = C.TIME_UNSET
        probe.clearWindows()
        super.reset()
    }
}

// Read a bounded set of already consumed PCM frames. Never move the decoder's cursor or retain audio.
internal object TideMeter {
    @Volatile var visible = false
    @Volatile private var sampledAt = 0L
    @Volatile private var value = 0f

    fun sample(buffer: ByteBuffer, start: Int, end: Int, channels: Int) {
        val frameSize = 2 * channels
        val frames = (end - start) / frameSize
        if (frames == 0) return
        val stride = (frames + 63) / 64
        var energy = 0f
        var count = 0
        var frame = 0
        while (frame < frames) {
            val pos = start + frame * frameSize
            val v = buffer.getShort(pos) / 32768f
            energy += v * v
            count++
            frame += stride
        }
        val level = (kotlin.math.sqrt(energy / count) * 4f).coerceAtMost(1f)
        value += (level - value) * if (level > value) .68f else .18f
        sampledAt = System.nanoTime()
    }

    fun read(): Float? {
        val stamp = sampledAt
        return if (stamp != 0L && System.nanoTime() - stamp < 500_000_000L) value else null
    }

    fun clear() {
        sampledAt = 0L
        value = 0f
    }
}
