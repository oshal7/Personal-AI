package com.personalai.app.data.repository

import android.content.Context
import com.personalai.app.domain.model.ModelInfo
import com.personalai.app.domain.model.ModelKind
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request

sealed class DownloadProgress {
    data class InProgress(val bytesRead: Long, val totalBytes: Long) : DownloadProgress()
    data class Failed(val message: String) : DownloadProgress()
    data object Complete : DownloadProgress()
}

/**
 * Downloads and caches model files in app-private storage; never re-downloads a file
 * that's already present and valid. Mobile connections regularly drop multi-GB transfers
 * mid-stream, so a failed download keeps its `.part` file and resumes via an HTTP Range
 * request on the next attempt instead of restarting from zero.
 */
class ModelRepository(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(2, TimeUnit.MINUTES)
        .writeTimeout(2, TimeUnit.MINUTES)
        .retryOnConnectionFailure(true)
        .build()

    private val modelsDir: File
        get() = File(context.filesDir, "models").apply { mkdirs() }

    fun localFile(model: ModelInfo): File = File(modelsDir, model.fileName)

    fun isDownloaded(model: ModelInfo): Boolean = localFile(model).let { it.exists() && it.length() > 0 }

    /** Models the user's other AI apps (e.g. Wander) downloaded and share. */
    val shared = com.personalai.app.data.shared.SharedModelsClient(context)

    /** Another app's copy of [model], used instead of downloading it again. Chat models only. */
    fun sharedCopy(model: ModelInfo): com.personalai.app.data.shared.SharedModel? =
        if (model.kind == ModelKind.CHAT && !isDownloaded(model)) shared.find(model.fileName) else null

    /** True when [model] can be used: downloaded here, or shared by another app on this phone. */
    fun isAvailable(model: ModelInfo): Boolean = isDownloaded(model) || sharedCopy(model) != null

    private val _downloadState = MutableStateFlow<DownloadProgress?>(null)

    /**
     * Published from whichever coroutine is actually running the download (normally the
     * foreground service), so any observer — the service itself, or a ViewModel that gets
     * recreated after the Activity is torn down — sees the same in-flight progress.
     */
    val downloadState: StateFlow<DownloadProgress?> = _downloadState.asStateFlow()

    private val _currentDownload = MutableStateFlow<ModelInfo?>(null)

    /** Which model [downloadState] currently refers to, or null when nothing is downloading. */
    val currentDownload: StateFlow<ModelInfo?> = _currentDownload.asStateFlow()

    private val _queuedDownloads = MutableStateFlow<List<ModelInfo>>(emptyList())

    /** Models waiting for [currentDownload] to finish. */
    val queuedDownloads: StateFlow<List<ModelInfo>> = _queuedDownloads.asStateFlow()

    private val _downloadErrors = MutableStateFlow<Map<String, String>>(emptyMap())

    /** Why each model's last download failed, by model id. Cleared when it's tried again. */
    val downloadErrors: StateFlow<Map<String, String>> = _downloadErrors.asStateFlow()

    private val downloadLock = Any()
    private var activeDownload: Job? = null

    /**
     * Starts downloading [model] on [scope]. If a download is already running, [model] waits its
     * turn (unless it's the one running) and the running job is returned; it covers the whole
     * queue. Safe to call repeatedly (e.g. once from the service's `onStartCommand` and once from
     * a UI retry tap).
     */
    fun ensureBackgroundDownload(model: ModelInfo, scope: CoroutineScope): Job = synchronized(downloadLock) {
        activeDownload?.takeIf { it.isActive }?.let { running ->
            if (_currentDownload.value?.id != model.id && _queuedDownloads.value.none { it.id == model.id }) {
                _queuedDownloads.value += model
            }
            return running
        }
        begin(model)
        scope.launch {
            var next: ModelInfo? = model
            while (next != null) {
                val downloading = next
                download(downloading).collect { progress ->
                    if (progress is DownloadProgress.Failed) _downloadErrors.value += (downloading.id to progress.message)
                    _downloadState.value = progress
                }
                next = takeNextQueued()
            }
        }.also { activeDownload = it }
    }

    /** Resets the shared state so nobody mistakes the previous download's "Complete" for this one's. */
    private fun begin(model: ModelInfo) {
        _downloadErrors.value -= model.id
        _downloadState.value = DownloadProgress.InProgress(0, model.approxSizeBytes)
        _currentDownload.value = model
    }

    private fun takeNextQueued(): ModelInfo? = synchronized(downloadLock) {
        val next = _queuedDownloads.value.firstOrNull()
        if (next == null) {
            _currentDownload.value = null
            activeDownload = null
        } else {
            _queuedDownloads.value = _queuedDownloads.value.drop(1)
            begin(next)
        }
        next
    }

    fun download(model: ModelInfo): Flow<DownloadProgress> = flow {
        val destination = localFile(model)
        val partial = File(modelsDir, "${model.fileName}.part")
        val alreadyOnDisk = if (partial.exists()) partial.length() else 0L

        try {
            val requestBuilder = Request.Builder().url(model.downloadUrl)
            if (alreadyOnDisk > 0) {
                requestBuilder.header("Range", "bytes=$alreadyOnDisk-")
            }

            client.newCall(requestBuilder.build()).execute().use { response ->
                if (response.code == 416) {
                    // Our partial file doesn't match what the server has anymore; clear it
                    // so the next retry starts a clean download instead of looping forever.
                    partial.delete()
                    emit(DownloadProgress.Failed("Resume point no longer valid — tap retry to restart the download"))
                    return@flow
                }

                val resuming = alreadyOnDisk > 0 && response.code == 206
                if (alreadyOnDisk > 0 && !resuming) {
                    // Server ignored our Range request and is sending the full file again.
                    partial.delete()
                }

                if (!response.isSuccessful) {
                    emit(DownloadProgress.Failed("HTTP ${response.code}"))
                    return@flow
                }
                val body = response.body ?: run {
                    emit(DownloadProgress.Failed("Empty response body"))
                    return@flow
                }

                val baseBytes = if (resuming) alreadyOnDisk else 0L
                val remainingBytes = body.contentLength().takeIf { it > 0 }
                    ?: (model.approxSizeBytes - baseBytes).coerceAtLeast(0)
                val totalBytes = baseBytes + remainingBytes

                body.byteStream().use { input ->
                    FileOutputStream(partial, resuming).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var bytesRead = baseBytes
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            bytesRead += read
                            emit(DownloadProgress.InProgress(bytesRead, totalBytes))
                        }
                    }
                }
            }

            if (model.sha256.isNotBlank() && !verifyChecksum(partial, model.sha256)) {
                partial.delete()
                emit(DownloadProgress.Failed("Checksum mismatch"))
                return@flow
            }

            partial.renameTo(destination)
            emit(DownloadProgress.Complete)
        } catch (e: Exception) {
            // Keep the partial file on disk: a retry resumes from here instead of
            // re-downloading the whole model after a dropped mobile connection.
            emit(DownloadProgress.Failed(e.message ?: "Unknown error"))
        }
    }.flowOn(Dispatchers.IO)

    fun delete(model: ModelInfo) = model.downloads.forEach {
        localFile(it).delete()
        File(modelsDir, "${it.fileName}.part").delete()
    }

    private fun verifyChecksum(file: File, expectedSha256: String): Boolean {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        return actual.equals(expectedSha256, ignoreCase = true)
    }
}
