package com.app.euristic.audio

import io.github.jaredmdobson.concentus.OpusDecoder
import java.io.File

data class OpusProbe(
    val sampleRate: Int,
    val channels: Int,
    val framesDecoded: Int,
    val samplesPerChannel: Int,
    val peakAmplitude: Int,
    val valid: Boolean,
)

/**
 * Concentus (pure-Java Opus) fallback decoder.
 *
 * Real use: validate/preview local .opus files and decode raw Opus packets
 * when the platform codec path is unavailable. It intentionally does NOT
 * pretend to plug into ExoPlayer: Media3 needs a custom Renderer +
 * MediaCodecAdapter to use a software decoder in the playback pipeline,
 * which is playback-owner territory. This object is the decode engine such
 * a renderer (or a preview/validation UI) calls.
 */
object OpusFallback {
    /** Decode one raw Opus packet to interleaved 16-bit PCM. */
    fun decodeFrame(
        packet: ByteArray,
        sampleRate: Int = 48_000,
        channels: Int = 2,
        maxFrameSamples: Int = 5_760,
    ): ShortArray? = runCatching {
        val decoder = OpusDecoder(sampleRate, channels)
        val pcm = ShortArray(maxFrameSamples * channels)
        val decoded = decoder.decode(packet, 0, packet.size, pcm, 0, maxFrameSamples, false)
        if (decoded <= 0) null else pcm.copyOf(decoded * channels)
    }.getOrNull()

    /** Stateful stream decoder for a sequence of packets (one decoder). */
    class StreamDecoder(
        private val sampleRate: Int = 48_000,
        private val channels: Int = 2,
    ) {
        private val decoder = OpusDecoder(sampleRate, channels)

        fun decode(packet: ByteArray, fec: Boolean = false): ShortArray? = runCatching {
            val pcm = ShortArray(5_760 * channels)
            val decoded = decoder.decode(packet, 0, packet.size, pcm, 0, 5_760, fec)
            if (decoded <= 0) null else pcm.copyOf(decoded * channels)
        }.getOrNull()

        /** Packet-loss concealment frame (20 ms) for a dropped packet. */
        fun conceal(frameSamples: Int = 960): ShortArray? = runCatching {
            val pcm = ShortArray(frameSamples * channels)
            val decoded = decoder.decode(null, 0, 0, pcm, 0, frameSamples, false)
            if (decoded <= 0) null else pcm.copyOf(decoded * channels)
        }.getOrNull()
    }

    /**
     * Probe an Ogg Opus (.opus) file: parse OpusHead, then decode the first
     * audio packets to prove the file is playable. Returns valid=false for
     * non-Opus/corrupt files instead of throwing.
     */
    fun probeOggOpus(file: File, maxPackets: Int = 25): OpusProbe {
        val invalid = OpusProbe(48_000, 2, 0, 0, 0, false)
        if (!file.exists() || file.length() < 64) return invalid
        return runCatching {
            val bytes = file.inputStream().buffered().use { it.readBytes() }
            if (!isOgg(bytes)) return invalid
            val head = findOpusHead(bytes) ?: return invalid
            val channels = head.second
            val packets = extractOggPackets(bytes)
                .filter { !it.startsWithAscii("OpusHead") && !it.startsWithAscii("OpusTags") }
                .take(maxPackets)
            if (packets.isEmpty()) return invalid.copy(channels = channels)
            val stream = StreamDecoder(48_000, channels)
            var frames = 0
            var samples = 0
            var peak = 0
            for (packet in packets) {
                val pcm = stream.decode(packet) ?: continue
                frames++
                samples += pcm.size / channels.coerceAtLeast(1)
                pcm.forEach { peak = maxOf(peak, kotlin.math.abs(it.toInt())) }
            }
            OpusProbe(48_000, channels, frames, samples, peak, frames > 0)
        }.getOrDefault(invalid)
    }

    private fun ByteArray.startsWithAscii(prefix: String): Boolean {
        if (size < prefix.length) return false
        return prefix.indices.all { this[it] == prefix[it].code.toByte() }
    }

    private fun isOgg(bytes: ByteArray): Boolean =
        bytes.size > 4 && bytes[0] == 'O'.code.toByte() && bytes[1] == 'g'.code.toByte() &&
            bytes[2] == 'g'.code.toByte() && bytes[3] == 'S'.code.toByte()

    /** OpusHead: magic(8) version(1) channels(1) preSkip(2) sampleRate(4)... */
    private fun findOpusHead(bytes: ByteArray): Pair<Int, Int>? {
        val magic = "OpusHead".toByteArray(Charsets.US_ASCII)
        outer@ for (i in 0..bytes.size - 16) {
            for (j in magic.indices) if (bytes[i + j] != magic[j]) continue@outer
            val channels = bytes[i + 9].toInt() and 0xFF
            val rate = (bytes[i + 12].toInt() and 0xFF) or
                ((bytes[i + 13].toInt() and 0xFF) shl 8) or
                ((bytes[i + 14].toInt() and 0xFF) shl 16) or
                ((bytes[i + 15].toInt() and 0xFF) shl 24)
            return rate to channels.coerceIn(1, 2)
        }
        return null
    }

    /** Minimal Ogg page walk collecting packets (handles lacing continuation). */
    internal fun extractOggPackets(bytes: ByteArray): List<ByteArray> {
        val packets = mutableListOf<ByteArray>()
        var current = mutableListOf<Byte>()
        var offset = 0
        while (offset + 27 <= bytes.size) {
            if (!(bytes[offset] == 'O'.code.toByte() && bytes[offset + 1] == 'g'.code.toByte() &&
                    bytes[offset + 2] == 'g'.code.toByte() && bytes[offset + 3] == 'S'.code.toByte())
            ) {
                offset++
                continue
            }
            val segments = bytes[offset + 26].toInt() and 0xFF
            val tableStart = offset + 27
            if (tableStart + segments > bytes.size) break
            var dataOffset = tableStart + segments
            for (s in 0 until segments) {
                val size = bytes[tableStart + s].toInt() and 0xFF
                if (dataOffset + size > bytes.size) return packets
                for (k in 0 until size) current.add(bytes[dataOffset + k])
                dataOffset += size
                if (size < 255) {
                    packets += current.toByteArray()
                    current = mutableListOf()
                }
            }
            offset = dataOffset
        }
        return packets
    }

    private fun MutableList<Byte>.toByteArray(): ByteArray {
        val out = ByteArray(size)
        forEachIndexed { index, byte -> out[index] = byte }
        return out
    }
}
