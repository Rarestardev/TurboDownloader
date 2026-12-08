package com.rarestardev.turbodownloader.utils

/**
 * Cleans the optional destination subfolder of a download (since 1.8.0). Pure Kotlin, no
 * Android calls, so it is unit tested on the JVM.
 *
 * The value is always relative to the public `Download` folder:
 * - `null`, empty or blank means the `Download` root (the behavior before 1.8.0).
 * - `\` is treated like `/`; every segment is trimmed; empty and `.` segments are dropped,
 *   so `" روناک فیلم // Silo/ "` becomes `روناک فیلم/Silo`.
 * - Characters that are not allowed in a folder name (`: * ? " < > |` and control
 *   characters) are replaced with `_`. Letters of any script are kept, so Persian names such
 *   as `روناک فیلم` (including the zero-width non-joiner) stay unchanged.
 * - A segment longer than [MAX_SEGMENT_BYTES] UTF-8 bytes is shortened on a character boundary.
 * - **Rejected** (the file goes to the `Download` root and [Normalized.note] says why): absolute
 *   paths (`/sdcard/...`, `\\server\...`, `C:\...`), URLs (`file://...`) and any `..` segment.
 */
internal object DestinationSubfolder {

    /** Longest folder name most Android file systems accept, in UTF-8 bytes. */
    const val MAX_SEGMENT_BYTES = 255

    private val UNSAFE_SEGMENT_CHARS = Regex("[:*?\"<>|\\p{Cntrl}]")
    /** `C:`, `C:\...` or `C:/...` (a folder named `a:b` is only cleaned to `a_b`). */
    private val DRIVE_LETTER = Regex("^[A-Za-z]:(/|$)")
    private val URL_SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]*://")

    /**
     * @property value the cleaned path such as `روناک فیلم/Silo`, or null for the `Download` root.
     * @property note why the input was changed or rejected, for the log; null when it was used
     * as given (or was null / blank).
     */
    data class Normalized(val value: String?, val note: String?)

    fun normalize(raw: String?): Normalized {
        if (raw.isNullOrBlank()) return Normalized(null, null)
        val unified = raw.replace('\\', '/').trim()

        if (unified.startsWith("/") || DRIVE_LETTER.containsMatchIn(unified) ||
            URL_SCHEME.containsMatchIn(unified)
        ) {
            return Normalized(null, "absolute path \"$raw\" is not allowed")
        }

        val segments = unified.split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." }

        if (segments.any { it == ".." }) {
            return Normalized(null, "\"..\" is not allowed in \"$raw\"")
        }

        val cleaned = segments
            .map { truncateUtf8(it.replace(UNSAFE_SEGMENT_CHARS, "_"), MAX_SEGMENT_BYTES).trim() }
            .filter { it.isNotEmpty() && it != "." && it != ".." }

        if (cleaned.isEmpty()) {
            return Normalized(null, "\"$raw\" has no usable folder name")
        }

        val value = cleaned.joinToString("/")
        val expected = raw.replace('\\', '/').trim().split('/').map { it.trim() }
            .filter { it.isNotEmpty() }.joinToString("/")
        val note = if (value != expected) "\"$raw\" was cleaned to \"$value\"" else null
        return Normalized(value, note)
    }

    /** Value to store for [raw]: the cleaned path, or null for the `Download` root. */
    fun valueOf(raw: String?): String? = normalize(raw).value

    private fun truncateUtf8(segment: String, maxBytes: Int): String {
        if (segment.toByteArray(Charsets.UTF_8).size <= maxBytes) return segment
        val out = StringBuilder()
        var bytes = 0
        var i = 0
        while (i < segment.length) {
            val cp = segment.codePointAt(i)
            val chars = Character.charCount(cp)
            val size = String(Character.toChars(cp)).toByteArray(Charsets.UTF_8).size
            if (bytes + size > maxBytes) break
            out.append(segment, i, i + chars)
            bytes += size
            i += chars
        }
        return out.toString()
    }
}
