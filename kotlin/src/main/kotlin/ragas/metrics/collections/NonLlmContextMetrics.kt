package ragas.metrics.collections

import ragas.metrics.BaseMetric
import ragas.metrics.MetricOutputType
import ragas.metrics.MetricType
import ragas.metrics.MetricWithLlm
import ragas.metrics.SingleTurnMetric
import ragas.model.SingleTurnSample

private val contextColumns = mapOf(MetricType.SINGLE_TURN to setOf("retrieved_contexts", "reference_contexts"))

/** Average precision over retrieval ranks, using the closest reference context for each verdict. */
class NonLlmContextPrecisionWithReferenceMetric(
    private val distanceMeasure: SingleTurnMetric = NonLLMStringSimilarity(),
    private val threshold: Double = 0.5,
) : BaseMetric("non_llm_context_precision_with_reference", contextColumns, MetricOutputType.CONTINUOUS),
    SingleTurnMetric {
    init {
        require(distanceMeasure !is MetricWithLlm)
    }

    override suspend fun singleTurnAscore(sample: SingleTurnSample): Double {
        val retrieved = requireNotNull(sample.retrievedContexts)
        val references = requireNotNull(sample.referenceContexts)
        var hits = 0
        var precisionSum = 0.0
        retrieved.forEachIndexed { index, context ->
            if (references.maxOf { distanceMeasure.contextSimilarity(context, it) } >= threshold) {
                hits++
                precisionSum += hits.toDouble() / (index + 1)
            }
        }
        return precisionSum / (hits + 1e-10)
    }
}

/** Fraction of reference contexts with a retrieved match strictly above the threshold. */
class NonLlmContextRecallMetric(
    distanceMeasure: DistanceMeasure = DistanceMeasure.LEVENSHTEIN,
    private val threshold: Double = 0.5,
) : BaseMetric("non_llm_context_recall", contextColumns, MetricOutputType.CONTINUOUS),
    SingleTurnMetric {
    private val similarity = NonLLMStringSimilarity(distanceMeasure = distanceMeasure)

    override suspend fun singleTurnAscore(sample: SingleTurnSample): Double {
        val retrieved = requireNotNull(sample.retrievedContexts)
        val references = requireNotNull(sample.referenceContexts)
        val hits = references.count { reference -> retrieved.maxOf { similarity.contextSimilarity(it, reference) } > threshold }
        return hits.toDouble() / references.size
    }
}

private suspend fun SingleTurnMetric.contextSimilarity(
    context: String,
    referenceContext: String,
): Double = (singleTurnAscore(SingleTurnSample(reference = context, response = referenceContext)) as Number).toDouble()
