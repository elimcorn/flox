package com.flox.tv.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class EmbyStreamUrlBuilderV053Test {

    @Test
    fun `direct play attaches api_key and PlaySessionId and prevents duplicate emby prefix`() {
        val url = EmbyStreamUrlBuilder.buildStreamUrl(
            baseUrl = "https://emby.example.com:8920/emby/",
            itemId = "12345",
            mediaSourceId = "ms_99",
            playSessionId = "ps_abc",
            accessToken = "secret_tok_999",
            method = PlayMethod.DIRECT_PLAY,
            directStreamUrl = null,
            transcodingUrl = null
        )
        assertFalse("Must NOT contain /emby/emby", url.contains("/emby/emby", ignoreCase = true))
        assertTrue("Must contain /emby/Videos/12345/stream", url.contains("/emby/Videos/12345/stream"))
        assertTrue("Must attach api_key", url.contains("api_key=secret_tok_999"))
        assertTrue("Must attach PlaySessionId", url.contains("PlaySessionId=ps_abc"))
        assertTrue("Must attach Static=true", url.contains("Static=true", ignoreCase = true))
    }

    @Test
    fun `direct stream deduplicates shared emby prefix returned by server`() {
        val url = EmbyStreamUrlBuilder.buildStreamUrl(
            baseUrl = "https://emby.example.com/emby",
            itemId = "12345",
            mediaSourceId = "ms_99",
            playSessionId = "ps_xyz",
            accessToken = "tok_123",
            method = PlayMethod.DIRECT_STREAM,
            directStreamUrl = "/emby/Videos/12345/stream.mkv?Static=true&MediaSourceId=ms_99",
            transcodingUrl = null
        )
        assertFalse("Must NOT duplicate /emby/emby", url.contains("/emby/emby", ignoreCase = true))
        assertTrue(url.startsWith("https://emby.example.com/emby/Videos/12345/stream.mkv?"))
        assertTrue("Must attach api_key", url.contains("api_key=tok_123"))
        assertTrue("Must attach PlaySessionId", url.contains("PlaySessionId=ps_xyz"))
    }

    @Test
    fun `transcode preserves server params and adds missing api_key`() {
        val url = EmbyStreamUrlBuilder.buildStreamUrl(
            baseUrl = "http://192.168.1.50:8096",
            itemId = "555",
            mediaSourceId = "ms_1",
            playSessionId = "ps_777",
            accessToken = "my_secret_token",
            method = PlayMethod.TRANSCODE,
            directStreamUrl = null,
            transcodingUrl = "/videos/555/master.m3u8?MediaSourceId=ms_1&VideoCodec=h264"
        )
        assertTrue(url.startsWith("http://192.168.1.50:8096/videos/555/master.m3u8?"))
        assertTrue(url.contains("api_key=my_secret_token"))
        assertTrue(url.contains("PlaySessionId=ps_777"))
    }

    @Test
    fun `third party redirect host does NOT receive Emby api_key`() {
        val url = EmbyStreamUrlBuilder.resolveAndAttachToken(
            baseUrl = "https://emby.example.com/emby",
            rawPathOrUrl = "https://cdn-storage.thirdparty.net/media/movie.mkv?sign=abc123",
            accessToken = "secret_emby_token",
            playSessionId = "ps_1"
        )
        assertEquals("https://cdn-storage.thirdparty.net/media/movie.mkv?sign=abc123", url)
        assertFalse("Must NOT leak Emby token to third-party CDN", url.contains("secret_emby_token"))
    }

    @Test
    fun `sanitizeForDiagnostics masks api_key and X-Emby-Token`() {
        val raw = "https://emby.example.com/emby/Videos/1/stream?static=true&api_key=super_secret_123&PlaySessionId=ps1"
        val masked = EmbyStreamUrlBuilder.sanitizeForDiagnostics(raw)
        assertFalse("Must mask raw token", masked.contains("super_secret_123"))
        assertTrue("Must preserve host and path", masked.contains("emby.example.com/emby/Videos/1/stream"))
        assertTrue("Must preserve PlaySessionId", masked.contains("PlaySessionId=ps1"))
        assertTrue("Must show masked placeholder", masked.contains("api_key=%2A%2A%2A") || masked.contains("api_key=***"))
    }

    @Test
    fun `subtitle URL deduplicates emby prefix and attaches api_key`() {
        val sub = EmbyStreamUrlBuilder.buildSubtitleUrl(
            baseUrl = "https://emby.example.com/emby",
            rawDeliveryUrl = "/emby/Videos/10/ms1/Subtitles/3/0/Stream.ass",
            itemId = "10",
            mediaSourceId = "ms1",
            streamIndex = 3,
            accessToken = "sub_token_9"
        )!!
        assertFalse(sub.contains("/emby/emby", ignoreCase = true))
        assertTrue(sub.contains("api_key=sub_token_9"))
    }

    @Test
    fun `Dolby Vision P7 to P8_1 codec rewrite and HVCC NALU 63 EL stripping preserve NALU 62 RPU`() {
        assertEquals("dvhe.08.06", NativeDoviBridge.rewriteCodecString("dvhe.07.06", NativeDoviBridge.MODE_P7_TO_P81))
        assertEquals("dvhe.08.06", NativeDoviBridge.rewriteCodecString("dvh1.07.06", NativeDoviBridge.MODE_P7_TO_P81))
        assertEquals("dvhe.08.06", NativeDoviBridge.rewriteCodecString("dvhe.08.06", NativeDoviBridge.MODE_P7_TO_P81))

        // Build synthetic HVCC 4-byte length-prefixed buffer containing:
        // 1) IDR slice (NALU type 19 -> header byte0 = (19 << 1) = 38)
        // 2) DV Enhancement Layer (NALU type 63 -> header byte0 = (63 << 1) = 126) -> MUST be stripped
        // 3) DV RPU (NALU type 62 -> header byte0 = (62 << 1) = 124) -> MUST be preserved
        fun writeNalu(out: ByteArrayOutputStream, naluType: Int, payload: ByteArray) {
            val totalLen = 2 + payload.size
            out.write((totalLen ushr 24) and 0xFF)
            out.write((totalLen ushr 16) and 0xFF)
            out.write((totalLen ushr 8) and 0xFF)
            out.write(totalLen and 0xFF)
            out.write((naluType shl 1) and 0x7E)
            out.write(0x01)
            out.write(payload)
        }

        val input = ByteArrayOutputStream().apply {
            writeNalu(this, 19, byteArrayOf(0x11, 0x22, 0x33))
            writeNalu(this, 63, byteArrayOf(0x44, 0x55, 0x66, 0x77))
            writeNalu(this, 62, byteArrayOf(0x7C, 0x01, 0x19, 0x08))
        }.toByteArray()

        val result = NativeDoviBridge.processSample(input, stripEl = true, stripRpu = false)
        assertEquals("Must strip exactly 1 NALU 63 (EL)", 1, result.elStripped)
        assertEquals("Must preserve exactly 1 NALU 62 (RPU)", 1, result.rpuPreserved)
        assertTrue("Output must be smaller after stripping EL", result.bytes.size < input.size)
    }

    @Test
    fun `v055 regression - null transcodingUrl on example_tv MUST NOT invent fake master_m3u8`() {
        val url = EmbyStreamUrlBuilder.buildStreamUrl(
            baseUrl = "https://emby.example.com",
            itemId = "29123",
            mediaSourceId = "2b5e9744a7aa47528b9d3c8d580c4d21",
            playSessionId = "c50f0c70ff79466aaf6478f271fe1da1",
            accessToken = "tok_example",
            method = PlayMethod.TRANSCODE,
            directStreamUrl = null,
            transcodingUrl = null
        )
        assertFalse("Must NEVER invent master.m3u8 when server does not provide transcodingUrl", url.contains("master.m3u8"))
        assertTrue("Must fall back to https://emby.example.com/Videos/29123/stream without injecting /emby", url.startsWith("https://emby.example.com/Videos/29123/stream?"))
        assertTrue("Must attach Static=true", url.contains("Static=true", ignoreCase = true))
        assertTrue("Must attach api_key", url.contains("api_key=tok_example"))
    }

    @Test
    fun `v055 regression - 74Mbps 4K Remux with TrueHD on non-passthrough projector stays DIRECT_PLAY when server disables transcode`() {
        val projectorCaps = DeviceCaps(
            videoCodecs = setOf("h264", "hevc"),
            audioCodecs = setOf("aac", "mp3", "flac", "opus", "vorbis", "pcm", "ac3", "eac3", "dts", "truehd"),
            passthroughAudioCodecs = emptySet(),
            supportsHdr10 = true,
            supportsHdr10Plus = false,
            supportsHlg = true,
            supportsDolbyVision = false,
            maxBitrate = 200_000_000L
        )
        val source = com.flox.tv.core.data.MediaSourceModel(
            id = "2b5e9744a7aa47528b9d3c8d580c4d21",
            name = "4K Remux",
            container = "mkv",
            bitrate = 74_100_000,
            runtimeMs = 7_200_000L,
            supportsDirectPlay = true,
            supportsDirectStream = true,
            supportsTranscoding = false,
            directStreamUrl = null,
            transcodingUrl = null,
            videoStream = com.flox.tv.core.data.VideoStreamModel(
                index = 0,
                codec = "hevc",
                width = 3840,
                height = 2160,
                bitrate = 70_000_000,
                fps = 23.976f,
                videoRange = "HDR",
                videoRangeType = "HDR10",
                profile = "Main 10"
            ),
            audioStreams = listOf(
                com.flox.tv.core.data.AudioStreamModel(
                    index = 1,
                    codec = "truehd",
                    language = "eng",
                    title = "TrueHD 7.1",
                    channels = 8,
                    sampleRate = 48000,
                    isDefault = true
                )
            ),
            subtitleStreams = emptyList()
        )
        val decision = PlaybackDecisionEngine.decide(
            caps = projectorCaps,
            source = source,
            settings = com.flox.tv.core.data.UserSettings()
        )
        assertEquals("4K 74Mbps TrueHD Remux must DIRECT_PLAY via local FFmpeg audio", PlayMethod.DIRECT_PLAY, decision.method)
    }

    @Test
    fun `v056 - direct play prefers server directStreamUrl for 302 fast path`() {
        val url = EmbyStreamUrlBuilder.buildStreamUrl(
            baseUrl = "https://emby.example.com",
            itemId = "29123",
            mediaSourceId = "ms_1",
            playSessionId = "ps_1",
            accessToken = "tok_1",
            method = PlayMethod.DIRECT_PLAY,
            directStreamUrl = "/videos/29123/original.mkv?MediaSourceId=ms_1",
            transcodingUrl = null
        )
        assertTrue(url.startsWith("https://emby.example.com/videos/29123/original.mkv?"))
        assertTrue(url.contains("api_key=tok_1"))
        assertTrue(url.contains("PlaySessionId=ps_1"))
    }

    @Test
    fun `v056 - 302 redirect cache returns cached target within TTL and expires cleanly`() {
        EmbyRedirectHttpDataSource.clearRedirectCache()
        val origin = "https://emby.example.com/videos/29123/original.mkv?api_key=tok"
        val cdn = "https://cdn.cloud.example/fast/dune2.mkv?sign=abc"
        EmbyRedirectHttpDataSource.putCachedRedirect(origin, cdn, nowMs = 1_000L)
        assertEquals(cdn, EmbyRedirectHttpDataSource.getCachedRedirect(origin, nowMs = 60_000L))
        assertEquals(null, EmbyRedirectHttpDataSource.getCachedRedirect(origin, nowMs = 1_000L + 16 * 60_000L))
    }

    @Test
    fun `v056 - FloxMediaCodecSelector excludes failed HiSilicon HW decoder and selects genuine SW decoder`() {
        val available = listOf(
            "OMX.hisi.video.decoder.hevc",
            "OMX.google.hevc.decoder",
            "c2.android.hevc.decoder"
        )
        // Truthful HW vs SW classification
        assertFalse(FloxMediaCodecSelector.isSoftwareDecoderName("OMX.hisi.video.decoder.hevc"))
        assertTrue(FloxMediaCodecSelector.isSoftwareDecoderName("OMX.google.hevc.decoder"))
        assertTrue(FloxMediaCodecSelector.isSoftwareDecoderName("c2.android.hevc.decoder"))

        // AUTO_HW_FIRST normally puts HiSilicon HW first
        val hwFirst = FloxMediaCodecSelector.selectDecoderNames(
            availableNames = available,
            decodeMode = com.flox.tv.core.data.DecodeMode.AUTO_HW_FIRST,
            excludedNames = emptySet()
        )
        assertEquals("OMX.hisi.video.decoder.hevc", hwFirst.first())

        // After HiSilicon HW fails and is excluded, it must NEVER be selected again
        val afterFail = FloxMediaCodecSelector.selectDecoderNames(
            availableNames = available,
            decodeMode = com.flox.tv.core.data.DecodeMode.AUTO_HW_FIRST,
            excludedNames = setOf("OMX.hisi.video.decoder.hevc")
        )
        assertFalse(afterFail.contains("OMX.hisi.video.decoder.hevc"))
        assertEquals("OMX.google.hevc.decoder", afterFail.first())

        // FORCE_SW_FFMPEG MUST select genuine SW video decoders ONLY (never HiSilicon HW)
        val forceSw = FloxMediaCodecSelector.selectDecoderNames(
            availableNames = available,
            decodeMode = com.flox.tv.core.data.DecodeMode.FORCE_SW_FFMPEG,
            excludedNames = emptySet()
        )
        assertEquals(listOf("OMX.google.hevc.decoder", "c2.android.hevc.decoder"), forceSw)
    }

    @Test
    fun `v056 - HDR10 local tone mapping overrides passthrough when enabled and rewrites DV track for SDR`() {
        val hdr10Caps = DeviceCaps(
            videoCodecs = setOf("h264", "hevc"),
            audioCodecs = setOf("aac"),
            passthroughAudioCodecs = emptySet(),
            supportsHdr10 = true,
            supportsHdr10Plus = false,
            supportsHlg = true,
            supportsDolbyVision = false
        )
        val settings = com.flox.tv.core.data.UserSettings(
            hdrToSdrMode = com.flox.tv.core.data.HdrToSdrMode.LOCAL_TONEMAP
        )
        val plan = DolbyVisionTierPlanner.plan(SourceHdrType.HDR10, hdr10Caps, settings)
        assertEquals(DvExecutionPath.LOCAL_SDR_TONEMAP, plan.executionPath)

        val dvFormat = androidx.media3.common.Format.Builder()
            .setSampleMimeType(androidx.media3.common.MimeTypes.VIDEO_DOLBY_VISION)
            .setCodecs("dvhe.07.06")
            .build()
        val rewritten = DolbyVisionP7ToP8ExtractorsFactory.rewriteVideoFormat(
            format = dvFormat,
            path = DvExecutionPath.LOCAL_SDR_TONEMAP
        )
        assertEquals(androidx.media3.common.MimeTypes.VIDEO_H265, rewritten.sampleMimeType)
        assertEquals("hvc1.2.4.L153.B0", rewritten.codecs)
    }

    @Test
    fun `v057 - HiSilicon 1920x1088 52Mbps DeviceProfile declares real CodecProfiles and routes 4K 74Mbps to server transcode`() {
        val hisiCaps = DeviceCaps(
            videoCodecs = setOf("h264", "hevc"),
            audioCodecs = setOf("aac", "ac3", "eac3", "dts", "truehd"),
            passthroughAudioCodecs = emptySet(),
            supportsHdr10 = true,
            supportsHdr10Plus = false,
            supportsHlg = true,
            supportsDolbyVision = false,
            maxBitrate = 52_000_000L,
            maxVideoWidth = 1920,
            maxVideoHeight = 1088,
            maxVideoFramerate = 60,
            maxHevcLevel = 153,
            hasSystemSwHevcDecoder = false,
            supportsApi31HdrToneMap = false
        )

        val dpProfile = PlaybackDecisionEngine.buildDeviceProfile(hisiCaps, forTranscodeFallback = false)
        assertEquals(52_000_000L, dpProfile.maxStreamingBitrate)
        val profile = PlaybackDecisionEngine.buildDeviceProfile(hisiCaps, forTranscodeFallback = true)
        assertEquals(52_000_000L, profile.maxStreamingBitrate)
        val hevcProfile = dpProfile.codecProfiles.first { it.codec == "hevc" }
        assertEquals("1920", hevcProfile.conditions.first { it.property == "Width" }.value)
        assertEquals("1088", hevcProfile.conditions.first { it.property == "Height" }.value)
        assertEquals("52000000", hevcProfile.conditions.first { it.property == "VideoBitrate" }.value)
        assertEquals("153", hevcProfile.conditions.first { it.property == "VideoLevel" }.value)

        val source4k = com.flox.tv.core.data.MediaSourceModel(
            id = "ms_4k",
            name = "4K 74Mbps Remux",
            container = "mkv",
            bitrate = 74_100_000,
            runtimeMs = 7_200_000L,
            supportsDirectPlay = true,
            supportsDirectStream = true,
            supportsTranscoding = true,
            directStreamUrl = "/videos/29123/original.mkv",
            transcodingUrl = "/videos/29123/master.m3u8?MediaSourceId=ms_4k&VideoCodec=h264&MaxWidth=1920",
            videoStream = com.flox.tv.core.data.VideoStreamModel(
                index = 0,
                codec = "hevc",
                width = 3840,
                height = 2160,
                bitrate = 70_000_000,
                fps = 23.98f,
                videoRange = "HDR",
                videoRangeType = "HDR10",
                profile = "Main 10"
            ),
            audioStreams = listOf(
                com.flox.tv.core.data.AudioStreamModel(1, "aac", "zh", "AAC", 2, 48000, true)
            ),
            subtitleStreams = emptyList()
        )
        // v0.5.10 DirectPlay-first when allowServerTranscodeFallback is false (avoids blurry/stalling 302 server transcodes)
        val decision4kDirect = PlaybackDecisionEngine.decide(
            hisiCaps, source4k, com.flox.tv.core.data.UserSettings(allowServerTranscodeFallback = false)
        )
        assertEquals(PlayMethod.DIRECT_PLAY, decision4kDirect.method)
        // When allowServerTranscodeFallback is enabled, out-of-spec 4K routes to TRANSCODE
        val decision4k = PlaybackDecisionEngine.decide(
            hisiCaps, source4k, com.flox.tv.core.data.UserSettings(allowServerTranscodeFallback = true)
        )
        assertEquals("4K 74Mbps must auto-transcode on 1920x1088/52Mbps HiSilicon TV", PlayMethod.TRANSCODE, decision4k.method)

        val source1080p = source4k.copy(
            id = "ms_1080p",
            name = "1080p 18Mbps",
            bitrate = 18_000_000,
            videoStream = source4k.videoStream!!.copy(width = 1920, height = 1080, bitrate = 16_000_000)
        )
        val decision1080p = PlaybackDecisionEngine.decide(hisiCaps, source1080p, com.flox.tv.core.data.UserSettings())
        assertEquals("In-spec 1080p 18Mbps must stay DIRECT_PLAY", PlayMethod.DIRECT_PLAY, decision1080p.method)
    }

    @Test
    fun `v057 - stream User-Agent does not spoof Emby server and Android below 12 SDR prefers server tone map`() {
        val ua = EmbyRedirectHttpDataSource.buildStreamUserAgent()
        assertEquals("Flox/0.5.16 (Android TV)", ua)
        assertFalse("Must NOT contain AndroidXMedia3", ua.contains("AndroidXMedia3", ignoreCase = true))
        assertFalse("Must NOT contain okhttp", ua.contains("okhttp", ignoreCase = true))
        assertFalse("Must NOT spoof Emby/4.8.10", ua.contains("Emby/4.8.10"))

        val encoded = com.flox.tv.core.data.encodeDanmakuSources(
            listOf(
                com.flox.tv.core.data.DanmakuSourceItem("s1", "主源", "https://api.dandanplay.net", true),
                com.flox.tv.core.data.DanmakuSourceItem("s2", "备用源", "https://danmu.example.com/", false)
            )
        )
        val settings = com.flox.tv.core.data.UserSettings(danmakuSourcesRaw = encoded)
        assertEquals(2, settings.danmakuSourceItems.size)
        assertEquals(listOf("https://api.dandanplay.net"), settings.danmakuSources)

        val oldAndroidSdrCaps = DeviceCaps(
            videoCodecs = setOf("h264", "hevc"),
            audioCodecs = setOf("aac"),
            passthroughAudioCodecs = emptySet(),
            supportsHdr10 = false,
            supportsHdr10Plus = false,
            supportsHlg = false,
            supportsDolbyVision = false,
            supportsApi31HdrToneMap = false
        )
        val plan = DolbyVisionTierPlanner.plan(
            SourceHdrType.HDR10,
            oldAndroidSdrCaps,
            com.flox.tv.core.data.UserSettings(
                hdrToSdrMode = com.flox.tv.core.data.HdrToSdrMode.AUTO,
                allowServerTranscodeFallback = true
            )
        )
        assertEquals(DvExecutionPath.SERVER_SDR_TRANSCODE, plan.executionPath)
    }
}
