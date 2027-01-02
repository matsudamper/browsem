package net.matsudamper.browser.feature.webapk

import java.nio.ByteBuffer
import java.security.MessageDigest

internal fun calculateContentHash(vararg contents: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256")
    contents.forEach { content ->
        // 区切りが違うだけの内容を区別できるよう、長さも含める
        digest.update(ByteBuffer.allocate(Int.SIZE_BYTES).putInt(content.size).array())
        digest.update(content)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
