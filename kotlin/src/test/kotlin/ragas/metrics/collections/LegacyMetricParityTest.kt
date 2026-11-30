package ragas.metrics.collections

import kotlinx.coroutines.runBlocking
import ragas.metrics.quotedSpansAlignment
import ragas.model.SingleTurnSample
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class LegacyMetricParityTest {
    @Test
    fun quotedSpansCrossCarriageReturnsButStopAtLineFeeds() {
        val source = listOf(listOf("alpha beta gamma"))
        for ((separator, expected) in listOf("\r" to 1.0, "\n" to 0.0)) {
            val result = quotedSpansAlignment(listOf("\"alpha${separator}beta gamma\""), source)
            assertEquals(expected, result["total"])
            assertEquals(expected, result["matched"])
        }
    }

    @Test
    fun csvTypeInferenceAndDuplicateColumns() =
        runBlocking {
            val reference = "id,price\n001,10\nX,20"

            fun sample(response: String) = SingleTurnSample(reference = reference, response = response)
            for (mode in DataCompyScoreMetric.Mode.entries) {
                val metric = DataCompyScoreMetric(mode, DataCompyScoreMetric.Metric.PRECISION)
                assertEquals(1.0, metric.singleTurnAscore(sample("id,price\n001,10.0\nX,20.0")))
                assertEquals(0.5, metric.singleTurnAscore(sample("id,price\n1,10.0\nX,20.0")))
                assertFailsWith<IllegalArgumentException> { metric.singleTurnAscore(sample("A,a\nbad,same")) }
            }
        }

    @Test
    fun rougeMatchesPythonTokenizationAndStemming() =
        runBlocking {
            val rouge = RougeScoreMetric()
            assertEquals(0.0, rouge.singleTurnAscore(SingleTurnSample(reference = "日本語", response = "日本語")))
            assertEquals(1.0, rouge.singleTurnAscore(SingleTurnSample(reference = "relational conditional", response = "relate condition")))
            assertEquals(2.0 / 3, rouge.singleTurnAscore(SingleTurnSample(reference = "ponies cried, hopping", response = "pony cry hop")))
        }

    @Test
    fun dataCompyComparesSharedIndicesAndCaseInsensitiveColumnNames() =
        runBlocking {
            val sample = SingleTurnSample(reference = "a,b\nx,1", response = "A,B\nx,1\ny,2")
            val columns = DataCompyScoreMetric(DataCompyScoreMetric.Mode.COLUMNS, DataCompyScoreMetric.Metric.RECALL)
            val rows = DataCompyScoreMetric(DataCompyScoreMetric.Mode.ROWS, DataCompyScoreMetric.Metric.PRECISION)
            assertEquals(1.0, columns.singleTurnAscore(sample))
            assertEquals(0.5, rows.singleTurnAscore(sample))
        }

    @Test
    fun quotedSpansAreWeightedAcrossTheDataset() {
        val scores =
            quotedSpansAlignment(
                listOf("'one quoted span'", "'another quoted span' and 'a third one'"),
                listOf(listOf("one quoted span"), emptyList()),
            )
        assertEquals(1.0 / 3, scores["citation_alignment_quoted_spans"])
        assertEquals(1.0, scores["matched"])
        assertEquals(3.0, scores["total"])
        assertEquals(0.0, quotedSpansAlignment(emptyList(), emptyList())["citation_alignment_quoted_spans"])
    }

    @Test
    fun stringMetricsDistinguishMissingEmptyAndUnicodeInputs() =
        runBlocking {
            val empty = SingleTurnSample(response = "hello", reference = "")
            assertEquals(1.0, StringPresence().singleTurnAscore(empty))
            assertEquals(0.0, ExactMatch().singleTurnAscore(empty.copy(response = null)))
            assertFailsWith<IllegalArgumentException> { StringPresence().singleTurnAscore(empty.copy(response = null)) }
            for (measure in DistanceMeasure.entries) {
                val metric = NonLLMStringSimilarity(distanceMeasure = measure)
                assertEquals(0.0, metric.singleTurnAscore(SingleTurnSample(response = "😀", reference = "😁")))
            }
            val winkler = NonLLMStringSimilarity(distanceMeasure = DistanceMeasure.JARO_WINKLER)
            val lowSimilarity = winkler.singleTurnAscore(SingleTurnSample(response = "abc", reference = "axy")) as Double
            assertEquals(5.0 / 9, lowSimilarity, 1e-12)
        }

    @Test
    fun idScoresPreserveLiteralIdsAndUseDistinctDenominators() =
        runBlocking {
            val sample = SingleTurnSample(retrievedContextIds = listOf("x ", "", ""), referenceContextIds = listOf("x", "", "y"))
            val precision = IdBasedContextPrecisionMetric()
            val recall = IdBasedContextRecallMetric()
            assertEquals(0.5, precision.singleTurnAscore(sample))
            assertEquals(1.0 / 3, recall.singleTurnAscore(sample))
            assertTrue((precision.singleTurnAscore(sample.copy(retrievedContextIds = emptyList())) as Double).isNaN())
            assertTrue((recall.singleTurnAscore(sample.copy(referenceContextIds = emptyList())) as Double).isNaN())
        }

    @Test
    fun textRetrievalUsesRankForPrecisionAndStrictThresholdForRecall() =
        runBlocking {
            val sample = SingleTurnSample(retrievedContexts = listOf("zz", "ab"), referenceContexts = listOf("ac", "zz"))
            val precision = NonLlmContextPrecisionWithReferenceMetric()
            val recall = NonLlmContextRecallMetric()
            assertEquals(1.0, precision.singleTurnAscore(sample), 1e-9)
            assertEquals(0.5, recall.singleTurnAscore(sample))
            assertEquals(0.5, precision.singleTurnAscore(sample.copy(referenceContexts = listOf("ac"))), 1e-9)
            assertTrue(recall.singleTurnAscore(sample.copy(referenceContexts = emptyList())).isNaN())
        }
}
