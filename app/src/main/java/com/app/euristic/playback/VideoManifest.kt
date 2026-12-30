package com.app.euristic.playback

import com.app.euristic.data.InnerTube

/**
 * Locally generated DASH manifest for one song/episode: the adaptive
 * audio format plus the whole video ladder as SegmentBase
 * representations (init + sidx ranges straight from the InnerTube
 * formats). Media3's DashMediaSource + AdaptiveTrackSelection then do
 * real ABR — downshift when bandwidth/buffer sag, upshift when the
 * link recovers — with accurate seeks at any position, which the old
 * single progressive video part could not do.
 *
 * Pure string building, unit-tested. Returns null when the stream has
 * no usable ladder; callers fall back to merging progressive parts.
 */
object VideoManifest {

    fun build(stream: InnerTube.StreamInfo): String? {
        val audio = stream.manifestAudioRendition ?: return null
        // MP4 only, both sets: SegmentBase indexRange must be an
        // ISO-BMFF sidx box. A WebM (VP9/Opus) indexRange is EBML
        // Cues, which Media3 cannot parse as a segment index — the
        // video chunk source then loads nothing and the picture
        // stays black while audio plays. Refusing here routes the
        // caller to merging progressive parts instead.
        if (!audio.isMp4) return null
        val ladder = stream.videoRenditions
            .filter { it.hasRanges && it.height > 0 && it.isMp4 }
            .sortedBy { it.height }
        if (ladder.isEmpty() || stream.durationMs <= 0L) return null
        val durationSec = stream.durationMs / 1000.0
        val out = StringBuilder(1024 + ladder.size * 512)
        out.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        out.append("<MPD xmlns=\"urn:mpeg:dash:schema:mpd:2011\"")
        out.append(" profiles=\"urn:mpeg:dash:profile:isoff-on-demand:2011\"")
        out.append(" type=\"static\"")
        out.append(" mediaPresentationDuration=\"PT").append(durationSec).append("S\"")
        out.append(" minBufferTime=\"PT1.500S\">\n<Period duration=\"PT")
            .append(durationSec).append("S\">\n")

        // Video adaptation set: one mime/codec family (the ladder is
        // already H.264-filtered when offered) so ABR switches are
        // seamless decoder-wise.
        val videoMime = ladder.first().mimeType.ifBlank { "video/mp4" }
        out.append("<AdaptationSet id=\"1\" contentType=\"video\" mimeType=\"")
            .append(escape(videoMime)).append("\" segmentAlignment=\"true\"")
            .append(" maxWidth=\"").append(ladder.maxOf { it.width }).append("\"")
            .append(" maxHeight=\"").append(ladder.maxOf { it.height }).append("\"")
            .append(" startWithSAP=\"1\">\n")
        for (rendition in ladder) {
            out.append("<Representation id=\"").append(rendition.itag).append("\"")
                .append(" mimeType=\"")
                .append(escape(rendition.mimeType.ifBlank { videoMime }))
                .append("\"")
                .append(" codecs=\"").append(escape(rendition.codecs)).append("\"")
                .append(" bandwidth=\"").append(rendition.bitrate.coerceAtLeast(1)).append("\"")
                .append(" width=\"").append(rendition.width).append("\"")
                .append(" height=\"").append(rendition.height).append("\"")
            if (rendition.fps > 0) {
                out.append(" frameRate=\"").append(rendition.fps).append("\"")
            }
            out.append(">\n<BaseURL>").append(escape(rendition.url)).append("</BaseURL>\n")
            appendSegmentBase(out, rendition)
            out.append("</Representation>\n")
        }
        out.append("</AdaptationSet>\n")

        // Audio adaptation set: the AAC rendition when the client
        // served one (same container family + sidx as the H.264
        // ladder), otherwise exactly the format the audio-quality
        // policy picked. See StreamInfo.dashAudioRendition.
        val audioMime = audio.mimeType.ifBlank { "audio/mp4" }
        out.append("<AdaptationSet id=\"2\" contentType=\"audio\" mimeType=\"")
            .append(escape(audioMime)).append("\" segmentAlignment=\"true\"")
            .append(" lang=\"und\">\n")
        out.append("<Representation id=\"").append(audio.itag).append("\"")
            .append(" mimeType=\"").append(escape(audioMime)).append("\"")
            .append(" codecs=\"").append(escape(audio.codecs)).append("\"")
            .append(" bandwidth=\"").append(audio.bitrate.coerceAtLeast(1)).append("\"")
        if (audio.sampleRateHz > 0) {
            out.append(" audioSamplingRate=\"").append(audio.sampleRateHz).append("\"")
        }
        out.append(">\n<AudioChannelConfiguration")
            .append(" schemeIdUri=\"urn:mpeg:dash:23003:3:audio_channel_configuration:2011\"")
            .append(" value=\"2\"/>\n")
        out.append("<BaseURL>").append(escape(audio.url)).append("</BaseURL>\n")
        appendSegmentBase(out, audio)
        out.append("</Representation>\n</AdaptationSet>\n</Period>\n</MPD>\n")
        return out.toString()
    }

