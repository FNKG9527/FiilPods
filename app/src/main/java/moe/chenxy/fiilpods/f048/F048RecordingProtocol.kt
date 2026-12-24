package moe.chenxy.fiilpods.f048

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * FIIL GS Links (F048) 板载录音、实时 BLE Opus 录音流、AI 录音设置、EQ 与触控按键协议编解码。
 *
 * 所有字节格式均已通过原厂 APK 反编译与 F048 实机（固件 0.4.3.1）双向验证：
 * - 外层帧：55 AA 00 LEN_LO LEN_HI <inner> A5 5A
 * - 内层未分包帧：[0x00][msgId_LE(2B)][cmdType(1B)][payload]
 * - Raw Opus 参数：16000 Hz / Mono / 固定 40B/帧（20ms, 16kbps CBR）
 */
object F048RecordingProtocol {

    val HEADER_55AA = byteArrayOf(0x55, 0xAA.toByte())
    val TAIL_A55A = byteArrayOf(0xA5.toByte(), 0x5A)

    const val CMD_TYPE_INIT: Int = 0x4F
    const val CMD_TYPE_AUDIO: Int = 0x48

    const val SUB_START_RECORD: Int = 0x00
    const val SUB_START_RECORD_RESP: Int = 0x01
    const val SUB_STOP_RECORD: Int = 0x02
    const val SUB_STOP_RECORD_RESP: Int = 0x03
    const val SUB_DOWNLOAD_REQ: Int = 0x14
    const val SUB_DOWNLOAD_START: Int = 0x15
    const val SUB_DOWNLOAD_END: Int = 0x16
    const val SUB_DOWNLOAD_END_ACK: Int = 0x17
    const val SUB_AUDIO_STREAM: Int = 0x18
    const val SUB_FILE_LIST_REQ: Int = 0x1E
    const val SUB_FILE_LIST_RESP: Int = 0x1F
    const val SUB_FILE_DATA: Int = 0x20
    const val SUB_FILE_DATA_ACK: Int = 0x21

    const val OPUS_FRAME_BYTES: Int = 40
    const val OPUS_SAMPLE_RATE: Int = 16000
    const val OPUS_FRAME_SAMPLES_48K: Long = 960L

    val EQ_MODES: LinkedHashMap<Int, String> = linkedMapOf(
        0 to "原声",
        1 to "低音",
        2 to "高音",
        3 to "怀旧",
        4 to "爵士",
        5 to "轻柔",
        6 to "剧院",
        7 to "金属",
        8 to "流行",
        9 to "R&B",
        10 to "舞曲",
        11 to "摇滚",
        12 to "电子",
        13 to "重低",
        14 to "律动",
        15 to "自定义",
    )

    val EQ_BANDS: List<String> = listOf("63Hz", "250Hz", "1kHz", "4kHz", "8kHz")

    val KEY_ACTIONS: LinkedHashMap<Int, String> = linkedMapOf(
        0 to "无操作",
        2 to "语音助手",
        3 to "上一首",
        4 to "下一首",
        5 to "音量加",
        6 to "音量减",
        7 to "播放/暂停",
        8 to "低延时",
    )

    data class KeySlot(val keyIndex: Int, val label: String, val offset: Int)

    val KEY_SLOTS: List<KeySlot> = listOf(
        KeySlot(1, "左耳 · 单击", 2),
        KeySlot(3, "左耳 · 双击", 8),
        KeySlot(5, "左耳 · 三击", 14),
        KeySlot(2, "右耳 · 单击", 5),
        KeySlot(4, "右耳 · 双击", 11),
        KeySlot(6, "右耳 · 三击", 17),
    )

    data class DeviceAudioFile(
        val name: String,
        val fileSize: Long,
        val fileType: Int,
        val fileId: ByteArray,
        val earChannel: Int,
    ) {
        val earLabel: String
            get() = when (earChannel) {
                1 -> "左耳"
                2 -> "右耳"
                else -> "通道$earChannel"
            }

        val estimatedSeconds: Double
            get() = if (fileSize > 0) fileSize / 2000.0 else 0.0

        fun displayLine(): String {
            val totalSec = Math.round(estimatedSeconds).toInt()
            val mins = totalSec / 60
            val secs = totalSec % 60
            val kb = fileSize / 1024.0
            return "[$earLabel] $name (${"%.1f".format(kb)} KB · %02d:%02d)".format(mins, secs)
        }
    }

