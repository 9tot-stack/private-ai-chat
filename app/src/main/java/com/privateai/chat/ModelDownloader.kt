package com.privateai.chat

import com.privateai.chat.core.ModelSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

/**
 * Downloads a model once into the app's private storage. Resumes a partial download.
 * This and web search are the only network requests the app makes.
 */
class ModelDownloader(private val modelsDir: File) {

    init { modelsDir.mkdirs() }

    fun fileFor(spec: ModelSpec) = File(modelsDir, spec.fileName)

    fun isDownloaded(spec: ModelSpec): Boolean = fileFor(spec).let { it.exists() && it.length() >= spec.minValidBytes }

    fun hasSpaceFor(spec: ModelSpec): Boolean {
        val already = File(modelsDir, spec.fileName + ".part").length()
        return modelsDir.usableSpace > (spec.approxBytes - already) + 200L * 1024 * 1024
    }

    fun delete(spec: ModelSpec) {
        fileFor(spec).delete()
        File(modelsDir, spec.fileName + ".part").delete()
    }

    /** [onProgress] gets (downloaded bytes, total bytes). Throws on failure; cancellable. */
    suspend fun download(spec: ModelSpec, onProgress: (Long, Long) -> Unit) = withContext(Dispatchers.IO) {
        val part = File(modelsDir, spec.fileName + ".part")
        var url = URL(spec.url)
        var redirects = 0
        while (true) {
            val existing = if (part.exists()) part.length() else 0L
            val c = url.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "PrivateAIChat-Android")
            if (existing > 0) c.setRequestProperty("Range", "bytes=$existing-")
            try {
                val code = c.responseCode
                if (code in 300..399) {
                    val location = c.getHeaderField("Location") ?: throw IllegalStateException("bad redirect")
                    url = URL(url, location)
                    if (++redirects > 8) throw IllegalStateException("too many redirects")
                    continue
                }
                val append = code == HttpURLConnection.HTTP_PARTIAL
                if (code != HttpURLConnection.HTTP_OK && !append) {
                    if (code == 416) { part.delete(); continue } // range no longer valid, restart
                    throw IllegalStateException("HTTP $code")
                }
                val start = if (append) existing else 0L
                val total = start + c.contentLengthLong.coerceAtLeast(0L)
                c.inputStream.use { input ->
                    FileOutputStream(part, append).use { out ->
                        val buf = ByteArray(256 * 1024)
                        var done = start
                        var lastReport = 0L
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (done - lastReport > 2L * 1024 * 1024) { onProgress(done, total); lastReport = done }
                        }
                        onProgress(done, total)
                    }
                }
                break
            } finally {
                c.disconnect()
            }
        }
        if (part.length() < spec.minValidBytes) {
            part.delete()
            throw IllegalStateException("downloaded file is too small")
        }
        if (!part.renameTo(fileFor(spec))) throw IllegalStateException("could not save model")
    }
}
