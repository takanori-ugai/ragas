package ragas.metrics.collections

import ragas.metrics.BaseMetric
import ragas.metrics.MetricOutputType
import ragas.metrics.MetricType
import ragas.metrics.SingleTurnMetric
import ragas.metrics.clamp01
import ragas.metrics.tokenize
import ragas.model.SingleTurnSample
import kotlin.math.exp
import kotlin.math.ln

/**
 * Implements [BleuScoreMetric].
 *
 * @property maxOrder Maximum n-gram order.
 * @property smooth Whether smoothing is enabled.
 */
class BleuScoreMetric(
    name: String = "bleu_score",
    private val maxOrder: Int = 4,
    private val smooth: Boolean = true,
    private val sentenceSplit: Boolean = true,
) : BaseMetric(
        name = name,
        requiredColumns = mapOf(MetricType.SINGLE_TURN to setOf("reference", "response")),
        outputType = MetricOutputType.CONTINUOUS,
    ),
    SingleTurnMetric {
    init {
        require(maxOrder > 0) { "maxOrder must be positive." }
    }

    /**
     * Executes singleTurnAscore.
     * @param sample Evaluation sample to score.
     */
    override suspend fun singleTurnAscore(sample: SingleTurnSample): Double {
        val reference = requireNotNull(sample.reference)
        val response = requireNotNull(sample.response)
        // The Python wrapper passes each reference sentence as a separate one-segment
        // reference stream. SacreBLEU pairs these with the first hypothesis segment.
        val references = (if (sentenceSplit) reference.split(". ") else listOf(reference)).map(::tokenize13a)
        val hypothesis = tokenize13a(if (sentenceSplit) response.substringBefore(". ") else response)
        if (hypothesis.size < maxOrder) return 0.0

        val refLength = references.map { it.size }.minWith(compareBy({ kotlin.math.abs(it - hypothesis.size) }, { it }))
        var logSum = 0.0
        var smoothing = 1.0
        for (order in 1..maxOrder) {
            val refMax = mutableMapOf<List<String>, Int>()
            for (tokens in references) {
                for ((gram, count) in ngramCounts(tokens, order)) {
                    refMax[gram] = maxOf(refMax[gram] ?: 0, count)
                }
            }
            val hits = ngramCounts(hypothesis, order).entries.sumOf { (gram, count) -> minOf(count, refMax[gram] ?: 0) }
            if (hits == 0 && (order == 1 || !smooth)) return 0.0
            val numerator =
                if (hits > 0) {
                    hits.toDouble()
                } else {
                    smoothing *= 2
                    1.0 / smoothing
                }
            logSum += ln(numerator / (hypothesis.size - order + 1))
        }
        val brevity = minOf(0.0, 1.0 - refLength.toDouble() / hypothesis.size)
        return exp(brevity + logSum / maxOrder)
    }

    private fun ngramCounts(
        tokens: List<String>,
        order: Int,
    ) = tokens.windowed(order).groupingBy { it }.eachCount()

    private fun tokenize13a(text: String): List<String> {
        val decoded =
            text
                .replace("<skipped>", "")
                .replace("-\n", "")
                .replace('\n', ' ')
                .replace("&quot;", "\"")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
        return " $decoded "
            .replace(PUNCTUATION, " $1 ")
            .replace(BEFORE_PERIOD_COMMA, "$1 $2 ")
            .replace(AFTER_PERIOD_COMMA, " $1 $2")
            .replace(NUMERIC_DASH, "$1 - ")
            .split(SPACES)
            .filter(String::isNotEmpty)
    }

    private companion object {
        val PUNCTUATION = Regex("""([\x7b-\x7e\x5b-\x60\x20-\x26\x28-\x2b\x3a-\x40/])""")
        val BEFORE_PERIOD_COMMA = Regex("""([^0-9])([.,])""")
        val AFTER_PERIOD_COMMA = Regex("""([.,])([^0-9])""")
        val NUMERIC_DASH = Regex("""([0-9])-""")
        val SPACES = Regex("""(?U)\s+""")
    }
}

/**
 * Implements [RougeScoreMetric].
 *
 * @property rougeType ROUGE variant.
 * @property mode Scoring mode.
 */