    data class InnerFrame(
        val flags: Int,
        val msgId: Int,
        val cmdType: Int,
        val payload: ByteArray,
        val isSplit: Boolean = false,
        val frameTotal: Int = 1,
        val frameSeq: Int = 0,
    )

    data class RecordSurplus(
        val leftBytes: Long,
        val rightBytes: Long,
        val leftMinutes: Int,
        val rightMinutes: Int,
    )

    data class F048EqState(
        val bandCount: Int = 5,
        val mode: Int = 0,
        val bands: List<Int> = listOf(0, 0, 0, 0, 0),
    ) {
        val modeLabel: String get() = EQ_MODES[mode] ?: "未知($mode)"

        fun toBytes(): ByteArray {
            val out = ByteArray(7)
            out[0] = (bandCount and 0xFF).toByte()
            out[1] = (mode and 0xFF).toByte()
            for (i in 0 until 5) {
                val v = bands.getOrElse(i) { 0 }.coerceIn(-12, 12)
                out[2 + i] = (v and 0xFF).toByte()
            }
            return out
        }
    }

    fun wrap55aa(inner: ByteArray): ByteArray {
        val len = inner.size
        val out = ByteArray(5 + len + 2)
        out[0] = 0x55
        out[1] = 0xAA.toByte()
        out[2] = 0x00
        out[3] = (len and 0xFF).toByte()
        out[4] = ((len shr 8) and 0xFF).toByte()
        System.arraycopy(inner, 0, out, 5, len)
        out[5 + len] = 0xA5.toByte()
        out[6 + len] = 0x5A
        return out
    }

    /**
     * 从混合 ff18 字节流中剥离完整的 55 AA ... A5 5A 帧。
     * 返回 (解出的内层帧列表, 剩余非 55AA 字节或末尾半包)。
     */
    fun extract55aaFromBuffer(buf: ByteArray): Pair<List<ByteArray>, ByteArray> {
        val inners = ArrayList<ByteArray>()
        val rest = ByteArrayOutputStream()
        var pos = 0
        val n = buf.size
        while (pos < n) {
            if (pos + 2 <= n && buf[pos] == 0x55.toByte() && buf[pos + 1] == 0xAA.toByte()) {
                if (pos + 5 > n) {
                    rest.write(buf, pos, n - pos)
                    break
                }
                val plen = (buf[pos + 3].toInt() and 0xFF) or ((buf[pos + 4].toInt() and 0xFF) shl 8)
                val total = 5 + plen + 2
                if (plen > 4096) {
                    rest.write(buf[pos].toInt())
                    pos += 1
                    continue
                }
                if (pos + total > n) {
                    rest.write(buf, pos, n - pos)
                    break
                }
                if (buf[pos + 5 + plen] == 0xA5.toByte() && buf[pos + 6 + plen] == 0x5A.toByte()) {
                    inners.add(buf.copyOfRange(pos + 5, pos + 5 + plen))
                    pos += total
                    continue
                }
                rest.write(buf[pos].toInt())
                pos += 1
            } else {
                rest.write(buf[pos].toInt())
                pos += 1
            }
        }
        return inners to rest.toByteArray()
    }

    fun buildInnerFrame(cmdType: Int, payload: ByteArray, msgId: Int): ByteArray {
        val out = ByteArray(4 + payload.size)
        out[0] = 0x00
        out[1] = (msgId and 0xFF).toByte()
        out[2] = ((msgId shr 8) and 0xFF).toByte()
        out[3] = (cmdType and 0xFF).toByte()
        System.arraycopy(payload, 0, out, 4, payload.size)
        return out
    }

