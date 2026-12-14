package com.osbin.tumbao.data

/**
 * Pronunciación en letras latinas, línea por línea y sin internet para:
 * coreano (hangul), japonés en kana, ruso/cirílico y griego.
 * Devuelve null si la línea tiene kanji/chino u otra escritura que necesita diccionario.
 */
object Romanizer {
    private val INI = arrayOf("g", "kk", "n", "d", "tt", "r", "m", "b", "pp", "s", "ss", "", "j", "jj", "ch", "k", "t", "p", "h")
    private val MED = arrayOf("a", "ae", "ya", "yae", "eo", "e", "yeo", "ye", "o", "wa", "wae", "oe", "yo", "u", "wo", "we", "wi", "yu", "eu", "ui", "i")
    private val FIN = arrayOf("", "k", "k", "k", "n", "n", "n", "t", "l", "k", "m", "l", "l", "l", "p", "l", "m", "p", "p", "t", "t", "ng", "t", "t", "k", "t", "p", "t")
    /** Final que pasa a la sílaba siguiente cuando ésta empieza con ㅇ (연음): (lo que queda, lo que pasa). */
    private val LINK = mapOf(1 to ("" to "g"), 2 to ("" to "kk"), 3 to ("k" to "s"), 4 to ("" to "n"), 5 to ("n" to "j"), 6 to ("" to "n"),
        7 to ("" to "d"), 8 to ("" to "r"), 9 to ("l" to "g"), 10 to ("l" to "m"), 11 to ("l" to "b"), 12 to ("l" to "s"), 13 to ("l" to "t"),
        14 to ("l" to "p"), 15 to ("" to "r"), 16 to ("" to "m"), 17 to ("" to "b"), 18 to ("p" to "s"), 19 to ("" to "s"), 20 to ("" to "ss"),
        22 to ("" to "j"), 23 to ("" to "ch"), 24 to ("" to "k"), 25 to ("" to "t"), 26 to ("" to "p"), 27 to ("" to ""))

    private fun isHangul(c: Char) = c in '가'..'힣'

    private fun hangul(text: String): String {
        val sb = StringBuilder()
        var carry: String? = null // consonante que pasó de la sílaba anterior
        for ((i, c) in text.withIndex()) {
            if (!isHangul(c)) { carry?.let { sb.append(it) }; carry = null; sb.append(c); continue }
            val code = c - '가'
            val ini = code / 588; val med = (code % 588) / 28; val fin = code % 28
            sb.append(carry ?: INI[ini]); carry = null
            sb.append(MED[med])
            val next = text.getOrNull(i + 1)
            val nextSilent = next != null && isHangul(next) && (next - '가') / 588 == 11
            if (fin != 0 && fin != 21 && nextSilent) {
                val (stay, move) = LINK[fin] ?: (FIN[fin] to "")
                sb.append(stay); carry = move
            } else sb.append(FIN[fin])
        }
        return sb.toString()
    }

    private val KANA = mapOf(
        "あ" to "a", "い" to "i", "う" to "u", "え" to "e", "お" to "o", "か" to "ka", "き" to "ki", "く" to "ku", "け" to "ke", "こ" to "ko",
        "さ" to "sa", "し" to "shi", "す" to "su", "せ" to "se", "そ" to "so", "た" to "ta", "ち" to "chi", "つ" to "tsu", "て" to "te", "と" to "to",
        "な" to "na", "に" to "ni", "ぬ" to "nu", "ね" to "ne", "の" to "no", "は" to "ha", "ひ" to "hi", "ふ" to "fu", "へ" to "he", "ほ" to "ho",
        "ま" to "ma", "み" to "mi", "む" to "mu", "め" to "me", "も" to "mo", "や" to "ya", "ゆ" to "yu", "よ" to "yo",
        "ら" to "ra", "り" to "ri", "る" to "ru", "れ" to "re", "ろ" to "ro", "わ" to "wa", "を" to "o", "ん" to "n",
        "が" to "ga", "ぎ" to "gi", "ぐ" to "gu", "げ" to "ge", "ご" to "go", "ざ" to "za", "じ" to "ji", "ず" to "zu", "ぜ" to "ze", "ぞ" to "zo",
        "だ" to "da", "ぢ" to "ji", "づ" to "zu", "で" to "de", "ど" to "do", "ば" to "ba", "び" to "bi", "ぶ" to "bu", "べ" to "be", "ぼ" to "bo",
        "ぱ" to "pa", "ぴ" to "pi", "ぷ" to "pu", "ぺ" to "pe", "ぽ" to "po", "ぁ" to "a", "ぃ" to "i", "ぅ" to "u", "ぇ" to "e", "ぉ" to "o",
        "ゔ" to "vu",
    )
    private val YOON = mapOf('ゃ' to "a", 'ゅ' to "u", 'ょ' to "o")
    private fun toHira(c: Char) = if (c in 'ァ'..'ヶ') c - 0x60 else c
    private fun isKana(c: Char) = c in 'ぁ'..'ゖ' || c in 'ァ'..'ー'

