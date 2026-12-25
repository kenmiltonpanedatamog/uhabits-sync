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

import org.isoron.uhabits.core.commands.ArchiveHabitsCommand
import org.isoron.uhabits.core.commands.ChangeHabitCategoryCommand
import org.isoron.uhabits.core.commands.ChangeHabitColorCommand
import org.isoron.uhabits.core.commands.Command
import org.isoron.uhabits.core.commands.CreateHabitCommand
import org.isoron.uhabits.core.commands.CreateRepetitionCommand
import org.isoron.uhabits.core.commands.DeleteHabitsCommand
import org.isoron.uhabits.core.commands.EditHabitCommand
import org.isoron.uhabits.core.commands.RenameCategoryCommand
import org.isoron.uhabits.core.commands.ReorderHabitCommand
import org.isoron.uhabits.core.commands.UnarchiveHabitsCommand
import org.isoron.uhabits.core.models.Entry
import org.isoron.uhabits.core.models.Habit
import org.isoron.uhabits.core.models.HabitList
import org.isoron.uhabits.core.models.ModelFactory
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Coordinates conflict-free Markdown synchronization for Syncthing.
 *
 * Storage layout inside [syncDirectory]:
 * ```
 * devices/
 *   <deviceId>/
 *     habits.md            # Habit definitions & deletion tombstones authored by <deviceId>
 *     entries-<YYYY>.md    # Habit entries for year <YYYY> authored by <deviceId>
 * ```
 *
 * Each device ONLY writes inside `devices/<deviceId>/` and reads across all
 * device folders under `devices/`. This guarantees zero Syncthing file conflicts while
 * keeping the total file count small (`1 + active_years` files per device).
 */
