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

package org.isoron.uhabits.sync

import android.content.Context
import android.util.Log
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.tatarka.inject.annotations.Inject
import org.isoron.uhabits.core.AppScope
import org.isoron.uhabits.core.commands.Command
import org.isoron.uhabits.core.commands.CommandRunner
import org.isoron.uhabits.core.models.HabitList
import org.isoron.uhabits.core.models.ModelFactory
import org.isoron.uhabits.core.preferences.Preferences
import org.isoron.uhabits.core.sync.MarkdownSyncManager
import org.isoron.uhabits.core.sync.SyncResult
import org.isoron.uhabits.core.tasks.Task
import org.isoron.uhabits.core.tasks.TaskRunner
import org.isoron.uhabits.inject.AppContext
import org.isoron.uhabits.widgets.WidgetUpdater

/**
 * Android lifecycle bridge for conflict-free Markdown Syncthing sync.
 *
 * - Listens to [CommandRunner] and writes each local mutation to this device's
 *   Markdown shard on a background thread.
 * - Provides [syncNow] to pull and merge changes from all devices in the
 *   configured Syncthing folder.
 */
@AppScope
@Inject
class AndroidMarkdownSyncController(
    @param:AppContext private val context: Context,
    private val commandRunner: CommandRunner,
    private val habitList: HabitList,
    private val modelFactory: ModelFactory,
    private val preferences: Preferences,
    private val taskRunner: TaskRunner,
    private val widgetUpdater: WidgetUpdater
) : CommandRunner.Listener {

    private val mutex = Mutex()

    fun startListening() {
        commandRunner.addListener(this)
    }

    fun stopListening() {
        commandRunner.removeListener(this)
    }

    fun isEnabled(): Boolean = !preferences.markdownSyncFolderUri.isNullOrBlank()

    override fun onCommandFinished(command: Command) {
        if (!isEnabled()) return
        val timestamp = System.currentTimeMillis()
        taskRunner.execute(object : Task {
            override suspend fun doInBackground() {
                mutex.withLock {
                    try {
                        val manager = buildManager() ?: return
                        manager.onCommandExecuted(command, timestamp)
                        preferences.lastMarkdownSyncTimestamp = timestamp
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to write Markdown sync update", e)
                    }
                }
            }
        })
    }

    fun syncNow(onFinished: ((SyncResult?) -> Unit)? = null) {
        if (!isEnabled()) {
            onFinished?.invoke(null)
            return
        }
        var result: SyncResult? = null
        taskRunner.execute(object : Task {
            override suspend fun doInBackground() {
                mutex.withLock {
                    try {
                        val manager = buildManager() ?: return
                        val now = System.currentTimeMillis()
                        result = manager.sync(now)
                        preferences.lastMarkdownSyncTimestamp = now
                        val r = result
                        if (r != null && (r.habitsAdded > 0 || r.habitsUpdated > 0 || r.habitsDeleted > 0 || r.entriesApplied > 0)) {
                            widgetUpdater.updateWidgets()
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Markdown sync failed", e)
                        result = null
                    }
                }
            }

            override fun onPostExecute() {
                onFinished?.invoke(result)
            }
        })
    }

    private fun buildManager(): MarkdownSyncManager? {
        val syncDir = DocumentFileSyncDirectory.fromUriString(
            context,
            preferences.markdownSyncFolderUri
        ) ?: return null
        return MarkdownSyncManager(
            habitList = habitList,
            modelFactory = modelFactory,
            syncDirectory = syncDir,
            deviceId = preferences.syncDeviceId,
            clock = { System.currentTimeMillis() }
        )
    }

    companion object {
        private const val TAG = "MarkdownSyncController"
    }
}
