package com.movierecap.platform.tts

import com.movierecap.platform.editor.srt.SrtParser

/** Result of importing a subtitle/script file into the TTS text box. */
data class ImportedScript(
    val text: String,
    val cueCount: Int,
    val message: String,
)

/**
 * Turns an imported file into TTS script text. SRT files contribute their cue
 * text; anything else (plain .txt, notes, screenplays) is used verbatim, so a
 * TXT import is no longer silently dropped.
 */
object ScriptImporter {
    fun fromFileContent(raw: String): ImportedScript {
        val cues = runCatching { SrtParser.parse(raw).cues }.getOrDefault(emptyList())
        if (cues.isNotEmpty()) {
            return ImportedScript(
                text = cues.joinToString("\n") { it.text },
                cueCount = cues.size,
                message = "Loaded ${cues.size} subtitle cues",
            )
        }
        val plain = raw.trim()
        return ImportedScript(
            text = plain,
            cueCount = 0,
            message = if (plain.isEmpty()) "The file was empty." else "Loaded as plain text",
        )
    }
}