class MarkdownSyncManager(
    private val habitList: HabitList,
    private val modelFactory: ModelFactory,
    private val syncDirectory: SyncDirectory,
    val deviceId: String,
    private val clock: () -> Long
) {
    private val localDeviceDir: String = "$DEVICES_DIR/$deviceId"
    private val localHabitsPath: String = "$localDeviceDir/$HABITS_FILENAME"

    private fun localEntriesPath(year: Int): String =
        "$localDeviceDir/$ENTRIES_PREFIX$year$MARKDOWN_EXT"

    /**
     * Records a local command execution into this device's Markdown shard.
     * Only the affected habits or the affected year's entries file are written.
     */
    suspend fun onCommandExecuted(command: Command, timestamp: Long = clock()): Int {
        return when (command) {
            is CreateHabitCommand -> {
                val created = habitList.getByUUID(command.model.uuid) ?: command.model
                recordHabitUpserts(listOf(created), timestamp)
            }
            is EditHabitCommand -> {
                val edited = habitList.getById(command.habitId) ?: command.modified
                recordHabitUpserts(listOf(edited), timestamp)
            }
            is DeleteHabitsCommand -> {
                recordHabitDeletions(command.selected, timestamp)
            }
            is ArchiveHabitsCommand -> {
                recordHabitUpserts(command.selected, timestamp)
            }
            is UnarchiveHabitsCommand -> {
                recordHabitUpserts(command.selected, timestamp)
            }
            is ChangeHabitColorCommand -> {
                recordHabitUpserts(command.selected, timestamp)
            }
            is ChangeHabitCategoryCommand -> {
                recordHabitUpserts(command.selected, timestamp)
            }
            is RenameCategoryCommand -> {
                val affected = habitList.filter { it.category == command.newCategory }
                if (affected.isEmpty()) 0 else recordHabitUpserts(affected, timestamp)
            }
            is ReorderHabitCommand -> {
                // Reordering shifts positions across multiple habits; persist all active positions
                recordHabitUpserts(habitList.toList(), timestamp)
            }
            is CreateRepetitionCommand -> {
                recordEntryChange(
                    habit = command.habit,
                    entry = Entry(command.date, command.value, command.notes),
                    timestamp = timestamp
                )
            }
            else -> 0
        }
    }

    /**
     * Upserts one or more habits into this device's `habits.md` shard.
     */
    suspend fun recordHabitUpserts(
        habits: Collection<Habit>,
        timestamp: Long = clock()
    ): Int {
        if (habits.isEmpty()) return 0
        val currentRecords = loadLocalHabitsMap()
        for (habit in habits) {
            val uuid = ensureUuid(habit)
            currentRecords[uuid] = SyncedHabitRecord.fromHabit(habit, timestamp, deviceId)
        }
        val encoded = MarkdownSyncCodec.encodeHabits(deviceId, currentRecords.values)
        syncDirectory.writeText(localHabitsPath, encoded)
        return 1
    }

    /**
     * Writes deletion tombstones for removed habits into this device's `habits.md` shard.
     */
    suspend fun recordHabitDeletions(
        habits: Collection<Habit>,
        timestamp: Long = clock()
    ): Int {
        if (habits.isEmpty()) return 0
        val currentRecords = loadLocalHabitsMap()
        for (habit in habits) {
            val uuid = habit.uuid ?: continue
            currentRecords[uuid] = SyncedHabitRecord.tombstone(
                uuid = uuid,
                name = habit.name,
                updatedAt = timestamp,
                deviceId = deviceId
            )
        }
        val encoded = MarkdownSyncCodec.encodeHabits(deviceId, currentRecords.values)
        syncDirectory.writeText(localHabitsPath, encoded)
        return 1
    }

    /**
     * Records a single entry mutation into this device's yearly entries file
     * (`entries-<YYYY>.md`). Does not rewrite other years' files.
     */
    suspend fun recordEntryChange(
        habit: Habit,
        entry: Entry,
        timestamp: Long = clock()
    ): Int {
        val uuid = ensureUuid(habit)
        val year = entry.date.year
        val entriesMap = loadLocalEntriesMap(year)
        val record = SyncedEntryRecord(
            habitUuid = uuid,
            habitName = habit.name,
            date = entry.date,
            value = entry.value,
            notes = entry.notes,
            updatedAt = timestamp,
            deviceId = deviceId
        )
        entriesMap[record.key] = record
        val encoded = MarkdownSyncCodec.encodeEntries(deviceId, year, entriesMap.values)
        syncDirectory.writeText(localEntriesPath(year), encoded)
        return 1
    }

    /**
     * Exports all habits and original entries from [habitList] into this device's
     * Markdown shard. Useful for initial migration from SQLite or manual export.
     */
    suspend fun exportAllLocalData(timestamp: Long = clock()): Int {
        var filesWritten = 0
        val habitRecords = loadLocalHabitsMap()
        val entriesByYear = mutableMapOf<Int, MutableMap<EntryKey, SyncedEntryRecord>>()

        for (habit in habitList) {
            val uuid = ensureUuid(habit)
            habitRecords[uuid] = SyncedHabitRecord.fromHabit(habit, timestamp, deviceId)
            for (entry in habit.originalEntries.getKnown()) {
                val year = entry.date.year
                val yearMap = entriesByYear.getOrPut(year) { loadLocalEntriesMap(year) }
                val rec = SyncedEntryRecord(
                    habitUuid = uuid,
                    habitName = habit.name,
                    date = entry.date,
                    value = entry.value,
                    notes = entry.notes,
                    updatedAt = timestamp,
                    deviceId = deviceId
                )
                yearMap[rec.key] = rec
            }
        }

        if (habitRecords.isNotEmpty()) {
            syncDirectory.writeText(
                localHabitsPath,
                MarkdownSyncCodec.encodeHabits(deviceId, habitRecords.values)
            )
            filesWritten++
        }

        for ((year, yearMap) in entriesByYear) {
            if (yearMap.isNotEmpty()) {
                syncDirectory.writeText(
                    localEntriesPath(year),
                    MarkdownSyncCodec.encodeEntries(deviceId, year, yearMap.values)
                )
                filesWritten++
            }
        }
        return filesWritten
    }

    /**
     * Performs a full bidirectional sync:
     * 1. Reads all device shards under `devices/` (including any external
     *    `.sync-conflict-*.md` files if manually edited).
     * 2. Merges all shards deterministically via [MarkdownSyncMerger].
     * 3. Seeds any local-only habits/entries that are not yet present in the
     *    merged sync folder into this device's own shard (preserving local data).
     * 4. Applies merged remote changes (creates, updates, deletions, entries) to
     *    [habitList] without echoing writes back to disk.
     */
    suspend fun sync(timestamp: Long = clock()): SyncResult {
        val shards = readAllDeviceShards()
        var merged = MarkdownSyncMerger.merge(shards)

        // Seed any local habits or entries that have never been synced yet
        val seededFiles = seedUnsyncedLocalData(merged, timestamp)
        if (seededFiles > 0) {
            merged = MarkdownSyncMerger.merge(readAllDeviceShards())
        }

        var habitsAdded = 0
        var habitsUpdated = 0
        var habitsDeleted = 0
        var entriesApplied = 0
        val habitsToRecompute = mutableSetOf<String>()

        // 1. Apply habit tombstones first, then active habits with contiguous positions
        val deletedHabits = merged.habits.values.filter { it.deleted }
        for (record in deletedHabits) {
            val existing = habitList.getByUUID(record.uuid)
            if (existing != null) {
                habitList.remove(existing)
                habitsDeleted++
            }
        }

        val activeHabits = merged.habits.values
            .filter { !it.deleted }
            .sortedWith(compareBy<SyncedHabitRecord> { it.position }.thenBy { it.uuid })
        for ((normalizedPosition, rawRecord) in activeHabits.withIndex()) {
            val record = rawRecord.copy(position = normalizedPosition)
            val existing = habitList.getByUUID(record.uuid)
            if (existing == null) {
                val habit = modelFactory.buildHabit()
                record.applyTo(habit)
                habitList.add(habit)
                if (habit.position != normalizedPosition) {
                    habit.position = normalizedPosition
                    habitList.update(habit)
                }
                habitsToRecompute.add(record.uuid)
                habitsAdded++
            } else if (!record.matchesHabit(existing)) {
                record.applyTo(existing)
                habitList.update(existing)
                habitsToRecompute.add(record.uuid)
                habitsUpdated++
            }
        }

        // 2. Apply entries for non-deleted habits
        for ((key, record) in merged.entries) {
            val habitRecord = merged.habits[key.habitUuid]
            if (habitRecord?.deleted == true) continue
            val habit = habitList.getByUUID(key.habitUuid) ?: continue
            val current = habit.originalEntries.get(record.date)
            if (current.value != record.value || current.notes != record.notes) {
                habit.originalEntries.add(Entry(record.date, record.value, record.notes))
                habitsToRecompute.add(key.habitUuid)
                entriesApplied++
            }
        }

        // 3. Recompute affected habits and repair ordering if needed
        for (uuid in habitsToRecompute) {
            habitList.getByUUID(uuid)?.recompute()
        }
        if (habitsAdded > 0 || habitsUpdated > 0 || habitsDeleted > 0 || entriesApplied > 0) {
            habitList.resort()
        }

        return SyncResult(
            habitsAdded = habitsAdded,
            habitsUpdated = habitsUpdated,
            habitsDeleted = habitsDeleted,
            entriesApplied = entriesApplied,
            filesWritten = seededFiles,
            devicesRead = shards.size
        )
    }

    private suspend fun seedUnsyncedLocalData(
        merged: MergedSyncState,
        timestamp: Long
    ): Int {
        var filesWritten = 0
        val habitsToSeed = mutableListOf<Habit>()
        val entriesToSeedByYear = mutableMapOf<Int, MutableList<SyncedEntryRecord>>()

        for (habit in habitList) {
            val uuid = ensureUuid(habit)
            val existingHabit = merged.habits[uuid]
            if (existingHabit?.deleted == true) continue
            if (existingHabit == null) {
                habitsToSeed.add(habit)
            }
            for (entry in habit.originalEntries.getKnown()) {
                val key = EntryKey(uuid, entry.date)
                if (!merged.entries.containsKey(key)) {
                    val rec = SyncedEntryRecord(
                        habitUuid = uuid,
                        habitName = habit.name,
                        date = entry.date,
                        value = entry.value,
                        notes = entry.notes,
                        updatedAt = timestamp,
                        deviceId = deviceId
                    )
                    entriesToSeedByYear.getOrPut(entry.date.year) { mutableListOf() }.add(rec)
                }
            }
        }

        if (habitsToSeed.isNotEmpty()) {
            filesWritten += recordHabitUpserts(habitsToSeed, timestamp)
        }

        for ((year, newEntries) in entriesToSeedByYear) {
            val yearMap = loadLocalEntriesMap(year)
            for (rec in newEntries) {
                yearMap[rec.key] = rec
            }
            syncDirectory.writeText(
                localEntriesPath(year),
                MarkdownSyncCodec.encodeEntries(deviceId, year, yearMap.values)
            )
            filesWritten++
        }

        return filesWritten
    }

    private suspend fun readAllDeviceShards(): List<DeviceShard> {
        val deviceDirs = syncDirectory.listDirs(DEVICES_DIR)
        val shards = mutableListOf<DeviceShard>()
        for (dirName in deviceDirs) {
            if (dirName.startsWith(".")) continue
            val dirPath = "$DEVICES_DIR/$dirName"
            val files = syncDirectory.listFiles(dirPath)
            val habits = mutableListOf<SyncedHabitRecord>()
            val entries = mutableListOf<SyncedEntryRecord>()
            for (fileName in files) {
                if (!fileName.endsWith(MARKDOWN_EXT)) continue
                val content = syncDirectory.readText("$dirPath/$fileName") ?: continue
                when {
                    fileName.startsWith("habits") -> {
                        habits.addAll(MarkdownSyncCodec.decodeHabits(content, fallbackDeviceId = dirName))
                    }
                    fileName.startsWith(ENTRIES_PREFIX) -> {
                        entries.addAll(MarkdownSyncCodec.decodeEntries(content, fallbackDeviceId = dirName))
                    }
                }
            }
            shards.add(DeviceShard(deviceId = dirName, habits = habits, entries = entries))
        }
        return shards
    }

    private suspend fun loadLocalHabitsMap(): MutableMap<String, SyncedHabitRecord> {
        val content = syncDirectory.readText(localHabitsPath) ?: return mutableMapOf()
        val decoded = MarkdownSyncCodec.decodeHabits(content, fallbackDeviceId = deviceId)
        val map = mutableMapOf<String, SyncedHabitRecord>()
        for (rec in decoded) {
            map[rec.uuid] = rec
        }
        return map
    }

    private suspend fun loadLocalEntriesMap(year: Int): MutableMap<EntryKey, SyncedEntryRecord> {
        val content = syncDirectory.readText(localEntriesPath(year)) ?: return mutableMapOf()
        val decoded = MarkdownSyncCodec.decodeEntries(content, fallbackDeviceId = deviceId)
        val map = mutableMapOf<EntryKey, SyncedEntryRecord>()
        for (rec in decoded) {
            map[rec.key] = rec
        }
        return map
    }

    @OptIn(ExperimentalUuidApi::class)
    private fun ensureUuid(habit: Habit): String {
        val existing = habit.uuid
        if (!existing.isNullOrBlank()) return existing
        val generated = Uuid.random().toHexString()
        habit.uuid = generated
        val id = habit.id
        if (id != null && habitList.getById(id) != null) {
            habitList.update(habit)
        }
        return generated
    }

    companion object {
        const val DEVICES_DIR = "devices"
        const val HABITS_FILENAME = "habits.md"
        const val ENTRIES_PREFIX = "entries-"
        const val MARKDOWN_EXT = ".md"
    }
}
