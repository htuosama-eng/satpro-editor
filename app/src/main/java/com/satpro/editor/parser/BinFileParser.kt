package com.satpro.editor.parser

import com.satpro.editor.model.*
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.util.zip.CRC32

/**
 * قارئ ومصدّر ملفات قنوات الريسيفر بصيغة BIN.
 * يدعم بنية SatPro القياسية بالإضافة إلى استخلاص الجداول الثنائية الشائعة لأجهزة ALi / Sunplus.
 */
object BinFileParser {

    private val SATPRO_MAGIC = byteArrayOf(0x53, 0x41, 0x54, 0x50) // "SATP"
    private val ARABIC_CHARSET: Charset = runCatching {
        Charset.forName("windows-1256")
    }.getOrDefault(Charsets.UTF_8)

    fun parse(fileName: String, bytes: ByteArray): ReceiverDatabase {
        require(bytes.size >= 64) { "حجم الملف صغير جداً ولا يمثل قاعدة بيانات قنوات صالحة." }

        // 1) التحقق من ترويسة SatPro المباشرة
        if (bytes.copyOfRange(0, 4).contentEquals(SATPRO_MAGIC)) {
            return parseSatProContainer(fileName, bytes)
        }

        // 2) تحليل ملفات BIN الخام للرسيفرات (ALi / GX / Sunplus DB Heuristic)
        return parseRawReceiverDump(fileName, bytes)
    }

    private fun parseSatProContainer(fileName: String, bytes: ByteArray): ReceiverDatabase {
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.position(4) // تخطي SATP
        val version = buffer.short.toInt()
        val satCount = buffer.short.toInt().coerceIn(0, 128)
        val tpCount = buffer.short.toInt().coerceIn(0, 4096)
        val chCount = buffer.short.toInt().coerceIn(0, 10000)

        val satellites = mutableListOf<Satellite>()
        for (i in 0 until satCount) {
            val idx = buffer.short.toInt()
            val nameBytes = ByteArray(24)
            buffer.get(nameBytes)
            val angleBytes = ByteArray(8)
            buffer.get(angleBytes)
            satellites.add(
                Satellite(
                    index = idx,
                    name = decodeCleanString(nameBytes),
                    angle = decodeCleanString(angleBytes)
                )
            )
        }

        val transponders = mutableListOf<Transponder>()
        for (i in 0 until tpCount) {
            val idx = buffer.short.toInt()
            val satIdx = buffer.short.toInt()
            val freq = buffer.int
            val sr = buffer.int
            val pol = if (buffer.get().toInt() == 1) Polarity.V else Polarity.H
            transponders.add(
                Transponder(
                    index = idx,
                    satelliteIndex = satIdx,
                    frequency = freq,
                    symbolRate = sr,
                    polarity = pol
                )
            )
        }

        val services = mutableListOf<ChannelService>()
        for (i in 0 until chCount) {
            val idx = buffer.short.toInt()
            val lcn = buffer.short.toInt()
            val satIdx = buffer.short.toInt()
            val tpIdx = buffer.short.toInt()
            val sid = buffer.short.toInt()
            val flags = buffer.get().toInt()
            val nameBytes = ByteArray(32)
            buffer.get(nameBytes)
            services.add(
                ChannelService(
                    index = idx,
                    lcn = lcn,
                    name = decodeCleanString(nameBytes),
                    satelliteIndex = satIdx,
                    transponderIndex = tpIdx,
                    serviceId = sid,
                    serviceType = if ((flags and 0x01) != 0) ServiceType.RADIO else ServiceType.TV,
                    isHd = (flags and 0x02) != 0,
                    isScrambled = (flags and 0x04) != 0,
                    isFavorite = (flags and 0x08) != 0,
                    isLocked = (flags and 0x10) != 0,
                    isHidden = (flags and 0x20) != 0
                )
            )
        }

        return ReceiverDatabase(
            fileName = fileName,
            formatTag = "SatPro Binary v$version",
            rawHeader = bytes.copyOfRange(0, 12),
            satellites = satellites,
            transponders = transponders,
            services = services,
            originalBytes = bytes
        )
    }

