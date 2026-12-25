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
import org.isoron.uhabits.core.models.PaletteColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MarkdownSyncMergerTest {

    @Test
    fun testLwwNewerTimestampWins() {
        val date = LocalDate(2026, 6, 15)
        val shardA = DeviceShard(
            deviceId = "device-a",
            habits = listOf(
                SyncedHabitRecord(uuid = "h1", updatedAt = 1000L, deviceId = "device-a", name = "Old Name")
            ),
            entries = listOf(
                SyncedEntryRecord("h1", "Old Name", date, Entry.YES_MANUAL, "early", 1000L, "device-a")
            )
        )
        val shardB = DeviceShard(
            deviceId = "device-b",
            habits = listOf(
                SyncedHabitRecord(uuid = "h1", updatedAt = 2000L, deviceId = "device-b", name = "New Name")
            ),
            entries = listOf(
                SyncedEntryRecord("h1", "New Name", date, Entry.NO, "later", 2000L, "device-b")
            )
        )

        val mergedAB = MarkdownSyncMerger.merge(listOf(shardA, shardB))
        val mergedBA = MarkdownSyncMerger.merge(listOf(shardB, shardA))

        assertEquals(mergedAB, mergedBA)
        assertEquals("New Name", mergedAB.habits["h1"]?.name)
        assertEquals(Entry.NO, mergedAB.entries[EntryKey("h1", date)]?.value)
        assertEquals("later", mergedAB.entries[EntryKey("h1", date)]?.notes)
    }

    @Test
    fun testIdenticalTimestampTieBreakingIsDeterministicAndCommutative() {
        val date = LocalDate(2026, 6, 15)
        val shardA = DeviceShard(
            deviceId = "device-a",
            habits = listOf(
                SyncedHabitRecord(uuid = "h1", updatedAt = 5000L, deviceId = "device-a", name = "From A")
            ),
            entries = listOf(
                SyncedEntryRecord("h1", "From A", date, Entry.YES_MANUAL, "note A", 5000L, "device-a")
            )
        )
        val shardB = DeviceShard(
            deviceId = "device-b",
            habits = listOf(
                SyncedHabitRecord(uuid = "h1", updatedAt = 5000L, deviceId = "device-b", name = "From B")
            ),
            entries = listOf(
                SyncedEntryRecord("h1", "From B", date, Entry.SKIP, "note B", 5000L, "device-b")
            )
        )

        val mergedAB = MarkdownSyncMerger.merge(listOf(shardA, shardB))
        val mergedBA = MarkdownSyncMerger.merge(listOf(shardB, shardA))

        assertEquals(mergedAB, mergedBA)
        // "device-b" > "device-a" lexicographically
        assertEquals("From B", mergedAB.habits["h1"]?.name)
        assertEquals(Entry.SKIP, mergedAB.entries[EntryKey("h1", date)]?.value)
    }

    @Test
    fun testSameDeviceSameTimestampTieBreakingIsStillCommutative() {
        val h1 = SyncedHabitRecord(
            uuid = "h1",
            updatedAt = 5000L,
            deviceId = "device-a",
            name = "Same Name",
            question = "Question A",
            color = PaletteColor(1)
        )
        val h2 = SyncedHabitRecord(
            uuid = "h1",
            updatedAt = 5000L,
            deviceId = "device-a",
            name = "Same Name",
            question = "Question B",
            color = PaletteColor(2)
        )
        val s1 = DeviceShard("device-a", listOf(h1), emptyList())
        val s2 = DeviceShard("device-a", listOf(h2), emptyList())

        val merged12 = MarkdownSyncMerger.merge(listOf(s1, s2))
        val merged21 = MarkdownSyncMerger.merge(listOf(s2, s1))
        assertEquals(merged12, merged21)
        assertEquals("Question B", merged12.habits["h1"]?.question)
    }

    @Test
    fun testCrdtAssociativityAndIdempotency() {
        val date = LocalDate(2026, 3, 1)
        val shardA = DeviceShard(
            "a",
            listOf(SyncedHabitRecord("h1", 100L, deviceId = "a", name = "A")),
            listOf(SyncedEntryRecord("h1", "A", date, Entry.YES_MANUAL, "a", 100L, "a"))
        )
        val shardB = DeviceShard(
            "b",
            listOf(SyncedHabitRecord("h1", 200L, deviceId = "b", name = "B")),
            listOf(SyncedEntryRecord("h1", "B", date, Entry.UNKNOWN, "", 200L, "b"))
        )
        val shardC = DeviceShard(
            "c",
            listOf(SyncedHabitRecord("h1", 150L, deviceId = "c", name = "C")),
            listOf(SyncedEntryRecord("h1", "C", date, Entry.NO, "c", 150L, "c"))
        )

        // Idempotency: merge([A, A]) == merge([A])
        assertEquals(
            MarkdownSyncMerger.merge(listOf(shardA)),
            MarkdownSyncMerger.merge(listOf(shardA, shardA))
        )

        // Associativity: merge([merge([A, B]), C]) == merge([A, merge([B, C])])
        val ab = MarkdownSyncMerger.merge(listOf(shardA, shardB))
        val bc = MarkdownSyncMerger.merge(listOf(shardB, shardC))
        val left = MarkdownSyncMerger.merge(
            listOf(
                DeviceShard("ab", ab.habits.values.toList(), ab.entries.values.toList()),
                shardC
            )
        )
        val right = MarkdownSyncMerger.merge(
            listOf(
                shardA,
                DeviceShard("bc", bc.habits.values.toList(), bc.entries.values.toList())
            )
        )
        assertEquals(left, right)
    }

    @Test
    fun testTombstoneAndResurrectionSemantics() {
        val staleEdit = DeviceShard(
            "a",
            listOf(SyncedHabitRecord("h1", 1000L, deleted = false, deviceId = "a", name = "Run")),
            emptyList()
        )
        val deletion = DeviceShard(
            "b",
            listOf(SyncedHabitRecord.tombstone("h1", "Run", 2000L, "b")),
            emptyList()
        )
        val undelete = DeviceShard(
            "a",
            listOf(SyncedHabitRecord("h1", 3000L, deleted = false, deviceId = "a", name = "Run Again")),
            emptyList()
        )

        val afterDelete = MarkdownSyncMerger.merge(listOf(staleEdit, deletion))
        assertTrue(afterDelete.habits["h1"]!!.deleted)

        val afterUndelete = MarkdownSyncMerger.merge(listOf(deletion, undelete))
        assertFalse(afterUndelete.habits["h1"]!!.deleted)
        assertEquals("Run Again", afterUndelete.habits["h1"]!!.name)
    }

    @Test
    fun testUncheckingEntryOverridesOlderYesManual() {
        val date = LocalDate(2026, 7, 1)
        val checked = DeviceShard(
            "a",
            emptyList(),
            listOf(SyncedEntryRecord("h1", "Run", date, Entry.YES_MANUAL, "done", 1000L, "a"))
        )
        val unchecked = DeviceShard(
            "b",
            emptyList(),
            listOf(SyncedEntryRecord("h1", "Run", date, Entry.UNKNOWN, "", 2000L, "b"))
        )

        val merged = MarkdownSyncMerger.merge(listOf(checked, unchecked))
        assertEquals(Entry.UNKNOWN, merged.entries[EntryKey("h1", date)]?.value)
        assertEquals("", merged.entries[EntryKey("h1", date)]?.notes)
    }
}
