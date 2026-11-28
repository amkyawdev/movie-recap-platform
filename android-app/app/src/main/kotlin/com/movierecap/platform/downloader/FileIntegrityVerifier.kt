package com.movierecap.platform.downloader

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * SHA-256 verifier. Downloaded artifacts are never activated until their digest
 * matches the manifest checksum; unverified files are discarded.
 */
class FileIntegrityVerifier {
    suspend fun sha256(file: File): String = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    suspend fun verify(file: File, expectedSha256: String): Boolean {
        if (expectedSha256.isBlank()) return false
        val actual = sha256(file)
        return expectedSha256.equals(actual, ignoreCase = true)
    }
}