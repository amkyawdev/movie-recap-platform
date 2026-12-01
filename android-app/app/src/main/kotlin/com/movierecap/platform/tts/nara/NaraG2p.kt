package com.movierecap.platform.tts.nara

/**
 * Kotlin port of the Nara Mini v1 Burmese frontend (g2p_my.py, char_map.py,
 * nara_frontend.py). Pure Kotlin (no Android APIs) so it is unit-tested against
 * token ids produced by the Python reference.
 */
object NaraG2p {

    private const val ASAT = '်'
    private const val EX = '\ue001'
    private val TONES = setOf('ˀ', '˥', '˧', '˩', '˨', '˦')
    private val STACK = Regex("([\\u1000-\\u1021])\\u1039")
    private val LATIN_RUN = Regex("[A-Za-z][A-Za-z']*")
    private val IPA = Regex("[A-Za-zæðθŋʒɐ-ʯᵻˈˌː]")
    private val SYL = Regex("^([\\u1000-\\u1021])([ျြွှ]*)([ါာိီုူေဲ]*)(?:([\\u1000-\\u1021])်)?(ံ?)(့?)(း?)(့?)$")
    private val INDEP = "ဣဤဥဦဧဩဪ"
    private const val CONS_START = '\u1000'
    private const val CONS_END = '\u1021'
    private const val MIDSYL_STR = "ါာိီုူေဲံ့း်ျြွှ"

    private val ONSET = mapOf(
        'က' to "k", 'ခ' to "kʰ", 'ဂ' to "g", 'ဃ' to "g", 'င' to "ŋ", 'စ' to "s", 'ဆ' to "sʰ",
        'ဇ' to "z", 'ဈ' to "z", 'ည' to "ɲ", 'ဉ' to "ɲ", 'ဋ' to "t", 'ဌ' to "tʰ", 'ဍ' to "d",
        'ဎ' to "d", 'ဏ' to "n", 'တ' to "t", 'ထ' to "tʰ", 'ဒ' to "d", 'ဓ' to "d", 'န' to "n",
        'ပ' to "p", 'ဖ' to "pʰ", 'ဗ' to "b", 'ဘ' to "b", 'မ' to "m", 'ယ' to "j", 'ရ' to "j",
        'လ' to "l", 'ဝ' to "w", 'သ' to "θ", 'ဟ' to "h", 'ဠ' to "l", 'အ' to "ʔ",
    )
    private val PAL = mapOf("k" to "tɕ", "kʰ" to "tɕʰ", "g" to "dʑ")
    private val ASP = mapOf("m" to "m̥", "n" to "n̥", "ɲ" to "ɲ̥", "ŋ" to "ŋ̊", "l" to "l̥", "j" to "ʃ", "w" to "w̥")
    private val INDEP_SYL = mapOf(
        'ဣ' to Triple("ʔ", "i", "ˀ"), 'ဤ' to Triple("ʔ", "i", "˧"), 'ဥ' to Triple("ʔ", "u", "ˀ"),
        'ဦ' to Triple("ʔ", "u", "˧"), 'ဧ' to Triple("ʔ", "e", "˧"), 'ဩ' to Triple("ʔ", "ɔ", "˥"),
        'ဪ' to Triple("ʔ", "ɔ", "˧"),
    )
    private val V = mapOf(
        "" to ("a" to "ˀ"), "ာ" to ("a" to "˧"), "ိ" to ("i" to "ˀ"), "ီ" to ("i" to "˧"),
        "ု" to ("u" to "ˀ"), "ူ" to ("u" to "˧"), "ေ" to ("e" to "˧"), "ဲ" to ("ɛ" to "˥"),
        "ော" to ("ɔ" to "˥"), "ို" to ("o" to "˧"),
    )
    private const val F_K = "ကဂ"; private const val F_S = "စဇ"; private const val F_T = "တဒပဗဋဍသ"
    private const val F_N = "နမဏ"; private const val F_NG = "င"; private const val F_NY = "ဉ"
    private val CLOSED = mapOf(
        ("" to "F_K") to "ɛʔ", ("" to "F_S") to "ɪʔ", ("" to "F_T") to "aʔ", ("ိ" to "F_T") to "eɪʔ",
        ("ု" to "F_T") to "oʊʔ", ("ွ" to "F_T") to "ʊʔ", ("ို" to "F_K") to "aɪʔ",
        ("ော" to "F_K") to "aʊʔ", ("ွ" to "F_S") to "ɪʔ", ("ိ" to "F_S") to "ɪʔ",
        ("ု" to "F_S") to "ʊʔ", ("" to "F_NG") to "ɪɴ", ("" to "F_NY") to "ɪɴ", ("" to "F_N") to "aɴ",
        ("ာ" to "F_T") to "aʔ", ("ာ" to "F_N") to "aɴ", ("ေ" to "F_T") to "ɪʔ",
        ("ု" to "F_K") to "oʊʔ", ("ာ" to "F_NY") to "ɪɴ", ("ိ" to "F_K") to "eɪʔ",
        ("ိ" to "F_NG") to "eɪɴ", ("ို" to "F_N") to "aɪɴ", ("ိ" to "F_N") to "eɪɴ",
        ("ု" to "F_N") to "oʊɴ", ("ွ" to "F_N") to "ʊɴ", ("ို" to "F_NG") to "aɪɴ",
        ("ော" to "F_NG") to "aʊɴ",
    )
    private val PUNCT = mapOf('၊' to ",", '။' to ".", ',' to ",", '.' to ".", '?' to "?", '!' to "!", ' ' to " ")
    private val VOICE = mapOf(
        "k" to "g", "kʰ" to "g", "s" to "z", "sʰ" to "z", "t" to "d", "tʰ" to "d",
        "p" to "b", "pʰ" to "b", "tɕ" to "dʑ", "tɕʰ" to "dʑ", "θ" to "ð",
    )
    private val CLASSIFIERS = setOf(
        "ယောက်", "ခု", "ခါ", "နေ့", "ချက်", "ချောင်း", "လုံး", "ဖက်", "ကောင်", "ရက်", "မျိုး",
        "ပတ်", "ခေါက်", "စု", "ပါး", "စီး", "ဆူ", "ရွက်", "စောင်", "လက်", "ပင်", "အုပ်",
        "ထည်", "ခွန်း", "လှမ်း", "ဝိုင်း", "သျှူး", "ချောင်", "နာရီ", "မိနစ်", "လ", "နှစ်",
        "ကြိမ်", "ဦး", "ပုဒ်", "ခန်း", "တန်း",
    )
    private val VOWEL_OR_FINAL = setOf('ါ', 'ာ', 'ိ', 'ီ', 'ု', 'ူ', 'ေ', 'ဲ', 'ံ', '့', 'း', '်')
    private val MIDSYL = setOf('ါ', 'ာ', 'ိ', 'ီ', 'ု', 'ူ', 'ေ', 'ဲ', 'ံ', '့', 'း', '်', 'ျ', 'ြ', 'ွ', 'ှ')

