package com.newsreader.service

import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.Locale

object FeedDateParser {
    private val isoOffsetFormatter = DateTimeFormatter.ISO_OFFSET_DATE_TIME
    private val isoLocalFormatter = DateTimeFormatter.ISO_LOCAL_DATE_TIME
    private val rfcFormatters = listOf(
        rfcFormatter("EEE, d MMM uuuu HH:mm:ss Z"),
        rfcFormatter("EEE, d MMM uuuu HH:mm Z"),
        rfcFormatter("d MMM uuuu HH:mm:ss Z"),
        rfcFormatter("d MMM uuuu HH:mm Z")
    )
    private val legacyZoneOffsets = mapOf(
        "UT" to ZoneOffset.UTC,
        "UTC" to ZoneOffset.UTC,
        "GMT" to ZoneOffset.UTC,
        "Z" to ZoneOffset.UTC,
        "EST" to ZoneOffset.ofHours(-5),
        "EDT" to ZoneOffset.ofHours(-4),
        "CST" to ZoneOffset.ofHours(-6),
        "CDT" to ZoneOffset.ofHours(-5),
        "MST" to ZoneOffset.ofHours(-7),
        "MDT" to ZoneOffset.ofHours(-6),
        "PST" to ZoneOffset.ofHours(-8),
        "PDT" to ZoneOffset.ofHours(-7)
    )

    fun parseToEpochMillis(dateString: String?): Long? {
        val value = dateString?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return parseIso8601(value) ?: parseRfc(value)
    }

    private fun parseIso8601(value: String): Long? {
        try {
            return OffsetDateTime.parse(value, isoOffsetFormatter).toInstant().toEpochMilli()
        } catch (_: DateTimeParseException) {
            // A local ISO date-time has no offset and is interpreted deterministically as UTC.
        }

        return try {
            LocalDateTime.parse(value, isoLocalFormatter).toInstant(ZoneOffset.UTC).toEpochMilli()
        } catch (_: DateTimeParseException) {
            null
        }
    }

    private fun parseRfc(value: String): Long? {
        val normalizedValue = replaceLegacyZoneWithOffset(value)
        for (formatter in rfcFormatters) {
            try {
                return OffsetDateTime.parse(normalizedValue, formatter).toInstant().toEpochMilli()
            } catch (_: DateTimeParseException) {
                // Try the next supported RFC 822/1123 shape.
            }
        }
        return null
    }

    private fun replaceLegacyZoneWithOffset(value: String): String {
        val zoneStart = value.lastIndexOf(' ')
        if (zoneStart < 0 || zoneStart == value.lastIndex) return value

        val zoneName = value.substring(zoneStart + 1).uppercase(Locale.US)
        val offset = legacyZoneOffsets[zoneName] ?: return value
        val numericOffset = when (val offsetId = offset.id) {
            "Z" -> "+0000"
            else -> offsetId.replace(":", "")
        }
        return value.substring(0, zoneStart + 1) + numericOffset
    }

    private fun rfcFormatter(pattern: String): DateTimeFormatter =
        DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern(pattern)
            .toFormatter(Locale.US)
            .withResolverStyle(ResolverStyle.STRICT)
}
