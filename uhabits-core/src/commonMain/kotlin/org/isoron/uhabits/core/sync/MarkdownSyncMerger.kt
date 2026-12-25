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

/**
 * Deterministic Last-Write-Wins (LWW) CRDT merger for per-device Markdown shards.
 *
 * Merge properties (Strong Eventual Consistency):
 * - **Commutative**: `merge([A, B]) == merge([B, A])`
 * - **Associative**: `merge([merge([A, B]), C]) == merge([A, merge([B, C])])`
 * - **Idempotent**: `merge([A, A]) == merge([A])`
 *
 * Ties on identical `updatedAt` timestamps are broken deterministically by
 * comparing `deviceId` lexicographically (and then record payload if needed),
 * ensuring all devices converge to the exact same state even after offline edits.
 */
object MarkdownSyncMerger {

    fun merge(shards: List<DeviceShard>): MergedSyncState {
        val habits = mutableMapOf<String, SyncedHabitRecord>()
        val entries = mutableMapOf<EntryKey, SyncedEntryRecord>()

        for (shard in shards) {
            for (habit in shard.habits) {
                val existing = habits[habit.uuid]
                if (existing == null || isNewerHabit(habit, existing)) {
                    habits[habit.uuid] = habit
                }
            }
            for (entry in shard.entries) {
                val key = entry.key
                val existing = entries[key]
                if (existing == null || isNewerEntry(entry, existing)) {
                    entries[key] = entry
                }
            }
        }

        return MergedSyncState(
            habits = habits,
            entries = entries
        )
    }

    internal fun isNewerHabit(
        candidate: SyncedHabitRecord,
        current: SyncedHabitRecord
    ): Boolean {
        if (candidate.updatedAt != current.updatedAt) {
            return candidate.updatedAt > current.updatedAt
        }
        val devCmp = candidate.deviceId.compareTo(current.deviceId)
        if (devCmp != 0) return devCmp > 0
        if (candidate.deleted != current.deleted) return candidate.deleted
        val nameCmp = candidate.name.compareTo(current.name)
        if (nameCmp != 0) return nameCmp > 0
        val qCmp = candidate.question.compareTo(current.question)
        if (qCmp != 0) return qCmp > 0
        val dCmp = candidate.description.compareTo(current.description)
        if (dCmp != 0) return dCmp > 0
        val catCmp = candidate.category.compareTo(current.category)
        if (catCmp != 0) return catCmp > 0
        if (candidate.position != current.position) return candidate.position > current.position
        if (candidate.isArchived != current.isArchived) return candidate.isArchived
        if (candidate.color.paletteIndex != current.color.paletteIndex) {
            return candidate.color.paletteIndex > current.color.paletteIndex
        }
        if (candidate.type != current.type) return candidate.type.ordinal > current.type.ordinal
        if (candidate.frequency.numerator != current.frequency.numerator) {
            return candidate.frequency.numerator > current.frequency.numerator
        }
        if (candidate.frequency.denominator != current.frequency.denominator) {
            return candidate.frequency.denominator > current.frequency.denominator
        }
        if (candidate.targetType != current.targetType) {
            return candidate.targetType.ordinal > current.targetType.ordinal
        }
        if (candidate.targetValue != current.targetValue) {
            return candidate.targetValue > current.targetValue
        }
        val unitCmp = candidate.unit.compareTo(current.unit)
        if (unitCmp != 0) return unitCmp > 0
        val remA = candidate.reminder?.toString() ?: ""
        val remB = current.reminder?.toString() ?: ""
        return remA.compareTo(remB) > 0
    }

    internal fun isNewerEntry(
        candidate: SyncedEntryRecord,
        current: SyncedEntryRecord
    ): Boolean {
        if (candidate.updatedAt != current.updatedAt) {
            return candidate.updatedAt > current.updatedAt
        }
        val devCmp = candidate.deviceId.compareTo(current.deviceId)
        if (devCmp != 0) return devCmp > 0
        if (candidate.value != current.value) return candidate.value > current.value
        val notesCmp = candidate.notes.compareTo(current.notes)
        if (notesCmp != 0) return notesCmp > 0
        return candidate.habitName.compareTo(current.habitName) > 0
    }
}
