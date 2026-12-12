package com.apple.android.music

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** No lossy UTF-8 replacement; BOM/explicit encoding wins. GB18030 is only a
 * legacy Chinese-provider fallback, never a re-encoding of valid Unicode. */
internal object LyricByteDecoder {
    private fun strict(data: ByteArray, charset: Charset): String? = try {
        charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(data)).toString().removePrefix("\uFEFF")
            .takeUnless { it.contains('\u0000') || it.contains('\uFFFD') }
    } catch (_: java.nio.charset.CharacterCodingException) { null }

    fun decode(data: ByteArray, legacyChinese: Boolean = true): String {
        if (data.isEmpty()) return ""
        val first = data[0].toInt() and 255
        val second = data.getOrNull(1)?.toInt()?.and(255)
        val bom = when {
            first == 255 && second == 254 -> Charsets.UTF_16LE
            first == 254 && second == 255 -> Charsets.UTF_16BE
            else -> null
        }
        if (bom != null) return strict(data, bom).orEmpty()
        if (data.size >= 4 && data.size % 2 == 0) {
            if (data[0] == '['.code.toByte() && data[1] == 0.toByte())
                return strict(data, Charsets.UTF_16LE).orEmpty()
            if (data[0] == 0.toByte() && data[1] == '['.code.toByte())
                return strict(data, Charsets.UTF_16BE).orEmpty()
        }
        return strict(data, Charsets.UTF_8)
            ?: if (legacyChinese) strict(data, Charset.forName("GB18030")).orEmpty() else ""
    }
}