    private val CHAR = mapOf(
        "k" to "k", "g" to "ɡ", "ŋ" to "ŋ", "s" to "s", "z" to "z", "ɲ" to "ɲ", "t" to "t",
        "d" to "d", "n" to "n", "p" to "p", "b" to "b", "m" to "m", "j" to "j", "r" to "r",
        "l" to "l", "w" to "w", "θ" to "θ", "ð" to "ð", "h" to "h", "ʔ" to "ʔ", "ʃ" to "ʃ",
        "f" to "f", "kʰ" to "kʰ", "sʰ" to "sʰ", "tʰ" to "tʰ", "pʰ" to "pʰ", "tɕ" to "ʧ",
        "tɕʰ" to "ʧʰ", "dʑ" to "ʤ", "m̥" to "ʰm", "n̥" to "ʰn", "ɲ̥" to "ʰɲ", "ŋ̊" to "ʰŋ",
        "l̥" to "ʰl", "w̥" to "w", "a" to "a", "i" to "i", "u" to "u", "e" to "e", "ɛ" to "ɛ",
        "ɔ" to "ɔ", "o" to "o", "ə" to "ə", "ɴ" to "ɴ", "eɪ" to "A", "oʊ" to "O", "aɪ" to "I",
        "aʊ" to "W", "˧" to "→", "˥" to "↗", "ˀ" to "↓",
    )
    private val SPLIT = mapOf(
        "ɪɴ" to listOf("i", "ɴ"), "aɴ" to listOf("a", "ɴ"), "eɪɴ" to listOf("A", "ɴ"),
        "oʊɴ" to listOf("O", "ɴ"), "ʊɴ" to listOf("u", "ɴ"), "aɪɴ" to listOf("I", "ɴ"),
        "aʊɴ" to listOf("W", "ɴ"), "ɪʔ" to listOf("i", "ʔ"), "ʊʔ" to listOf("u", "ʔ"),
        "aʔ" to listOf("a", "ʔ"), "ɛʔ" to listOf("ɛ", "ʔ"), "eɪʔ" to listOf("A", "ʔ"),
        "oʊʔ" to listOf("O", "ʔ"), "aɪʔ" to listOf("I", "ʔ"), "aʊʔ" to listOf("W", "ʔ"),
        "a" to listOf("a"), "i" to listOf("i"), "u" to listOf("u"), "e" to listOf("e"),
        "ɛ" to listOf("ɛ"), "ɔ" to listOf("ɔ"), "o" to listOf("o"), "ə" to listOf("ə"),
    )

