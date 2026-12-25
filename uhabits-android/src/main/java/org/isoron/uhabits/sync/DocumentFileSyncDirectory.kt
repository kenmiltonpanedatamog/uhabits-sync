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
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.isoron.uhabits.core.sync.SyncDirectory
import java.io.File
import java.io.IOException

/**
 * Android Storage Access Framework ([DocumentFile]) implementation of [SyncDirectory].
 *
 * Allows Loop Habit Tracker to read and write Syncthing-synced Markdown shards
 * inside any user-selected shared folder without needing broad storage permissions.
 */
class DocumentFileSyncDirectory(
    private val context: Context,
    private val root: DocumentFile
) : SyncDirectory {

    private fun navigate(relativePath: String, createDirs: Boolean): DocumentFile? {
        if (relativePath.isBlank() || relativePath == ".") return root
        var current: DocumentFile = root
        val segments = relativePath.split("/").filter { it.isNotEmpty() }
        for (segment in segments) {
            val existing = current.findFile(segment)
            if (existing != null) {
                current = existing
            } else if (createDirs) {
                current = current.createDirectory(segment) ?: return null
            } else {
                return null
            }
        }
        return current
    }

    override suspend fun listFiles(relativeDir: String): List<String> {
        val dir = navigate(relativeDir, createDirs = false) ?: return emptyList()
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles()
            .filter { it.isFile && !it.name.isNullOrBlank() }
            .mapNotNull { it.name }
            .sorted()
    }

    override suspend fun listDirs(relativeDir: String): List<String> {
        val dir = navigate(relativeDir, createDirs = false) ?: return emptyList()
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles()
            .filter { it.isDirectory && !it.name.isNullOrBlank() }
            .mapNotNull { it.name }
            .sorted()
    }

    override suspend fun readText(relativePath: String): String? {
        val file = navigate(relativePath, createDirs = false) ?: return null
        if (!file.isFile) return null
        return context.contentResolver.openInputStream(file.uri)?.use { stream ->
            stream.bufferedReader(Charsets.UTF_8).readText()
        }
    }

    override suspend fun writeText(relativePath: String, content: String) {
        val segments = relativePath.split("/").filter { it.isNotEmpty() }
        if (segments.isEmpty()) throw IOException("Empty relative path")
        val fileName = segments.last()
        val parentPath = segments.dropLast(1).joinToString("/")
        val parentDir = navigate(parentPath, createDirs = true)
            ?: throw IOException("Could not create sync directory: $parentPath")

        val target = parentDir.findFile(fileName)
            ?: parentDir.createFile("text/markdown", fileName)
            ?: throw IOException("Could not create sync file: $relativePath")

        // Use "wt" (write + truncate) to cleanly overwrite in place without leaving trailing bytes
        val out = context.contentResolver.openOutputStream(target.uri, "wt")
            ?: context.contentResolver.openOutputStream(target.uri, "w")
            ?: throw IOException("Could not open output stream for: $relativePath")
        out.use { stream ->
            stream.write(content.toByteArray(Charsets.UTF_8))
            stream.flush()
        }
    }

    override suspend fun exists(relativePath: String): Boolean {
        return navigate(relativePath, createDirs = false)?.exists() == true
    }

    companion object {
        fun fromUriString(context: Context, uriString: String?): DocumentFileSyncDirectory? {
            if (uriString.isNullOrBlank()) return null
            val uri = Uri.parse(uriString)
            val root = if (uri.scheme == "content") {
                DocumentFile.fromTreeUri(context, uri)
            } else {
                val path = uri.path ?: return null
                DocumentFile.fromFile(File(path))
            }
            if (root == null || !root.exists() || !root.isDirectory) return null
            return DocumentFileSyncDirectory(context, root)
        }
    }
}
