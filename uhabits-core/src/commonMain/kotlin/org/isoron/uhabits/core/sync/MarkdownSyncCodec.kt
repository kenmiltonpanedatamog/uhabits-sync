/*
 * Copyright (C) 2016-2025 Álinson Santos Xavier <git@axavier.org>
 *
 * This file is part of Loop Habit Tracker.
 *
 * Loop Habit Tracker is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by the
 * Free Software Foundation, either version 3 of the License, or (at your
 * option) any later version.
 *
 * Loop Habit Tracker is distributed in the hope that it will be useful, but
 * WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for
 * more details.
 *
 * You should have received a copy of the GNU General Public License along
 * with this program. If not, see <http://www.gnu.org/licenses/>.
 */

package org.isoron.uhabits.core.sync

import org.isoron.platform.io.format
import org.isoron.platform.time.LocalDate
import org.isoron.uhabits.core.models.Entry
import org.isoron.uhabits.core.models.Frequency
import org.isoron.uhabits.core.models.HabitType
import org.isoron.uhabits.core.models.NumericalHabitType
import org.isoron.uhabits.core.models.PaletteColor
import org.isoron.uhabits.core.models.Reminder
import org.isoron.uhabits.core.models.WeekdayList

/**
 * Human-readable Markdown encoder and decoder for Syncthing-friendly habit sync files.
 *
 * Each device writes only to its own shard directory:
 * - `devices/<deviceId>/habits.md` — Habit definitions and deletion tombstones
 * - `devices/<deviceId>/entries-<YYYY>.md` — Yearly habit entries in a Markdown table
 */
object MarkdownSyncCodec {

    const val FORMAT_ID = "uhabits-markdown-sync"
    const val FORMAT_VERSION = 1

    fun encodeHabits(deviceId: String, habits: Collection<SyncedHabitRecord>): String {
        val sb = StringBuilder()
        sb.appendLine("---")
        sb.appendLine("format: $FORMAT_ID")
        sb.appendLine("kind: habits")
        sb.appendLine("version: $FORMAT_VERSION")
        sb.appendLine("device_id: ${escapeInline(deviceId)}")
        sb.appendLine("---")
        sb.appendLine()
        sb.appendLine("# Habits ($deviceId)")
        sb.appendLine()

        val sorted = habits.sortedWith(
            compareBy<SyncedHabitRecord> { it.deleted }
                .thenBy { it.position }
                .thenBy { it.uuid }
        )
        for (h in sorted) {
            val heading = h.name.ifBlank { h.uuid }
            sb.appendLine("## ${escapeInline(heading)}")
            sb.appendLine("- **uuid**: `${h.uuid}`")
            sb.appendLine("- **updated_at**: `${h.updatedAt}`")
            sb.appendLine("- **deleted**: `${h.deleted}`")
            if (!h.deleted) {
                sb.appendLine("- **type**: `${h.type.name}`")
                sb.appendLine("- **question**: ${escapeInline(h.question)}")
                sb.appendLine("- **description**: ${escapeInline(h.description)}")
                sb.appendLine("- **frequency**: `${h.frequency.numerator}/${h.frequency.denominator}`")
                sb.appendLine("- **color**: `${h.color.paletteIndex}`")
                sb.appendLine("- **position**: `${h.position}`")
                sb.appendLine("- **archived**: `${h.isArchived}`")
                sb.appendLine("- **category**: ${escapeInline(h.category)}")
                sb.appendLine("- **target_type**: `${h.targetType.name}`")
                sb.appendLine("- **target_value**: `${h.targetValue}`")
                sb.appendLine("- **unit**: ${escapeInline(h.unit)}")
                val reminderStr = h.reminder?.let {
                    "${format("%02d", it.hour)}:${format("%02d", it.minute)} (${it.days.toInteger()})"
                } ?: "none"
                sb.appendLine("- **reminder**: `$reminderStr`")
            }
            sb.appendLine()
        }
        return sb.toString()
    }

