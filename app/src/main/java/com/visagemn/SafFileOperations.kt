package com.visagemn

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile

/** Copy/move explicitly selected files into a SAF directory chosen by the user. */
class SafFileOperations(private val context: Context) {
    fun copyOrMove(selected: List<Uri>, destination: DocumentFile, move: Boolean): String {
        require(selected.isNotEmpty()) { "Select at least one file first." }
        require(destination.isDirectory) { "Choose a destination folder." }

        var completed = 0
        selected.forEach { uri ->
            val source = DocumentFile.fromSingleUri(context, uri) ?: error("Could not access a selected file")
            require(!source.isDirectory) { "Only files can be copied or moved." }
            val sourceName = source.name?.takeIf(String::isNotBlank) ?: "file"
            val destinationName = uniqueName(destination, sourceName)
            val output = destination.createFile(source.type ?: "application/octet-stream", destinationName)
                ?: error("Could not create $destinationName")

            try {
                val input = context.contentResolver.openInputStream(source.uri) ?: error("Could not read $sourceName")
                val target = context.contentResolver.openOutputStream(output.uri) ?: error("Could not write $destinationName")
                input.use { sourceStream -> target.use { targetStream -> sourceStream.copyTo(targetStream) } }
                if (move && !source.delete()) error("Copied $sourceName, but could not remove the original")
                completed++
            } catch (error: Throwable) {
                // If a move failed before removing the source, remove the incomplete or duplicate copy.
                if (output.exists() && (source.exists() || !move)) output.delete()
                throw error
            }
        }
        return "${if (move) "Moved" else "Copied"} $completed file${if (completed == 1) "" else "s"}"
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
}