class RougeScoreMetric(
    name: String = "rouge_score",
    private val rougeType: RougeType = RougeType.ROUGE_L,
    private val mode: Mode = Mode.FMEASURE,
    private val useStemmer: Boolean = true,
) : BaseMetric(
        name = name,
        requiredColumns = mapOf(MetricType.SINGLE_TURN to setOf("reference", "response")),
        outputType = MetricOutputType.CONTINUOUS,
    ),
    SingleTurnMetric {
    /**
     * Enumerates RougeType values.
     */
    enum class RougeType {
        ROUGE_1,
        ROUGE_L,
    }

    /**
     * Enumerates Mode values.
     */
    enum class Mode {
        FMEASURE,
        PRECISION,
        RECALL,
    }

    /**
     * Executes singleTurnAscore.
     * @param sample Evaluation sample to score.
     */
    override suspend fun singleTurnAscore(sample: SingleTurnSample): Any {
        val reference = sample.reference.orEmpty()
        val response = sample.response.orEmpty()
        if (reference.isBlank() || response.isBlank()) {
            return 0.0
        }

        val refTokens = normalizeRougeTokens(tokenize(reference))
        val respTokens = normalizeRougeTokens(tokenize(response))
        if (refTokens.isEmpty() || respTokens.isEmpty()) {
            return 0.0
        }

        val overlap =
            when (rougeType) {
                RougeType.ROUGE_1 -> rouge1Overlap(refTokens, respTokens).toDouble()
                RougeType.ROUGE_L -> lcsLength(refTokens, respTokens).toDouble()
            }

        val precision = overlap / respTokens.size.toDouble()
        val recall = overlap / refTokens.size.toDouble()
        val fmeasure =
            if (precision + recall == 0.0) {
                0.0
            } else {
                2.0 * precision * recall / (precision + recall)
            }

        val score =
            when (mode) {
                Mode.FMEASURE -> fmeasure
                Mode.PRECISION -> precision
                Mode.RECALL -> recall
            }
        return clamp01(score)
    }

    private fun normalizeRougeTokens(tokens: List<String>): List<String> =
        if (!useStemmer) {
            tokens
        } else {
            tokens.map(::stemPorterLike)
        }

    private fun rouge1Overlap(
        reference: List<String>,
        response: List<String>,
    ): Int {
        val refCounts = reference.groupingBy { it }.eachCount().toMutableMap()
        var overlap = 0
        response.forEach { token ->
            val remaining = refCounts[token] ?: 0
            if (remaining > 0) {
                overlap += 1
                refCounts[token] = remaining - 1
            }
        }
        return overlap
    }

    private fun lcsLength(
        reference: List<String>,
        response: List<String>,
    ): Int {
        val dp = Array(reference.size + 1) { IntArray(response.size + 1) }
        for (i in 1..reference.size) {
            for (j in 1..response.size) {
                dp[i][j] =
                    if (reference[i - 1] == response[j - 1]) {
                        dp[i - 1][j - 1] + 1
                    } else {
                        maxOf(dp[i - 1][j], dp[i][j - 1])
                    }
            }
        }
        return dp[reference.size][response.size]
    }

    private fun stemPorterLike(token: String): String {
        if (token.length <= 3) {
            return token
        }

        var stem = token
        when {
            stem.endsWith("ies") && stem.length > 4 -> {
                stem = stem.dropLast(3) + "y"
            }

            stem.endsWith("ing") && stem.length > 5 -> {
                stem = stem.dropLast(3)
                if (stem.length >= 2 && stem.last() == stem[stem.lastIndex - 1]) {
                    stem = stem.dropLast(1)
                }
            }

            stem.endsWith("ed") && stem.length > 4 -> {
                stem = stem.dropLast(2)
                if (stem.length >= 2 && stem.last() == stem[stem.lastIndex - 1]) {
                    stem = stem.dropLast(1)
                }
            }

            stem.endsWith("es") && stem.length > 4 -> {
                stem = stem.dropLast(2)
            }

            stem.endsWith("s") && stem.length > 3 -> {
                stem = stem.dropLast(1)
            }
        }

        if (stem.endsWith("ational")) return stem.dropLast(7) + "ate"
        if (stem.endsWith("tional")) return stem.dropLast(6) + "tion"
        if (stem.endsWith("izer")) return stem.dropLast(4) + "ize"
        if (stem.endsWith("iveness")) return stem.dropLast(7) + "ive"
        if (stem.endsWith("fulness")) return stem.dropLast(7) + "ful"
        if (stem.endsWith("ousness")) return stem.dropLast(7) + "ous"
        if (stem.endsWith("ation")) return stem.dropLast(5) + "ate"
        if (stem.endsWith("tion")) return stem
        if (stem.endsWith("ment") && stem.length > 6) return stem.dropLast(4)
        return stem
    }
}
