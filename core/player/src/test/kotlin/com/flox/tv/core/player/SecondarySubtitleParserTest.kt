package com.flox.tv.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SecondarySubtitleParserTest {

    @Test
    fun parsesSrtAndAppliesDelayOffset() {
        val srt = """
            1
            00:00:02,000 --> 00:00:05,000
            <i>Hello</i> World

            2
            00:00:10,500 --> 00:00:13,000
            Second line
            Part two
        """.trimIndent()

        val cues = SecondarySubtitleParser.parse(srt, "srt")
        assertEquals(2, cues.size)
        assertEquals("Hello World", SecondarySubtitleParser.findActiveText(cues, 3_000L, delayMs = 0L))
        assertNull(SecondarySubtitleParser.findActiveText(cues, 1_500L, delayMs = 0L))

        // +1000ms delay: cue [2000..5000] appears at [3000..6000]
        assertNull(SecondarySubtitleParser.findActiveText(cues, 2_500L, delayMs = 1_000L))
        assertEquals("Hello World", SecondarySubtitleParser.findActiveText(cues, 5_500L, delayMs = 1_000L))

        // -500ms advance: cue [10500..13000] appears at [10000..12500]
        assertEquals("Second line\nPart two", SecondarySubtitleParser.findActiveText(cues, 10_200L, delayMs = -500L))
    }

    @Test
    fun parsesAssDialogueAndStripsOverrideTags() {
        val ass = """
            [Script Info]
            Title: Test
            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:01.50,0:00:04.25,Default,,0,0,0,,{\pos(640,600)\an8}第一行\N第二行
        """.trimIndent()

        val cues = SecondarySubtitleParser.parse(ass, "ass")
        assertEquals(1, cues.size)
        assertEquals(1500L, cues[0].startMs)
        assertEquals(4250L, cues[0].endMs)
        assertEquals("第一行\n第二行", SecondarySubtitleParser.findActiveText(cues, 2_000L))
    }
}
