package com.personalai.app.data.shared

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/**
 * Shared on-device models: one download, every app.
 *
 * Each of the user's AI apps (Personal AI, Wander, ...) exposes the model files it has downloaded
 * through a read-only [SharedModelsProvider], discoverable by [ACTION]. The others list them with
 * [SharedModelsClient] and load them straight from the owning app's storage through a file
 * descriptor, so a 3 GB model is never downloaded or stored twice.
 *
 * Only finished model files (.gguf / .bin) in the app's models folder are served, read-only.
 * Model weights are public downloads, so nothing private is exposed.
 *
 * This file is kept identical across the apps; the protocol is the constants below.
 */
object SharedModelsContract {
    /** Intent action a provider declares so other apps can find it. */
    const val ACTION = "com.oshal.ai.action.SHARED_MODELS"
    const val PATH = "models"
    const val COL_FILE = "file_name"
    const val COL_NAME = "display_name"
    const val COL_KIND = "kind"
    const val COL_SIZE = "size_bytes"
    val COLUMNS = arrayOf(COL_FILE, COL_NAME, COL_KIND, COL_SIZE)

    /** "chat" (GGUF language model), "vision" (multimodal projector) or "speech" (Whisper). */
    fun kindOf(fileName: String): String = when {
        fileName.endsWith(".bin") -> "speech"
        fileName.contains("mmproj", ignoreCase = true) || fileName.contains("vision", ignoreCase = true) -> "vision"
        else -> "chat"
    }
}

/** Serves this app's downloaded models to the user's other AI apps. Subclass to supply names. */
abstract class SharedModelsProvider : ContentProvider() {

    /** A friendly name for a model file this app knows, e.g. "Gemma 4 E2B". */
    protected abstract fun displayName(fileName: String): String?

    private fun modelsDir(): File = File(requireNotNull(context).filesDir, "models")

    private fun servable(): List<File> = modelsDir().listFiles().orEmpty()
        .filter { it.isFile && it.length() > 0 && (it.name.endsWith(".gguf") || it.name.endsWith(".bin")) }

    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val cursor = MatrixCursor(SharedModelsContract.COLUMNS)
        servable().forEach { f ->
            cursor.addRow(arrayOf<Any>(f.name, displayName(f.name) ?: f.nameWithoutExtension, SharedModelsContract.kindOf(f.name), f.length()))
        }
        return cursor
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Shared models are read-only")
        val name = uri.lastPathSegment ?: throw FileNotFoundException("No model named")
        // Only files that are listed: no paths, no partial downloads, nothing outside the folder.
        val file = servable().firstOrNull { it.name == name } ?: throw FileNotFoundException(name)
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String = "application/octet-stream"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
}

/** A model another app on this phone has downloaded and shares. */
data class SharedModel(
    val packageName: String,
    val appName: String,
    val authority: String,
    val fileName: String,
    val displayName: String,
    val kind: String,
    val sizeBytes: Long,
) {
    val uri: Uri get() = Uri.parse("content://$authority/${SharedModelsContract.PATH}/$fileName")
}

/** Finds and opens models shared by the user's other AI apps. */
class SharedModelsClient(context: Context) {
    private val appContext = context.applicationContext
    @Volatile private var cache: Pair<Long, List<SharedModel>>? = null

    /** Every model other apps share right now (cached for a few seconds). */
    fun list(fresh: Boolean = false): List<SharedModel> {
        val now = System.currentTimeMillis()
        cache?.let { (at, models) -> if (!fresh && now - at < CACHE_MS) return models }
        val pm = appContext.packageManager
        val providers = runCatching { pm.queryIntentContentProviders(Intent(SharedModelsContract.ACTION), PackageManager.MATCH_ALL) }.getOrDefault(emptyList())
        val models = providers.mapNotNull { it.providerInfo }
            .filter { it.packageName != appContext.packageName && it.exported }
            .flatMap { info ->
                val appName = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(info.packageName, 0)).toString() }.getOrDefault(info.packageName)
                val authority = info.authority.split(';').first()
                runCatching {
                    appContext.contentResolver.query(Uri.parse("content://$authority/${SharedModelsContract.PATH}"), SharedModelsContract.COLUMNS, null, null, null)?.use { c ->
                        buildList {
                            while (c.moveToNext()) {
                                add(SharedModel(info.packageName, appName, authority, c.getString(0), c.getString(1), c.getString(2), c.getLong(3)))
                            }
                        }
                    }.orEmpty()
                }.getOrDefault(emptyList())
            }
        cache = now to models
        return models
    }

    /** A shared copy of [fileName] from any other app, if one exists. */
    fun find(fileName: String): SharedModel? = list().firstOrNull { it.fileName == fileName }

    /** Opens a shared model for reading. The caller owns the returned descriptor. */
    fun open(model: SharedModel): ParcelFileDescriptor? =
        runCatching { appContext.contentResolver.openFileDescriptor(model.uri, "r") }.getOrNull()

    private companion object {
        const val CACHE_MS = 15_000L
    }
}