    /**
     * Video-only manifest for the muted picture player: the same
     * ranged MP4 ladder, but NO audio adaptation set. The song's
     * audio keeps playing on its own proven path and is never
     * swapped for a manifest whose AAC set can fail independently;
     * the picture player is synced to the audio position instead.
     * Null when no ranged MP4 ladder exists (caller then plays one
     * progressive video part at the quality cap).
     */
    fun buildVideoOnly(stream: InnerTube.StreamInfo): String? {
        val ladder = stream.videoRenditions
            .filter { it.hasRanges && it.height > 0 && it.isMp4 }
            .sortedBy { it.height }
        if (ladder.isEmpty() || stream.durationMs <= 0L) return null
        val durationSec = stream.durationMs / 1000.0
        val out = StringBuilder(1024 + ladder.size * 512)
        out.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        out.append("<MPD xmlns=\"urn:mpeg:dash:schema:mpd:2011\"")
        out.append(" profiles=\"urn:mpeg:dash:profile:isoff-on-demand:2011\"")
        out.append(" type=\"static\"")
        out.append(" mediaPresentationDuration=\"PT").append(durationSec).append("S\"")
        out.append(" minBufferTime=\"PT1.500S\">\n<Period duration=\"PT")
            .append(durationSec).append("S\">\n")
        val videoMime = ladder.first().mimeType.ifBlank { "video/mp4" }
        out.append("<AdaptationSet id=\"1\" contentType=\"video\" mimeType=\"")
            .append(escape(videoMime)).append("\" segmentAlignment=\"true\"")
            .append(" maxWidth=\"").append(ladder.maxOf { it.width }).append("\"")
            .append(" maxHeight=\"").append(ladder.maxOf { it.height }).append("\"")
            .append(" startWithSAP=\"1\">\n")
        for (rendition in ladder) {
            out.append("<Representation id=\"").append(rendition.itag).append("\"")
                .append(" mimeType=\"")
                .append(escape(rendition.mimeType.ifBlank { videoMime }))
                .append("\"")
                .append(" codecs=\"").append(escape(rendition.codecs)).append("\"")
                .append(" bandwidth=\"").append(rendition.bitrate.coerceAtLeast(1)).append("\"")
                .append(" width=\"").append(rendition.width).append("\"")
                .append(" height=\"").append(rendition.height).append("\"")
            if (rendition.fps > 0) {
                out.append(" frameRate=\"").append(rendition.fps).append("\"")
            }
            out.append(">\n<BaseURL>").append(escape(rendition.url)).append("</BaseURL>\n")
            appendSegmentBase(out, rendition)
            out.append("</Representation>\n")
        }
        out.append("</AdaptationSet>\n</Period>\n</MPD>\n")
        return out.toString()
    }

    private fun appendSegmentBase(
        out: StringBuilder,
        rendition: InnerTube.AdaptiveRendition,
    ) {
        out.append("<SegmentBase indexRange=\"")
            .append(rendition.indexStart).append('-').append(rendition.indexEnd)
            .append("\"><Initialization range=\"")
            .append(rendition.initStart).append('-').append(rendition.initEnd)
            .append("\"/></SegmentBase>\n")
    }

    private fun escape(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    /**
     * Stable cache identity for a googlevideo segment URL, shared with
     * the progressive parts ("euristic:yt:<videoId>:<itag>") so spans
     * fetched in one mode are reused in the other and a re-minted URL
     * never orphans the cache. Null for non-googlevideo URLs.
     */
    fun googleVideoCacheKey(url: String): String? {
        val videoId = googleVideoVideoId(url) ?: return null
        val itag = queryParam(url, "itag") ?: return null
        return "euristic:yt:$videoId:$itag"
    }

    /**
     * The videoId a googlevideo segment URL belongs to (its `id`
     * query param), or null. The segment resolver uses it to stamp
     * the persona user-agent of THAT song's resolve, not whichever
     * song resolved last.
     */
    fun googleVideoVideoId(url: String): String? {
        if (!url.contains("googlevideo.com")) return null
        return queryParam(url, "id")
    }

    private fun queryParam(url: String, name: String): String? {
        val query = url.substringAfter('?', "")
        if (query.isBlank()) return null
        for (pair in query.split('&')) {
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            if (pair.substring(0, eq) == name) {
                return pair.substring(eq + 1).takeIf { it.isNotBlank() }
            }
        }
        return null
    }
}