    class SylParseError(val syllable: String) : Exception(syllable)

    fun normalize(input: String): String {
        var t = input.replace("\u200b", "").replace("\ufeff", "")
        t = t.replace("့်", "့်").replace("သြော်", "ဪ").replace("သြ", "ဩ")
        for ((a, b) in listOf(
            "ဣ" to "အိ", "ဤ" to "အီ", "ဥ" to "အု", "ဦ" to "အူ", "ဧ" to "အေ",
            "ဩ" to "အော", "ဪ" to "အော်",
        )) t = t.replace(a, b)
        t = t.replace("င်္", "င်")
        t = STACK.replace(t) { it.groupValues[1] + "်" }
        t = t.replace("ဿ", "သ်သ").replace("၎င်း", "လည်းကောင်း")
        return t.replace("၌", "နှိုက်").replace("၍", "ရွေ့").replace("၏", "အိ")
    }

    fun splitSyllables(text: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (ch in CONS_START..CONS_END || ch in INDEP) {
                val isFinal = i + 1 < text.length && text[i + 1] == ASAT
                if (cur.isNotEmpty() && !isFinal) {
                    out.add(cur.toString()); cur.setLength(0); cur.append(ch)
                } else cur.append(ch)
                i++
            } else if (ch in MIDSYL_STR || ch == EX) {
                cur.append(ch); i++
            } else {
                if (cur.isNotEmpty()) { out.add(cur.toString()); cur.setLength(0) }
                val m = LATIN_RUN.find(text, i)
                if (m != null && m.range.first == i) { out.add(m.value); i = m.range.last + 1; continue }
                out.add(ch.toString()); i++
            }
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }

    fun parseSyllable(s: String): String {
        if (s.length == 1) INDEP_SYL[s[0]]?.let { return "${it.first}-${it.second}-${it.third}" }
        val m = SYL.matchEntire(s) ?: throw SylParseError(s)
        val base = m.groupValues[1][0]
        val meds = m.groupValues[2]
        val vkey = m.groupValues[3].replace('ါ', 'ာ')
        val fin = m.groupValues[4].firstOrNull()
        val anusvara = m.groupValues[5].isNotEmpty()
        val dot = m.groupValues[6].isNotEmpty() || m.groupValues[8].isNotEmpty()
        val visarga = m.groupValues[7].isNotEmpty()
        var onset = ONSET[base] ?: throw SylParseError(s)
        var medial = ""
        if ('ှ' in meds) onset = ASP[onset] ?: onset
        if ('ျ' in meds || 'ြ' in meds) {
            when {
                onset in PAL -> onset = PAL.getValue(onset)
                onset == "ŋ" -> onset = "ɲ"
                else -> if (onset != "ʃ" && onset != "j") medial = "j"
            }
        }
        var hasW = 'ွ' in meds
        var rhyme: String
        var tone: String?
        if (fin != null || anusvara) {
            val fc = if (anusvara) "F_N" else finalClass(fin)
            when {
                fin != null && fin in "ယ" -> {
                    rhyme = "ɛ"; tone = "˧"
                    if (vkey == "ို") { rhyme = "o" }
                }
                fin != null && fin in "လဟ" -> {
                    val p = V[vkey] ?: throw SylParseError(s); rhyme = p.first; tone = "˧"
                }
                fin != null && fin == 'ည' -> { rhyme = if (vkey == "ေ") "ɛ" else "e"; tone = "˧" }
                fc != null -> {
                    var key = vkey
                    if (hasW && Pair("ွ", fc) in CLOSED && vkey.isEmpty()) { key = "ွ"; hasW = false }
                    var r = CLOSED[Pair(key, fc)] ?: throw SylParseError(s)
                    if (base == 'ဝ' && vkey.isEmpty()) r = when (r) { "aʔ" -> "ʊʔ"; "aɴ" -> "ʊɴ"; else -> r }
                    rhyme = r
                    tone = if (r.endsWith("ʔ")) null else "˧"
                }
                else -> throw SylParseError(s)
            }
        } else {
            val p = V[vkey] ?: throw SylParseError(s); rhyme = p.first; tone = p.second
        }
        if (tone != null) tone = when { visarga -> "˥"; dot -> "ˀ"; else -> tone }
        val parts = ArrayList<String>()
        parts.add(onset)
        if (hasW) medial = if (medial.isEmpty()) "w" else medial + "w"
        if (medial.isNotEmpty()) parts.add(medial)
        parts.add(rhyme)
        if (tone != null) parts.add(tone)
        return parts.joinToString("-")
    }