    private fun kana(text: String): String {
        val sb = StringBuilder()
        var i = 0; var geminate = false
        while (i < text.length) {
            val c = toHira(text[i])
            when {
                c == 'っ' -> geminate = true
                c == 'ー' -> sb.lastOrNull()?.takeIf { it in "aeiou" }?.let { sb.append(it) }
                YOON.containsKey(c) && sb.isNotEmpty() -> {
                    // き+ゃ = kya, し+ゃ = sha, ち+ゃ = cha, じ+ゃ = ja
                    if (sb.endsWith("shi") || sb.endsWith("chi")) sb.setLength(sb.length - 1) else if (sb.endsWith("ji")) sb.setLength(sb.length - 1)
                    else if (sb.endsWith("i")) { sb.setLength(sb.length - 1); sb.append('y') }
                    sb.append(YOON[c])
                }
                else -> {
                    val r = KANA[c.toString()] ?: c.toString()
                    if (geminate && r.isNotEmpty() && r[0] !in "aeiou") sb.append(if (r.startsWith("ch")) 't' else r[0])
                    geminate = false
                    // ん antes de vocal o y se separa con apóstrofo (kan'i)
                    sb.append(r)
                }
            }
            i++
        }
        return sb.toString()
    }

    private val CYR = mapOf('а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ё' to "yo", 'ж' to "zh", 'з' to "z",
        'и' to "i", 'й' to "y", 'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t",
        'у' to "u", 'ф' to "f", 'х' to "kh", 'ц' to "ts", 'ч' to "ch", 'ш' to "sh", 'щ' to "shch", 'ъ' to "", 'ы' to "y", 'ь' to "",
        'э' to "e", 'ю' to "yu", 'я' to "ya", 'і' to "i", 'ї' to "yi", 'є' to "ye", 'ґ' to "g", 'ў' to "w")
    private val GRK = mapOf('α' to "a", 'ά' to "a", 'β' to "v", 'γ' to "g", 'δ' to "d", 'ε' to "e", 'έ' to "e", 'ζ' to "z", 'η' to "i", 'ή' to "i",
        'θ' to "th", 'ι' to "i", 'ί' to "i", 'ϊ' to "i", 'κ' to "k", 'λ' to "l", 'μ' to "m", 'ν' to "n", 'ξ' to "x", 'ο' to "o", 'ό' to "o",
        'π' to "p", 'ρ' to "r", 'σ' to "s", 'ς' to "s", 'τ' to "t", 'υ' to "y", 'ύ' to "y", 'φ' to "f", 'χ' to "ch", 'ψ' to "ps", 'ω' to "o", 'ώ' to "o")

    private fun table(text: String, t: Map<Char, String>) = buildString {
        for (c in text) {
            val low = c.lowercaseChar()
            val r = t[low]
            if (r == null) append(c) else append(if (c.isUpperCase()) r.replaceFirstChar { it.uppercase() } else r)
        }
    }

    private fun isHan(c: Char) = c in '一'..'鿿' || c in '㐀'..'䶿'

    /** Necesita romanizar (no es todo latino). */
    fun needs(line: String) = line.any { it.code > 0x24F && it.isLetter() }

    fun local(line: String): String? {
        if (!needs(line)) return null
        if (line.any { isHan(it) }) return null
        var out = line
        if (out.any { isHangul(it) }) out = hangul(out)
        if (out.any { isKana(it) }) {
            // por tramos de kana
            out = Regex("[ぁ-ゖァ-ー]+").replace(out) { kana(it.value) }
        }
        if (out.any { it in 'Ѐ'..'ӿ' }) out = table(out, CYR)
        if (out.any { it in 'Ͱ'..'Ͽ' }) out = table(out, GRK)
        return if (needs(out)) null else out
    }
}
