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

import org.isoron.platform.io.UserFile

/**
 * Platform-independent abstraction for a Syncthing-synced directory containing
 * per-device Markdown shards.
 */
interface SyncDirectory {
    /**
     * Lists file names (not directories) directly inside [relativeDir].
     * Returns an empty list if [relativeDir] does not exist.
     */
    suspend fun listFiles(relativeDir: String): List<String>

    /**
     * Lists subdirectory names directly inside [relativeDir].
     * Returns an empty list if [relativeDir] does not exist.
     */
    suspend fun listDirs(relativeDir: String): List<String>

    /**
     * Reads UTF-8 text from [relativePath], or returns null if the file does not exist.
     */
    suspend fun readText(relativePath: String): String?

    /**
     * Writes UTF-8 [content] to [relativePath], creating parent directories if needed
     * and overwriting any existing file in place.
     */
    suspend fun writeText(relativePath: String, content: String)

    /**
     * Returns true if [relativePath] exists.
     */
    suspend fun exists(relativePath: String): Boolean
}

/**
 * [SyncDirectory] implementation backed by [UserFile] (JVM / multiplatform filesystem).
 */
class UserFileSyncDirectory(private val root: UserFile) : SyncDirectory {

    private fun resolvePath(relativePath: String): UserFile {
        if (relativePath.isBlank() || relativePath == ".") return root
        var current = root
        for (segment in relativePath.split("/").filter { it.isNotEmpty() }) {
            current = current.resolve(segment)
        }
        return current
    }

    override suspend fun listFiles(relativeDir: String): List<String> {
        val dir = resolvePath(relativeDir)
        val children = dir.listFiles() ?: return emptyList()
        val result = mutableListOf<String>()
        for (child in children) {
            if (child.listFiles() == null) {
                result.add(basename(child.pathString))
            }
        }
        return result.sorted()
    }

    override suspend fun listDirs(relativeDir: String): List<String> {
        val dir = resolvePath(relativeDir)
        val children = dir.listFiles() ?: return emptyList()
        val result = mutableListOf<String>()
        for (child in children) {
            if (child.listFiles() != null) {
                result.add(basename(child.pathString))
            }
        }
        return result.sorted()
    }

    override suspend fun readText(relativePath: String): String? {
        val file = resolvePath(relativePath)
        if (!file.exists()) return null
        return file.lines().joinToString("\n")
    }

    override suspend fun writeText(relativePath: String, content: String) {
        val file = resolvePath(relativePath)
        file.writeString(content)
    }

    override suspend fun exists(relativePath: String): Boolean {
        return resolvePath(relativePath).exists()
    }

    private fun basename(path: String): String {
        val normalized = path.replace('\\', '/').trimEnd('/')
        val idx = normalized.lastIndexOf('/')
        return if (idx >= 0) normalized.substring(idx + 1) else normalized
    }
}
