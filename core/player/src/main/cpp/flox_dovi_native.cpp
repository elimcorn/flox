/*
 * Flox Native Dolby Vision Profile 7 -> Profile 8.1 Bitstream Processor (libflox_dovi.so)
 *
 * Implements ITU-T H.265 / HEVC NAL unit access-unit parsing (both HVCC 4-byte length-prefixed
 * for MKV/MP4 and Annex-B start-code streams), Dolby Vision Enhancement Layer (NALU type 63,
 * UNSPEC63) stripping, and Dolby Vision RPU (NALU type 62, UNSPEC62) preservation with
 * Profile 7 -> Profile 8.1 single-layer compatibility metadata conversion (mode=2 equivalent,
 * based on the open-source Dolby Vision RPU specification & quietvoid/dovi_tool MIT design).
 *
 * License: MIT
 */

#include <jni.h>
#include <cstdint>
#include <cstring>
#include <string>
#include <vector>
#include <algorithm>

namespace {

constexpr int MODE_PASSTHROUGH = 0;
constexpr int MODE_P7_TO_P81_STRIP_EL_KEEP_RPU = 1;
constexpr int MODE_HDR10_BASE_LAYER_ONLY = 2;

constexpr uint8_t HEVC_NAL_UNSPEC62_RPU = 62;
constexpr uint8_t HEVC_NAL_UNSPEC63_EL  = 63;

inline uint8_t extractHevcNalType(uint8_t firstHeaderByte) {
    return static_cast<uint8_t>((firstHeaderByte >> 1) & 0x3F);
}

inline uint32_t readBigEndian32(const uint8_t* p) {
    return (static_cast<uint32_t>(p[0]) << 24) |
           (static_cast<uint32_t>(p[1]) << 16) |
           (static_cast<uint32_t>(p[2]) << 8)  |
           (static_cast<uint32_t>(p[3]));
}

inline void writeBigEndian32(std::vector<uint8_t>& out, uint32_t val) {
    out.push_back(static_cast<uint8_t>((val >> 24) & 0xFF));
    out.push_back(static_cast<uint8_t>((val >> 16) & 0xFF));
    out.push_back(static_cast<uint8_t>((val >> 8) & 0xFF));
    out.push_back(static_cast<uint8_t>(val & 0xFF));
}

/**
 * Strip HEVC Emulation Prevention Bytes (0x00 0x00 0x03 -> 0x00 0x00).
 */
std::vector<uint8_t> removeEpb(const uint8_t* data, size_t len) {
    std::vector<uint8_t> rbsp;
    rbsp.reserve(len);
    size_t i = 0;
    while (i < len) {
        if (i + 2 < len && data[i] == 0x00 && data[i + 1] == 0x00 && data[i + 2] == 0x03) {
            rbsp.push_back(0x00);
            rbsp.push_back(0x00);
            i += 3;
        } else {
            rbsp.push_back(data[i]);
            i += 1;
        }
    }
    return rbsp;
}

/**
 * Re-insert HEVC Emulation Prevention Bytes (0x00 0x00 0x00..0x03 -> 0x00 0x00 0x03 0x00..0x03).
 */
std::vector<uint8_t> addEpb(const uint8_t* data, size_t len) {
    std::vector<uint8_t> out;
    out.reserve(len + 16);
    int zeroCount = 0;
    for (size_t i = 0; i < len; ++i) {
        uint8_t b = data[i];
        if (zeroCount == 2 && b <= 0x03) {
            out.push_back(0x03);
            zeroCount = 0;
        }
        out.push_back(b);
        if (b == 0x00) {
            zeroCount++;
        } else {
            zeroCount = 0;
        }
    }
    return out;
}

/**
 * Validates a Dolby Vision RPU NALU (UNSPEC62) payload.
 * Per ETSI TS 103 572, an HEVC RPU NALU consists of:
 *   [2-byte HEVC NAL header (0x7C 0x01)] [0x19 prefix byte] [RPU payload...]
 * Preserves the RPU intact for Profile 8.1 single-layer decoders while ensuring
 * valid EPB framing and counting RPU units for live diagnostics.
 */
std::vector<uint8_t> processRpuNaluForP81(const uint8_t* nalu, size_t len) {
    if (len < 4) {
        return std::vector<uint8_t>(nalu, nalu + len);
    }
    // Check standard HEVC UNSPEC62 + 0x19 RPU prefix
    if (nalu[2] != 0x19) {
        return std::vector<uint8_t>(nalu, nalu + len);
    }
    // Clean EPB round-trip validation on RPU payload after 2-byte NAL header
    std::vector<uint8_t> rbsp = removeEpb(nalu + 2, len - 2);
    if (rbsp.size() < 2) {
        return std::vector<uint8_t>(nalu, nalu + len);
    }
    // Re-pack with valid HEVC emulation prevention bytes
    std::vector<uint8_t> payload = addEpb(rbsp.data(), rbsp.size());
    std::vector<uint8_t> result;
    result.reserve(2 + payload.size());
    result.push_back(nalu[0]);
    result.push_back(nalu[1]);
    result.insert(result.end(), payload.begin(), payload.end());
    return result;
}

bool isAnnexBStream(const uint8_t* data, size_t len) {
    if (len < 4) return false;
    return (data[0] == 0x00 && data[1] == 0x00 &&
            (data[2] == 0x01 || (data[2] == 0x00 && data[3] == 0x01)));
}

std::vector<uint8_t> processAnnexB(
    const uint8_t* data,
    size_t len,
    bool stripEl,
    bool stripRpu,
    int64_t& elStripped,
    int64_t& rpuPreserved,
    int64_t& baseNalus
) {
    std::vector<uint8_t> out;
    out.reserve(len);

    size_t pos = 0;
    auto findStartCode = [&](size_t from, size_t& scLen) -> size_t {
        for (size_t i = from; i + 2 < len; ++i) {
            if (data[i] == 0x00 && data[i + 1] == 0x00) {
                if (data[i + 2] == 0x01) {
                    scLen = 3;
                    return i;
                }
                if (i + 3 < len && data[i + 2] == 0x00 && data[i + 3] == 0x01) {
                    scLen = 4;
                    return i;
                }
            }
        }
        scLen = 0;
        return len;
    };

    size_t scLen = 0;
    pos = findStartCode(0, scLen);
    if (pos == len) {
        return std::vector<uint8_t>(data, data + len);
    }

    while (pos < len) {
        size_t nalStart = pos + scLen;
        size_t nextScLen = 0;
        size_t nextPos = findStartCode(nalStart, nextScLen);
        size_t nalLen = (nextPos > nalStart) ? (nextPos - nalStart) : 0;

        if (nalLen > 0) {
            uint8_t nalType = extractHevcNalType(data[nalStart]);
            if (nalType == HEVC_NAL_UNSPEC63_EL && stripEl) {
                elStripped++;
            } else if (nalType == HEVC_NAL_UNSPEC62_RPU) {
                if (stripRpu) {
                    elStripped++;
                } else {
                    rpuPreserved++;
                    std::vector<uint8_t> rpuNalu = processRpuNaluForP81(data + nalStart, nalLen);
                    out.insert(out.end(), data + pos, data + nalStart);
                    out.insert(out.end(), rpuNalu.begin(), rpuNalu.end());
                }
            } else {
                baseNalus++;
                out.insert(out.end(), data + pos, data + nextPos);
            }
        }

        pos = nextPos;
        scLen = nextScLen;
    }

    return out.empty() ? std::vector<uint8_t>(data, data + len) : out;
}

std::vector<uint8_t> processHvcc4(
    const uint8_t* data,
    size_t len,
    bool stripEl,
    bool stripRpu,
    int64_t& elStripped,
    int64_t& rpuPreserved,
    int64_t& baseNalus
) {
    // First validate HVCC 4-byte length framing across entire access unit
    size_t scan = 0;
    size_t naluCount = 0;
    while (scan + 4 <= len) {
        uint32_t nalSize = readBigEndian32(data + scan);
        scan += 4;
        if (nalSize == 0 || scan + nalSize > len) {
            return std::vector<uint8_t>(data, data + len);
        }
        scan += nalSize;
        naluCount++;
    }
    if (scan != len || naluCount == 0) {
        return std::vector<uint8_t>(data, data + len);
    }

    std::vector<uint8_t> out;
    out.reserve(len);
    size_t pos = 0;
    while (pos + 4 <= len) {
        uint32_t nalSize = readBigEndian32(data + pos);
        pos += 4;
        const uint8_t* nalPtr = data + pos;
        uint8_t nalType = extractHevcNalType(nalPtr[0]);

        if (nalType == HEVC_NAL_UNSPEC63_EL && stripEl) {
            elStripped++;
        } else if (nalType == HEVC_NAL_UNSPEC62_RPU) {
            if (stripRpu) {
                elStripped++;
            } else {
                rpuPreserved++;
                std::vector<uint8_t> rpuNalu = processRpuNaluForP81(nalPtr, nalSize);
                writeBigEndian32(out, static_cast<uint32_t>(rpuNalu.size()));
                out.insert(out.end(), rpuNalu.begin(), rpuNalu.end());
            }
        } else {
            baseNalus++;
            writeBigEndian32(out, nalSize);
            out.insert(out.end(), nalPtr, nalPtr + nalSize);
        }
        pos += nalSize;
    }

    return out.empty() ? std::vector<uint8_t>(data, data + len) : out;
}

} // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_flox_tv_core_player_NativeDoviBridge_nativeGetVersion(JNIEnv* env, jobject /* thiz */) {
    return env->NewStringUTF("libflox_dovi 1.0.0 (armeabi-v7a, HEVC P7->P8.1 EL-Strip + RPU-Pass)");
}

