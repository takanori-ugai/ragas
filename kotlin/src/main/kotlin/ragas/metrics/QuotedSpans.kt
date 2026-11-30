package ragas.metrics

private val legacyQuotePattern = Regex("""["'`´](.*?)["'`´]""", RegexOption.UNIX_LINES)
private val unicodeWhitespace = Regex("""(?U)\s+""")

/** Computes the dataset-wide quoted-span match ratio and counts from Python's quoted_spans module. */
fun quotedSpansAlignment(
    answers: List<String>,
    sources: List<List<String>>,
    casefold: Boolean = true,
    minLen: Int = 3,
): Map<String, Double> {
    require(answers.size == sources.size) { "answers and sources must have the same length" }

    fun normalize(text: String) = if (casefold) text.replace(unicodeWhitespace, " ").trim().lowercase() else text

    var total = 0
    var matched = 0
    for ((index, answer) in answers.withIndex()) {
        val source = normalize(sources[index].joinToString(" "))
        for (match in legacyQuotePattern.findAll(answer)) {
            val span = match.groupValues[1].trim()
            if (span.split(unicodeWhitespace).count { it.isNotEmpty() } >= minLen) {
                total++
                if (span.isNotEmpty() && normalize(span) in source) matched++
            }
        }
    }
    return mapOf(
        "citation_alignment_quoted_spans" to if (total > 0) matched.toDouble() / total else 0.0,
        "matched" to matched.toDouble(),
        "total" to total.toDouble(),
    )
}
