package com.example.data

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream

object EpgParser {

    private val istanbulTz: TimeZone = TimeZone.getTimeZone("Europe/Istanbul")

    fun parse(xmlContent: String, allowedChannelIds: Set<String>? = null): List<EpgProgram> {
        if (xmlContent.isBlank()) return emptyList()
        return parseStream(
            inputStream = ByteArrayInputStream(xmlContent.toByteArray(Charsets.UTF_8)),
            isGzipped = false,
            allowedChannelIds = allowedChannelIds
        )
    }

    fun parseStream(
        inputStream: InputStream,
        isGzipped: Boolean,
        allowedChannelIds: Set<String>? = null,
        maxPrograms: Int = 4000
    ): List<EpgProgram> {
        val programs = mutableListOf<EpgProgram>()
        val normalizedAllowed = allowedChannelIds?.flatMap { raw ->
            val low = raw.lowercase(Locale.ROOT)
            listOf(low, low.substringBefore('@'), low.substringBefore('.'))
        }?.filter { it.isNotBlank() }?.toSet()

        val stream: InputStream = try {
            val buffered = BufferedInputStream(inputStream)
            if (isGzipped) GZIPInputStream(buffered) else buffered
        } catch (_: Exception) {
            return emptyList()
        }

        val parser = Xml.newPullParser()
        try {
            parser.setInput(stream, "UTF-8")
            var eventType = parser.eventType

            val formatWithTz = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US)
            val formatNoTz = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply {
                timeZone = istanbulTz
            }

            var currentChannelId: String? = null
            var currentStartTime: Long? = null
            var currentEndTime: Long? = null
            var currentTitle: String? = null
            var currentDesc: String? = null
            var insideProgramme = false
            val textBuilder = StringBuilder()

            while (eventType != XmlPullParser.END_DOCUMENT) {
                val name = parser.name
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        if (name == "programme") {
                            insideProgramme = true
                            currentChannelId = parser.getAttributeValue(null, "channel")?.trim()
                            val startAttr = parser.getAttributeValue(null, "start")
                            val stopAttr = parser.getAttributeValue(null, "stop")

                            currentStartTime = parseDateOrNull(startAttr, formatWithTz, formatNoTz)
                            currentEndTime = parseDateOrNull(stopAttr, formatWithTz, formatNoTz)
                            currentTitle = null
                            currentDesc = null
                            textBuilder.setLength(0)
                        } else if (insideProgramme && (name == "title" || name == "desc")) {
                            textBuilder.setLength(0)
                        }
                    }
                    XmlPullParser.TEXT -> {
                        if (insideProgramme) {
                            textBuilder.append(parser.text)
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (insideProgramme) {
                            when (name) {
                                "title" -> currentTitle = textBuilder.toString().trim()
                                "desc" -> currentDesc = textBuilder.toString().trim()
                                "programme" -> {
                                    insideProgramme = false
                                    val chId = currentChannelId
                                    val title = currentTitle
                                    val startMs = currentStartTime
                                    val endMs = currentEndTime
                                    if (!chId.isNullOrBlank() &&
                                        !title.isNullOrBlank() &&
                                        startMs != null &&
                                        endMs != null &&
                                        endMs > startMs
                                    ) {
                                        val lowId = chId.lowercase(Locale.ROOT)
                                        val isAllowed = normalizedAllowed == null ||
                                            normalizedAllowed.contains(lowId) ||
                                            normalizedAllowed.contains(lowId.substringBefore('@')) ||
                                            normalizedAllowed.contains(lowId.substringBefore('.'))
                                        if (isAllowed) {
                                            programs.add(
                                                EpgProgram(
                                                    channelTvgId = chId,
                                                    title = title,
                                                    startTime = startMs,
                                                    endTime = endMs,
                                                    description = currentDesc
                                                )
                                            )
                                            if (programs.size >= maxPrograms) {
                                                return programs
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                eventType = parser.next()
            }
        } catch (_: Exception) {
            // Gracefully tolerate truncated/corrupted XMLTV feeds and return valid parsed items
        } finally {
            try {
                stream.close()
            } catch (_: Exception) {
            }
        }
        return programs
    }

    private fun parseDateOrNull(
        dateStr: String?,
        withTz: SimpleDateFormat,
        noTz: SimpleDateFormat
    ): Long? {
        if (dateStr.isNullOrBlank()) return null
        val trimmed = dateStr.trim()
        return try {
            withTz.parse(trimmed)?.time ?: throw IllegalArgumentException()
        } catch (_: Exception) {
            try {
                val compact = trimmed.take(14)
                if (compact.length < 14 || !compact.all { it.isDigit() }) return null
                noTz.parse(compact)?.time
            } catch (_: Exception) {
                null
            }
        }
    }
}