    private fun parseRawReceiverDump(fileName: String, bytes: ByteArray): ReceiverDatabase {
        // استخراج أسماء القنوات القابلة للقراءة من ملف التفريغ الثنائي
        val extractedNames = mutableListOf<String>()
        val current = ByteArrayOutputStream()

        for (b in bytes) {
            val unsigned = b.toInt() and 0xFF
            val isPrintableAscii = unsigned in 0x20..0x7E
            val isArabicWin1256 = unsigned in 0xC1..0xFA
            if (isPrintableAscii || isArabicWin1256) {
                current.write(unsigned)
            } else {
                if (current.size() in 4..28) {
                    val candidate = decodeCleanString(current.toByteArray())
                    if (candidate.any { it.isLetter() } && candidate !in extractedNames) {
                        extractedNames.add(candidate)
                    }
                }
                current.reset()
                if (extractedNames.size >= 400) break
            }
        }

        val defaultSat = Satellite(index = 0, name = "Nilesat 7.0W", angle = "7.0W")
        val defaultTp = Transponder(
            index = 0,
            satelliteIndex = 0,
            frequency = 11747,
            symbolRate = 27500,
            polarity = Polarity.V
        )

        val services = extractedNames.mapIndexed { idx, name ->
            ChannelService(
                index = idx,
                lcn = idx + 1,
                name = name,
                satelliteIndex = 0,
                transponderIndex = 0,
                serviceId = 100 + idx,
                serviceType = if (name.contains("FM", true) || name.contains("Radio", true)) {
                    ServiceType.RADIO
                } else {
                    ServiceType.TV
                },
                isHd = name.contains("HD", true)
            )
        }

        if (services.isEmpty()) {
            throw IllegalArgumentException("تعذر التعرف على بنية القنوات داخل ملف الـ BIN المحدد.")
        }

        return ReceiverDatabase(
            fileName = fileName,
            formatTag = "Receiver Raw BIN (${bytes.size / 1024} KB)",
            rawHeader = bytes.copyOfRange(0, minOf(16, bytes.size)),
            satellites = listOf(defaultSat),
            transponders = listOf(defaultTp),
            services = services,
            originalBytes = bytes
        )
    }

    fun export(db: ReceiverDatabase): ByteArray {
        val out = ByteArrayOutputStream()
        val header = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).apply {
            put(SATPRO_MAGIC)
            putShort(1)
            putShort(db.satellites.size.toShort())
            putShort(db.transponders.size.toShort())
            putShort(db.services.size.toShort())
        }
        out.write(header.array())

        db.satellites.forEach { sat ->
            val buf = ByteBuffer.allocate(34).order(ByteOrder.LITTLE_ENDIAN)
            buf.putShort(sat.index.toShort())
            buf.put(encodeFixedString(sat.name, 24))
            buf.put(encodeFixedString(sat.angle, 8))
            out.write(buf.array())
        }

        db.transponders.forEach { tp ->
            val buf = ByteBuffer.allocate(13).order(ByteOrder.LITTLE_ENDIAN)
            buf.putShort(tp.index.toShort())
            buf.putShort(tp.satelliteIndex.toShort())
            buf.putInt(tp.frequency)
            buf.putInt(tp.symbolRate)
            buf.put(if (tp.polarity == Polarity.V) 1.toByte() else 0.toByte())
            out.write(buf.array())
        }

        db.services.forEachIndexed { orderIdx, ch ->
            val buf = ByteBuffer.allocate(43).order(ByteOrder.LITTLE_ENDIAN)
            buf.putShort(ch.index.toShort())
            buf.putShort((orderIdx + 1).toShort())
            buf.putShort(ch.satelliteIndex.toShort())
            buf.putShort(ch.transponderIndex.toShort())
            buf.putShort(ch.serviceId.toShort())
            var flags = 0
            if (ch.serviceType == ServiceType.RADIO) flags = flags or 0x01
            if (ch.isHd) flags = flags or 0x02
            if (ch.isScrambled) flags = flags or 0x04
            if (ch.isFavorite) flags = flags or 0x08
            if (ch.isLocked) flags = flags or 0x10
            if (ch.isHidden) flags = flags or 0x20
            buf.put(flags.toByte())
            buf.put(encodeFixedString(ch.name, 32))
            out.write(buf.array())
        }

        val payload = out.toByteArray()
        val crc = CRC32().apply { update(payload) }.value
        val footer = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(crc.toInt())
        out.write(footer.array())
        return out.toByteArray()
    }

    private fun decodeCleanString(raw: ByteArray): String {
        val zeroIdx = raw.indexOf(0)
        val trimmed = if (zeroIdx >= 0) raw.copyOfRange(0, zeroIdx) else raw
        val utf8 = trimmed.toString(Charsets.UTF_8).trim()
        return if (utf8.contains('�')) trimmed.toString(ARABIC_CHARSET).trim() else utf8
    }

    private fun encodeFixedString(text: String, size: Int): ByteArray {
        val encoded = text.toByteArray(Charsets.UTF_8)
        return ByteArray(size).apply {
            System.arraycopy(encoded, 0, this, 0, minOf(encoded.size, size - 1))
        }
    }
}
