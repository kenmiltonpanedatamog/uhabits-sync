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
import org.isoron.uhabits.core.models.Frequency
import org.isoron.uhabits.core.models.Habit
import org.isoron.uhabits.core.models.HabitType
import org.isoron.uhabits.core.models.NumericalHabitType
import org.isoron.uhabits.core.models.PaletteColor
import org.isoron.uhabits.core.models.Reminder

/**
 * Unique key for a habit repetition entry in the sync store.
 */
data class EntryKey(
    val habitUuid: String,
    val date: LocalDate
)

/**
 * Serializable representation of a [Habit] (or a deletion tombstone) in a
 * device's Markdown shard.
 */
data class SyncedHabitRecord(
    val uuid: String,
    val updatedAt: Long,
    val deleted: Boolean = false,
    val deviceId: String = "",
    val name: String = "",
    val type: HabitType = HabitType.YES_NO,
    val question: String = "",
    val description: String = "",
    val frequency: Frequency = Frequency.DAILY,
    val color: PaletteColor = PaletteColor(8),
    val position: Int = 0,
    val isArchived: Boolean = false,
    val category: String = "",
    val targetType: NumericalHabitType = NumericalHabitType.AT_LEAST,
    val targetValue: Double = 0.0,
    val unit: String = "",
    val reminder: Reminder? = null
) {
    fun applyTo(habit: Habit) {
        habit.uuid = uuid
        habit.name = name
        habit.type = type
        habit.question = question
        habit.description = description
        habit.frequency = frequency
        habit.color = color
        habit.position = position
        habit.isArchived = isArchived
        habit.category = category
        habit.targetType = targetType
        habit.targetValue = targetValue
        habit.unit = unit
        habit.reminder = reminder
    }

    fun matchesHabit(habit: Habit): Boolean {
        return habit.uuid == uuid &&
            habit.name == name &&
            habit.type == type &&
            habit.question == question &&
            habit.description == description &&
            habit.frequency == frequency &&
            habit.color == color &&
            habit.position == position &&
            habit.isArchived == isArchived &&
            habit.category == category &&
            habit.targetType == targetType &&
            habit.targetValue == targetValue &&
            habit.unit == unit &&
            habit.reminder == reminder
    }

    companion object {
        fun fromHabit(habit: Habit, updatedAt: Long, deviceId: String): SyncedHabitRecord {
            val uuid = requireNotNull(habit.uuid) { "Habit must have a non-null UUID" }
            return SyncedHabitRecord(
                uuid = uuid,
                updatedAt = updatedAt,
                deleted = false,
                deviceId = deviceId,
                name = habit.name,
                type = habit.type,
                question = habit.question,
                description = habit.description,
                frequency = habit.frequency,
                color = habit.color,
                position = habit.position,
                isArchived = habit.isArchived,
                category = habit.category,
                targetType = habit.targetType,
                targetValue = habit.targetValue,
                unit = habit.unit,
                reminder = habit.reminder
            )
        }

        fun tombstone(
            uuid: String,
            name: String,
            updatedAt: Long,
            deviceId: String
        ): SyncedHabitRecord {
            return SyncedHabitRecord(
                uuid = uuid,
                updatedAt = updatedAt,
                deleted = true,
                deviceId = deviceId,
                name = name
            )
        }
    }
}

/**
 * Serializable representation of a single habit entry in a device's yearly
 * Markdown shard (`entries-<YYYY>.md`).
 */
data class SyncedEntryRecord(
    val habitUuid: String,
    val habitName: String,
    val date: LocalDate,
    val value: Int,
    val notes: String = "",
    val updatedAt: Long,
    val deviceId: String = ""
) {
    val key: EntryKey
        get() = EntryKey(habitUuid, date)
}

/**
 * All records read from a single device's shard directory.
 */
data class DeviceShard(
    val deviceId: String,
    val habits: List<SyncedHabitRecord>,
    val entries: List<SyncedEntryRecord>
)

/**
 * Deterministically merged canonical state across all device shards.
 */
data class MergedSyncState(
    val habits: Map<String, SyncedHabitRecord>,
    val entries: Map<EntryKey, SyncedEntryRecord>
)

/**
 * Summary of a bidirectional sync pass.
 */
data class SyncResult(
    val habitsAdded: Int = 0,
    val habitsUpdated: Int = 0,
    val habitsDeleted: Int = 0,
    val entriesApplied: Int = 0,
    val filesWritten: Int = 0,
    val devicesRead: Int = 0
)
