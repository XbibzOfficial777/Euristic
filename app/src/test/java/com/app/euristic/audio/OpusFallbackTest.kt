package com.app.euristic.audio

import com.app.euristic.data.LocalFilePolicy
import io.github.jaredmdobson.concentus.OpusApplication
import io.github.jaredmdobson.concentus.OpusEncoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/**
 * Audit #8: the Concentus probe is wired to local .opus validation
 * (LocalLibrary.audioInfo + SAF import). These tests build a real
 * Ogg Opus stream with the Concentus encoder and prove the probe
 * decodes it, and rejects non-Opus/corrupt input.
 */
class OpusFallbackTest {

    /** One Ogg page wrapping [packet] (CRC left zero; parser ignores it). */
    private fun oggPage(packet: ByteArray, sequence: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("OggS".toByteArray(Charsets.US_ASCII))
        out.write(0) // version
        out.write(if (sequence == 0) 2 else 0) // BOS on first page
        repeat(8) { out.write(0) } // granule position
        repeat(4) { out.write(1) } // serial
        out.write(sequence); repeat(3) { out.write(0) } // page sequence
        repeat(4) { out.write(0) } // CRC (not verified by the probe)
        // Segment table: 255-byte lacing + remainder.
        val segments = mutableListOf<Int>()
        var remaining = packet.size
        while (remaining >= 255) {
            segments += 255
            remaining -= 255
        }
        segments += remaining
        out.write(segments.size)
        segments.forEach { out.write(it) }
        out.write(packet)
        return out.toByteArray()
    }

    private fun opusHead(channels: Int): ByteArray {
        val head = ByteArray(19)
        "OpusHead".toByteArray(Charsets.US_ASCII).copyInto(head)
        head[8] = 1 // version
        head[9] = channels.toByte()
        // pre-skip (10-11), input sample rate 48000 LE (12-15), gain, mapping
        head[12] = 0x80.toByte(); head[13] = 0xBB.toByte()
        return head
    }

    private fun encodeSilenceFrame(channels: Int): ByteArray {
        val encoder = OpusEncoder(48_000, channels, OpusApplication.OPUS_APPLICATION_AUDIO)
        encoder.setBitrate(64_000)
        val pcm = ShortArray(960 * channels)
        val out = ByteArray(1275)
        val length = encoder.encode(pcm, 0, 960, out, 0, out.size)
        return out.copyOf(length)
    }

    private fun oggOpus(channels: Int, frames: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(oggPage(opusHead(channels), 0))
        out.write(oggPage("OpusTags".toByteArray(Charsets.US_ASCII) + ByteArray(16), 1))
        repeat(frames) { index ->
            out.write(oggPage(encodeSilenceFrame(channels), index + 2))
        }
        return out.toByteArray()
    }

    @Test
    fun `probe decodes a real ogg opus stream`() {
        val probe = OpusFallback.probeBytes(oggOpus(channels = 2, frames = 3))
        assertTrue(probe.valid)
        assertEquals(2, probe.channels)
        assertEquals(3, probe.framesDecoded)
        assertEquals(3 * 960, probe.samplesPerChannel)
    }

    @Test
    fun `probe rejects non-ogg and vorbis-headed ogg`() {
        assertFalse(OpusFallback.probeBytes(ByteArray(256) { 0x41 }).valid)
        val vorbis = ByteArrayOutputStream().apply {
            write(oggPage(byteArrayOf(1) + "vorbis".toByteArray(Charsets.US_ASCII) + ByteArray(23), 0))
            write(oggPage(ByteArray(64), 1))
        }.toByteArray()
        assertFalse(OpusFallback.probeBytes(vorbis).valid)
    }

    @Test
    fun `probe of header-only opus is invalid but reports channels`() {
        val probe = OpusFallback.probeBytes(oggPage(opusHead(1), 0) + ByteArray(64))
        assertFalse(probe.valid)
        assertEquals(1, probe.channels)
    }

    @Test
    fun `packet extraction stops at the cap`() {
        val bytes = oggOpus(channels = 2, frames = 10)
        assertEquals(4, OpusFallback.extractOggPackets(bytes, maxPackets = 4).size)
        assertEquals(12, OpusFallback.extractOggPackets(bytes).size)
    }

    @Test
    fun `opus candidate detection`() {
        assertTrue(LocalFilePolicy.isOpusCandidate("song.opus", null))
        assertTrue(LocalFilePolicy.isOpusCandidate("song.ogg", null))
        assertTrue(LocalFilePolicy.isOpusCandidate("song", "audio/opus"))
        assertFalse(LocalFilePolicy.isOpusCandidate("song.mp3", "audio/mpeg"))
        assertFalse(LocalFilePolicy.isOpusCandidate("song.flac", null))
    }
}
