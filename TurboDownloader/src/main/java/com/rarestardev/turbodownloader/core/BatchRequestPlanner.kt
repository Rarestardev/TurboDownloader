package com.rarestardev.turbodownloader.core

import com.rarestardev.turbodownloader.model.BatchDownloadItem
import com.rarestardev.turbodownloader.model.BatchRejectReason
import com.rarestardev.turbodownloader.utils.DestinationSubfolder
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Pure validation step of a batch (since 1.7.0): no Android, network or database access.
 *
 * - Trims every URL; a blank one is [BatchRejectReason.BLANK_URL].
 * - Accepts only absolute `http`/`https` URLs with a host ([BatchRejectReason.INVALID_URL]).
 * - Keeps the first copy of a URL and rejects later copies ([BatchRejectReason.DUPLICATE_URL]).
 *   URLs are compared in canonical form, so `HTTPS://Host/a` equals `https://host/a`.
 * - Picks a file name: the caller's name, else the decoded last path segment when it has an
 *   extension, else [fallbackName]. Unsafe characters are replaced with `_`, and names that
 *   repeat inside the batch (ignoring case) get `_2`, `_3`, … before the extension so two
 *   episodes can never write to the same file. Since 1.8.0 names are unique per destination
 *   folder: the same name in two different subfolders is kept as is.
 * - Cleans [BatchDownloadItem.destinationSubfolder] with [DestinationSubfolder] (since 1.8.0).
 *
 * The output has one entry per input item, in input order.
 */
internal object BatchRequestPlanner {

    sealed class Planned {
        abstract val index: Int
        abstract val url: String

        data class Valid(
            override val index: Int,
            override val url: String,
            val fileName: String,
            /** Cleaned subfolder inside `Download`, or null for the `Download` root. */
            val destinationSubfolder: String? = null,
            /** Why the requested subfolder was changed or rejected, for the log. */
            val subfolderNote: String? = null
        ) : Planned()

        data class Invalid(
            override val index: Int,
            override val url: String,
            val reason: BatchRejectReason
        ) : Planned()
    }

    private val UNSAFE_NAME_CHARS = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

    /**
     * @param fallbackName builds a name for item `index` when neither the caller nor the URL
     * gives one; it receives the URL extension without the dot (may be empty).
     */
    fun plan(
        items: List<BatchDownloadItem>,
        fallbackName: (index: Int, extension: String) -> String
    ): List<Planned> {
        val seenUrls = HashSet<String>()
        val usedNames = HashSet<String>()
        return items.mapIndexed { index, item ->
            val url = item.url.trim()
            if (url.isEmpty()) {
                return@mapIndexed Planned.Invalid(index, url, BatchRejectReason.BLANK_URL)
            }
            val parsed = url.toHttpUrlOrNull()
                ?: return@mapIndexed Planned.Invalid(index, url, BatchRejectReason.INVALID_URL)
            if (!seenUrls.add(parsed.toString())) {
                return@mapIndexed Planned.Invalid(index, url, BatchRejectReason.DUPLICATE_URL)
            }
            val base = item.fileName?.trim()?.takeIf { it.isNotEmpty() }?.let(::sanitize)
                ?: nameFromUrl(parsed)
                ?: fallbackName(index, extensionOf(parsed))
            val folder = DestinationSubfolder.normalize(item.destinationSubfolder)
            Planned.Valid(
                index,
                url,
                uniqueName(base, folder.value, usedNames),
                folder.value,
                folder.note
            )
        }
    }

    /** Decoded last non-empty path segment, only when it looks like a file (has an extension). */
    internal fun nameFromUrl(url: HttpUrl): String? {
        val segment = url.pathSegments.lastOrNull { it.isNotBlank() } ?: return null
        val clean = sanitize(segment.trim())
        val dot = clean.lastIndexOf('.')
        return clean.takeIf { dot > 0 && dot < clean.length - 1 }
    }

    /** Extension of the last path segment without the dot, or "" when there is none. */
    internal fun extensionOf(url: HttpUrl): String {
        val segment = url.pathSegments.lastOrNull { it.isNotBlank() } ?: return ""
        val dot = segment.lastIndexOf('.')
        return if (dot > 0 && dot < segment.length - 1) sanitize(segment.substring(dot + 1)) else ""
    }

    internal fun sanitize(name: String): String =
        name.replace(UNSAFE_NAME_CHARS, "_").ifBlank { "_" }

    /** Names are compared per folder ([folder] null = the `Download` root), ignoring case. */
    private fun uniqueName(base: String, folder: String?, used: MutableSet<String>): String {
        val prefix = (folder?.lowercase() ?: "") + "/"
        if (used.add(prefix + base.lowercase())) return base
        val dot = base.lastIndexOf('.')
        val stem = if (dot > 0) base.substring(0, dot) else base
        val ext = if (dot > 0) base.substring(dot) else ""
        var n = 2
        while (true) {
            val candidate = "${stem}_$n$ext"
            if (used.add(prefix + candidate.lowercase())) return candidate
            n++
        }
    }
}
