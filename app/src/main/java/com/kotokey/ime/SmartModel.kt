package com.kotokey.ime

import android.os.Build
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Gemini Nano on the phone (Android AICore), through ML Kit's Prompt API.
 * Free, private and offline: nothing is sent to a server. Only some recent phones have it;
 * everywhere else [checkStatus] reports [UNAVAILABLE] and KotoKey keeps its offline features.
 * A small Java-friendly wrapper: callbacks run on the main thread.
 */
object SmartModel {
    const val UNSUPPORTED = -1
    const val UNAVAILABLE = 0
    const val DOWNLOADABLE = 1
    const val DOWNLOADING = 2
    const val AVAILABLE = 3

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** Gemini Nano handles one request at a time; queue ours instead of getting BUSY errors. */
    private val lock = Mutex()
    @Volatile private var model: GenerativeModel? = null

    private fun client(): GenerativeModel {
        model?.let { return it }
        val created = Generation.getClient()
        model = created
        return created
    }

    @JvmStatic
    fun checkStatus(callback: SmartCallback.Status) {
        // AICore exists only on Android 12+ phones; skip the library completely on older ones.
        if (Build.VERSION.SDK_INT < 31) { callback.onStatus(UNSUPPORTED); return }
        scope.launch {
            val status = try {
                when (client().checkStatus()) {
                    FeatureStatus.AVAILABLE -> AVAILABLE
                    FeatureStatus.DOWNLOADABLE -> DOWNLOADABLE
                    FeatureStatus.DOWNLOADING -> DOWNLOADING
                    else -> UNAVAILABLE
                }
            } catch (t: Throwable) {
                UNAVAILABLE
            }
            callback.onStatus(status)
        }
    }

    @JvmStatic
    fun download(callback: SmartCallback.Download) {
        if (Build.VERSION.SDK_INT < 31) { callback.onProgress(0, 0, true, "Not supported on this Android version"); return }
        scope.launch {
            var total = 0L
            try {
                client().download().collect { status ->
                    when (status) {
                        is DownloadStatus.DownloadStarted -> { total = status.bytesToDownload; callback.onProgress(0, total, false, null) }
                        is DownloadStatus.DownloadProgress -> callback.onProgress(status.totalBytesDownloaded, total, false, null)
                        is DownloadStatus.DownloadFailed -> callback.onProgress(0, total, true, status.e.message ?: "Download failed")
                        is DownloadStatus.DownloadCompleted -> callback.onProgress(total, total, true, null)
                        else -> {}
                    }
                }
            } catch (t: Throwable) {
                callback.onProgress(0, total, true, t.message ?: "Download failed")
            }
        }
    }

    /** One prompt, one answer. */
    @JvmStatic
    fun generate(prompt: String, callback: SmartCallback) {
        if (Build.VERSION.SDK_INT < 31) { callback.onError("Smart mode isn't available on this phone"); return }
        scope.launch {
            try {
                var skipped = false
                val text = lock.withLock {
                    // Requests queue while the model is busy; drop ones made stale by more typing.
                    if (!callback.wanted()) { skipped = true; null }
                    else client().generateContent(prompt).candidates.firstOrNull()?.text
                }
                if (skipped) return@launch
                if (text.isNullOrBlank()) callback.onError("No answer") else callback.onResult(text.trim())
            } catch (t: Throwable) {
                callback.onError((t.javaClass.simpleName + ": " + (t.message ?: "")).trim())
            }
        }
    }

    @JvmStatic
    fun close() {
        try { model?.close() } catch (_: Throwable) {}
        model = null
    }
}
