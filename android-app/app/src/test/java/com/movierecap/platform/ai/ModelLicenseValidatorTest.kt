package com.movierecap.platform.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelLicenseValidatorTest {

    @Test
    fun reviewedDefaultsAreAccepted() {
        val problems = ModelLicenseValidator.validate(
            mapOf(
                "whisper" to "openai/whisper-large-v3-turbo",
                "summarization" to "google/mt5-base",
                "tts" to "coqui/XTTS-v2",
                "vision" to "openai/clip-vit-large-patch14",
            ),
        )
        assertTrue("reviewed defaults should be accepted: $problems", problems.isEmpty())
    }

    @Test
    fun unknownRoleIsFlagged() {
        val problems = ModelLicenseValidator.validate(mapOf("jellyfish" to "x/y"))
        assertEquals(1, problems.size)
        assertTrue(problems[0].contains("Unknown model role"))
    }

    @Test
    fun unreviewedModelIdIsFlagged() {
        val problems = ModelLicenseValidator.validate(mapOf("tts" to "someone/other-tts"))
        assertEquals(1, problems.size)
        assertTrue(problems[0].contains("differs from the reviewed default"))
    }
}