    fun decodeHabits(content: String, fallbackDeviceId: String = ""): List<SyncedHabitRecord> {
        val lines = content.split("\n").map { it.trimEnd('\r') }
        val (frontmatter, bodyStart) = parseFrontmatter(lines)
        val deviceId = frontmatter["device_id"]?.let { unescapeInline(it) }
            ?.ifBlank { fallbackDeviceId } ?: fallbackDeviceId

        val result = mutableListOf<SyncedHabitRecord>()
        var currentName: String? = null
        var fields = mutableMapOf<String, String>()

        fun flushCurrent() {
            val name = currentName ?: return
            val uuid = stripBackticks(fields["uuid"]?.trim() ?: "").trim()
            if (uuid.isEmpty()) return
            val updatedAt = stripBackticks(fields["updated_at"]?.trim() ?: "").toLongOrNull() ?: 0L
            val deleted = stripBackticks(fields["deleted"]?.trim() ?: "").toBooleanStrictOrNull() ?: false
            val type = parseHabitType(stripBackticks(fields["type"]?.trim() ?: ""))
            val question = unescapeInline(fields["question"] ?: "")
            val description = unescapeInline(fields["description"] ?: "")
            val frequency = parseFrequency(stripBackticks(fields["frequency"]?.trim() ?: ""))
            val colorIndex = stripBackticks(fields["color"]?.trim() ?: "").toIntOrNull() ?: 8
            val position = stripBackticks(fields["position"]?.trim() ?: "").toIntOrNull() ?: 0
            val archived = stripBackticks(fields["archived"]?.trim() ?: "").toBooleanStrictOrNull() ?: false
            val category = unescapeInline(fields["category"] ?: "")
            val targetType = parseTargetType(stripBackticks(fields["target_type"]?.trim() ?: ""))
            val targetValue = stripBackticks(fields["target_value"]?.trim() ?: "").toDoubleOrNull() ?: 0.0
            val unit = unescapeInline(fields["unit"] ?: "")
            val reminder = parseReminder(stripBackticks(fields["reminder"]?.trim() ?: ""))

            result.add(
                SyncedHabitRecord(
                    uuid = uuid,
                    updatedAt = updatedAt,
                    deleted = deleted,
                    deviceId = deviceId,
                    name = unescapeInline(name),
                    type = type,
                    question = question,
                    description = description,
                    frequency = frequency,
                    color = PaletteColor(colorIndex),
                    position = position,
                    isArchived = archived,
                    category = category,
                    targetType = targetType,
                    targetValue = targetValue,
                    unit = unit,
                    reminder = reminder
                )
            )
        }

        for (i in bodyStart until lines.size) {
            val line = lines[i]
            if (line.startsWith("## ")) {
                flushCurrent()
                currentName = line.substring(3)
                fields = mutableMapOf()
            } else if (line.startsWith("- **")) {
                val closeBold = line.indexOf("**:")
                if (closeBold > 4) {
                    val key = line.substring(4, closeBold).trim()
                    val rawVal = line.substring(closeBold + 3).removePrefix(" ")
                    fields[key] = rawVal
                }
            }
        }
        flushCurrent()
        return result
    }

    fun encodeEntries(
        deviceId: String,
        year: Int,
        entries: Collection<SyncedEntryRecord>
    ): String {
        val sb = StringBuilder()
        sb.appendLine("---")
        sb.appendLine("format: $FORMAT_ID")
        sb.appendLine("kind: entries")
        sb.appendLine("version: $FORMAT_VERSION")
        sb.appendLine("device_id: ${escapeInline(deviceId)}")
        sb.appendLine("year: $year")
        sb.appendLine("---")
        sb.appendLine()
        sb.appendLine("# Habit Entries — $year ($deviceId)")
        sb.appendLine()
        sb.appendLine("| Date | Habit UUID | Habit | Value | Notes | Updated At |")
        sb.appendLine("| --- | --- | --- | --- | --- | --- |")

        val sorted = entries.sortedWith(
            compareByDescending<SyncedEntryRecord> { it.date }
                .thenBy { it.habitUuid }
        )
        for (e in sorted) {
            val dateStr = e.date.toCSVString()
            val valueStr = encodeEntryValue(e.value)
            val habitCell = escapeTableCell(e.habitName)
            val notesCell = escapeTableCell(e.notes)
            sb.appendLine("| $dateStr | ${e.habitUuid} | $habitCell | $valueStr | $notesCell | ${e.updatedAt} |")
        }
        return sb.toString()
    }

