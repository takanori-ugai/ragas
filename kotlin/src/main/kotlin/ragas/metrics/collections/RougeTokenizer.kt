package ragas.metrics.collections

private val tokens = Regex("[a-z0-9]+")
private val irregular =
    mapOf(
        "skies" to "sky",
        "dying" to "die",
        "lying" to "lie",
        "tying" to "tie",
        "news" to "news",
        "inning" to "inning",
        "innings" to "inning",
        "outing" to "outing",
        "outings" to "outing",
        "canning" to "canning",
        "cannings" to "canning",
        "howe" to "howe",
        "proceed" to "proceed",
        "exceed" to "exceed",
        "succeed" to "succeed",
    )
private val derivations =
    mapOf(
        "ational" to "ate",
        "tional" to "tion",
        "enci" to "ence",
        "anci" to "ance",
        "izer" to "ize",
        "bli" to "ble",
        "entli" to "ent",
        "eli" to "e",
        "ousli" to "ous",
        "ization" to "ize",
        "ation" to "ate",
        "ator" to "ate",
        "alism" to "al",
        "iveness" to "ive",
        "fulness" to "ful",
        "ousness" to "ous",
        "aliti" to "al",
        "iviti" to "ive",
        "biliti" to "ble",
        "fulli" to "ful",
    )
private val reductions = mapOf("icate" to "ic", "ative" to "", "alize" to "al", "iciti" to "ic", "ical" to "ic", "ful" to "", "ness" to "")
private val endings =
    listOf(
        "al",
        "ance",
        "ence",
        "er",
        "ic",
        "able",
        "ible",
        "ant",
        "ement",
        "ment",
        "ent",
        "ion",
        "ou",
        "ism",
        "ate",
        "iti",
        "ous",
        "ive",
        "ize",
    )

/** rouge-score's ASCII tokenization and Porter stemming with the NLTK extensions. */
internal fun rougeTokens(
    text: String,
    useStemmer: Boolean,
): List<String> =
    tokens.findAll(text.lowercase()).map { if (useStemmer && it.value.length > 3) porterStem(it.value) else it.value }.toList()

private fun String.isVowelAt(index: Int): Boolean {
    var start = index
    while (start > 0 && this[start] == 'y') start--
    val firstIsVowel = this[start] in "aeiou"
    return if ((index - start) % 2 == 0) firstIsVowel else !firstIsVowel
}

/** Number of vowel-to-consonant transitions in the stem. */
private fun String.measure(): Int = (1 until length).count { isVowelAt(it - 1) && !isVowelAt(it) }

private fun String.endsCvc(): Boolean =
    when {
        length == 2 -> isVowelAt(0) && !isVowelAt(1)
        length < 3 -> false
        else -> !isVowelAt(lastIndex - 2) && isVowelAt(lastIndex - 1) && !isVowelAt(lastIndex) && last() !in "wxy"
    }

private fun removeVerbEnding(word: String): String {
    if (word.endsWith("ied")) return word.dropLast(3) + if (word.length == 4) "ie" else "i"
    if (word.endsWith("eed")) return if (word.dropLast(3).measure() > 0) word.dropLast(1) else word
    val stem =
        when {
            word.endsWith("ed") -> word.dropLast(2)
            word.endsWith("ing") -> word.dropLast(3)
            else -> return word
        }
    if (stem.indices.none(stem::isVowelAt)) return word
    return when {
        stem.endsWith("at") || stem.endsWith("bl") || stem.endsWith("iz") -> {
            stem + "e"
        }

        stem.length >= 2 && stem.last() == stem[stem.lastIndex - 1] && !stem.isVowelAt(stem.lastIndex) -> {
            if (stem.last() in "lsz") stem else stem.dropLast(1)
        }

        stem.measure() == 1 && stem.endsCvc() -> {
            stem + "e"
        }

        else -> {
            stem
        }
    }
}

private fun replaceMeasuredSuffix(
    word: String,
    rules: Map<String, String>,
): String {
    val (ending, replacement) = rules.entries.firstOrNull { word.endsWith(it.key) } ?: return word
    val stem = word.removeSuffix(ending)
    return if (stem.measure() > 0) stem + replacement else word
}

private fun porterStem(token: String): String {
    irregular[token]?.let { return it }
    var word =
        when {
            token.endsWith("sses") -> token.dropLast(2)
            token.endsWith("ies") -> token.dropLast(3) + if (token.length == 4) "ie" else "i"
            token.endsWith("s") && !token.endsWith("ss") -> token.dropLast(1)
            else -> token
        }
    word = removeVerbEnding(word)
    if (word.endsWith("y") && word.length > 2 && !word.isVowelAt(word.lastIndex - 1)) word = word.dropLast(1) + "i"

    if (word.endsWith("alli") && word.dropLast(4).measure() > 0) word = word.dropLast(2)
    word = if (word.endsWith("logi") && word.dropLast(3).measure() > 0) word.dropLast(1) else replaceMeasuredSuffix(word, derivations)
    word = replaceMeasuredSuffix(word, reductions)
    endings.firstOrNull(word::endsWith)?.let { ending ->
        val stem = word.removeSuffix(ending)
        if (stem.measure() > 1 && (ending != "ion" || stem.last() in "st")) word = stem
    }
    if (word.endsWith("e")) {
        val stem = word.dropLast(1)
        val measure = stem.measure()
        if (measure > 1 || (measure == 1 && !stem.endsCvc())) word = stem
    }
    return if (word.endsWith("ll") && word.dropLast(1).measure() > 1) word.dropLast(1) else word
}
