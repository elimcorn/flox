package com.flox.tv.core.player

import androidx.media3.common.Format
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleParser

/**
 * Wraps any Media3 SubtitleParser.Factory to apply a dynamic user-configured primary subtitle
 * delay offset ([delayMsProvider]) in milliseconds (positive delays display, negative advances).
 */
@UnstableApi
class DelayableSubtitleParserFactory(
    private val delegate: SubtitleParser.Factory,
    private val delayMsProvider: () -> Long
) : SubtitleParser.Factory {

    override fun supportsFormat(format: Format): Boolean = delegate.supportsFormat(format)

    override fun getCueReplacementBehavior(format: Format): Int =
        delegate.getCueReplacementBehavior(format)

    override fun create(format: Format): SubtitleParser {
        val inner = delegate.create(format)
        return object : SubtitleParser {
            override fun parse(
                data: ByteArray,
                offset: Int,
                length: Int,
                outputOptions: SubtitleParser.OutputOptions,
                output: Consumer<CuesWithTiming>
            ) {
                inner.parse(data, offset, length, outputOptions) { cuesWithTiming ->
                    val delayUs = delayMsProvider() * 1000L
                    if (delayUs == 0L || cuesWithTiming.startTimeUs == androidx.media3.common.C.TIME_UNSET) {
                        output.accept(cuesWithTiming)
                    } else {
                        val shiftedStart = (cuesWithTiming.startTimeUs + delayUs).coerceAtLeast(0L)
                        output.accept(
                            CuesWithTiming(
                                cuesWithTiming.cues,
                                shiftedStart,
                                cuesWithTiming.durationUs
                            )
                        )
                    }
                }
            }

            override fun reset() = inner.reset()

            override fun getCueReplacementBehavior(): Int = inner.cueReplacementBehavior
        }
    }
}