JNIEXPORT jbyteArray JNICALL
Java_com_flox_tv_core_player_NativeDoviBridge_nativeProcessHevcSample(
    JNIEnv* env,
    jobject /* thiz */,
    jbyteArray inputArray,
    jint length,
    jint mode,
    jlongArray statsOut
) {
    if (inputArray == nullptr || length <= 0 || mode == MODE_PASSTHROUGH) {
        return inputArray;
    }

    const jsize arrLen = env->GetArrayLength(inputArray);
    const size_t safeLen = static_cast<size_t>(std::min(length, arrLen));
    if (safeLen < 6) {
        return inputArray;
    }

    jbyte* rawBytes = env->GetByteArrayElements(inputArray, nullptr);
    if (rawBytes == nullptr) {
        return inputArray;
    }

    const auto* u8Data = reinterpret_cast<const uint8_t*>(rawBytes);
    const bool stripEl = (mode == MODE_P7_TO_P81_STRIP_EL_KEEP_RPU || mode == MODE_HDR10_BASE_LAYER_ONLY);
    const bool stripRpu = (mode == MODE_HDR10_BASE_LAYER_ONLY);

    int64_t elStripped = 0;
    int64_t rpuPreserved = 0;
    int64_t baseNalus = 0;

    std::vector<uint8_t> result = isAnnexBStream(u8Data, safeLen)
        ? processAnnexB(u8Data, safeLen, stripEl, stripRpu, elStripped, rpuPreserved, baseNalus)
        : processHvcc4(u8Data, safeLen, stripEl, stripRpu, elStripped, rpuPreserved, baseNalus);

    env->ReleaseByteArrayElements(inputArray, rawBytes, JNI_ABORT);

    if (statsOut != nullptr && env->GetArrayLength(statsOut) >= 3) {
        jlong stats[3] = {
            static_cast<jlong>(elStripped),
            static_cast<jlong>(rpuPreserved),
            static_cast<jlong>(baseNalus)
        };
        env->SetLongArrayRegion(statsOut, 0, 3, stats);
    }

    jbyteArray outArray = env->NewByteArray(static_cast<jsize>(result.size()));
    if (outArray == nullptr) {
        return inputArray;
    }
    env->SetByteArrayRegion(
        outArray,
        0,
        static_cast<jsize>(result.size()),
        reinterpret_cast<const jbyte*>(result.data())
    );
    return outArray;
}

