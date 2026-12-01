package com.movierecap.platform.tts.nara

import android.content.Context
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * On-device storage for the Nara Mini v1 graphs. The model is not bundled
 * (185 MB per voice); it is fetched once from HuggingFace and kept in the app's
 * files directory, so afterwards synthesis is fully offline.
 */
class NaraModelStore(private val context: Context) {

    private val root = File(context.filesDir, "nara")

    /**
     * Voices shipped inside the APK (assets/nara/<voice>/...) are copied out on
     * first use instead of being downloaded, so a bundled voice works with no
     * network at all.
     */
    private fun copyFromAssets(voiceId: String, f: NaraModelFile, target: File): Boolean =
        runCatching {
            context.assets.open("nara/$voiceId/${f.fileName}").use { input ->
                target.outputStream().use { out -> input.copyTo(out) }
            }
            target.length() >= f.minBytes
        }.getOrDefault(false)

    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    fun voiceDir(voiceId: String): File = File(root, voiceId)

    fun file(voiceId: String, file: NaraModelFile): File = File(voiceDir(voiceId), file.fileName)

    fun isReady(voiceId: String): Boolean = NaraModelFile.entries.all { f ->
        file(voiceId, f).let { it.isFile && it.length() >= f.minBytes }
    }

    /** Downloads whatever is missing, reporting 0..1 progress per voice. */
    suspend fun ensureDownloaded(
        voiceId: String,
        onProgress: (Float) -> Unit = {},
    ): Boolean = withContext(Dispatchers.IO) {
        val missing = NaraModelFile.entries.filterNot { f ->
            file(voiceId, f).let { it.isFile && it.length() >= f.minBytes }
        }
        if (missing.isEmpty()) {
            onProgress(1f)
            return@withContext true
        }
        val totalBytes = missing.sumOf { expectedBytes(it) }
        var doneBytes = 0L
        for (f in missing) {
            val target = file(voiceId, f)
            target.parentFile?.mkdirs()
            val partial = File(target.parentFile, "${target.name}.part")
            // Bundled voice: copy from assets, no download.
            if (copyFromAssets(voiceId, f, partial) && partial.renameTo(target)) {
                doneBytes += expectedBytes(f)
                onProgress((doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f))
                continue
            }
            partial.delete()
            val request = Request.Builder().url(NaraVoices.url(voiceId, f)).build()
            try {
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    val body = response.body ?: throw IOException("empty body")
                    val contentLength = body.contentLength().coerceAtLeast(0L)
                    body.byteStream().use { input ->
                        partial.outputStream().use { out ->
                            val buf = ByteArray(256 * 1024)
                            var read: Int
                            while (input.read(buf).also { read = it } > 0) {
                                out.write(buf, 0, read)
                                doneBytes += read
                                val denom = if (totalBytes > 0) totalBytes else contentLength * missing.size
                                if (denom > 0) onProgress((doneBytes.toFloat() / denom).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                partial.delete()
                throw e
            }
            if (!partial.renameTo(target)) {
                partial.delete()
                throw IOException("could not store ${target.name}")
            }
        }
        val ok = isReady(voiceId)
        onProgress(if (ok) 1f else 0f)
        ok
    }

    /** True when the voice ships inside the APK (no download needed). */
    fun isBundled(voiceId: String): Boolean = runCatching {
        context.assets.list("nara/$voiceId")?.isNotEmpty() == true
    }.getOrDefault(false)

    fun delete(voiceId: String) {
        voiceDir(voiceId).deleteRecursively()
    }

    private fun expectedBytes(f: NaraModelFile): Long = f.minBytes
}
