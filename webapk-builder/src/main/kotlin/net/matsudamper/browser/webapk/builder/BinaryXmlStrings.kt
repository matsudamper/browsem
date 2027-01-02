package net.matsudamper.browser.webapk.builder

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * コンパイル済みの Android バイナリ XML の文字列プールを書き換える。
 * 要素や属性は文字列を番号で参照するため、順番を保てばプール以外は元のまま使える。
 */
internal object BinaryXmlStrings {
    private const val CHUNK_TYPE_STRING_POOL = 0x0001
    private const val CHUNK_TYPE_XML = 0x0003
    private const val XML_HEADER_SIZE = 8
    private const val STRING_POOL_HEADER_SIZE = 28
    private const val FLAG_UTF8 = 1 shl 8
    private const val UTF16_LONG_LENGTH_FLAG = 0x8000
    private const val UTF8_LONG_LENGTH_FLAG = 0x80

    fun read(xml: ByteArray): List<String> = parse(xml).strings

    /** @param replacements 置き換え前の文字列全体をキーにする。見つからないキーがあると失敗させる */
    fun replace(xml: ByteArray, replacements: Map<String, String>): ByteArray {
        val document = parse(xml)
        val missing = replacements.keys - document.strings.toSet()
        require(missing.isEmpty()) { "置き換え対象の文字列がありません: $missing" }

        val pool = encodeUtf16Pool(document.strings.map { replacements[it] ?: it })
        val remaining = xml.copyOfRange(document.poolEnd, xml.size)
        val size = XML_HEADER_SIZE + pool.size + remaining.size
        return littleEndianBuffer(size)
            .putShort(CHUNK_TYPE_XML.toShort())
            .putShort(XML_HEADER_SIZE.toShort())
            .putInt(size)
            .put(pool)
            .put(remaining)
            .array()
    }

    private fun parse(xml: ByteArray): Document {
        val buffer = ByteBuffer.wrap(xml).order(ByteOrder.LITTLE_ENDIAN)
        require(buffer.unsignedShort(0) == CHUNK_TYPE_XML) { "バイナリ XML ではありません" }
        val poolStart = buffer.unsignedShort(2)
        require(buffer.unsignedShort(poolStart) == CHUNK_TYPE_STRING_POOL) { "文字列プールがありません" }

        val headerSize = buffer.unsignedShort(poolStart + 2)
        val poolSize = buffer.getInt(poolStart + 4)
        val stringCount = buffer.getInt(poolStart + 8)
        val styleCount = buffer.getInt(poolStart + 12)
        require(styleCount == 0) { "スタイル付きの文字列プールには対応していません" }
        val isUtf8 = buffer.getInt(poolStart + 16) and FLAG_UTF8 != 0
        val stringsStart = poolStart + buffer.getInt(poolStart + 20)

        return Document(
            strings = List(stringCount) { index ->
                val offset = stringsStart + buffer.getInt(poolStart + headerSize + index * Int.SIZE_BYTES)
                if (isUtf8) buffer.readUtf8(offset) else buffer.readUtf16(offset)
            },
            poolEnd = poolStart + poolSize,
        )
    }

    private fun ByteBuffer.readUtf16(offset: Int): String {
        val first = unsignedShort(offset)
        val isLong = first and UTF16_LONG_LENGTH_FLAG != 0
        val length = if (isLong) {
            ((first and UTF16_LONG_LENGTH_FLAG.inv()) shl 16) or unsignedShort(offset + 2)
        } else {
            first
        }
        val start = offset + if (isLong) 4 else 2
        return String(array(), start, length * 2, Charsets.UTF_16LE)
    }

    private fun ByteBuffer.readUtf8(offset: Int): String {
        val byteLengthOffset = offset + utf8LengthSize(offset)
        val first = unsignedByte(byteLengthOffset)
        val byteLength = if (first and UTF8_LONG_LENGTH_FLAG != 0) {
            ((first and UTF8_LONG_LENGTH_FLAG.inv()) shl 8) or unsignedByte(byteLengthOffset + 1)
        } else {
            first
        }
        return String(array(), byteLengthOffset + utf8LengthSize(byteLengthOffset), byteLength, Charsets.UTF_8)
    }

    private fun ByteBuffer.utf8LengthSize(offset: Int): Int {
        return if (unsignedByte(offset) and UTF8_LONG_LENGTH_FLAG != 0) 2 else 1
    }

    private fun encodeUtf16Pool(strings: List<String>): ByteArray {
        val data = ByteArrayOutputStream()
        val offsets = strings.map { string ->
            data.size().also { data.write(encodeUtf16(string)) }
        }
        while (data.size() % Int.SIZE_BYTES != 0) data.write(0)

        val stringsStart = STRING_POOL_HEADER_SIZE + offsets.size * Int.SIZE_BYTES
        val size = stringsStart + data.size()
        return littleEndianBuffer(size)
            .putShort(CHUNK_TYPE_STRING_POOL.toShort())
            .putShort(STRING_POOL_HEADER_SIZE.toShort())
            .putInt(size)
            .putInt(strings.size)
            .putInt(0) // styleCount
            .putInt(0) // flags
            .putInt(stringsStart)
            .putInt(0) // stylesStart
            .apply { offsets.forEach { putInt(it) } }
            .put(data.toByteArray())
            .array()
    }

    private fun encodeUtf16(string: String): ByteArray {
        val isLong = string.length >= UTF16_LONG_LENGTH_FLAG
        val lengthSize = if (isLong) 4 else 2
        val buffer = littleEndianBuffer(lengthSize + string.length * 2 + 2)
        if (isLong) {
            buffer.putShort(((string.length ushr 16) or UTF16_LONG_LENGTH_FLAG).toShort())
        }
        return buffer
            .putShort(string.length.toShort())
            .put(string.toByteArray(Charsets.UTF_16LE))
            .putShort(0)
            .array()
    }

    private fun littleEndianBuffer(size: Int): ByteBuffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)

    private fun ByteBuffer.unsignedShort(offset: Int): Int = getShort(offset).toInt() and 0xFFFF

    private fun ByteBuffer.unsignedByte(offset: Int): Int = get(offset).toInt() and 0xFF

    private class Document(
        val strings: List<String>,
        val poolEnd: Int,
    )
}
