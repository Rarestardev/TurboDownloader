package com.rarestardev.turbodownloader.utils

import android.webkit.MimeTypeMap
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Chooses the name of a downloaded file when the caller did not give one (since 1.9.0).
 *
 * Before 1.9.0 `startDownload(url)` saved the file as `file_<time>.<ext>`, whatever the server or
 * the URL said. The order now is:
 * 1. the `filename*` (RFC 5987, UTF-8 / ISO-8859-1, percent-decoded) or `filename` parameter of the
 *    `Content-Disposition` header of the HEAD response;
 * 2. the last non-empty path segment of the URL, percent-decoded, without query and fragment
 *    (the URL after redirects wins when the original one has no extension);
 * 3. `file_<time>` when nothing usable is left.
 *
 * Whatever the source, the name is cleaned: any directory part is dropped, the characters
 * `\ / : * ? " < > |` and control characters become `_`, leading/trailing spaces and dots are
 * removed, and the length is limited to [MAX_NAME_LENGTH] (the extension is kept). When the name
 * has no extension, one is added from the `Content-Type` header (`video/mp4` becomes `.mp4`);
 * `application/octet-stream` and unknown types add nothing.
 *
 * A name that already exists in the destination folder is not handled here: it is resolved when
 * the file is published, exactly as for a name given by the caller (MediaStore picks
 * `name (1).ext` on Android 10+).
 *
 * Pure Kotlin except for the default MIME lookup, which the tests replace.
 */
internal object FileNameResolver {

    /** Longest name produced, in UTF-16 characters, including the extension. */
    const val MAX_NAME_LENGTH = 200

    private val UNSAFE_CHARS = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")
    private val PERCENT_ESCAPE = Regex("%[0-9A-Fa-f]{2}")
    private val GENERIC_TYPES = setOf(
        "application/octet-stream",
        "binary/octet-stream",
        "application/force-download",
        "application/x-download",
        "application/download",
        "application/unknown"
    )

    /**
     * @param url the URL that was requested.
     * @param finalUrl the URL after redirects, or null when it is the same.
     * @param contentDisposition `Content-Disposition` header of the HEAD response, or null.
     * @param contentType `Content-Type` header of the HEAD response, or null.
     * @param nowMillis used only for the `file_<time>` fallback.
     * @param extensionForMime maps a MIME type to an extension without the dot, or null.
     * @return a safe, non-empty file name.
     */
    fun resolve(
        url: String,
        finalUrl: String? = null,
        contentDisposition: String? = null,
        contentType: String? = null,
        nowMillis: Long = System.currentTimeMillis(),
        extensionForMime: (String) -> String? = ::systemExtensionForMime
    ): String {
        val base = fromContentDisposition(contentDisposition)
            ?: fromUrls(url, finalUrl)
            ?: "file_$nowMillis"
        return withExtension(base, contentType, extensionForMime)
    }

    /** Name from the `filename*` / `filename` parameter of a `Content-Disposition` value, cleaned; null when none. */
    fun fromContentDisposition(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val params = parseParameters(header)
        val extended = params["filename*"]?.let(::decodeExtValue)
        val plain = params["filename"]?.let(::decodePlainValue)
        return listOf(extended, plain).firstNotNullOfOrNull { it?.let(::clean) }
    }

    /** Name from the last non-empty path segment of [url] (percent-decoded), cleaned; null when none. */
    fun fromUrl(url: String): String? {
        val withoutQuery = url.trim().substringBefore('#').substringBefore('?')
        val afterScheme = withoutQuery.substringAfter("://", withoutQuery)
        // Drop the authority, so a host-only URL has no segment.
        val path = if (withoutQuery.contains("://")) afterScheme.substringAfter('/', "") else afterScheme
        val segment = path.split('/').lastOrNull { it.isNotBlank() } ?: return null
        return clean(percentDecode(segment) ?: segment)
    }

    /**
     * Adds an extension taken from [contentType] when [name] has none. A name such as `.bashrc` or
     * `archive.` counts as having none.
     */
    fun withExtension(
        name: String,
        contentType: String?,
        extensionForMime: (String) -> String? = ::systemExtensionForMime
    ): String {
        if (hasExtension(name)) return name
        val mime = contentType?.substringBefore(';')?.trim()?.lowercase()
            ?.takeIf { it.contains('/') && it !in GENERIC_TYPES } ?: return name
        val ext = extensionForMime(mime)?.trim()?.trimStart('.')
            ?.takeIf { it.isNotEmpty() && it.length <= 10 && it.none { c -> c.isWhitespace() } }
            ?: return name
        return limitLength(name.trimEnd('.'), ".$ext")
    }

    // ---------------------------------------------------------------- internals

