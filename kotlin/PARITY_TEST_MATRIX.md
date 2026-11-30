# Python -> Kotlin Parity Test Matrix

Last updated: 2026-05-28

This matrix maps Python parity targets to Kotlin implementation modules and concrete Kotlin test evidence.

## Partial-Status Coverage Focus (WS9)

No remaining `Partial` WS9 entries in `Plan.md` parity map (as of 2026-05-24).

## Deep Investigation Notes (2026-05-28)

- Metric fixture and parity suites are green, including:
  `WS9CrossLanguagePartialGoldenTest`, `GoldenFixturesTest`,
  `*MetricParityTest`, and metric collection `*FixtureTest` coverage.
- Source-level audit gaps closed in follow-up implementation:
  - Added missing Python-style collections exports and aliases in Kotlin.
  - Added `SQLSemanticEquivalence` naming alias.
  - Set key LLM-backed collection metrics to strict-by-default behavior, with explicit compatibility fallback flags.

## Recently Promoted to Done (WS9)

| Python module | Kotlin target | Kotlin tests | Fixture evidence |
| --- | --- | --- | --- |
| `../src/ragas/metrics/collections/agent_goal_accuracy/metric.py` (workflow inference/completion intent) | `src/main/kotlin/ragas/metrics/collections/AgentWorkflowMetrics.kt` (`AgentWorkflowCompletionMetric`) | `src/test/kotlin/ragas/metrics/collections/AgentWorkflowLlmParityTest.kt`, `src/test/kotlin/ragas/metrics/collections/AgentWorkflowFixtureTest.kt` | `src/test/resources/fixtures/metrics/ws3_tier2_agent_workflow_fixture.json` |
| `../src/ragas/metrics/collections/topic_adherence/metric.py` | `src/main/kotlin/ragas/metrics/collections/FactualAndTopicMetrics.kt` | `src/test/kotlin/ragas/TopicAdherenceMetricParityTest.kt`, `src/test/kotlin/ragas/metrics/collections/FactualAndTopicFixtureTest.kt` | `src/test/resources/fixtures/metrics/ws3_tier3_factual_topic_fixture.json` |
| `../src/ragas/metrics/collections/quoted_spans/metric.py` | `src/main/kotlin/ragas/metrics/collections/QuotedAndChrfMetrics.kt` | `src/test/kotlin/ragas/metrics/collections/QuotedAndChrfFixtureTest.kt` | `src/test/resources/fixtures/metrics/ws3_tier3_quoted_chrf_fixture.json` |
| `../src/ragas/metrics/collections/chrf_score/metric.py` | `src/main/kotlin/ragas/metrics/collections/QuotedAndChrfMetrics.kt` | `src/test/kotlin/ragas/metrics/collections/QuotedAndChrfFixtureTest.kt` | `src/test/resources/fixtures/metrics/ws3_tier3_quoted_chrf_fixture.json` |
| `../src/ragas/metrics/collections/_bleu_score.py` | `src/main/kotlin/ragas/metrics/collections/BleuAndRougeMetrics.kt` | `src/test/kotlin/ragas/metrics/collections/BleuAndRougeFixtureTest.kt` | `src/test/resources/fixtures/metrics/ws3_tier3_bleu_rouge_fixture.json` |
| `../src/ragas/metrics/collections/_rouge_score.py` | `src/main/kotlin/ragas/metrics/collections/BleuAndRougeMetrics.kt` | `src/test/kotlin/ragas/metrics/collections/BleuAndRougeFixtureTest.kt` | `src/test/resources/fixtures/metrics/ws3_tier3_bleu_rouge_fixture.json` |
| `../src/ragas/metrics/collections/summary_score/metric.py` | `src/main/kotlin/ragas/metrics/collections/NoiseAndSummaryMetrics.kt` | `src/test/kotlin/ragas/metrics/collections/NoiseAndSummaryFixtureTest.kt` | `src/test/resources/fixtures/metrics/ws3_tier3_noise_summary_fixture.json` |
| `../src/ragas/metrics/collections/noise_sensitivity/metric.py` | `src/main/kotlin/ragas/metrics/collections/NoiseAndSummaryMetrics.kt` | `src/test/kotlin/ragas/NoiseSensitivityMetricParityTest.kt`, `src/test/kotlin/ragas/metrics/collections/NoiseAndSummaryFixtureTest.kt` | `src/test/resources/fixtures/metrics/ws3_tier3_noise_summary_fixture.json` |
| `../src/ragas/metrics/collections/_semantic_similarity.py` | `src/main/kotlin/ragas/metrics/collections/SemanticSimilarityMetric.kt` | `src/test/kotlin/ragas/SemanticSimilarityMetricParityTest.kt`, `src/test/kotlin/ragas/metrics/collections/SemanticSimilarityFixtureTest.kt` | `src/test/resources/fixtures/metrics/ws3_tier3_semantic_similarity_fixture.json` |

## WS4 Integration Evidence

| Python module | Kotlin target | Kotlin tests | Fixture evidence |
| --- | --- | --- | --- |
| `../src/ragas/integrations/langgraph.py` (`convert_to_ragas_messages`) | `src/main/kotlin/ragas/integrations/LangGraphIntegration.kt` (`evaluateRecords`, `convertToRagasMessages`, `toMultiTurnSample`) | `src/test/kotlin/ragas/integrations/LangGraphIntegrationTest.kt`, `src/test/kotlin/ragas/integrations/LangGraphMessageConversionTest.kt` | N/A (behavioral conversion and integration smoke tests) |
| `../src/ragas/integrations/langsmith.py` (`evaluate`, record mapping) | `src/main/kotlin/ragas/integrations/LangsmithIntegration.kt` (`toDataset`, `evaluateRecords`, `toMetricPayload`) | `src/test/kotlin/ragas/integrations/LangsmithIntegrationTest.kt` | N/A (integration smoke + mapping/trace contract assertions) |
| `../src/ragas/integrations/ag_ui.py` (`evaluate`, record mapping) | `src/main/kotlin/ragas/integrations/AgUiIntegration.kt` (`toDataset`, `evaluateRecords`, `toMetricPayload`) | `src/test/kotlin/ragas/integrations/AgUiIntegrationTest.kt` | N/A (integration smoke + mapping/trace contract assertions) |

