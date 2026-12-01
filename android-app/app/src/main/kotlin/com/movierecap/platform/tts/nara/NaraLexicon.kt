package com.movierecap.platform.tts.nara

/**
 * The two data files the Burmese frontend needs, parsed once.
 *
 * - `lexicon_exceptions.tsv`: hand-checked word overrides (word <tab> phonemes).
 * - `mined_rules.tsv`: tonal/voicing rewrites keyed by a pattern column.
 *
 * They ship as assets so the on-device G2P is self-contained; keeping the parser
 * separate makes the rule engine unit-testable without Android.
 */
class NaraLexicon(
    val exceptions: Map<String, String>,
    val mined: List<MinedRule>,
) {
    data class MinedRule(val kind: String, val trigger: String, val target: String)

    companion object {
        fun parse(exceptionsTsv: String, minedTsv: String): NaraLexicon {
            val ex = LinkedHashMap<String, String>()
            for (line in exceptionsTsv.lineSequence()) {
                val cols = line.split('\t')
                if (cols.size >= 2 && cols[0].isNotBlank() && !line.startsWith("#")) {
                    ex[cols[0].trim()] = cols[1].trim()
                }
            }
            val rules = ArrayList<MinedRule>()
            for (line in minedTsv.lineSequence()) {
                val cols = line.split('\t')
                if (cols.size >= 3 && cols[0].isNotBlank() && !line.startsWith("#")) {
                    rules.add(MinedRule(cols[0].trim(), cols[1].trim(), cols[2].trim()))
                }
            }
            return NaraLexicon(ex, rules)
        }
    }
}