    fun decodeEntries(content: String, fallbackDeviceId: String = ""): List<SyncedEntryRecord> {
        val lines = content.split("\n").map { it.trimEnd('\r') }
        val (frontmatter, bodyStart) = parseFrontmatter(lines)
        val deviceId = frontmatter["device_id"]?.let { unescapeInline(it) }
            ?.ifBlank { fallbackDeviceId } ?: fallbackDeviceId

        val result = mutableListOf<SyncedEntryRecord>()
        for (i in bodyStart until lines.size) {
            val line = lines[i].trim()
            if (!line.startsWith("|")) continue
            val cells = splitMarkdownTableRow(line)
            if (cells.size < 6) continue
            val dateStr = cells[0].trim()
            if (dateStr == "Date" || dateStr.startsWith("---")) continue
            val date = parseIsoDate(dateStr) ?: continue
            val habitUuid = cells[1].trim()
            if (habitUuid.isEmpty()) continue
            val habitName = unescapeTableCell(cells[2].trim())
            val value = decodeEntryValue(cells[3].trim()) ?: continue
            val notes = unescapeTableCell(cells[4].trim())
            val updatedAt = cells[5].trim().toLongOrNull() ?: 0L

            result.add(
                SyncedEntryRecord(
                    habitUuid = habitUuid,
                    habitName = habitName,
                    date = date,
                    value = value,
                    notes = notes,
                    updatedAt = updatedAt,
                    deviceId = deviceId
                )
            )
        }
        return result
    }

    fun isMarkdownSyncFile(content: String): Boolean {
        val lines = content.split("\n").take(10).map { it.trimEnd('\r') }
        val (frontmatter, _) = parseFrontmatter(lines)
        return frontmatter["format"] == FORMAT_ID
    }

    private fun parseFrontmatter(lines: List<String>): Pair<Map<String, String>, Int> {
        if (lines.isEmpty() || lines[0].trim() != "---") {
            return Pair(emptyMap(), 0)
        }
        val map = mutableMapOf<String, String>()
        for (i in 1 until lines.size) {
            val line = lines[i].trim()
            if (line == "---") {
                return Pair(map, i + 1)
            }
            val colon = line.indexOf(':')
            if (colon > 0) {
                val key = line.substring(0, colon).trim()
                val value = line.substring(colon + 1).trim()
                map[key] = value
            }
        }
        return Pair(map, lines.size)
    }

    private fun stripBackticks(value: String): String {
        return if (value.length >= 2 && value.startsWith("`") && value.endsWith("`")) {
            value.substring(1, value.length - 1)
        } else {
            value
        }
    }

    private fun parseHabitType(raw: String?): HabitType {
        return when (raw?.trim()) {
            "NUMERICAL" -> HabitType.NUMERICAL
            else -> HabitType.YES_NO
        }
    }

    private fun parseTargetType(raw: String?): NumericalHabitType {
        return when (raw?.trim()) {
            "AT_MOST" -> NumericalHabitType.AT_MOST
            else -> NumericalHabitType.AT_LEAST
        }
    }

    private fun parseFrequency(raw: String?): Frequency {
        val parts = raw?.split("/") ?: return Frequency.DAILY
        if (parts.size != 2) return Frequency.DAILY
        val num = parts[0].trim().toIntOrNull() ?: return Frequency.DAILY
        val den = parts[1].trim().toIntOrNull() ?: return Frequency.DAILY
        return if (num > 0 && den > 0) Frequency(num, den) else Frequency.DAILY
    }