    fun parseInnerFrame(inner: ByteArray): InnerFrame? {
        if (inner.size < 4) return null
        val flags = inner[0].toInt() and 0xFF
        val isSplit = (flags and 0x01) == 1
        val msgId = (inner[1].toInt() and 0xFF) or ((inner[2].toInt() and 0xFF) shl 8)
        if (!isSplit) {
            return InnerFrame(
                flags = flags,
                msgId = msgId,
                cmdType = inner[3].toInt() and 0xFF,
                payload = inner.copyOfRange(4, inner.size),
            )
        }
        if (inner.size < 5) return null
        val frameTotal = (inner[3].toInt() and 0xFF) + 1
        val frameSeq = inner[4].toInt() and 0xFF
        val cmdType: Int
        val payload: ByteArray
        if (frameSeq == 0) {
            if (inner.size < 6) return null
            cmdType = inner[5].toInt() and 0xFF
            payload = inner.copyOfRange(6, inner.size)
        } else {
            cmdType = -1
            payload = inner.copyOfRange(5, inner.size)
        }
        return InnerFrame(
            flags = flags,
            msgId = msgId,
            cmdType = cmdType,
            payload = payload,
            isSplit = true,
            frameTotal = frameTotal,
            frameSeq = frameSeq,
        )
    }

    class SplitReassembler {
        private val groups = HashMap<Int, HashMap<Int, ByteArray>>()
        private val cmdTypes = HashMap<Int, Int>()
        private val totals = HashMap<Int, Int>()

        fun feed(frame: InnerFrame): InnerFrame? {
            if (!frame.isSplit) return frame
            val mid = frame.msgId
            val parts = groups.getOrPut(mid) { HashMap() }
            parts[frame.frameSeq] = frame.payload
            totals[mid] = frame.frameTotal
            if (frame.frameSeq == 0 && frame.cmdType >= 0) {
                cmdTypes[mid] = frame.cmdType
            }
            val total = totals[mid] ?: return null
            if (parts.size < total) return null
            val merged = ByteArrayOutputStream()
            for (i in 0 until total) {
                parts[i]?.let { merged.write(it) }
            }
            val cmd = cmdTypes.remove(mid) ?: -1
            groups.remove(mid)
            totals.remove(mid)
            return InnerFrame(flags = 0, msgId = mid, cmdType = cmd, payload = merged.toByteArray())
        }

        fun clear() {
            groups.clear()
            cmdTypes.clear()
            totals.clear()
        }
    }

    fun build55aaHandshake(msgId: Int): ByteArray =
        wrap55aa(buildInnerFrame(CMD_TYPE_INIT, byteArrayOf(0x00, 0x00), msgId))

    fun buildStartRecord(msgId: Int): ByteArray =
        wrap55aa(buildInnerFrame(CMD_TYPE_AUDIO, byteArrayOf(SUB_START_RECORD.toByte(), 0x00), msgId))

    fun buildStopRecord(msgId: Int): ByteArray =
        wrap55aa(buildInnerFrame(CMD_TYPE_AUDIO, byteArrayOf(SUB_STOP_RECORD.toByte(), 0x00), msgId))

    fun buildGetFileList(earChannel: Int, msgId: Int): ByteArray =
        wrap55aa(
            buildInnerFrame(
                CMD_TYPE_AUDIO,
                byteArrayOf(SUB_FILE_LIST_REQ.toByte(), 0x00, (earChannel and 0xFF).toByte()),
                msgId,
            )
        )

    fun buildDownloadFile(file: DeviceAudioFile, msgId: Int): ByteArray {
        val chCode: Byte = if (file.earChannel == 1) 0x03 else 0x04
        val idBytes = if (file.fileType == 1) file.fileId else file.name.toByteArray(Charsets.UTF_8)
        val payload = ByteArray(5 + idBytes.size)
        payload[0] = SUB_DOWNLOAD_REQ.toByte()
        payload[1] = 0x00
        payload[2] = chCode
        payload[3] = (file.fileType and 0xFF).toByte()
        payload[4] = (idBytes.size and 0xFF).toByte()
        System.arraycopy(idBytes, 0, payload, 5, idBytes.size)
        return wrap55aa(buildInnerFrame(CMD_TYPE_AUDIO, payload, msgId))
    }

    fun buildDownloadChunkAck(msgId: Int, pkgSeqBytes: ByteArray): ByteArray {
        val payload = byteArrayOf(
            SUB_FILE_DATA_ACK.toByte(),
            0x00,
            pkgSeqBytes.getOrElse(0) { 0 },
            pkgSeqBytes.getOrElse(1) { 0 },
        )
        return wrap55aa(buildInnerFrame(CMD_TYPE_AUDIO, payload, msgId))
    }

