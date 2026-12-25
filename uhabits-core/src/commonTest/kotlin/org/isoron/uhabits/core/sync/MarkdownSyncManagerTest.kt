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

import kotlinx.coroutines.test.runTest
import org.isoron.platform.time.LocalDate
import org.isoron.uhabits.core.BaseUnitTest
import org.isoron.uhabits.core.commands.ArchiveHabitsCommand
import org.isoron.uhabits.core.commands.ChangeHabitCategoryCommand
import org.isoron.uhabits.core.commands.ChangeHabitColorCommand
import org.isoron.uhabits.core.commands.CreateHabitCommand
import org.isoron.uhabits.core.commands.CreateRepetitionCommand
import org.isoron.uhabits.core.commands.DeleteHabitsCommand
import org.isoron.uhabits.core.commands.EditHabitCommand
import org.isoron.uhabits.core.commands.RenameCategoryCommand
import org.isoron.uhabits.core.commands.ReorderHabitCommand
import org.isoron.uhabits.core.commands.ReorderTarget
import org.isoron.uhabits.core.commands.UnarchiveHabitsCommand
import org.isoron.uhabits.core.io.GenericImporter
import org.isoron.uhabits.core.io.HabitBullCSVImporter
import org.isoron.uhabits.core.io.LoopDBImporter
import org.isoron.uhabits.core.io.MarkdownHabitImporter
import org.isoron.uhabits.core.io.RewireDBImporter
import org.isoron.uhabits.core.io.StandardLogging
import org.isoron.uhabits.core.io.TickmateDBImporter
import org.isoron.uhabits.core.models.Entry
import org.isoron.uhabits.core.models.Frequency
import org.isoron.uhabits.core.models.HabitType
import org.isoron.uhabits.core.models.PaletteColor
import org.isoron.uhabits.core.models.sqlite.SQLModelFactory
import org.isoron.uhabits.core.models.sqlite.SQLiteHabitList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MarkdownSyncManagerTest : BaseUnitTest() {

    private class DeviceEnv(
        val deviceId: String,
        val factory: SQLModelFactory,
        val list: SQLiteHabitList,
        val syncDir: TrackingSyncDirectory,
        var now: Long
    ) {
        val manager = MarkdownSyncManager(
            habitList = list,
            modelFactory = factory,
            syncDirectory = syncDir,
            deviceId = deviceId,
            clock = { now }
        )
    }

    private class TrackingSyncDirectory(
        private val delegate: SyncDirectory
    ) : SyncDirectory by delegate {
        val writtenPaths = mutableListOf<String>()

        override suspend fun writeText(relativePath: String, content: String) {
            writtenPaths.add(relativePath)
            delegate.writeText(relativePath, content)
        }
    }

    private suspend fun createSqliteDevice(
        deviceId: String,
        sharedDir: SyncDirectory,
        initialTime: Long = 1_700_000_000_000L
    ): DeviceEnv {
        val db = buildMemoryDatabase()
        val factory = SQLModelFactory(db)
        val list = SQLiteHabitList(factory)
        val tracking = TrackingSyncDirectory(sharedDir)
        return DeviceEnv(deviceId, factory, list, tracking, initialTime)
    }

    @Test
    fun testEndToEndSqliteMultiDeviceConcurrentOfflineEditsAndZeroOverlap() = runTest {
        val rootDir = createTempDir()
        val sharedSyncDir = UserFileSyncDirectory(rootDir)
        val devA = createSqliteDevice("device-a", sharedSyncDir)
        val devB = createSqliteDevice("device-b", sharedSyncDir)

        // Device A creates a habit and checks 2026-05-10
        val hModel = devA.factory.buildHabit().apply {
            name = "Meditate"
            question = "Did you meditate?"
            frequency = Frequency.DAILY
            color = PaletteColor(4)
            category = "Mindfulness"
        }
        val createCmd = CreateHabitCommand(devA.factory, devA.list, hModel)
        createCmd.run()
        devA.manager.onCommandExecuted(createCmd, timestamp = 1000L)

        val habitA = devA.list.getByUUID(hModel.uuid)!!
        val date = LocalDate(2026, 5, 10)
        val repA1 = CreateRepetitionCommand(devA.list, habitA, date, Entry.YES_MANUAL, "Morning session")
        repA1.run()
        devA.manager.onCommandExecuted(repA1, timestamp = 1100L)

        // Verify Device A only wrote inside devices/device-a/
        assertTrue(devA.syncDir.writtenPaths.all { it.startsWith("devices/device-a/") })

        // Device B syncs: receives habit + entry with ZERO echo-writes!
        val resB1 = devB.manager.sync(timestamp = 1200L)
        assertEquals(1, resB1.habitsAdded)
        assertEquals(1, resB1.entriesApplied)
        assertEquals(0, resB1.filesWritten)
        assertTrue(devB.syncDir.writtenPaths.isEmpty())
        assertFalse(sharedSyncDir.exists("devices/device-b/habits.md"))

        val habitB = devB.list.getByUUID(hModel.uuid)
        assertNotNull(habitB)
        assertEquals("Meditate", habitB.name)
        assertEquals(Entry.YES_MANUAL, habitB.originalEntries.get(date).value)
        assertEquals("Morning session", habitB.originalEntries.get(date).notes)

        // Concurrent offline edits to the SAME habit and SAME date
        val editedA = devA.factory.buildHabit().apply {
            copyFrom(habitA)
            name = "Meditate (A)"
        }
        val editCmdA = EditHabitCommand(devA.list, habitA.id!!, editedA)
        editCmdA.run()
        devA.manager.onCommandExecuted(editCmdA, timestamp = 2000L)

        val repA2 = CreateRepetitionCommand(devA.list, habitA, date, Entry.NO, "A offline edit")
        repA2.run()
        devA.manager.onCommandExecuted(repA2, timestamp = 2000L)

        val editedB = devB.factory.buildHabit().apply {
            copyFrom(habitB)
            name = "Meditate (B)"
        }
        val editCmdB = EditHabitCommand(devB.list, habitB.id!!, editedB)
        editCmdB.run()
        devB.manager.onCommandExecuted(editCmdB, timestamp = 2000L)

        val repB2 = CreateRepetitionCommand(devB.list, habitB, date, Entry.SKIP, "B offline edit")
        repB2.run()
        devB.manager.onCommandExecuted(repB2, timestamp = 2000L)

        // Verify ZERO file overlap between devices
        val filesA = devA.syncDir.writtenPaths.toSet()
        val filesB = devB.syncDir.writtenPaths.toSet()
        assertTrue(filesA.all { it.startsWith("devices/device-a/") })
        assertTrue(filesB.all { it.startsWith("devices/device-b/") })
        assertTrue((filesA intersect filesB).isEmpty())

        // Both devices sync and converge deterministically (identical timestamp -> "device-b" wins)
        devA.syncDir.writtenPaths.clear()
        devB.syncDir.writtenPaths.clear()

        val resA2 = devA.manager.sync(timestamp = 3000L)
        val resB2 = devB.manager.sync(timestamp = 3000L)

        assertEquals(0, resA2.filesWritten)
        assertEquals(0, resB2.filesWritten)
        assertTrue(devA.syncDir.writtenPaths.isEmpty())
        assertTrue(devB.syncDir.writtenPaths.isEmpty())

        val finalA = devA.list.getByUUID(hModel.uuid)!!
        val finalB = devB.list.getByUUID(hModel.uuid)!!
        assertEquals("Meditate (B)", finalA.name)
        assertEquals("Meditate (B)", finalB.name)
        assertEquals(Entry.SKIP, finalA.originalEntries.get(date).value)
        assertEquals(Entry.SKIP, finalB.originalEntries.get(date).value)
        assertEquals("B offline edit", finalA.originalEntries.get(date).notes)
        assertEquals("B offline edit", finalB.originalEntries.get(date).notes)
    }

    @Test
    fun testDeletionTombstonesAndNoResurrectionFromStaleEdits() = runTest {
        val rootDir = createTempDir()
        val sharedSyncDir = UserFileSyncDirectory(rootDir)
        val devA = createSqliteDevice("device-a", sharedSyncDir)
        val devB = createSqliteDevice("device-b", sharedSyncDir)

        // Create two habits on Device A
        val h1Model = devA.factory.buildHabit().apply { name = "To Delete" }
        val h2Model = devA.factory.buildHabit().apply { name = "To Keep" }
        CreateHabitCommand(devA.factory, devA.list, h1Model).also {
            it.run()
            devA.manager.onCommandExecuted(it, timestamp = 1000L)
        }
        CreateHabitCommand(devA.factory, devA.list, h2Model).also {
            it.run()
            devA.manager.onCommandExecuted(it, timestamp = 1001L)
        }

        // Device B syncs both
        devB.manager.sync(timestamp = 1100L)
        assertEquals(2, devB.list.size())

        // While offline, Device B makes an older edit (timestamp = 1500) and adds an unsynced local entry
        val h1OnB = devB.list.getByUUID(h1Model.uuid)!!
        val staleEdit = devB.factory.buildHabit().apply {
            copyFrom(h1OnB)
            name = "Stale Rename"
        }
        EditHabitCommand(devB.list, h1OnB.id!!, staleEdit).also {
            it.run()
            devB.manager.onCommandExecuted(it, timestamp = 1500L)
        }
        // Also add a local-only entry directly to SQLite on B before B syncs the deletion
        h1OnB.originalEntries.add(Entry(LocalDate(2026, 4, 1), Entry.YES_MANUAL, "unsynced"))

        // Device A deletes h1 at a newer timestamp (2000L)
        val h1OnA = devA.list.getByUUID(h1Model.uuid)!!
        val delCmd = DeleteHabitsCommand(devA.list, listOf(h1OnA))
        delCmd.run()
        devA.manager.onCommandExecuted(delCmd, timestamp = 2000L)

        // Device B syncs: h1 must be deleted, stale edit must NOT resurrect it,
        // and B must NOT seed the unsynced entry for the deleted habit!
        devB.syncDir.writtenPaths.clear()
        val resB = devB.manager.sync(timestamp = 2100L)
        assertEquals(1, resB.habitsDeleted)
        assertEquals(0, resB.filesWritten)
        assertTrue(devB.syncDir.writtenPaths.isEmpty())
        assertNull(devB.list.getByUUID(h1Model.uuid))
        assertEquals(1, devB.list.size())
        assertEquals("To Keep", devB.list.getByUUID(h2Model.uuid)?.name)

        // Subsequent sync on Device B should be a complete no-op (no position churn)
        val resBRepeat = devB.manager.sync(timestamp = 2200L)
        assertEquals(0, resBRepeat.habitsAdded)
        assertEquals(0, resBRepeat.habitsUpdated)
        assertEquals(0, resBRepeat.habitsDeleted)
        assertEquals(0, resBRepeat.entriesApplied)
        assertEquals(0, resBRepeat.filesWritten)

        // Newer un-delete / resurrection (timestamp = 3000L) works properly
        val restored = devA.factory.buildHabit().apply {
            uuid = h1Model.uuid
            name = "Restored Habit"
        }
        CreateHabitCommand(devA.factory, devA.list, restored).also {
            it.run()
            devA.manager.onCommandExecuted(it, timestamp = 3000L)
        }
        val resBRestore = devB.manager.sync(timestamp = 3100L)
        assertEquals(1, resBRestore.habitsAdded)
        assertEquals("Restored Habit", devB.list.getByUUID(h1Model.uuid)?.name)
    }

    @Test
    fun testUncheckingEntryPropagatesAcrossDevices() = runTest {
        val rootDir = createTempDir()
        val sharedSyncDir = UserFileSyncDirectory(rootDir)
        val devA = createSqliteDevice("device-a", sharedSyncDir)
        val devB = createSqliteDevice("device-b", sharedSyncDir)

        val hModel = devA.factory.buildHabit().apply { name = "Exercise" }
        CreateHabitCommand(devA.factory, devA.list, hModel).also {
            it.run()
            devA.manager.onCommandExecuted(it, timestamp = 1000L)
        }
        val habitA = devA.list.getByUUID(hModel.uuid)!!
        val date = LocalDate(2026, 8, 12)
        CreateRepetitionCommand(devA.list, habitA, date, Entry.YES_MANUAL, "done").also {
            it.run()
            devA.manager.onCommandExecuted(it, timestamp = 1100L)
        }

        devB.manager.sync(timestamp = 1200L)
        val habitB = devB.list.getByUUID(hModel.uuid)!!
        assertEquals(Entry.YES_MANUAL, habitB.originalEntries.get(date).value)

        // Device B unchecks the entry (UNKNOWN) at timestamp 2000L
        CreateRepetitionCommand(devB.list, habitB, date, Entry.UNKNOWN, "").also {
            it.run()
            devB.manager.onCommandExecuted(it, timestamp = 2000L)
        }

        // Device A syncs and observes UNKNOWN
        val resA = devA.manager.sync(timestamp = 2100L)
        assertEquals(1, resA.entriesApplied)
        assertEquals(0, resA.filesWritten)
        assertEquals(Entry.UNKNOWN, habitA.originalEntries.get(date).value)
        assertEquals("", habitA.originalEntries.get(date).notes)
    }

    @Test
    fun testBoundedFileCountAndHistoricalYearNotRewritten() = runTest {
        val rootDir = createTempDir()
        val sharedSyncDir = UserFileSyncDirectory(rootDir)
        val devA = createSqliteDevice("device-a", sharedSyncDir)

        // Create 3 habits and record entries across multiple days in 2025
        val habits = (1..3).map { i ->
            val m = devA.factory.buildHabit().apply { name = "Habit $i" }
            CreateHabitCommand(devA.factory, devA.list, m).also {
                it.run()
                devA.manager.onCommandExecuted(it, timestamp = 1000L + i)
            }
            devA.list.getByUUID(m.uuid)!!
        }

        for (day in 1..5) {
            for (h in habits) {
                val cmd = CreateRepetitionCommand(devA.list, h, LocalDate(2025, 11, day), Entry.YES_MANUAL, "")
                cmd.run()
                devA.manager.onCommandExecuted(cmd, timestamp = 2000L + day)
            }
        }

        val filesAfter2025 = sharedSyncDir.listFiles("devices/device-a")
        assertEquals(listOf("entries-2025.md", "habits.md"), filesAfter2025)

        // Now add an entry in 2026 and verify entries-2025.md is NOT rewritten
        devA.syncDir.writtenPaths.clear()
        val cmd2026 = CreateRepetitionCommand(devA.list, habits[0], LocalDate(2026, 1, 15), Entry.YES_MANUAL, "2026!")
        cmd2026.run()
        devA.manager.onCommandExecuted(cmd2026, timestamp = 3000L)

        assertEquals(listOf("devices/device-a/entries-2026.md"), devA.syncDir.writtenPaths)
        assertEquals(
            listOf("entries-2025.md", "entries-2026.md", "habits.md"),
            sharedSyncDir.listFiles("devices/device-a")
        )
    }

    @Test
    fun testExternalSyncConflictFilesAndSyncthingTempFilesHandledGracefully() = runTest {
        val rootDir = createTempDir()
        val sharedSyncDir = UserFileSyncDirectory(rootDir)
        val devA = createSqliteDevice("device-a", sharedSyncDir)
        val devB = createSqliteDevice("device-b", sharedSyncDir)

        val hModel = devA.factory.buildHabit().apply { name = "Original" }
        CreateHabitCommand(devA.factory, devA.list, hModel).also {
            it.run()
            devA.manager.onCommandExecuted(it, timestamp = 1000L)
        }
        val habitA = devA.list.getByUUID(hModel.uuid)!!
        val date = LocalDate(2026, 12, 25)
        CreateRepetitionCommand(devA.list, habitA, date, Entry.YES_MANUAL, "original note").also {
            it.run()
            devA.manager.onCommandExecuted(it, timestamp = 1000L)
        }

        // Simulate human manual edits creating Syncthing .sync-conflict-*.md files
        val conflictHabit = SyncedHabitRecord.fromHabit(habitA, updatedAt = 5000L, deviceId = "device-a")
            .copy(name = "Edited In Conflict File")
        sharedSyncDir.writeText(
            "devices/device-a/habits.sync-conflict-20261225-120000-ABCDEFG.md",
            MarkdownSyncCodec.encodeHabits("device-a", listOf(conflictHabit))
        )
        val conflictEntry = SyncedEntryRecord(
            habitUuid = habitA.uuid!!,
            habitName = "Edited In Conflict File",
            date = date,
            value = Entry.SKIP,
            notes = "edited in conflict",
            updatedAt = 5000L,
            deviceId = "device-a"
        )
        sharedSyncDir.writeText(
            "devices/device-a/entries-2026.sync-conflict-20261225-120000-ABCDEFG.md",
            MarkdownSyncCodec.encodeEntries("device-a", 2026, listOf(conflictEntry))
        )
        // Also write a Syncthing temp file and a hidden .stversions directory that must be ignored
        sharedSyncDir.writeText("devices/device-a/.syncthing.habits.md.tmp", "corrupt partial write")
        sharedSyncDir.writeText("devices/.stversions/habits.md", "ignored hidden dir")

        val resB = devB.manager.sync(timestamp = 6000L)
        assertEquals(1, resB.habitsAdded)
        assertEquals(1, resB.entriesApplied)
        assertEquals(0, resB.filesWritten)

        val syncedOnB = devB.list.getByUUID(habitA.uuid)!!
        assertEquals("Edited In Conflict File", syncedOnB.name)
        assertEquals(Entry.SKIP, syncedOnB.originalEntries.get(date).value)
        assertEquals("edited in conflict", syncedOnB.originalEntries.get(date).notes)
    }

    @Test
    fun testAllCommandsRecordAndSyncProperly() = runTest {
        val rootDir = createTempDir()
        val sharedSyncDir = UserFileSyncDirectory(rootDir)
        val devA = createSqliteDevice("device-a", sharedSyncDir)
        val devB = createSqliteDevice("device-b", sharedSyncDir)

        val m1 = devA.factory.buildHabit().apply {
            name = "H1"
            category = "OldCat"
        }
        val m2 = devA.factory.buildHabit().apply {
            name = "H2"
            category = "OldCat"
        }
        CreateHabitCommand(devA.factory, devA.list, m1).also {
            it.run()
            devA.manager.onCommandExecuted(it, timestamp = 100L)
        }
        CreateHabitCommand(devA.factory, devA.list, m2).also {
            it.run()
            devA.manager.onCommandExecuted(it, timestamp = 101L)
        }

        val h1 = devA.list.getByUUID(m1.uuid)!!
        val h2 = devA.list.getByUUID(m2.uuid)!!

        ArchiveHabitsCommand(devA.list, listOf(h1)).also {
            it.run()
            devA.manager.onCommandExecuted(it, timestamp = 200L)
        }
        UnarchiveHabitsCommand(devA.list, listOf(h1)).also {
            it.run()
            devA.manager.onCommandExecuted(it, timestamp = 201L)
        }
        ChangeHabitColorCommand(devA.list, listOf(h1), PaletteColor(15)).also {
            it.run()
            devA.manager.onCommandExecuted(it, timestamp = 202L)
        }
        ChangeHabitCategoryCommand(devA.list, listOf(h1), "Work").also {
            it.run()
            devA.manager.onCommandExecuted(it, timestamp = 203L)
        }
        RenameCategoryCommand(devA.list, "OldCat", "Personal").also {
            it.run()
            devA.manager.onCommandExecuted(it, timestamp = 204L)
        }
        ReorderHabitCommand(devA.list, h2, ReorderTarget.Before(h1), h2.category).also {
            it.run()
            devA.manager.onCommandExecuted(it, timestamp = 205L)
        }

        devB.manager.sync(timestamp = 300L)
        val h1B = devB.list.getByUUID(m1.uuid)!!
        val h2B = devB.list.getByUUID(m2.uuid)!!
        assertFalse(h1B.isArchived)
        assertEquals(PaletteColor(15), h1B.color)
        assertEquals("Work", h1B.category)
        assertEquals("Personal", h2B.category)
        assertEquals(0, h2B.position)
        assertEquals(1, h1B.position)
    }

    @Test
    fun testMarkdownHabitImporterAndGenericImporter() = runTest {
        val tempDir = createTempDir()
        val habitsFile = tempDir.resolve("habits.md")
        val entriesFile = tempDir.resolve("entries-2026.md")

        val habitRec = SyncedHabitRecord(
            uuid = "imp-uuid-1",
            updatedAt = 1000L,
            deviceId = "dev-x",
            name = "Imported Habit",
            type = HabitType.NUMERICAL,
            question = "How many pages?",
            category = "Reading",
            targetValue = 20.0,
            unit = "pages"
        )
        val entryRec = SyncedEntryRecord(
            habitUuid = "imp-uuid-1",
            habitName = "Imported Habit",
            date = LocalDate(2026, 2, 14),
            value = 25000,
            notes = "Great chapter",
            updatedAt = 2000L,
            deviceId = "dev-x"
        )

        habitsFile.writeString(MarkdownSyncCodec.encodeHabits("dev-x", listOf(habitRec)))
        entriesFile.writeString(MarkdownSyncCodec.encodeEntries("dev-x", 2026, listOf(entryRec)))

        val dbOpener = databaseOpener()
        val mdImporter = MarkdownHabitImporter(habitList, modelFactory)
        val genericImporter = GenericImporter(
            LoopDBImporter(habitList, modelFactory, dbOpener, commandRunner, StandardLogging(), fileOpener),
            RewireDBImporter(habitList, modelFactory, dbOpener),
            TickmateDBImporter(habitList, modelFactory, dbOpener),
            HabitBullCSVImporter(habitList, modelFactory, StandardLogging()),
            mdImporter
        )

        assertTrue(mdImporter.canHandle(habitsFile))
        assertTrue(mdImporter.canHandle(entriesFile))
        assertTrue(genericImporter.canHandle(habitsFile))
        assertTrue(genericImporter.canHandle(entriesFile))

        genericImporter.importHabitsFromFile(habitsFile)
        genericImporter.importHabitsFromFile(entriesFile)

        val imported = habitList.getByUUID("imp-uuid-1")
        assertNotNull(imported)
        assertEquals("Imported Habit", imported.name)
        assertEquals(HabitType.NUMERICAL, imported.type)
        assertEquals("Reading", imported.category)
        assertEquals(20.0, imported.targetValue)
        assertEquals("pages", imported.unit)
        assertEquals(25000, imported.originalEntries.get(LocalDate(2026, 2, 14)).value)
        assertEquals("Great chapter", imported.originalEntries.get(LocalDate(2026, 2, 14)).notes)
    }
}
