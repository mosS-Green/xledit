package com.xledit.app.data.xlsx

import org.xmlpull.v1.XmlPullParser

object SharedStringsParser {
    fun parse(parser: XmlPullParser): List<String> {
        val result = ArrayList<String>()
        var inSi = false
        var inPhonetic = false
        var inText = false
        val sb = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "si" -> {
                            inSi = true
                            sb.setLength(0)
                        }
                        "rPh" -> if (inSi) inPhonetic = true
                        "t" -> if (inSi && !inPhonetic) inText = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inSi && inText && !inPhonetic) {
                        sb.append(parser.text ?: "")
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "t" -> inText = false
                        "rPh" -> inPhonetic = false
                        "si" -> {
                            if (inSi) {
                                result.add(sb.toString())
                                inSi = false
                            }
                        }
                    }
                }
            }
            event = parser.next()
        }
        return result
    }
}
