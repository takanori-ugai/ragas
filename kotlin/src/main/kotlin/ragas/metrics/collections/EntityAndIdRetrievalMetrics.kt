package ragas.metrics.collections

import kotlinx.serialization.Serializable
import ragas.llms.BaseRagasLlm
import ragas.metrics.BaseMetric
import ragas.metrics.MetricOutputType
import ragas.metrics.MetricType
import ragas.metrics.MetricWithLlm
import ragas.metrics.SingleTurnMetric
import ragas.metrics.clamp01
import ragas.model.SingleTurnSample
import ragas.prompt.TypedPrompt
import ragas.prompt.TypedPromptModel

/**
 * Implements [IdBasedContextPrecisionMetric].
 */
class IdBasedContextPrecisionMetric :
    BaseMetric(
        name = "id_based_context_precision",
        requiredColumns = mapOf(MetricType.SINGLE_TURN to setOf("retrieved_context_ids", "reference_context_ids")),
        outputType = MetricOutputType.CONTINUOUS,
    ),
    SingleTurnMetric {
    /**
     * Executes singleTurnAscore.
     * @param sample Evaluation sample to score.
     */
    override suspend fun singleTurnAscore(sample: SingleTurnSample): Any {
        val retrieved = requireNotNull(sample.retrievedContextIds).toSet()
        val reference = requireNotNull(sample.referenceContextIds).toSet()
        return retrieved.count { it in reference }.toDouble() / retrieved.size
    }
}

/** Fraction of distinct reference IDs found among the retrieved IDs. */
class IdBasedContextRecallMetric :
    BaseMetric(
        name = "id_based_context_recall",
        requiredColumns = mapOf(MetricType.SINGLE_TURN to setOf("retrieved_context_ids", "reference_context_ids")),
        outputType = MetricOutputType.CONTINUOUS,
    ),
    SingleTurnMetric {
    override suspend fun singleTurnAscore(sample: SingleTurnSample): Any {
        val retrieved = requireNotNull(sample.retrievedContextIds).toSet()
        val reference = requireNotNull(sample.referenceContextIds).toSet()
        return reference.count { it in retrieved }.toDouble() / reference.size
    }
}

/**
 * Implements [ContextEntityRecallMetric].
 */
class ContextEntityRecallMetric :
    BaseMetric(
        name = "context_entity_recall",
        requiredColumns = mapOf(MetricType.SINGLE_TURN to setOf("reference", "retrieved_contexts")),
        outputType = MetricOutputType.CONTINUOUS,
    ),
    SingleTurnMetric,
    MetricWithLlm {
    override var llm: BaseRagasLlm? = null

    @Serializable
    private data class EntityText(
        val text: String,
    )

    @Serializable
    private data class Entities(
        val entities: List<String>,
    )

    private val entityPrompt =
        TypedPrompt(
            EntityText.serializer(),
            Entities.serializer(),
            TypedPromptModel("Extract unique entities from the text. Treat different mentions of the same entity as a single entity."),
        )

    /**
     * Executes singleTurnAscore.
     * @param sample Evaluation sample to score.
     */
    override suspend fun singleTurnAscore(sample: SingleTurnSample): Any {
        llm?.let { model ->
            val reference = entityPrompt.generate(model, EntityText(requireNotNull(sample.reference))).entities
            val contexts = requireNotNull(sample.retrievedContexts).joinToString("\n")
            val retrieved = entityPrompt.generate(model, EntityText(contexts)).entities
            return reference.toSet().intersect(retrieved.toSet()).size / (reference.size + 1e-8)
        }
        val reference = sample.reference.orEmpty().trim()
        val contexts = sample.retrievedContexts.orEmpty().filter { context -> context.isNotBlank() }
        if (reference.isBlank() || contexts.isEmpty()) {
            return 0.0
        }

        val referenceEntities = extractEntities(reference)
        if (referenceEntities.isEmpty()) {
            return 0.0
        }

        val mergedContexts = contexts.joinToString("\n")
        val contextEntities = extractEntities(mergedContexts)
        val overlap = referenceEntities.intersect(contextEntities)
        val score = overlap.size.toDouble() / referenceEntities.size.toDouble()

        return clamp01(score)
    }

    private fun extractEntities(text: String): Set<String> {
        val entities = linkedSetOf<String>()

        entities += extractNumericEntities(text)

        ENTITY_PHRASE_REGEX.findAll(text).forEach { match ->
            val value = normalizeEntity(match.value)
            if (value.length >= 3 && value !in STOP_ENTITY_WORDS) {
                entities += value
                value.split(" ").forEach { token ->
                    if (token.length >= 4 && token !in STOP_ENTITY_WORDS) {
                        entities += token
                    }
                }
            }
        }

        return entities
    }

    private fun extractNumericEntities(text: String): Set<String> {
        val entities = linkedSetOf<String>()
        YEAR_REGEX.findAll(text).forEach { match -> entities += normalizeEntity(match.value) }
        ORDINAL_NUMBER_REGEX.findAll(text).forEach { match -> entities += normalizeEntity(match.value) }
        THOUSANDS_NUMBER_REGEX.findAll(text).forEach { match -> entities += normalizeEntity(match.value) }
        return entities
    }

    private fun normalizeEntity(entity: String): String =
        entity
            .trim()
            .lowercase()
            .replace(NON_ENTITY_CHARS_REGEX, "")
            .replace(WHITESPACE_REGEX, " ")

    private companion object {
        val YEAR_REGEX = Regex("\\b\\d{4}\\b")
        val ORDINAL_NUMBER_REGEX = Regex("\\b\\d+(?:st|nd|rd|th)\\b")
        val THOUSANDS_NUMBER_REGEX = Regex("\\b\\d{1,3}(?:,\\d{3})+\\b")
        val ENTITY_PHRASE_REGEX = Regex("\\b(?:[A-Z][a-z]+(?:\\s+[A-Z][a-z]+)*)\\b")
        val NON_ENTITY_CHARS_REGEX = Regex("[^\\p{L}\\p{N}, ]")
        val WHITESPACE_REGEX = Regex("\\s+")

        val STOP_ENTITY_WORDS =
            setOf(
                "the",
                "it",
                "its",
                "he",
                "she",
                "they",
                "this",
                "that",
            )
    }
}
