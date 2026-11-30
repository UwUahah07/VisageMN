package com.visagemn

import android.content.Context
import androidx.documentfile.provider.DocumentFile

/** Copies/moves user-authorized SAF files and folders without requesting broad storage access. */
class SafFileOperations(private val context: Context) {
    fun copyOrMove(selected: List<DocumentFile>, destination: DocumentFile, move: Boolean): String {
        require(selected.isNotEmpty()) { "Select at least one item first." }
        require(destination.isDirectory) { "Choose a destination folder." }
        val sources = selected.distinctBy { it.uri }
        require(sources.none { source -> source.isDirectory && isSameOrDescendant(destination, source) }) {
            "A folder cannot be copied or moved into itself or one of its subfolders."
        }
        if (move) require(sources.none { it.parentFile?.uri == destination.uri }) {
            "The destination is already the item's current folder."
        }

        var completed = 0
        sources.forEach { source ->
            val sourceName = source.name?.takeIf(String::isNotBlank) ?: "item"
            val copy = copyNode(source, destination, uniqueName(destination, sourceName))
            try {
                if (move) deleteRecursively(source)
                completed++
            } catch (error: Throwable) {
                deleteRecursively(copy)
                throw error
            }
        }
        return "${if (move) "Moved" else "Copied"} $completed item${if (completed == 1) "" else "s"}"
    }

    private fun copyNode(source: DocumentFile, parent: DocumentFile, name: String): DocumentFile {
        if (source.isDirectory) {
            val directory = parent.createDirectory(name) ?: error("Could not create folder $name")
            try {
                source.listFiles().forEach { child ->
                    val childName = child.name?.takeIf(String::isNotBlank) ?: "item"
                    copyNode(child, directory, uniqueName(directory, childName))
                }
                return directory
            } catch (error: Throwable) {
                deleteRecursively(directory)
                throw error
            }
        }

        val output = parent.createFile(source.type ?: "application/octet-stream", name)
            ?: error("Could not create $name")
        try {
            val input = context.contentResolver.openInputStream(source.uri) ?: error("Could not read $name")
            val target = context.contentResolver.openOutputStream(output.uri) ?: error("Could not write $name")
            input.use { sourceStream -> target.use { targetStream -> sourceStream.copyTo(targetStream) } }
            return output
        } catch (error: Throwable) {
            output.delete()
            throw error
        }
    }

    private fun isSameOrDescendant(candidate: DocumentFile, ancestor: DocumentFile): Boolean {
        var current: DocumentFile? = candidate
        var depth = 0
        while (current != null && depth++ < MAX_PARENT_DEPTH) {
            if (current.uri == ancestor.uri) return true
            current = current.parentFile
        }
        return false
    }

    private fun deleteRecursively(file: DocumentFile) {
        if (file.isDirectory) file.listFiles().forEach(::deleteRecursively)
        check(file.delete()) { "Could not remove ${file.name ?: "item"}" }
    }

    private fun uniqueName(directory: DocumentFile, original: String): String {
        if (directory.findFile(original) == null) return original
        val dot = original.lastIndexOf('.')
        val stem = if (dot > 0) original.substring(0, dot) else original
        val extension = if (dot > 0) original.substring(dot) else ""
        var index = 1
        while (directory.findFile("$stem ($index)$extension") != null) index++
        return "$stem ($index)$extension"
    }

    private companion object { const val MAX_PARENT_DEPTH = 10_000 }
}
