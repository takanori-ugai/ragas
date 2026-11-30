package ragas.metrics.collections

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import ragas.llms.BaseRagasLlm
import ragas.metrics.BaseMetric
import ragas.metrics.MetricOutputType
import ragas.metrics.MetricType
import ragas.metrics.MetricWithLlm
import ragas.metrics.MultiTurnMetric
import ragas.metrics.SingleTurnMetric
import ragas.model.MultiTurnSample
import ragas.model.SingleTurnSample
import ragas.prompt.TypedPrompt
import ragas.prompt.TypedPromptModel

@Serializable
private data class RubricInput(
    @SerialName("user_input") val userInput: String?,
    val response: String? = null,
    val reference: String? = null,
    @SerialName("retrieved_contexts") val retrievedContexts: List<String>? = null,
    @SerialName("reference_contexts") val referenceContexts: List<String>? = null,
    val rubrics: Map<String, String>? = null,
)

@Serializable
private data class ScoreFeedback(
    val feedback: String,
    val score: Int,
)

private fun rubricPrompt(instruction: String) =
    TypedPrompt(
        RubricInput.serializer(),
        ScoreFeedback.serializer(),
        TypedPromptModel(instruction),
    )

/** LLM-based domain rubric shared by all evaluated rows. */
class RubricsScore(
    name: String = "domain_specific_rubrics",
    rubrics: Map<String, String> = DEFAULT_REFERENCE_FREE_RUBRICS,
    override var llm: BaseRagasLlm? = null,
) : BaseMetric(name, mapOf(MetricType.SINGLE_TURN to emptySet(), MetricType.MULTI_TURN to emptySet()), MetricOutputType.DISCRETE),
    SingleTurnMetric,
    MultiTurnMetric,
    MetricWithLlm {
    private val prompt =
        rubricPrompt(
            "Assign a score and provide feedback based solely on the scoring rubrics.\n" +
                rubrics.entries.joinToString("\n") { (key, value) -> "$key: $value" },
        )

    override suspend fun singleTurnAscore(sample: SingleTurnSample): Int =
        prompt
            .generate(
                checkNotNull(llm),
                RubricInput(sample.userInput, sample.response, sample.reference, sample.retrievedContexts, sample.referenceContexts),
            ).score

    override suspend fun multiTurnAscore(sample: MultiTurnSample): Int =
        prompt.generate(checkNotNull(llm), RubricInput(sample.prettyRepr())).score
}

/** LLM-based rubric supplied independently by each sample. */
class InstanceRubrics(
    name: String = "instance_rubrics",
    override var llm: BaseRagasLlm? = null,
) : BaseMetric(
        name,
        mapOf(MetricType.SINGLE_TURN to setOf("rubrics"), MetricType.MULTI_TURN to setOf("rubrics")),
        MetricOutputType.DISCRETE,
    ),
    SingleTurnMetric,
    MultiTurnMetric,
    MetricWithLlm {
    private val prompt = rubricPrompt("Assign a score and provide feedback based solely on the scoring criteria passed in the input.")

    override suspend fun singleTurnAscore(sample: SingleTurnSample): Int {
        val question =
            sample.retrievedContexts?.let { contexts ->
                (sample.userInput ?: "None") + " answer using context: " + contexts.joinToString("\n")
            } ?: sample.userInput
        val input = RubricInput(question, sample.response, sample.reference, rubrics = requireNotNull(sample.rubrics))
        return prompt.generate(checkNotNull(llm), input).score
    }

    override suspend fun multiTurnAscore(sample: MultiTurnSample): Int {
        val input = RubricInput(sample.prettyRepr(), reference = requireNotNull(sample.reference), rubrics = requireNotNull(sample.rubrics))
        return prompt.generate(checkNotNull(llm), input).score
    }
}
