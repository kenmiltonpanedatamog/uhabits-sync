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

package org.isoron.uhabits.core.io

import me.tatarka.inject.annotations.Inject
import org.isoron.platform.io.UserFile
import org.isoron.uhabits.core.AppScope
import org.isoron.uhabits.core.models.Entry
import org.isoron.uhabits.core.models.HabitList
import org.isoron.uhabits.core.models.ModelFactory
import org.isoron.uhabits.core.sync.MarkdownSyncCodec

/**
 * Imports habits or entries from a Markdown sync file (`habits.md` or `entries-<YYYY>.md`).
 */
@Inject
class MarkdownHabitImporter(
    @AppScope val habitList: HabitList,
    @AppScope val modelFactory: ModelFactory
) : AbstractImporter() {

    override suspend fun canHandle(file: UserFile): Boolean {
        return try {
            val head = file.lines().take(10).joinToString("\n")
            MarkdownSyncCodec.isMarkdownSyncFile(head)
        } catch (_: Exception) {
            false
        }
    }

    override suspend fun importHabitsFromFile(file: UserFile) {
        val content = file.lines().joinToString("\n")
        val decodedHabits = MarkdownSyncCodec.decodeHabits(content)
        val decodedEntries = MarkdownSyncCodec.decodeEntries(content)
        val recomputeSet = mutableSetOf<String>()

        for (rec in decodedHabits) {
            if (rec.deleted) continue
            val existing = habitList.getByUUID(rec.uuid)
            if (existing == null) {
                val habit = modelFactory.buildHabit()
                rec.applyTo(habit)
                habitList.add(habit)
                recomputeSet.add(rec.uuid)
            } else if (!rec.matchesHabit(existing)) {
                rec.applyTo(existing)
                habitList.update(existing)
                recomputeSet.add(rec.uuid)
            }
        }

        for (rec in decodedEntries) {
            val habit = habitList.getByUUID(rec.habitUuid) ?: continue
            val current = habit.originalEntries.get(rec.date)
            if (current.value != rec.value || current.notes != rec.notes) {
                habit.originalEntries.add(Entry(rec.date, rec.value, rec.notes))
                recomputeSet.add(rec.habitUuid)
            }
        }

        for (uuid in recomputeSet) {
            habitList.getByUUID(uuid)?.recompute()
        }
        habitList.resort()
    }
}
