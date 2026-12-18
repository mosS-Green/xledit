package com.xledit.app.data.google

import java.net.URI

data class ParsedGoogleSheetLink(
    val fileId: String,
    val canonicalUrl: String,
    val gid: String? = null
)

object SheetsLinkParser {
    private val idPathRegex = Regex("/spreadsheets/(?:u/\\d+/)?d/([a-zA-Z0-9_-]+)")
    private val bareIdRegex = Regex("^[a-zA-Z0-9_-]{20,}$")
    private val gidRegex = Regex("[?#&]gid=(\\d+)")

    fun parse(input: String): ParsedGoogleSheetLink? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null

        if (bareIdRegex.matches(trimmed)) {
            return ParsedGoogleSheetLink(
                fileId = trimmed,
                canonicalUrl = "https://docs.google.com/spreadsheets/d/$trimmed/edit"
            )
        }

        val normalized = if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            "https://$trimmed"
        } else {
            trimmed
        }

        val uri = runCatching { URI(normalized) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (host != "docs.google.com" && host != "sheets.google.com" && !host.endsWith(".docs.google.com")) {
            return null
        }

        val path = uri.rawPath.orEmpty()
        val match = idPathRegex.find(path) ?: return null
        val fileId = match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
        val gid = gidRegex.find(normalized)?.groupValues?.getOrNull(1)

        return ParsedGoogleSheetLink(
            fileId = fileId,
            canonicalUrl = "https://docs.google.com/spreadsheets/d/$fileId/edit" +
                (if (gid != null) "?gid=$gid" else ""),
            gid = gid
        )
    }

    fun containsGoogleSheetsUrl(text: String): String? {
        val urlRegex = Regex("https?://docs\\.google\\.com/spreadsheets/\\S+")
        return urlRegex.find(text)?.value
    }
}
