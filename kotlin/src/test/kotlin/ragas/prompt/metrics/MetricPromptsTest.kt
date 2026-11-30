package ragas.prompt.metrics

import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals

class MetricPromptsTest {
    @Test
    fun templatesMatchPythonReferenceOutputs() {
        val text = "Q\"\\😀\n{{text}}"
        val items = listOf(text, "second")
        // SHA-256 of each Python prompt with trailing line whitespace removed.
        val cases =
            listOf(
                answerAccuracyJudge1Prompt(text, text, text) to "e1ba36325058971c94bd65d43cc4e96e9b846268ef64de7524c84dfe370d8f73",
                answerAccuracyJudge2Prompt(text, text, text) to "fc4735adc1be0a340259c5001d315fcf56013196bcf5a5964c9e33bd147b3155",
                correctnessClassifierPrompt(text, items, items) to "4286232e5d80cfc8546936a1740c58ca6de32d9e518ca0b8a74b4fdafdbb5e23",
                answerRelevancyPrompt(text) to "b2b468015707a75596e8a37c24ef4c81f49a1dffe6f0fcb09e1d7202579562b1",
                statementGeneratorPrompt(text, text) to "b8c57d669f40c385c7cf6d81a24d873b84e2cb3f3d31a6867baa36c67e5f99af",
                nliStatementPrompt(text, items) to "6cbf8b33e12a42a5910278006c58e4f52e4623ef1c46619fecadc4ba3e4b6aa0",
                extractEntitiesPrompt(text) to "7952185635e5a201787b50f66bff55a01cd464a66df4600684f32d239323e37a",
                contextRecallPrompt(text, text, text) to "7f06fcd692a3a03cb8eefc4b0dcce0ff5edd2f1f9bcceaedbd9d3efbd17121bc",
                contextRelevanceJudge1Prompt(text, text) to "e72f7ad3b4873de25d0311570eaa3573241d4c65e252dc3adf78680e126d1319",
                contextRelevanceJudge2Prompt(text, text) to "ee4c65016d1d9b0a23dddeb9895b0ade34f2b3584ff6910a28426b899fe16fcd",
                claimDecompositionPrompt(text, "low", "low") to "398cf36ccb708c0af5a3ad4f69b89540dc477cc53fa0e5d97f0231e90504f56d",
                claimDecompositionPrompt(text, "low", "high") to "cf41339179259392b41735fbdb8e88d0c6096c1a3b65415d42d8b6dcd7e5a3ce",
                claimDecompositionPrompt(text, "high", "low") to "0f85eddef90886c0298e1fab5606662f092912cc65dc3cc05d775fa35d150804",
                claimDecompositionPrompt(text, "high", "high") to "cd59f1a1b427494eeab1533baa8c870959e1ccee847605bb64be7be1cc44708e",
                noiseNliStatementPrompt(text, items) to "3befa756fb22de048b3b2e17ec685997f7a032335ea861423844d1d1a691699b",
                responseGroundednessJudge1Prompt(text, text) to "d3db6181545174ea94e249067320819b776b48087180b76501d7c0ffb59095e7",
                responseGroundednessJudge2Prompt(text, text) to "8296a3bb992b4172f0f7d9df5f941796ad9b3da0bd6ea4aaee683d2f52a36f4b",
                extractKeyphrasesPrompt(text) to "5626f8f3e661612c1bb2a08d6701a9ff97db56f6325f4197103e0edea1b3ad80",
                generateQuestionsPrompt(text, items) to "85dad928937d53d693807cc5d18ec36507119677164ca45a37e9b2ad11bbd833",
                generateAnswersPrompt(text, items) to "61aad0f2d0557f93bf1431ddf01c5860ea6b5a72cf4b2ef236132de9fa95da02",
            )
        for ((prompt, expected) in cases) {
            val digest = MessageDigest.getInstance("SHA-256").digest(prompt.toByteArray()).toHexString()
            assertEquals(expected, digest, prompt.take(80))
        }
    }
}
