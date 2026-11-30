package ragas.metrics.collections

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import ragas.metrics.BaseMetric
import ragas.metrics.MetricOutputType
import ragas.metrics.MetricType
import ragas.metrics.MultiTurnMetric
import ragas.metrics.SingleTurnMetric
import ragas.model.AiMessage
import ragas.model.MultiTurnSample
import ragas.model.SingleTurnSample
import ragas.model.ToolCall
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.round

/**
 * Implements [ToolCallAccuracyMetric].
 *
 * @property strictOrder Whether tool-call order must match exactly.
 */
class ToolCallAccuracyMetric(
    private val strictOrder: Boolean = true,
    name: String = "tool_call_accuracy",
    private val argComparisonMetric: SingleTurnMetric,
) : BaseMetric(
        name = name,
        requiredColumns = mapOf(MetricType.MULTI_TURN to setOf("user_input", "reference_tool_calls")),
        outputType = MetricOutputType.CONTINUOUS,
    ),
    MultiTurnMetric {
    @JvmOverloads
    constructor(strictOrder: Boolean = true, name: String = "tool_call_accuracy") : this(strictOrder, name, ExactMatch())

    /**
     * Executes multiTurnAscore.
     * @param sample Evaluation sample to score.
     */
    override suspend fun multiTurnAscore(sample: MultiTurnSample): Any {
        val predictedToolCalls = extractPredictedToolCalls(sample)
        val referenceToolCalls = requireNotNull(sample.referenceToolCalls)

        if (predictedToolCalls.isEmpty() && referenceToolCalls.isEmpty()) {
            return 1.0
        }
        if (predictedToolCalls.isEmpty() || referenceToolCalls.isEmpty()) {
            return 0.0
        }

        val predicted = ordered(predictedToolCalls)
        val reference = ordered(referenceToolCalls)
        if (predicted.map { it.name } != reference.map { it.name }) return 0.0
        val scores = reference.zip(predicted) { expected, actual -> argumentScore(actual.args, expected.args) }
        return scores.average()
    }

    private fun extractPredictedToolCalls(sample: MultiTurnSample): List<ToolCall> =
        sample.userInput
            .filterIsInstance<AiMessage>()
            .flatMap { it.toolCalls.orEmpty() }

    private suspend fun argumentScore(
        predictedArgs: Map<String, JsonElement>,
        referenceArgs: Map<String, JsonElement>,
    ): Double {
        if (referenceArgs.isEmpty() && predictedArgs.isEmpty()) {
            return 1.0
        }
        if (referenceArgs.isEmpty()) {
            return 0.0
        }

        var matched = 0.0
        referenceArgs.forEach { (argName, referenceValue) ->
            val predictedValue = predictedArgs[argName]
            if (predictedValue != null) {
                val comparison = SingleTurnSample(response = pythonString(predictedValue), reference = pythonString(referenceValue))
                matched += (argComparisonMetric.singleTurnAscore(comparison) as Number).toDouble()
            }
        }
        return matched / referenceArgs.size.toDouble()
    }

    private fun ordered(calls: List<ToolCall>): List<ToolCall> =
        if (strictOrder) {
            calls
        } else {
            calls
                .map { call ->
                    val key =
                        buildList {
                            add(call.name)
                            call.args.toSortedMap().forEach { (name, value) ->
                                add(name)
                                add(pythonString(value))
                            }
                        }
                    key to call
                }.sortedWith { (left, _), (right, _) ->
                    val difference = (0 until minOf(left.size, right.size)).firstOrNull { left[it] != right[it] }
                    if (difference == null) left.size.compareTo(right.size) else left[difference].compareTo(right[difference])
                }.map { it.second }
        }
}

private fun pythonString(
    value: JsonElement,
    nested: Boolean = false,
): String =
    when (value) {
        is JsonArray -> {
            value.joinToString(prefix = "[", postfix = "]") { pythonString(it, nested = true) }
        }

        is JsonObject -> {
            value.entries.joinToString(prefix = "{", postfix = "}") { (key, child) ->
                "${pythonString(JsonPrimitive(key), nested = true)}: ${pythonString(child, nested = true)}"
            }
        }

        is JsonPrimitive -> {
            when {
                value.isString -> if (nested) pythonQuotedString(value.content) else value.content
                value == JsonNull -> "None"
                value.booleanOrNull == true -> "True"
                value.booleanOrNull == false -> "False"
                else -> pythonNumber(value.content)
            }
        }
    }

private fun pythonQuotedString(text: String): String {
    val quote = if ('\'' in text && '"' !in text) '"' else '\''
    return buildString {
        append(quote)
        text.codePoints().forEach { cp ->
            when (cp) {
                quote.code, '\\'.code -> {
                    append('\\').appendCodePoint(cp)
                }

                10 -> {
                    append("\\n")
                }

                13 -> {
                    append("\\r")
                }

                9 -> {
                    append("\\t")
                }

                else -> {
                    val nonPrintable = cp != 32 && Character.getType(cp) in NON_PRINTABLE_TYPES
                    if (nonPrintable) {
                        val (prefix, width) =
                            when {
                                cp <= 255 -> "\\x" to 2
                                cp <= 65535 -> "\\u" to 4
                                else -> "\\U" to 8
                            }
                        append(prefix).append(cp.toString(16).padStart(width, '0'))
                    } else {
                        appendCodePoint(cp)
                    }
                }
            }
        }
        append(quote)
    }
}

