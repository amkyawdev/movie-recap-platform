package com.movierecap.platform.downloader

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileIntegrityVerifierTest {

    private val verifier = FileIntegrityVerifier()

    @Test
    fun verifiesMatchingSha256() {
        runBlocking {
            val file = File(Files.createTempDirectory("fi").toFile(), "a.bin")
            file.writeBytes("hello world".toByteArray())
            val sha = verifier.sha256(file)
            // echo -n "hello world" | sha256sum
            assertTrue(verifier.verify(file, "b94d27b9934d3e08a52e52d7da7dabfac484efe37a5380ee9088f7ace2efcde9"))
            assertTrue(sha == "b94d27b9934d3e08a52e52d7da7dabfac484efe37a5380ee9088f7ace2efcde9")
            file.delete()
        }
    }

    @Test
    fun rejectsCorruptFile() {
        runBlocking {
            val file = File(Files.createTempDirectory("fi").toFile(), "b.bin")
            file.writeBytes("tampered".toByteArray())
            assertFalse(verifier.verify(file, "b94d27b9934d3e08a52e52d7da7dabfac484efe37a5380ee9088f7ace2efcde9"))
            file.delete()
        }
    }

    @Test
    fun rejectsBlankChecksum() {
        runBlocking {
            val file = File(Files.createTempDirectory("fi").toFile(), "c.bin")
            file.writeBytes("x".toByteArray())
            assertFalse(verifier.verify(file, ""))
            file.delete()
        }
    }
}