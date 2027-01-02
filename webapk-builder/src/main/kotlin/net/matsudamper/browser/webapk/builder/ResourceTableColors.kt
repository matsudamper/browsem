package net.matsudamper.browser.webapk.builder

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** コンパイル済みのリソース表（resources.arsc）に入っている色を書き換える */
internal object ResourceTableColors {
    /** @param replacements 他に現れない色をキーにする。1 か所に決まらないと失敗させる */
    fun replace(table: ByteArray, replacements: Map<Int, Int>): ByteArray {
        val buffer = ByteBuffer.wrap(table.copyOf()).order(ByteOrder.LITTLE_ENDIAN)
        replacements
            .map { (from, to) -> findOffset(buffer, from) to to }
            .forEach { (offset, color) -> buffer.putInt(offset, color) }
        return buffer.array()
    }

    private fun findOffset(buffer: ByteBuffer, color: Int): Int {
        // リソースの値は 4 バイト境界に置かれる
        val offsets = (0..buffer.capacity() - Int.SIZE_BYTES step Int.SIZE_BYTES).filter { buffer.getInt(it) == color }
        require(offsets.size == 1) { "置き換え対象の色が 1 か所に決まりません: ${offsets.size}" }
        return offsets.single()
    }
}
