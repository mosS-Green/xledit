package com.xledit.app.core.util

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

data class ColorSwatch(val name: String, val argb: Int)

object Colors {
    val textSwatches: List<ColorSwatch> = listOf(
        ColorSwatch("Ink", 0xFF171D1A.toInt()),
        ColorSwatch("Charcoal", 0xFF404943.toInt()),
        ColorSwatch("Forest", 0xFF1E6B4F.toInt()),
        ColorSwatch("Teal", 0xFF006A6A.toInt()),
        ColorSwatch("Ocean", 0xFF155E8B.toInt()),
        ColorSwatch("Indigo", 0xFF3E4E88.toInt()),
        ColorSwatch("Plum", 0xFF6B3D78.toInt()),
        ColorSwatch("Crimson", 0xFFBA1A1A.toInt()),
        ColorSwatch("Amber", 0xFF8C5300.toInt()),
        ColorSwatch("Olive", 0xFF556224.toInt()),
        ColorSwatch("Mint", 0xFF8CD5B4.toInt()),
        ColorSwatch("Cloud", 0xFFF2F5F2.toInt())
    )

    val highlightSwatches: List<ColorSwatch> = listOf(
        ColorSwatch("Mint Wash", 0xFFDFF5EA.toInt()),
        ColorSwatch("Sage Wash", 0xFFE3EFE8.toInt()),
        ColorSwatch("Sky Wash", 0xFFDCEEFB.toInt()),
        ColorSwatch("Lavender", 0xFFEAE3FA.toInt()),
        ColorSwatch("Rose Wash", 0xFFFCE2E2.toInt()),
        ColorSwatch("Amber Wash", 0xFFFFF0CE.toInt()),
        ColorSwatch("Lemon Wash", 0xFFF9F6C9.toInt()),
        ColorSwatch("Sand", 0xFFF2EAE0.toInt()),
        ColorSwatch("Deep Pine", 0xFF174A37.toInt()),
        ColorSwatch("Deep Slate", 0xFF213A47.toInt()),
        ColorSwatch("Deep Amber", 0xFF4D3800.toInt()),
        ColorSwatch("Deep Berry", 0xFF5A232C.toInt())
    )

    /** Parses `#RRGGBB` or `#AARRGGBB` (with or without leading `#`). Returns ARGB Int or null. */
    fun parseHexColor(raw: String): Int? {
        val cleaned = raw.trim().removePrefix("#")
        if (cleaned.length != 6 && cleaned.length != 8) return null
        val value = cleaned.toLongOrNull(16) ?: return null
        return if (cleaned.length == 6) {
            (0xFF000000L or value).toInt()
        } else {
            value.toInt()
        }
    }

    fun formatHexRgb(argb: Int): String =
        String.format("#%06X", argb and 0xFFFFFF)

    /** Computes WCAG 2.1 contrast ratio between two opaque ARGB colors. */
    fun contrastRatio(fgArgb: Int, bgArgb: Int): Double {
        val l1 = relativeLuminance(fgArgb)
        val l2 = relativeLuminance(bgArgb)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun relativeLuminance(argb: Int): Double {
        val r = linearize(((argb ushr 16) and 0xFF) / 255.0)
        val g = linearize(((argb ushr 8) and 0xFF) / 255.0)
        val b = linearize((argb and 0xFF) / 255.0)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun linearize(c: Double): Double =
        if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
}
