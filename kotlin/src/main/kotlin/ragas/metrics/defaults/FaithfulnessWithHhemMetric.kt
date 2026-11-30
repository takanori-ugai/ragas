package ragas.metrics.defaults

import ragas.llms.BaseRagasLlm
import ragas.metrics.BaseMetric
import ragas.metrics.MetricOutputType
import ragas.metrics.MetricType
import ragas.metrics.MetricWithLlm
import ragas.metrics.SingleTurnMetric
import ragas.model.SingleTurnSample
import kotlin.math.round

/** Batch predictions from a Vectara HHEM model deployed by the caller. */
fun interface HhemClassifier {
    suspend fun predict(
        premise: String,
        statements: List<String>,
    ): List<Double>
}

/** Scores response statements with HHEM, using the LLM for statement decomposition. */
class FaithfulnessWithHhemMetric(
    private val classifier: HhemClassifier,
    private val batchSize: Int = 10,
    override var llm: BaseRagasLlm? = null,
) : BaseMetric(
        "faithfulness_with_hhem",
        mapOf(MetricType.SINGLE_TURN to setOf("user_input", "response", "retrieved_contexts")),
        MetricOutputType.CONTINUOUS,
    ),
    SingleTurnMetric,
    MetricWithLlm {
    init {
        require(batchSize > 0)
    }

    override suspend fun singleTurnAscore(sample: SingleTurnSample): Double {
        val premise = requireNotNull(sample.retrievedContexts).joinToString("\n")
        val statements =
            generateFaithfulnessStatements(requireNotNull(sample.userInput), requireNotNull(sample.response), checkNotNull(llm))
        if (statements.isEmpty()) return Double.NaN
        var total = 0.0
        for (batch in statements.chunked(batchSize)) {
            val predictions = classifier.predict(premise, batch)
            require(predictions.size == batch.size) { "HHEM must return one prediction per statement" }
            total += predictions.sumOf { round(it) }
        }
        return total / statements.size
    }
}