    private fun parseReminder(raw: String?): Reminder? {
        val text = raw?.trim() ?: return null
        if (text.isEmpty() || text == "none") return null
        val parenStart = text.indexOf('(')
        val parenEnd = text.indexOf(')')
        if (parenStart < 0 || parenEnd <= parenStart) return null
        val timePart = text.substring(0, parenStart).trim()
        val daysPart = text.substring(parenStart + 1, parenEnd).trim()
        val hm = timePart.split(":")
        if (hm.size != 2) return null
        val hour = hm[0].toIntOrNull() ?: return null
        val minute = hm[1].toIntOrNull() ?: return null
        val days = daysPart.toIntOrNull() ?: return null
        return Reminder(hour, minute, WeekdayList(days))
    }

    private fun encodeEntryValue(value: Int): String {
        return when (value) {
            Entry.YES_MANUAL -> "YES_MANUAL"
            Entry.YES_AUTO -> "YES_AUTO"
            Entry.NO -> "NO"
            Entry.SKIP -> "SKIP"
            Entry.UNKNOWN -> "UNKNOWN"
            else -> value.toString()
        }
    }

    private fun decodeEntryValue(raw: String): Int? {
        return when (raw) {
            "YES_MANUAL" -> Entry.YES_MANUAL
            "YES_AUTO" -> Entry.YES_AUTO
            "NO" -> Entry.NO
            "SKIP" -> Entry.SKIP
            "UNKNOWN" -> Entry.UNKNOWN
            else -> raw.toIntOrNull()
        }
    }

    internal fun parseIsoDate(raw: String): LocalDate? {
        val parts = raw.split("-")
        if (parts.size != 3) return null
        val year = parts[0].toIntOrNull() ?: return null
        val month = parts[1].toIntOrNull() ?: return null
        val day = parts[2].toIntOrNull() ?: return null
        if (month !in 1..12 || day !in 1..31) return null
        return LocalDate(year, month, day)
    }

    internal fun escapeInline(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    internal fun unescapeInline(text: String): String {
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (ch == '\\' && i + 1 < text.length) {
                when (text[i + 1]) {
                    '\\' -> {
                        sb.append('\\')
                        i += 2
                    }
                    'n' -> {
                        sb.append('\n')
                        i += 2
                    }
                    'r' -> {
                        sb.append('\r')
                        i += 2
                    }
                    else -> {
                        sb.append(ch)
                        i++
                    }
                }
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }

    internal fun escapeTableCell(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '|' -> sb.append("\\|")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    internal fun unescapeTableCell(text: String): String {
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (ch == '\\' && i + 1 < text.length) {
                when (text[i + 1]) {
                    '\\' -> {
                        sb.append('\\')
                        i += 2
                    }
                    '|' -> {
                        sb.append('|')
                        i += 2
                    }
                    'n' -> {
                        sb.append('\n')
                        i += 2
                    }
                    'r' -> {
                        sb.append('\r')
                        i += 2
                    }
                    else -> {
                        sb.append(ch)
                        i++
                    }
                }
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }

    internal fun splitMarkdownTableRow(line: String): List<String> {
        val trimmed = line.trim()
        val inner = if (trimmed.startsWith("|")) trimmed.substring(1) else trimmed
        val withoutTrailing = if (inner.endsWith("|") && !isEscaped(inner, inner.length - 1)) {
            inner.substring(0, inner.length - 1)
        } else {
            inner
        }

        val cells = mutableListOf<String>()
        val current = StringBuilder()
        var i = 0
        while (i < withoutTrailing.length) {
            val ch = withoutTrailing[i]
            if (ch == '\\' && i + 1 < withoutTrailing.length) {
                current.append(ch)
                current.append(withoutTrailing[i + 1])
                i += 2
            } else if (ch == '|') {
                cells.add(current.toString())
                current.clear()
                i++
            } else {
                current.append(ch)
                i++
            }
        }
        cells.add(current.toString())
        return cells
    }

    private fun isEscaped(s: String, index: Int): Boolean {
        var backslashes = 0
        var i = index - 1
        while (i >= 0 && s[i] == '\\') {
            backslashes++
            i--
        }
        return backslashes % 2 == 1
    }
}