    private fun fromUrls(url: String, finalUrl: String?): String? {
        val original = fromUrl(url)
        if (original != null && hasExtension(original)) return original
        val redirected = finalUrl?.takeIf { it != url }?.let(::fromUrl)
        return if (redirected != null && hasExtension(redirected)) redirected else original ?: redirected
    }

    private fun hasExtension(name: String): Boolean {
        val dot = name.lastIndexOf('.')
        return dot > 0 && dot < name.length - 1
    }

    /** Drops any directory part, replaces unsafe characters, trims, limits the length. */
    internal fun clean(raw: String): String? {
        val leaf = raw.substringAfterLast('/').substringAfterLast('\\')
        val name = leaf.replace(UNSAFE_CHARS, "_").trim().trim('.', ' ')
        // A name made only of replacement characters carries no information.
        if (name.isEmpty() || name.all { it == '_' }) return null
        return limitLength(name, "").ifEmpty { null }
    }

    /**
     * Returns [name] + [suffix] cut to [MAX_NAME_LENGTH]; the stem is shortened, the extension
     * (the [suffix], or else the existing one) is kept.
     */
    private fun limitLength(name: String, suffix: String): String {
        if (name.length + suffix.length <= MAX_NAME_LENGTH) return name + suffix
        val dot = name.lastIndexOf('.')
        val ext = (if (suffix.isNotEmpty()) suffix else if (dot > 0) name.substring(dot) else "")
            .take(MAX_NAME_LENGTH / 2)
        val stem = if (suffix.isNotEmpty() || dot <= 0) name else name.substring(0, dot)
        var cut = (MAX_NAME_LENGTH - ext.length).coerceAtLeast(1)
        if (cut < stem.length && Character.isHighSurrogate(stem[cut - 1])) cut--
        return stem.take(cut).trimEnd('.', ' ').ifEmpty { "_" } + ext
    }

    /** Parameters of a header value after the first `;`. Keys are lower-cased; the first one wins. */
    private fun parseParameters(header: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        val n = header.length
        var i = header.indexOf(';')
        while (i in 0 until n) {
            i++ // skip ';'
            while (i < n && header[i].isWhitespace()) i++
            val keyStart = i
            while (i < n && header[i] != '=' && header[i] != ';') i++
            if (i >= n || header[i] == ';') continue // a parameter without a value
            val key = header.substring(keyStart, i).trim().lowercase()
            i++ // skip '='
            while (i < n && header[i].isWhitespace()) i++
            val value = StringBuilder()
            if (i < n && header[i] == '"') {
                i++
                while (i < n && header[i] != '"') {
                    if (header[i] == '\\' && i + 1 < n) i++
                    value.append(header[i])
                    i++
                }
                i++ // closing quote
                while (i < n && header[i] != ';') i++
            } else {
                val end = header.indexOf(';', i).let { if (it < 0) n else it }
                value.append(header.substring(i, end).trim())
                i = end
            }
            if (key.isNotEmpty() && key !in result) result[key] = value.toString()
        }
        return result
    }

    /** RFC 5987 `charset'language'percent-encoded`; null when malformed or the charset is unknown. */
    private fun decodeExtValue(value: String): String? {
        val first = value.indexOf('\'')
        val second = if (first >= 0) value.indexOf('\'', first + 1) else -1
        if (first < 0 || second < 0) return null
        val charset = try {
            Charset.forName(value.substring(0, first).trim().ifEmpty { "UTF-8" })
        } catch (_: Exception) {
            return null
        }
        return percentDecode(value.substring(second + 1), charset)
    }

    /**
     * Value of a plain `filename` parameter. Some servers percent-encode it although the RFC does
     * not; that is decoded only when the result is valid UTF-8.
     */
    private fun decodePlainValue(value: String): String =
        if (PERCENT_ESCAPE.containsMatchIn(value)) percentDecode(value) ?: value else value

    /**
     * Decodes `%XX` escapes as bytes of [charset]; other characters are kept. Returns null when
     * the result is not valid in [charset]. `+` stays a plus (only query strings use it as a space).
     */
    internal fun percentDecode(text: String, charset: Charset = Charsets.UTF_8): String? {
        if (!text.contains('%')) return text
        val out = ByteArrayOutputStream(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '%' && i + 2 < text.length && isHex(text[i + 1]) && isHex(text[i + 2])) {
                out.write(text.substring(i + 1, i + 3).toInt(16))
                i += 3
            } else {
                val cp = text.codePointAt(i)
                out.write(String(Character.toChars(cp)).toByteArray(charset))
                i += Character.charCount(cp)
            }
        }
        return try {
            charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(out.toByteArray()))
                .toString()
        } catch (_: CharacterCodingException) {
            null
        }
    }

    private fun isHex(c: Char) = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'

    private fun systemExtensionForMime(mime: String): String? =
        MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
}