private val NON_PRINTABLE_TYPES =
    setOf(
        Character.UNASSIGNED,
        Character.CONTROL,
        Character.FORMAT,
        Character.PRIVATE_USE,
        Character.SURROGATE,
        Character.SPACE_SEPARATOR,
        Character.LINE_SEPARATOR,
        Character.PARAGRAPH_SEPARATOR,
    ).map { it.toInt() }.toSet()

private fun pythonNumber(raw: String): String {
    if (raw.none { it == '.' || it == 'e' || it == 'E' }) return raw.toBigInteger().toString()
    val number = raw.toDouble()
    if (number == 0.0) return if (number.toRawBits() < 0) "-0.0" else "0.0"
    if (!number.isFinite()) return if (number < 0) "-inf" else "inf"
    val decimal = shortestRoundTripDecimal(number)
    val exponent = decimal.precision() - decimal.scale() - 1
    return if (exponent in -4..15) {
        decimal.toPlainString() + if (decimal.scale() <= 0) ".0" else ""
    } else {
        val mantissa = decimal.movePointLeft(exponent).stripTrailingZeros().toPlainString()
        val sign = if (exponent < 0) "-" else "+"
        mantissa + "e" + sign +
            kotlin.math
                .abs(exponent)
                .toString()
                .padStart(2, '0')
    }
}

// Python chooses the nearest decimal with the fewest significant digits that round-trips.
// At a power of two the rounding interval is asymmetric, so check both adjacent decimals.
private fun shortestRoundTripDecimal(number: Double): BigDecimal {
    val exact = BigDecimal(number)
    var best = BigDecimal.valueOf(number).stripTrailingZeros()
    for (precision in best.precision() downTo 1) {
        val nearest = exact.round(MathContext(precision, RoundingMode.HALF_EVEN))
        if (nearest.toDouble() == number) {
            best = nearest
            continue
        }
        val otherMode = if (nearest < exact) RoundingMode.CEILING else RoundingMode.FLOOR
        val other = exact.round(MathContext(precision, otherMode))
        if (other.toDouble() != number) break
        best = other
    }
    return best.stripTrailingZeros()
}

/**
 * Implements [ToolCallF1Metric].
 */
class ToolCallF1Metric(
    name: String = "tool_call_f1",
) : BaseMetric(
        name = name,
        requiredColumns = mapOf(MetricType.MULTI_TURN to setOf("user_input", "reference_tool_calls")),
        outputType = MetricOutputType.CONTINUOUS,
    ),
    MultiTurnMetric {
    /**
     * Executes multiTurnAscore.
     * @param sample Evaluation sample to score.
     */
    override suspend fun multiTurnAscore(sample: MultiTurnSample): Any {
        val expected =
            sample.referenceToolCalls
                .orEmpty()
                .map(::toHashableToolCall)
                .toSet()
        val actual =
            sample.userInput
                .filterIsInstance<AiMessage>()
                .flatMap { it.toolCalls.orEmpty() }
                .map(::toHashableToolCall)
                .toSet()

        val truePositives = (actual intersect expected).size
        val falsePositives = (actual - expected).size
        val falseNegatives = (expected - actual).size

        val precision =
            if (truePositives + falsePositives > 0) {
                truePositives.toDouble() / (truePositives + falsePositives).toDouble()
            } else {
                0.0
            }
        val recall =
            if (truePositives + falseNegatives > 0) {
                truePositives.toDouble() / (truePositives + falseNegatives).toDouble()
            } else {
                0.0
            }

        val f1 =
            if (precision + recall > 0.0) {
                (2 * precision * recall) / (precision + recall)
            } else {
                // Keep empty/empty at 0.0 for parity with the Python implementation.
                0.0
            }

        return round(f1 * 10000.0) / 10000.0
    }

    private fun toHashableToolCall(toolCall: ToolCall): HashableToolCall =
        HashableToolCall(
            name = toolCall.name,
            args = toHashableValue(JsonObject(toolCall.args)),
        )

    private fun toHashableValue(value: JsonElement): HashableValue =
        when (value) {
            is JsonObject -> {
                HashableValue.ObjectValue(
                    value.entries
                        .map { (key, child) -> key to toHashableValue(child) }
                        .sortedBy { (key, _) -> key },
                )
            }

            is JsonArray -> {
                HashableValue.ArrayValue(value.map(::toHashableValue))
            }

            is JsonPrimitive -> {
                when {
                    value.isString || value == JsonNull -> {
                        HashableValue.PrimitiveValue(value.toString())
                    }

                    value.booleanOrNull == true -> {
                        HashableValue.PrimitiveValue("1")
                    }

                    value.booleanOrNull == false -> {
                        HashableValue.PrimitiveValue("0")
                    }

                    else -> {
                        val raw = value.content
                        val number =
                            if (raw.any { it == '.' || it.equals('e', ignoreCase = true) }) {
                                val floating = raw.toDouble()
                                if (floating.isFinite()) BigDecimal(floating) else null
                            } else {
                                BigDecimal(raw)
                            }
                        HashableValue.PrimitiveValue(number?.stripTrailingZeros()?.toString() ?: pythonNumber(raw))
                    }
                }
            }
        }

    private sealed interface HashableValue {
        data class ObjectValue(
            val entries: List<Pair<String, HashableValue>>,
        ) : HashableValue

        data class ArrayValue(
            val entries: List<HashableValue>,
        ) : HashableValue

        data class PrimitiveValue(
            val value: String,
        ) : HashableValue
    }

    private data class HashableToolCall(
        val name: String,
        val args: HashableValue,
    )
}
