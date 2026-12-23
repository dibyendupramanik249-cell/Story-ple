package com.example.data

import com.example.engine.Lfm2Constants
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class GgufModelDownloader {
    private val client = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var activeCall: Call? = null
    private val cancelled = AtomicBoolean(false)

    fun cancel() {
        cancelled.set(true)
        activeCall?.cancel()
    }

    fun download(
        url: String = Lfm2Constants.MODEL_DOWNLOAD_URL,
        destinationFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): File {
        cancelled.set(false)
        destinationFile.parentFile?.mkdirs()
        val partFile = File(destinationFile.parentFile, "${destinationFile.name}.part")

        var existingBytes = if (partFile.exists()) partFile.length() else 0L
        if (existingBytes >= Lfm2Constants.EXPECTED_MODEL_BYTES && hasValidGgufMagic(partFile)) {
            finalizePart(partFile, destinationFile)
            onProgress(destinationFile.length(), destinationFile.length())
            return destinationFile
        }

        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", "StoryPLE-Android/1.0")
        if (existingBytes > 0L) {
            reqBuilder.header("Range", "bytes=$existingBytes-")
        }

        val call = client.newCall(reqBuilder.build())
        activeCall = call

        try {
            call.execute().use { response ->
                val isResume = response.code == 206
                if (!response.isSuccessful && !isResume) {
                    if (response.code == 416 && partFile.exists()) {
                        // Range not satisfiable: start fresh
                        partFile.delete()
                        existingBytes = 0L
                        throw IOException("Partial download reset. Tap Retry to download cleanly.")
                    }
                    throw IOException("Download failed (HTTP ${response.code})")
                }

                val body = response.body ?: throw IOException("Empty download response")
                val contentLength = body.contentLength()
                val totalBytes = when {
                    isResume && contentLength > 0L -> existingBytes + contentLength
                    contentLength > 0L -> contentLength
                    else -> Lfm2Constants.EXPECTED_MODEL_BYTES
                }

                var downloaded = if (isResume) existingBytes else 0L
                val append = isResume
                onProgress(downloaded, totalBytes)

                body.byteStream().use { input ->
                    FileOutputStream(partFile, append).use { output ->
                        val buffer = ByteArray(256 * 1024)
                        var lastEmitMs = 0L
                        while (true) {
                            if (cancelled.get()) {
                                throw DownloadCancelledException()
                            }
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (read == 0) continue
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= 80L || downloaded >= totalBytes) {
                                lastEmitMs = now
                                onProgress(downloaded, totalBytes)
                            }
                        }
                        output.flush()
                    }
                }

                if (cancelled.get()) {
                    throw DownloadCancelledException()
                }
                if (!hasValidGgufMagic(partFile)) {
                    partFile.delete()
                    throw IOException("Downloaded file does not have a valid GGUF header")
                }

                finalizePart(partFile, destinationFile)
                onProgress(destinationFile.length(), destinationFile.length())
                return destinationFile
            }
        } catch (e: IOException) {
            if (cancelled.get()) {
                throw DownloadCancelledException()
            }
            throw e
        } finally {
            activeCall = null
        }
    }

    private fun finalizePart(partFile: File, destFile: File) {
        if (destFile.exists()) {
            destFile.delete()
        }
        if (!partFile.renameTo(destFile)) {
            partFile.copyTo(destFile, overwrite = true)
            partFile.delete()
        }
    }

    companion object {
        fun hasValidGgufMagic(file: File): Boolean {
            if (!file.exists() || file.length() < 24L) return false
            return runCatching {
                FileInputStream(file).use { fis ->
                    val magic = ByteArray(4)
                    fis.read(magic) == 4 &&
                        magic[0] == 'G'.code.toByte() &&
                        magic[1] == 'G'.code.toByte() &&
                        magic[2] == 'U'.code.toByte() &&
                        magic[3] == 'F'.code.toByte()
                }
            }.getOrDefault(false)
        }
    }
}

class DownloadCancelledException : IOException("Download cancelled")
