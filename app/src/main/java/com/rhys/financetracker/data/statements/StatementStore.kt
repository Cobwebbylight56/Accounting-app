package com.rhys.financetracker.data.statements

import android.content.Context
import android.net.Uri
import com.rhys.financetracker.di.IoDispatcher
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * The statements themselves — the PDFs and CSVs, as they came from the bank —
 * kept in the app's own storage, where no other app can read them. They stay
 * when the original is cleared out of Downloads, and never leave the phone
 * unless one is opened or shared from here.
 */
@Singleton
class StatementStore @Inject constructor(
    private val context: Context,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {
    private val folder: File get() = File(context.filesDir, FOLDER).apply { mkdirs() }

    /** Keeps a copy of the statement at [uri], called [fileName]. Its name here, or null when it couldn't be read. */
    suspend fun keep(uri: Uri, fileName: String): String? = withContext(ioDispatcher) {
        val ending = fileName.substringAfterLast('.', "").lowercase().filter { it.isLetterOrDigit() }.take(MAX_ENDING)
            .ifEmpty { if (context.contentResolver.getType(uri) == "application/pdf") "pdf" else "txt" }
        val kept = File(folder, "${UUID.randomUUID()}.$ending")
        val partial = File(folder, kept.name + ".part")
        val copied = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input -> partial.outputStream().use { input.copyTo(it) } } != null &&
                partial.length() > 0 && partial.renameTo(kept)
        }.getOrDefault(false)
        partial.delete()
        kept.name.takeIf { copied }
    }

    /** The file kept as [name], when it's still there. */
    fun file(name: String): File? = File(folder, File(name).name).takeIf { it.isFile }

    fun delete(name: String) {
        file(name)?.delete()
    }

    /** Clears out any file no statement has any more: undone, or its account deleted. */
    suspend fun clearUp(stillUsed: List<String>) = withContext(ioDispatcher) {
        val used = stillUsed.toSet()
        // One being imported this minute isn't recorded yet.
        val before = System.currentTimeMillis() - A_WHILE_MILLIS
        folder.listFiles().orEmpty().filter { it.name !in used && it.lastModified() < before }.forEach { it.delete() }
    }

    /** Every statement kept, for Clear all data. */
    fun deleteAll() {
        File(context.filesDir, FOLDER).deleteRecursively()
    }

    private companion object {
        const val FOLDER = "statements"
        const val MAX_ENDING = 5
        const val A_WHILE_MILLIS = 60 * 60 * 1000L
    }
}
