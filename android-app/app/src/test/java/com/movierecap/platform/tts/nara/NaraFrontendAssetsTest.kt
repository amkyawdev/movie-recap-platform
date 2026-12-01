package com.movierecap.platform.tts.nara

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.int
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Guards the data the on-device Burmese frontend depends on: the shipped
 * lexicons must parse, and the golden token ids generated from the Python
 * reference must still be available so the Kotlin port can be verified.
 */
class NaraFrontendAssetsTest {

    private fun resource(path: String): String {
        val f = File("src/main/assets/$path")
        assertTrue("missing asset $path", f.isFile)
        return f.readText()
    }

    @Test
    fun `lexicons parse`() {
        val lex = NaraLexicon.parse(
            resource("nara/lexicon_exceptions.tsv"),
            resource("nara/mined_rules.tsv"),
        )
        assertTrue("exceptions should not be empty", lex.exceptions.isNotEmpty())
        assertTrue("mined rules should not be empty", lex.mined.isNotEmpty())
        assertTrue(lex.mined.any { it.kind == "schwa" })
    }

    @Test
    fun `golden fixtures are present and non-trivial`() {
        val f = File("src/test/resources/nara/golden_tokens.json")
        assertTrue("missing golden fixtures", f.isFile)
        val root = Json.parseToJsonElement(f.readText()).jsonObject
        val cases = root["cases"]!!.jsonArray
        assertTrue("expected at least 10 cases", cases.size >= 10)
        cases.forEach { c ->
            val obj = c.jsonObject
            assertTrue(obj["text"]!!.jsonPrimitive.content.isNotEmpty())
            assertTrue(obj["tokens"]!!.jsonArray.size > 3)
            obj["tokens"]!!.jsonArray.forEach { assertTrue(it.jsonPrimitive.int in 0..177) }
        }
        assertEquals(12, cases.size)
    }
}
