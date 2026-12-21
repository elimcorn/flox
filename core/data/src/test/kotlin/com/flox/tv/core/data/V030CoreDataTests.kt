package com.flox.tv.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class V030CoreDataTests {

    @Test
    fun danmakuCommentParsingAndBlocklistFilter() {
        val c1 = DanmakuRepository.parseDandanCommentLine(1L, "12.5,1,16777215,0", "前方高能")
        val c2 = DanmakuRepository.parseDandanCommentLine(2L, "15.0,5,16711680,0", "剧透警告")
        val c3 = DanmakuRepository.parseDandanCommentLine(3L, "20.25,4,65280,0", "底部弹幕")

        assertNotNull(c1)
        assertEquals(12_500L, c1!!.timeMs)
        assertEquals(DanmakuMode.SCROLL, c1.mode)
        assertEquals(0xFFFFFFFF.toInt(), c1.colorArgb)

        assertNotNull(c2)
        assertEquals(DanmakuMode.TOP, c2!!.mode)

        assertNotNull(c3)
        assertEquals(DanmakuMode.BOTTOM, c3!!.mode)

        val filtered = DanmakuRepository.filterBlocked(listOf(c1, c2, c3), listOf("剧透"))
        assertEquals(2, filtered.size)
        assertEquals(listOf(1L, 3L), filtered.map { it.cid })
    }

    @Test
    fun virtualFileNameFormatting() {
        assertEquals("进击的巨人 S01E05.mkv", DanmakuRepository.buildVirtualFileName("进击的巨人", 1, 5))
        assertEquals("千与千寻.mkv", DanmakuRepository.buildVirtualFileName("千与千寻", null, null))
    }

    @Test
    fun chapterHeuristicDetectsIntroAndOutro() {
        val chapters = listOf(
            ChapterModel("Prologue", 0L),
            ChapterModel("OP", 90_000L),
            ChapterModel("Part A", 180_000L),
            ChapterModel("片尾", 1_320_000L)
        )
        val segs = EmbyRepository.extractSegmentsFromChapters(chapters, runtimeMs = 1_440_000L)
        assertEquals(2, segs.size)

        val intro = segs.firstOrNull { it.type == SegmentType.INTRO }
        val outro = segs.firstOrNull { it.type == SegmentType.OUTRO }
        assertNotNull(intro)
        assertEquals(90_000L, intro!!.startMs)
        assertEquals(180_000L, intro.endMs)

        assertNotNull(outro)
        assertEquals(1_320_000L, outro!!.startMs)
        assertEquals(1_440_000L, outro.endMs)
    }

    @Test
    fun invalidDanmakuLineReturnsNull() {
        assertNull(DanmakuRepository.parseDandanCommentLine(9L, "bad", "text"))
        assertNull(DanmakuRepository.parseDandanCommentLine(10L, "1.0,1,255", "   "))
    }
}
