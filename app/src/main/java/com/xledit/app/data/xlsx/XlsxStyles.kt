package com.xledit.app.data.xlsx

import android.util.Xml
import org.xmlpull.v1.XmlPullParser

object DateDetector {
    private val builtInDateIds = setOf(
        14, 15, 16, 17, 18, 19, 20, 21, 22,
        27, 28, 29, 30, 31, 32, 33, 34, 35, 36,
        45, 46, 47,
        50, 51, 52, 53, 54, 55, 56, 57, 58
    )

    fun isDateNumFmt(numFmtId: Int, formatCode: String?): Boolean {
        if (numFmtId in builtInDateIds) return true
        if (formatCode.isNullOrBlank()) return false
        return isDateFormatCode(formatCode)
    }

    /** Checks whether an Excel custom formatCode contains date/time tokens outside quotes and brackets. */
    fun isDateFormatCode(formatCode: String): Boolean {
        var inQuotes = false
        var inBrackets = false
        var escaped = false
        for (ch in formatCode) {
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\') {
                escaped = true
                continue
            }
            if (ch == '"') {
                inQuotes = !inQuotes
                continue
            }
            if (inQuotes) continue
            if (ch == '[') {
                inBrackets = true
                continue
            }
            if (ch == ']') {
                inBrackets = false
                continue
            }
            if (inBrackets) continue
            val lower = ch.lowercaseChar()
            if (lower == 'd' || lower == 'm' || lower == 'y' || lower == 'h' || lower == 's') {
                return true
            }
        }
        return false
    }
}

data class XlsxStylesInfo(
    val styleIsDate: List<Boolean>
) {
    fun isDateStyle(styleIndex: Int): Boolean =
        styleIndex in styleIsDate.indices && styleIsDate[styleIndex]
}

object XlsxStylesParser {
    fun parse(parser: XmlPullParser): XlsxStylesInfo {
        val customNumFmts = mutableMapOf<Int, String>()
        val styleIsDate = mutableListOf<Boolean>()
        var inCellXfs = false

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "numFmt" -> {
                            val id = parser.getAttributeValue(null, "numFmtId")?.toIntOrNull()
                            val code = parser.getAttributeValue(null, "formatCode")
                            if (id != null && code != null) {
                                customNumFmts[id] = code
                            }
                        }
                        "cellXfs" -> inCellXfs = true
                        "xf" -> if (inCellXfs) {
                            val numFmtId = parser.getAttributeValue(null, "numFmtId")?.toIntOrNull() ?: 0
                            val applyNumFmt = parser.getAttributeValue(null, "applyNumberFormat")
                            val isDate = if (applyNumFmt == "0" && numFmtId == 0) {
                                false
                            } else {
                                DateDetector.isDateNumFmt(numFmtId, customNumFmts[numFmtId])
                            }
                            styleIsDate.add(isDate)
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "cellXfs") inCellXfs = false
                }
            }
            event = parser.next()
        }
        return XlsxStylesInfo(styleIsDate)
    }

    fun newPullParser(): XmlPullParser = Xml.newPullParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
    }
}
