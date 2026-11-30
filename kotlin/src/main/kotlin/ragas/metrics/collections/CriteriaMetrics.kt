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
private data class CriteriaInput(
    @SerialName("user_input") val userInput: String?,
    val response: String? = null,
    @SerialName("retrieved_contexts") val retrievedContexts: List<String>? = null,
    val reference: String? = null,
    @SerialName("reference_contexts") val referenceContexts: List<String>? = null,
)

@Serializable
private data class AspectVerdict(
    val reason: String,
    val verdict: Int,
)

@Serializable
private data class CriteriaScore(
    val reason: String,
    val score: Int,
)

private val optionalCriteriaColumns = mapOf(MetricType.SINGLE_TURN to emptySet<String>(), MetricType.MULTI_TURN to emptySet())

/** Binary LLM judge for a user-defined aspect of an answer or conversation. */
class AspectCritic(
    name: String,
    definition: String,
    override var llm: BaseRagasLlm? = null,
) : BaseMetric(name, optionalCriteriaColumns, MetricOutputType.BINARY),
    MetricWithLlm,
    SingleTurnMetric,
    MultiTurnMetric {
    private val prompt =
        TypedPrompt(
            CriteriaInput.serializer(),
            AspectVerdict.serializer(),
            TypedPromptModel(
                "Evaluate the input using the following criterion. Return a reason and a verdict of 1 for yes or 0 for no.\n$definition",
            ),
        )

    override suspend fun singleTurnAscore(sample: SingleTurnSample): Int =
        prompt
            .generate(
                checkNotNull(llm),
                CriteriaInput(sample.userInput, sample.response, sample.retrievedContexts, sample.reference, sample.referenceContexts),
            ).verdict

    override suspend fun multiTurnAscore(sample: MultiTurnSample): Int =
        prompt.generate(checkNotNull(llm), CriteriaInput(sample.prettyRepr())).verdict
}

/** Integer LLM judge for a user-defined scoring criterion. */
class SimpleCriteriaScore(
    name: String,
    definition: String,
    override var llm: BaseRagasLlm? = null,
) : BaseMetric(name, optionalCriteriaColumns, MetricOutputType.DISCRETE),
    MetricWithLlm,
    SingleTurnMetric,
    MultiTurnMetric {
    private val prompt =
        TypedPrompt(
            CriteriaInput.serializer(),
            CriteriaScore.serializer(),
            TypedPromptModel("Evaluate the input using the following criterion. Return a reason and an integer score.\n$definition"),
        )

    override suspend fun singleTurnAscore(sample: SingleTurnSample): Int =
        prompt
            .generate(
                checkNotNull(llm),
                CriteriaInput(sample.userInput, sample.response, sample.retrievedContexts, sample.reference),
            ).score

    override suspend fun multiTurnAscore(sample: MultiTurnSample): Int =
        prompt.generate(checkNotNull(llm), CriteriaInput(sample.prettyRepr(), reference = sample.reference)).score
}
