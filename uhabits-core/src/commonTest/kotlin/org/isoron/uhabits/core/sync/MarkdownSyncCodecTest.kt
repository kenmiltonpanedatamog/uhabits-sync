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

import org.isoron.platform.time.LocalDate
import org.isoron.uhabits.core.models.Entry
import org.isoron.uhabits.core.models.Frequency
import org.isoron.uhabits.core.models.HabitType
import org.isoron.uhabits.core.models.NumericalHabitType
import org.isoron.uhabits.core.models.PaletteColor
import org.isoron.uhabits.core.models.Reminder
import org.isoron.uhabits.core.models.WeekdayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MarkdownSyncCodecTest {

    @Test
    fun testEncodeDecodeHabitsRoundTrip() {
        val habits = listOf(
            SyncedHabitRecord(
                uuid = "habit-yes-no-1",
                updatedAt = 1_700_000_001_000L,
                deleted = false,
                deviceId = "device-alpha",
                name = "Morning Run",
                type = HabitType.YES_NO,
                question = "Did you run today?",
                description = "At least 20 minutes outdoors",
                frequency = Frequency(3, 7),
                color = PaletteColor(5),
                position = 0,
                isArchived = false,
                category = "Fitness",
                targetType = NumericalHabitType.AT_LEAST,
                targetValue = 0.0,
                unit = "",
                reminder = Reminder(7, 30, WeekdayList(127))
            ),
            SyncedHabitRecord(
                uuid = "habit-num-2",
                updatedAt = 1_700_000_002_000L,
                deleted = false,
                deviceId = "device-alpha",
                name = "Drink Water",
                type = HabitType.NUMERICAL,
                question = "How many glasses?",
                description = "Stay hydrated",
                frequency = Frequency.DAILY,
                color = PaletteColor(12),
                position = 1,
                isArchived = true,
                category = "Health",
                targetType = NumericalHabitType.AT_MOST,
                targetValue = 8.5,
                unit = "glasses",
                reminder = null
            ),
            SyncedHabitRecord.tombstone(
                uuid = "habit-deleted-3",
                name = "Old Habit",
                updatedAt = 1_700_000_003_000L,
                deviceId = "device-alpha"
            )
        )

        val encoded = MarkdownSyncCodec.encodeHabits("device-alpha", habits)
        assertTrue(MarkdownSyncCodec.isMarkdownSyncFile(encoded))

        val decoded = MarkdownSyncCodec.decodeHabits(encoded)
        assertEquals(habits, decoded)
    }

    @Test
    fun testEncodeDecodeHabitsSpecialCharacters() {
        val special = SyncedHabitRecord(
            uuid = "habit-special-1",
            updatedAt = 1_700_000_123_456L,
            deleted = false,
            deviceId = "dev:with:colons",
            name = "Read | Write \\ `Code` : 🏃‍♂️ 日本語",
            type = HabitType.NUMERICAL,
            question = "`Did you code?`\nLine 2\r\nPath: C:\\Users\\test | pipe",
            description = "Line1\nLine2\\nLiteral\\r\rBackticks: `foo` and `bar` | col: val",
            frequency = Frequency(5, 7),
            color = PaletteColor(3),
            position = 0,
            isArchived = false,
            category = "`Dev: Core` | Work\\Life",
            targetType = NumericalHabitType.AT_LEAST,
            targetValue = 42.25,
            unit = "`mins` | hrs\\day",
            reminder = Reminder(9, 5, WeekdayList(62))
        )
        val emptyStrings = SyncedHabitRecord(
            uuid = "habit-empty-2",
            updatedAt = 1_700_000_123_457L,
            deleted = false,
            deviceId = "dev:with:colons",
            name = "Minimal",
            type = HabitType.YES_NO,
            question = "",
            description = "",
            frequency = Frequency.DAILY,
            color = PaletteColor(8),
            position = 1,
            isArchived = false,
            category = "",
            targetType = NumericalHabitType.AT_LEAST,
            targetValue = 0.0,
            unit = "",
            reminder = null
        )

        val encoded = MarkdownSyncCodec.encodeHabits("dev:with:colons", listOf(special, emptyStrings))
        val decoded = MarkdownSyncCodec.decodeHabits(encoded)
        assertEquals(listOf(special, emptyStrings), decoded)
    }

    @Test
    fun testEncodeDecodeEntriesRoundTripAndSpecialCharacters() {
        val entries = listOf(
            SyncedEntryRecord(
                habitUuid = "h-1",
                habitName = "Read | `Code` \\ 日本語",
                date = LocalDate(2026, 12, 25),
                value = Entry.YES_MANUAL,
                notes = "Line1\nLine2\r\nPipe | here, backslash \\ and both \\| and trailing \\",
                updatedAt = 1_700_000_005_000L,
                deviceId = "device-a"
            ),
            SyncedEntryRecord(
                habitUuid = "h-1",
                habitName = "Read | `Code` \\ 日本語",
                date = LocalDate(2026, 12, 24),
                value = Entry.YES_AUTO,
                notes = "",
                updatedAt = 1_700_000_004_000L,
                deviceId = "device-a"
            ),
            SyncedEntryRecord(
                habitUuid = "h-1",
                habitName = "Read | `Code` \\ 日本語",
                date = LocalDate(2026, 12, 23),
                value = Entry.NO,
                notes = "Missed: `sick`",
                updatedAt = 1_700_000_003_000L,
                deviceId = "device-a"
            ),
            SyncedEntryRecord(
                habitUuid = "h-1",
                habitName = "Read | `Code` \\ 日本語",
                date = LocalDate(2026, 12, 22),
                value = Entry.SKIP,
                notes = "Holiday 🎄",
                updatedAt = 1_700_000_002_000L,
                deviceId = "device-a"
            ),
            SyncedEntryRecord(
                habitUuid = "h-1",
                habitName = "Read | `Code` \\ 日本語",
                date = LocalDate(2026, 12, 21),
                value = Entry.UNKNOWN,
                notes = "",
                updatedAt = 1_700_000_001_000L,
                deviceId = "device-a"
            ),
            SyncedEntryRecord(
                habitUuid = "h-2",
                habitName = "Water",
                date = LocalDate(2026, 12, 20),
                value = 25000,
                notes = "25.0 L? No, 25.0 units",
                updatedAt = 1_700_000_000_500L,
                deviceId = "device-a"
            )
        )

        val encoded = MarkdownSyncCodec.encodeEntries("device-a", 2026, entries)
        assertTrue(MarkdownSyncCodec.isMarkdownSyncFile(encoded))

        val decoded = MarkdownSyncCodec.decodeEntries(encoded)
        assertEquals(entries, decoded)
    }

    @Test
    fun testIsMarkdownSyncFileRejectsNonSyncFiles() {
        assertFalse(MarkdownSyncCodec.isMarkdownSyncFile(""))
        assertFalse(MarkdownSyncCodec.isMarkdownSyncFile("# Just a regular markdown file\nHello"))
        assertFalse(MarkdownSyncCodec.isMarkdownSyncFile("---\nformat: something-else\n---\n"))
        assertFalse(MarkdownSyncCodec.isMarkdownSyncFile("Date,Habit,Value\n2026-01-01,Run,1"))
    }

    @Test
    fun testFallbackDeviceIdWhenMissingInFrontmatter() {
        val rawHabits = """
            ---
            format: uhabits-markdown-sync
            kind: habits
            version: 1
            ---
            ## Walk
            - **uuid**: `u-1`
            - **updated_at**: `100`
            - **deleted**: `false`
        """.trimIndent()

        val decodedHabits = MarkdownSyncCodec.decodeHabits(rawHabits, fallbackDeviceId = "fallback-dev")
        assertEquals(1, decodedHabits.size)
        assertEquals("fallback-dev", decodedHabits[0].deviceId)

        val rawEntries = """
            ---
            format: uhabits-markdown-sync
            kind: entries
            version: 1
            ---
            | Date | Habit UUID | Habit | Value | Notes | Updated At |
            | --- | --- | --- | --- | --- | --- |
            | 2026-01-02 | u-1 | Walk | YES_MANUAL | ok | 200 |
        """.trimIndent()

        val decodedEntries = MarkdownSyncCodec.decodeEntries(rawEntries, fallbackDeviceId = "fallback-dev")
        assertEquals(1, decodedEntries.size)
        assertEquals("fallback-dev", decodedEntries[0].deviceId)
    }
}
