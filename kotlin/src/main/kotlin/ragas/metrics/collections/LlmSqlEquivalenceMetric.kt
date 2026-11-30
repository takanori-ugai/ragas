package ragas.metrics.collections

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import ragas.llms.BaseRagasLlm
import ragas.metrics.BaseMetric
import ragas.metrics.MetricOutputType
import ragas.metrics.MetricType
import ragas.metrics.MetricWithLlm
import ragas.metrics.SingleTurnMetric
import ragas.model.SingleTurnSample
import ragas.prompt.TypedPrompt
import ragas.prompt.TypedPromptModel

/** Judges the logical equivalence of two SQL queries against the supplied database schema. */
class LlmSqlEquivalenceMetric(
    override var llm: BaseRagasLlm? = null,
) : BaseMetric(
        "llm_sql_equivalence_with_reference",
        mapOf(MetricType.SINGLE_TURN to setOf("response", "reference", "reference_contexts")),
        MetricOutputType.BINARY,
    ),
    MetricWithLlm,
    SingleTurnMetric {
    @Serializable
    private data class Queries(
        val reference: String,
        val response: String,
        @SerialName("database_schema") val schema: String,
    )

    @Serializable
    private data class Verdict(
        @SerialName("response_query_explaination") val responseExplanation: String,
        @SerialName("reference_query_explaination") val referenceExplanation: String,
        val equivalence: Boolean,
    )

    private val prompt =
        TypedPrompt(
            Queries.serializer(),
            Verdict.serializer(),
            TypedPromptModel("Explain each query using the database schema and decide whether both queries are logically equivalent."),
        )

    override suspend fun singleTurnAscore(sample: SingleTurnSample): Double {
        val queries =
            Queries(
                requireNotNull(sample.reference),
                requireNotNull(sample.response),
                requireNotNull(sample.referenceContexts).joinToString("\n"),
            )
        return if (prompt.generate(checkNotNull(llm), queries).equivalence) 1.0 else 0.0
    }
}
