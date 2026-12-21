package com.flox.tv.core.player

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram

/**
 * Local GPU color conversion for sources the display cannot show natively.
 *
 * MODE_IPT_P5: Dolby Vision Profile 5 (IPTPQc2, no HDR10 base layer) decoded as plain
 * HEVC Main10. The frame processor hands us linear BT.2020 RGB produced by interpreting
 * the IPT codes as YCbCr; the shader inverts that (PQ re-encode + inverse BT.2020
 * YCbCr matrix) to recover I/P/T, then converts IPT -> LMS (PQ EOTF) -> BT.2020 RGB
 * and tone-maps to SDR range. This is an approximation: it does not apply the per-frame
 * RPU reshape/trim metadata, so colors are close but not bit-exact Dolby Vision.
 *
 * MODE_PQ_TONEMAP: HDR10 / DV P7/P8 base layer on an SDR display: filmic tone map of
 * linear BT.2020 RGB so the picture is not washed out gray.
 */
@UnstableApi
class DvGpuColorEffect(private val mode: Int) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        DvGpuShaderProgram(useHdr, mode)

    companion object {
        const val MODE_IPT_P5 = 1
        const val MODE_PQ_TONEMAP = 2
    }
}

@UnstableApi
private class DvGpuShaderProgram(
    useHdr: Boolean,
    private val mode: Int
) : BaseGlShaderProgram(useHdr, 1) {

    private val glProgram: GlProgram = try {
        GlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
    } catch (e: GlUtil.GlException) {
        throw VideoFrameProcessingException(e)
    }

    init {
        glProgram.setBufferAttribute(
            "aFramePosition",
            GlUtil.getNormalizedCoordinateBounds(),
            GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
        )
        val identity = GlUtil.create4x4IdentityMatrix()
        glProgram.setFloatsUniform("uTransformationMatrix", identity)
        glProgram.setFloatsUniform("uTexTransformationMatrix", identity)
        glProgram.setIntUniform("uMode", mode)
    }

    // v0.5.15: cap GPU output at 1920x1080. Full-4K GL processing on weak TV/projector
    // GPUs turned playback into a slideshow; the display is 1080p-class anyway.
    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        val scale = minOf(1f, 1920f / inputWidth.coerceAtLeast(1), 1080f / inputHeight.coerceAtLeast(1))
        return Size(
            (inputWidth * scale).toInt().coerceAtLeast(2) / 2 * 2,
            (inputHeight * scale).toInt().coerceAtLeast(2) / 2 * 2
        )
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            glProgram.use()
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            glProgram.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try {
            glProgram.delete()
        } catch (_: GlUtil.GlException) {
        }
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec4 aFramePosition;
            attribute vec4 aTexSamplingCoord;
            uniform mat4 uTransformationMatrix;
            uniform mat4 uTexTransformationMatrix;
            varying vec2 vTexSamplingCoord;
            void main() {
              gl_Position = uTransformationMatrix * aFramePosition;
              vTexSamplingCoord = (uTexTransformationMatrix * aTexSamplingCoord).xy;
            }
        """

        private const val FRAGMENT_SHADER = """
            precision highp float;
            uniform sampler2D uTexSampler;
            uniform int uMode;
            varying vec2 vTexSamplingCoord;

            vec3 pqEncode(vec3 lin) {
              // ST 2084 inverse EOTF, lin normalized so 1.0 = 10000 nits.
              vec3 y = pow(clamp(lin, 0.0, 1.0), vec3(0.1593017578125));
              return pow((0.8359375 + 18.8515625 * y) / (1.0 + 18.6875 * y), vec3(78.84375));
            }
            vec3 pqDecode(vec3 pq) {
              vec3 p = pow(clamp(pq, 0.0, 1.0), vec3(1.0 / 78.84375));
              vec3 num = max(p - 0.8359375, 0.0);
              vec3 den = 18.8515625 - 18.6875 * p;
              return pow(num / den, vec3(1.0 / 0.1593017578125));
            }
            vec3 toneMap(vec3 lin) {
              // Filmic-ish shoulder; input 1.0 = 10000 nits, SDR white target ~100 nits.
              vec3 x = lin * 100.0; // 1.0 = 100 nits
              return x / (x + 0.6) * 1.6 * 0.01;
            }

            void main() {
              vec4 tex = texture2D(uTexSampler, vTexSamplingCoord);
              vec3 rgb = tex.rgb;
              if (uMode == 1) {
                // Recover IPT codes: re-encode PQ, invert BT.2020 YCbCr -> RGB.
                vec3 pq = pqEncode(rgb);
                float iVal = dot(pq, vec3(0.2627, 0.6780, 0.0593));
                float pVal = (pq.b - iVal) / 1.8814;
                float tVal = (pq.r - iVal) / 1.4746;
                // IPT/ICtCp -> LMS' (BT.2100 inverse matrix, approximation for IPTPQc2)
                vec3 lmsP = vec3(
                  iVal + 0.008609 * tVal + 0.111029 * pVal,
                  iVal - 0.008609 * tVal - 0.111029 * pVal,
                  iVal + 0.560031 * tVal - 0.320627 * pVal
                );
                vec3 lms = pqDecode(lmsP);
                // LMS -> XYZ (inverse Hunt-Pointer-Estevez) -> linear BT.2020 RGB
                vec3 xyz = vec3(
                  dot(lms, vec3( 1.924226, -1.004792,  0.037653)),
                  dot(lms, vec3( 0.350316,  0.726481, -0.076798)),
                  dot(lms, vec3(-0.090982, -0.312728,  1.522766))
                );
                rgb = vec3(
                  dot(xyz, vec3( 1.716651, -0.355671, -0.253366)),
                  dot(xyz, vec3(-0.666684,  1.616481,  0.015768)),
                  dot(xyz, vec3( 0.017640, -0.042771,  0.942103))
                );
              }
              rgb = toneMap(max(rgb, vec3(0.0)));
              gl_FragColor = vec4(rgb, tex.a);
            }
        """
    }
}