## Notes

- `WS9CrossLanguagePartialGoldenTest` is retained as cross-language smoke coverage and uses score bands (`perfect`/`high`/`partial`/`low`) for stability.
- For strict numeric parity claims, rely on module-specific fixture suites where available and promote status from `Partial` to `Done` only after behavioral equivalence is demonstrated.

## Top-level Python metrics

The table below covers metric implementations directly under `src/ragas/metrics/` at
`b23d43d`. Collection fixtures often exercise a different Python entry point. A
matching class name or a passing score-band test alone does not establish equal scores.

| Python modules | Kotlin implementation and review result |
| --- | --- |
| `_string` | `ExactMatch`, `StringPresence` and `NonLLMStringSimilarity`. Regression tests cover missing vs empty strings, supplementary Unicode characters and the RapidFuzz Jaro-Winkler boost threshold. |
| `_bleu_score`, `_chrf_score` | Default scoring checked against SacreBLEU 2.6.0 fixture values. Python BLEU supplies each reference sentence as a separate one-segment reference stream. Kotlin exposes a subset of SacreBLEU options. |
| `_context_precision`, `_context_recall` | LLM implementations exist. Non-LLM precision uses ranked hits and an inclusive threshold. Recall uses reference coverage and a strict threshold. ID precision and recall use distinct literal IDs. An empty denominator yields NaN for the ID scores. |
| `quoted_spans` | `ragas.metrics.quotedSpansAlignment` returns dataset-wide counts and weights each quote equally. The collections metric has a separate per-sample contract. |
| `_aspect_critic`, `_simple_criteria` | `AspectCritic` and `SimpleCriteriaScore` expose single-turn and multi-turn judges. Tests use scripted verdicts. Python's configurable prompt objects and named aspect presets are outside the tested surface. |
| `_context_entities_recall`, `_sql_semantic_equivalence` | `ContextEntityRecallMetric` uses model-extracted entities when an LLM is supplied. Its no-model path uses the existing heuristic. `LlmSqlEquivalenceMetric` passes the reference schema to a model. The existing collections SQL metric uses a parser. |
| `_answer_correctness`, `_answer_relevance`, `_factual_correctness`, `_noise_sensitivity`, `_summarization`, `_goal_accuracy`, `_topic_adherence` | Corresponding answer-quality, default and agent metrics have scripted-model or fixture tests. Exact legacy prompt and real-model output parity remains unverified. |
| `_faithfulness` | Faithfulness has model-backed tests. `FaithfulnessWithHhemMetric` supports a caller-supplied HHEM classifier and tests statement ordering, batching, tie-to-even rounding and empty decompositions. Model weights and inference runtime are supplied by the caller. |
| `_answer_similarity` | Embedding tests cover negative cosine values, zero and negative thresholds, zero-norm vectors, and whitespace-only inputs. `AnswerSimilarityMetric` uses the legacy result column name. |
| `_domain_specific_rubrics`, `_instance_specific_rubrics` | `RubricsScore` and `InstanceRubrics` implement the LLM paths for both sample types. Tests cover per-metric and per-sample rubrics, reference requirements and context formatting. Existing collections heuristic scorers are also available. |
| `_multi_modal_faithfulness`, `_multi_modal_relevance` | Both scorers pass image content to the configured multimodal judge and consume its boolean verdict. A test verifies actual inline image delivery for each metric. No-model calls retain the collections heuristics. |
| `_nv_metrics` | Answer Accuracy, Context Relevance and Response Groundedness use two judge prompts with a configured model. The latter two retain their heuristic paths when invoked without a model. |
| `_tool_call_accuracy`, `_tool_call_f1` | Accuracy compares Python-style string representations with a configurable single-turn metric and orders calls by name and argument pairs. F1 uses set equality, including numeric equality across integer, float and boolean JSON values. |
| `_rouge_score`, `_datacompy_score` | ROUGE uses ASCII tokenization and Porter stemming with NLTK extensions. DataCompy compares shared row indices and case-insensitive column names. Regression cases were checked with rouge-score 0.1.2 and DataComPy 0.16.8. Full pandas CSV type inference and all parser edge cases remain unverified. |
| `numeric`, `discrete`, `ranking` | Kotlin primitive metric classes and structured/fallback parser tests exist. Python decorator and validator APIs are separate from these scorers. |


### Metric prompts

The 17 prompt functions in `src/ragas/prompt/metrics/*.py` have Kotlin renderers in
`ragas.prompt.metrics`. Their instructions, schemas and few-shot examples are packaged
as classpath resources. `MetricPromptsTest` compares the rendered text with 20 Python
reference outputs, including all four atomicity/coverage combinations, after trimming
trailing whitespace from template lines. Inputs include quotes, a newline, a backslash,
a supplementary Unicode character and literal placeholder syntax.
`AgentWorkflowLlmParityTest` also checks the two retrieval judges through the scoring APIs.
Python's abstract `BasePrompt.adapt` translation API is separate from the concrete
prompt functions covered by these comparisons.
