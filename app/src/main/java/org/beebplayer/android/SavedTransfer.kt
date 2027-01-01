// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.app.AlertDialog
import android.util.AtomicFile
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

internal class SavedTransfer(
    private val activity: ComponentActivity,
    private val store: LocalStore,
    private val resolve: (List<Programme>) -> List<Programme>
) {
    private val createFile = activity.registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) export { bytes ->
            val output = activity.contentResolver.openOutputStream(uri, "wt") ?: error("File unavailable")
            output.use { it.write(bytes) }
            "Saved programmes exported."
        }
    }
    private val openFile = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) read { activity.contentResolver.openInputStream(uri) ?: error("File unavailable") }
    }

    fun show() {
        val options = arrayOf("Export with file picker…", "Import with file picker…", "Export to TV transfer folder", "Import from TV transfer folder")
        AlertDialog.Builder(activity).setTitle("Transfer saved programmes").setItems(options) { _, index ->
            when (index) {
                0 -> runCatching { createFile.launch(SavedListFile.NAME) }.onFailure { message("File picker unavailable. Use the TV transfer folder.") }
                1 -> runCatching { openFile.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }.onFailure { message("File picker unavailable. Use the TV transfer folder.") }
                2 -> withTransferFile { file ->
                    AlertDialog.Builder(activity).setTitle("Export saved programmes?")
                        .setMessage("Write to ${file.path}? This replaces any previous export at that location.")
                        .setNegativeButton("Cancel", null).setPositiveButton("Export") { _, _ ->
                            export { bytes ->
                                val atomic = AtomicFile(file)
                                val output = atomic.startWrite()
                                try { output.write(bytes); atomic.finishWrite(output) }
                                catch (e: Exception) { atomic.failWrite(output); throw e }
                                "Saved programmes exported to ${file.path}"
                            }
                        }.show()
                }
                3 -> withTransferFile { file ->
                    if (file.isFile) read { AtomicFile(file).openRead() }
                    else message("Copy ${SavedListFile.NAME} to ${file.parent} and select Import again.")
                }
            }
        }.show()
    }

    private fun withTransferFile(action: (File) -> Unit) {
        val dir = activity.getExternalFilesDir("transfer")
        if (dir == null) message("TV transfer storage is unavailable.") else action(File(dir, SavedListFile.NAME))
    }

    private fun export(write: (ByteArray) -> String) {
        val shows = store.saved()
        runTransfer("Could not export saved programmes.", { write(SavedListFile.encode(shows)) }, ::message)
    }

    private fun read(open: () -> InputStream) {
        runTransfer("Could not read this Beeb Saved list.", { resolve(open().use(SavedListFile::read)) }) { shows ->
            val existing = store.saved().mapTo(mutableSetOf()) { it.id }
            val count = shows.count { it.id !in existing }
            if (count == 0) message("This file contains no new saved programmes.")
            else AlertDialog.Builder(activity).setTitle("Import saved programmes?")
                .setMessage("Add $count to Saved and keep your existing programmes?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Import") { _, _ -> message("Added ${store.addSaved(shows)} to Saved.") }.show()
        }
    }

    private fun <T> runTransfer(error: String, work: () -> T, finished: (T) -> Unit) {
        activity.lifecycleScope.launch {
            val result = try { withContext(Dispatchers.IO) { work() } }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { message(error); return@launch }
            finished(result)
        }
    }

    private fun message(text: String) {
        if (!activity.isFinishing) AlertDialog.Builder(activity).setMessage(text).setPositiveButton("OK", null).show()
    }
}
