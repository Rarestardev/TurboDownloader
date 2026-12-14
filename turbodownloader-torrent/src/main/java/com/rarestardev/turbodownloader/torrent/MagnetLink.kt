package com.rarestardev.turbodownloader.torrent

import java.net.URLDecoder
import java.util.Locale

/**
 * The parts of a magnet link that TurboTorrent uses, parsed by [parse]. Pure Kotlin, so it also
 * works in JVM unit tests and from Java (`MagnetLink.parse(uri)`).
 *
 * @property infoHash lowercase hex info-hash; the same value [TurboTorrent.addMagnet] returns as
 * the torrent id. For a BitTorrent v2-only link (`urn:btmh:`) it is the first 20 bytes of the
 * SHA-256 hash, as libtorrent reports it.
 * @property displayName the `dn` parameter, or null.
 * @property trackers the `tr` parameters, in order.
 */
data class MagnetLink(
    val infoHash: String,
    val displayName: String?,
    val trackers: List<String>
) {
    /** Parsing helpers. */
    companion object {
        private val HEX40 = Regex("^[0-9a-fA-F]{40}$")
        private val BASE32_32 = Regex("^[A-Za-z2-7]{32}$")
        private val BTMH = Regex("^1220([0-9a-fA-F]{64})$")

        /**
         * Parses [uri] (`magnet:?xt=urn:btih:...`). Returns null when it is not a magnet link or
         * has no valid `xt` info-hash (40 hex or 32 base32 characters for `btih`, a SHA-256
         * multihash for `btmh`).
         */
        @JvmStatic
        fun parse(uri: String): MagnetLink? {
            val trimmed = uri.trim()
            if (!trimmed.startsWith("magnet:?", ignoreCase = true)) return null
            var v1: String? = null
            var v2: String? = null
            var name: String? = null
            val trackers = ArrayList<String>()
            trimmed.substring("magnet:?".length).split('&').forEach { part ->
                val eq = part.indexOf('=')
                if (eq <= 0) return@forEach
                val key = part.substring(0, eq).lowercase(Locale.ROOT)
                val value = decode(part.substring(eq + 1)) ?: return@forEach
                when {
                    key == "xt" || key.startsWith("xt.") -> {
                        when {
                            value.startsWith("urn:btih:", ignoreCase = true) ->
                                v1 = v1 ?: btihToHex(value.substring("urn:btih:".length))
                            value.startsWith("urn:btmh:", ignoreCase = true) ->
                                v2 = v2 ?: BTMH.find(value.substring("urn:btmh:".length))
                                    ?.groupValues?.get(1)?.substring(0, 40)?.lowercase(Locale.ROOT)
                        }
                    }
                    key == "dn" -> if (name == null && value.isNotBlank()) name = value
                    key == "tr" || key.startsWith("tr.") -> if (value.isNotBlank()) trackers += value
                }
            }
            val hash = v1 ?: v2 ?: return null
            return MagnetLink(hash, name, trackers)
        }

        /** True when [parse] accepts [uri]. */
        @JvmStatic
        fun isValid(uri: String): Boolean = parse(uri) != null

        private fun decode(value: String): String? =
            try {
                URLDecoder.decode(value, "UTF-8")
            } catch (_: IllegalArgumentException) {
                null
            }

        private fun btihToHex(raw: String): String? {
            val value = raw.trim()
            return when {
                HEX40.matches(value) -> value.lowercase(Locale.ROOT)
                BASE32_32.matches(value) -> base32ToHex(value.uppercase(Locale.ROOT))
                else -> null
            }
        }

        private fun base32ToHex(value: String): String {
            val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
            val out = StringBuilder(40)
            var buffer = 0L
            var bits = 0
            for (c in value) {
                buffer = (buffer shl 5) or alphabet.indexOf(c).toLong()
                bits += 5
                while (bits >= 8) {
                    bits -= 8
                    val byte = ((buffer shr bits) and 0xFF).toInt()
                    out.append(String.format(Locale.ROOT, "%02x", byte))
                }
            }
            return out.toString()
        }
    }
}