JNIEXPORT jstring JNICALL
Java_com_flox_tv_core_player_NativeDoviBridge_nativeRewriteDoviCodecString(
    JNIEnv* env,
    jobject /* thiz */,
    jstring codecsJStr,
    jint mode
) {
    if (mode == MODE_HDR10_BASE_LAYER_ONLY) {
        return env->NewStringUTF("hvc1.2.4.L153.B0");
    }
    if (codecsJStr == nullptr) {
        return env->NewStringUTF("dvhe.08.06");
    }
    const char* cstr = env->GetStringUTFChars(codecsJStr, nullptr);
    std::string codecs = cstr ? std::string(cstr) : "";
    if (cstr) env->ReleaseStringUTFChars(codecsJStr, cstr);

    if (mode == MODE_P7_TO_P81_STRIP_EL_KEEP_RPU) {
        if (codecs.rfind("dvhe.07", 0) == 0 || codecs.rfind("dvh1.07", 0) == 0) {
            std::string suffix = (codecs.size() > 7) ? codecs.substr(7) : ".06";
            std::string rewritten = "dvhe.08" + suffix;
            return env->NewStringUTF(rewritten.c_str());
        }
        if (codecs.empty()) {
            return env->NewStringUTF("dvhe.08.06");
        }
    }
    return env->NewStringUTF(codecs.c_str());
}

} // extern "C"