    private fun finalClass(c: Char?): String? = when {
        c == null -> null
        c in F_K -> "F_K"; c in F_S -> "F_S"; c in F_T -> "F_T"
        c in F_N -> "F_N"; c in F_NG -> "F_NG"; c in F_NY -> "F_NY"; else -> null
    }

    private fun titReduces(chunk: List<String>, i: Int): Boolean {
        val nxt = chunk[i + 1]
        if (nxt in CLASSIFIERS) return true
        if (i > 0) {
            val big = chunk[i - 1] to chunk[i]
            if (i + 2 < chunk.size && (chunk[i + 1] to chunk[i + 2]) == big) return false
            if (i >= 3 && (chunk[i - 3] to chunk[i - 2]) == big) return false
            if (chunk[i - 1] == nxt) return false
        }
        return true
    }

    private fun applyMined(
        chunk: List<String>,
        parses: List<String?>,
        minedV: Set<Pair<String, String>>,
        minedS: Set<Pair<String, String>>,
    ): List<String?> {
        val out = parses.toMutableList()
        for (i in chunk.indices) {
            val syl = chunk[i]
            val p = out[i] ?: continue
            val parts = p.split("-").toMutableList()
            if (syl == "တစ်" && i + 1 < chunk.size && titReduces(chunk, i)) { out[i] = "t-ə"; continue }
            if (i > 0 && (chunk[i - 1] to syl) in minedV && parts[0] in VOICE) {
                parts[0] = VOICE.getValue(parts[0]); out[i] = parts.joinToString("-")
            }
            if (i + 1 < chunk.size && (chunk[i + 1] to syl) in minedS) out[i] = parts[0] + "-ə"
        }
        return out
    }