    fun buildDownloadEndAck(msgId: Int): ByteArray =
        wrap55aa(buildInnerFrame(CMD_TYPE_AUDIO, byteArrayOf(SUB_DOWNLOAD_END_ACK.toByte(), 0x00), msgId))

    fun parseRecordSurplus(payload: ByteArray): RecordSurplus? {
        if (payload.size < 8) return null
        val bb = ByteBuffer.wrap(payload).order(ByteOrder.BIG_ENDIAN)
        val leftBytes = bb.int.toLong() and 0xFFFFFFFFL
        val rightBytes = bb.int.toLong() and 0xFFFFFFFFL
        return RecordSurplus(
            leftBytes = leftBytes,
            rightBytes = rightBytes,
            leftMinutes = ((leftBytes / 2048L) / 60L).toInt(),
            rightMinutes = ((rightBytes / 2048L) / 60L).toInt(),
        )
    }

    fun parseFileListResponse(payload: ByteArray): Triple<Int, Long, List<DeviceAudioFile>> {
        if (payload.size < 10 || (payload[0].toInt() and 0xFF) != SUB_FILE_LIST_RESP) {
            return Triple(-1, 0L, emptyList())
        }
        val status = payload[1].toInt() and 0xFF
        if (status != 0) return Triple(status, 0L, emptyList())
        val earChannel = payload[2].toInt() and 0xFF
        val bb = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        val totalSize = bb.getInt(3).toLong() and 0xFFFFFFFFL
        val fileType = payload[7].toInt() and 0xFF
        val count = bb.getShort(8).toInt() and 0xFFFF

        val files = ArrayList<DeviceAudioFile>(count)
        var pos = 10
        for (i in 0 until count) {
            if (pos >= payload.size) break
            val nameLen = payload[pos].toInt() and 0xFF
            pos += 1
            if (pos + nameLen + 4 > payload.size) break
            val rawId = payload.copyOfRange(pos, pos + nameLen)
            pos += nameLen
            val fsize = ByteBuffer.wrap(payload, pos, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
            pos += 4
            val name = if (fileType == 1 && rawId.size >= 4) {
                val v = ByteBuffer.wrap(rawId, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                "%08x".format(v)
            } else {
                rawId.toString(Charsets.UTF_8)
            }
            files.add(DeviceAudioFile(name, fsize, fileType, rawId, earChannel))
        }
        return Triple(0, totalSize, files)
    }

    data class DownloadChunk(val pkgSeqBytes: ByteArray, val flag: Int, val opusData: ByteArray)

    fun parseDownloadChunk(payload: ByteArray): DownloadChunk? {
        if (payload.size < 5 || (payload[0].toInt() and 0xFF) != SUB_FILE_DATA) return null
        val seqBytes = payload.copyOfRange(1, 3)
        val flag = (payload[3].toInt() and 0xFF) or ((payload[4].toInt() and 0xFF) shl 8)
        return DownloadChunk(seqBytes, flag, payload.copyOfRange(5, payload.size))
    }

    fun parseF048Eq(payload: ByteArray): F048EqState? {
        if (payload.size < 7) return null
        val bandCount = payload[0].toInt() and 0xFF
        val mode = payload[1].toInt() and 0xFF
        val bands = (0 until 5).map { payload[2 + it].toInt() } // signed int8
        return F048EqState(bandCount, mode, bands)
    }

    fun parseF048Keys(payload: ByteArray): Map<Int, Int>? {
        if (payload.size < 24) return null
        val out = LinkedHashMap<Int, Int>()
        for (slot in KEY_SLOTS) {
            out[slot.keyIndex] = payload[slot.offset].toInt() and 0xFF
        }
        out[7] = payload[20].toInt() and 0xFF
        out[8] = payload[23].toInt() and 0xFF
        return out
    }

    // ------------------------------------------------------------------------
    // 纯 Kotlin Raw Opus (16kHz / Mono / 40B/帧) -> RFC 7845 Ogg Opus (.ogg)
    // Android 原生 MediaPlayer 与 Google Gemini 均可直接识别播放/解析 .ogg
    // ------------------------------------------------------------------------

    private fun oggCrc32(data: ByteArray): Int {
        var crc = 0
        for (b in data) {
            crc = crc xor ((b.toInt() and 0xFF) shl 24)
            for (bit in 0 until 8) {
                crc = if ((crc and 0x80000000.toInt()) != 0) {
                    (crc shl 1) xor 0x04C11DB7
                } else {
                    crc shl 1
                }
            }
        }
        return crc
    }

    private fun oggPage(
        headerType: Int,
        granulePos: Long,
        serial: Int,
        seq: Int,
        packets: List<ByteArray>,
    ): ByteArray {
        val lacing = ByteArrayOutputStream()
        val body = ByteArrayOutputStream()
        for (pkt in packets) {
            var rem = pkt.size
            while (rem >= 255) {
                lacing.write(255)
                rem -= 255
            }
            lacing.write(rem)
            body.write(pkt)
        }
        val lacingBytes = lacing.toByteArray()
        val bodyBytes = body.toByteArray()
        val page = ByteArray(27 + lacingBytes.size + bodyBytes.size)
        val bb = ByteBuffer.wrap(page).order(ByteOrder.LITTLE_ENDIAN)
        bb.put('O'.code.toByte())
        bb.put('g'.code.toByte())
        bb.put('g'.code.toByte())
        bb.put('S'.code.toByte())
        bb.put(0) // version
        bb.put((headerType and 0xFF).toByte())
        bb.putLong(granulePos)
        bb.putInt(serial)
        bb.putInt(seq)
        bb.putInt(0) // CRC placeholder at offset 22
        bb.put((lacingBytes.size and 0xFF).toByte())
        System.arraycopy(lacingBytes, 0, page, 27, lacingBytes.size)
        System.arraycopy(bodyBytes, 0, page, 27 + lacingBytes.size, bodyBytes.size)
        val crc = oggCrc32(page)
        ByteBuffer.wrap(page, 22, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(crc)
        return page
    }

    fun rawOpusToOgg(
        rawOpus: ByteArray,
        frameBytes: Int = OPUS_FRAME_BYTES,
        sampleRate: Int = OPUS_SAMPLE_RATE,
        serial: Int = 0x46303438,
    ): ByteArray {
        val opusHead = ByteArray(19)
        val hb = ByteBuffer.wrap(opusHead).order(ByteOrder.LITTLE_ENDIAN)
        hb.put("OpusHead".toByteArray(Charsets.US_ASCII))
        hb.put(1) // version
        hb.put(1) // mono
        hb.putShort(312) // pre-skip
        hb.putInt(sampleRate)
        hb.putShort(0) // output gain
        hb.put(0) // mapping family

        val vendor = "fiilpods-android-f048".toByteArray(Charsets.US_ASCII)
        val opusTags = ByteArray(8 + 4 + vendor.size + 4)
        val tb = ByteBuffer.wrap(opusTags).order(ByteOrder.LITTLE_ENDIAN)
        tb.put("OpusTags".toByteArray(Charsets.US_ASCII))
        tb.putInt(vendor.size)
        tb.put(vendor)
        tb.putInt(0)

        val out = ByteArrayOutputStream()
        out.write(oggPage(0x02, 0L, serial, 0, listOf(opusHead)))
        out.write(oggPage(0x00, 0L, serial, 1, listOf(opusTags)))

        val frameCount = rawOpus.size / frameBytes
        val frames = (0 until frameCount).map { i ->
            rawOpus.copyOfRange(i * frameBytes, (i + 1) * frameBytes)
        }
        var pageSeq = 2
        var granule = 0L
        val chunkSize = 50
        var idx = 0
        while (idx < frames.size) {
            val end = minOf(idx + chunkSize, frames.size)
            val batch = frames.subList(idx, end)
            granule += batch.size.toLong() * OPUS_FRAME_SAMPLES_48K
            val htype = if (end >= frames.size) 0x04 else 0x00
            out.write(oggPage(htype, granule, serial, pageSeq, batch))
            pageSeq += 1
            idx = end
        }
        return out.toByteArray()
    }
}