    fun g2p(text: String, lex: NaraLexicon): String {
        val normalized = normalize(text).replace("ော်", EX.toString()).replace("ေါ်", EX.toString())
        val exceptions = HashMap<String, String>()
        for ((k, v) in lex.exceptions) {
            exceptions[normalize(k).replace("ော်", EX.toString()).replace("ေါ်", EX.toString())] = v
        }
        val keys = exceptions.keys.sortedByDescending { it.length }
        val minedV = lex.mined.filter { it.kind == "voicing" }.map { it.trigger to it.target }.toSet()
        val minedS = lex.mined.filter { it.kind == "schwa" }.map { it.trigger to it.target }.toSet()
        val out = ArrayList<String>()
        val chunks = ArrayList<Pair<Boolean, String>>()
        var i = 0
        while (i < normalized.length) {
            var hit: String? = null
            for (k in keys) {
                if (normalized.startsWith(k, i)) {
                    val j = i + k.length
                    if (j < normalized.length && normalized[j] in MIDSYL) continue
                    hit = k; break
                }
            }
            if (hit != null) { chunks.add(true to exceptions.getValue(hit)); i += hit.length }
            else { chunks.add(false to normalized[i].toString()); i++ }
        }
        fun flush(buf: String) {
            if (buf.isEmpty()) return
            val run = ArrayList<String>()
            fun close() {
                if (run.isEmpty()) return
                val parses = run.map { s ->
                    try {
                        when {
                            s == EX.toString() -> "ʔ-ɔ-˧"
                            s.contains(EX) -> parseSyllable(s.replace(EX.toString(), "ော"))
                                .replace(Regex("ɔ-˥$"), "ɔ-˧")
                            else -> parseSyllable(s)
                        }
                    } catch (e: SylParseError) { null }
                }
                applyMined(run, parses, minedV, minedS).forEach { if (it != null) out.add(it) }
                run.clear()
            }
            for (syl in splitSyllables(buf)) {
                val starts = syl.isNotEmpty() && (syl[0] in CONS_START..CONS_END || syl[0] in INDEP)
                if (starts || syl.contains(EX)) run.add(syl)
                else {
                    close()
                    val p = PUNCT[syl.firstOrNull()]
                    when {
                        p != null -> out.add(p)
                        syl.isNotBlank() -> out.add(syl)
                        else -> out.add(" ")
                    }
                }
            }
            close()
        }
        var buf = StringBuilder()
        for ((isPhon, value) in chunks) {
            if (isPhon) {
                if (buf.isNotEmpty()) { flush(buf.toString()); buf = StringBuilder() }
                out.add(value)
            } else buf.append(value)
        }
        if (buf.isNotEmpty()) flush(buf.toString())

        val merged = ArrayList<String>()
        for (idx in out.indices) {
            val tok = out[idx]
            when {
                tok == " " -> {
                    val next = out.drop(idx + 1).firstOrNull { it != " " }
                    if (merged.isNotEmpty() && merged.last() !in listOf(",", ".", "?", "!") &&
                        !isEnglish(merged.last()) && (next == null || !isEnglish(next))
                    ) merged.add(",")
                }
                tok in listOf(",", ".", "?", "!") ->
                    when {
                        merged.isNotEmpty() && merged.last() == "," -> merged[merged.size - 1] = tok
                        merged.isNotEmpty() && merged.last() in listOf(".", "?", "!") ->
                            if (tok != merged.last()) merged.add(tok)
                        else -> merged.add(tok)
                    }
                else -> merged.add(tok)
            }
        }
        while (merged.isNotEmpty() && merged.last() == ",") merged.removeAt(merged.size - 1)
        while (merged.isNotEmpty() && merged.first() in listOf(",", ".", "?", "!")) merged.removeAt(0)
        return merged.joinToString(" ")
    }

    private fun isEnglish(tok: String) = '-' !in tok && IPA.containsMatchIn(tok)

    fun sylToChars(syl: String): String {
        val parts = syl.split("-")
        val tone = parts.last().takeIf { it.length == 1 && it[0] in listOf('˧', '˥', 'ˀ') }
        val core = if (tone != null) parts.dropLast(1) else parts
        if (core.isEmpty()) return syl
        val sb = StringBuilder()
        sb.append(CHAR[core.first()] ?: core.first())
        if (core.size > 2) for (m in core.subList(1, core.size - 1)) sb.append(CHAR[m] ?: m)
        for (c in SPLIT[core.last()] ?: listOf(core.last())) sb.append(CHAR[c] ?: c)
        if (tone != null) sb.append(CHAR[tone] ?: tone)
        return sb.toString()
    }

    fun phonemize(g2pOutput: String): String {
        val out = ArrayList<String>()
        for (tok in g2pOutput.split(' ')) {
            if (tok.isEmpty()) continue
            when {
                tok in listOf(",", ".", "?", "!") -> out.add(tok)
                '-' in tok || SPLIT.containsKey(tok) -> out.add(if ('-' in tok) sylToChars(tok) else tok)
                IPA.containsMatchIn(tok) -> out.add(tok)
                tok[0].isLetter() -> out.add(sylToChars(tok))
            }
        }
        return out.joinToString(" ")
    }

    fun tokenize(text: String, lex: NaraLexicon, pack: NaraVoicePack): IntArray =
        pack.tokenize(phonemize(g2p(text, lex)))
}
