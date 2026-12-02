package io.github.mfachri820.backupper.importance.jev

import com.google.common.truth.Truth.assertThat
import io.github.mfachri820.backupper.domain.FileKind
import io.github.mfachri820.backupper.importance.FileFeatures
import io.github.mfachri820.backupper.importance.FolderRole
import io.github.mfachri820.backupper.importance.Label
import io.github.mfachri820.backupper.importance.ReasonCode
import io.github.mfachri820.backupper.importance.VerdictSource
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertThrows
import org.junit.Test

class JevTest {

    private val features = FileFeatures(
        name = "IMG-20240311-WA0042.jpg",
        extension = "jpg",
        kind = FileKind.IMAGE,
        role = FolderRole.WHATSAPP_RECEIVED,
        sizeBytes = 400_000,
        ageDays = 500,
        isFavorite = false,
        isLocked = false,
        hasExactDuplicateElsewhere = true,
        isDuplicateExtra = false,
        isBackedUp = false,
        keywordHit = null,
    )

    /** Recorded-style response in the documented shape (docs.typesafe.ai, System One). */
    private fun response(score: Double, scoreConfidence: Double, category: String, safe: Double) = """
        {
          "model": "jev-1.14.0",
          "answers": {
            "importance": {"type": "score", "score": $score, "confidence": $scoreConfidence,
              "legend": {"0": "Worthless", "1": "Low", "2": "Unclear", "3": "Probably worth keeping", "4": "Irreplaceable"},
              "probabilities": {"0": 0.1, "1": 0.6, "2": 0.2, "3": 0.05, "4": 0.05}},
            "category": {"type": "choice", "choice": "$category", "confidence": 0.82,
              "probabilities": {"$category": 0.82, "other": 0.18}},
            "safe_to_delete": {"type": "noul", "noul": $safe}
          },
          "usage": {"input_tokens": 300, "output_tokens": 20}
        }
    """.trimIndent()

    private fun parse(s: String) = JevProtocol.parseAnswers(Json.parseToJsonElement(s).jsonObject)

    @Test
    fun `request contains bucketed metadata and no raw dates or sizes`() {
        val body = JevProtocol.buildRequest("jev-latest", features, sendFileNames = true)
        val state = body["state"]!!.jsonObject
        assertThat(body["model"]!!.jsonPrimitive.content).isEqualTo("jev-latest")
        assertThat(state["size_bucket"]!!.jsonPrimitive.content).isEqualTo("under_1_mb")
        assertThat(state["age_bucket"]!!.jsonPrimitive.content).isEqualTo("over_1_year")
        assertThat(state["folder_role"]!!.jsonPrimitive.content).isEqualTo("whatsapp_received")
        assertThat(state.keys).doesNotContain("size_bytes")
        assertThat(body["questions"]!!.jsonObject.keys).containsExactly("importance", "category", "safe_to_delete")
    }

    @Test
    fun `file names are optional, truncated and stripped of control characters`() {
        val noNames = JevProtocol.buildRequest("m", features, sendFileNames = false)
        assertThat(noNames["state"]!!.jsonObject.keys).doesNotContain("file_name")
        val long = features.copy(name = "a\u0000b\n" + "x".repeat(300))
        val name = JevProtocol.buildRequest("m", long, true)["state"]!!.jsonObject["file_name"]!!.jsonPrimitive.content
        assertThat(name.length).isEqualTo(120)
        assertThat(name).startsWith("abx")
    }

    @Test
    fun `score is normalised with the legend range`() {
        assertThat(parse(response(1.0, 0.7, "forwarded_media_or_meme", 0.9)).importance).isWithin(1e-6f).of(0.25f)
        assertThat(parse(response(4.0, 0.7, "other", 0.1)).importance).isWithin(1e-6f).of(1f)
    }

    @Test
    fun `junk needs high safe-to-delete, low importance and enough confidence`() {
        val t = JevProtocol.Thresholds()
        val junk = JevProtocol.toVerdict(parse(response(1.0, 0.7, "forwarded_media_or_meme", 0.9)), features, t, "v", emptyList())
        assertThat(junk.label).isEqualTo(Label.JUNK)
        assertThat(junk.source).isEqualTo(VerdictSource.JEV)
        assertThat(junk.reasons.map { it.code }).containsAtLeast(ReasonCode.JEV_CATEGORY, ReasonCode.JEV_SAFE_TO_DELETE_PERCENT)

        val lowConfidence = JevProtocol.toVerdict(parse(response(1.0, 0.4, "forwarded_media_or_meme", 0.9)), features, t, "v", emptyList())
        assertThat(lowConfidence.label).isEqualTo(Label.UNSURE)
    }

    @Test
    fun `keep needs high importance and low safe-to-delete, otherwise unsure`() {
        val t = JevProtocol.Thresholds()
        assertThat(JevProtocol.toVerdict(parse(response(3.6, 0.8, "receipt_or_bill", 0.1)), features, t, "v", emptyList()).label).isEqualTo(Label.KEEP)
        assertThat(JevProtocol.toVerdict(parse(response(2.0, 0.8, "other", 0.5)), features, t, "v", emptyList()).label).isEqualTo(Label.UNSURE)
    }

    @Test
    fun `safety overrides beat Jev`() {
        val t = JevProtocol.Thresholds()
        val junkAnswer = parse(response(0.2, 0.9, "personal_photo_or_video", 0.95))
        val camera = features.copy(role = FolderRole.CAMERA)
        assertThat(JevProtocol.toVerdict(junkAnswer, camera, t, "v", emptyList()).label).isEqualTo(Label.UNSURE)
        assertThat(JevProtocol.toVerdict(junkAnswer, features.copy(isFavorite = true), t, "v", emptyList()).label).isEqualTo(Label.KEEP)
        assertThat(JevProtocol.toVerdict(junkAnswer, features.copy(isLocked = true), t, "v", emptyList()).label).isEqualTo(Label.KEEP)
    }

    @Test
    fun `missing answers are reported, not guessed`() {
        assertThrows(JevProtocolException::class.java) { parse("""{"model":"x","answers":{}}""") }
    }

    @Test
    fun `client sends bearer auth, retries 429 and parses the answer`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse.Builder().code(429).body("""{"detail":"slow down"}""").build())
            server.enqueue(MockResponse.Builder().code(200).body(response(1.0, 0.7, "other", 0.9)).build())
            server.start()
            val client = JevClient(JevClient.defaultHttpClient(), server.url("/").toString(), "test-key", backoffBaseMs = 0)
            val answers = JevProtocol.parseAnswers(client.ask(JevProtocol.buildRequest("jev-latest", features, false)))
            assertThat(answers.model).isEqualTo("jev-1.14.0")
            assertThat(server.requestCount).isEqualTo(2)
            assertThat(server.takeRequest().headers["Authorization"]).isEqualTo("Bearer test-key")
        }
    }

    @Test
    fun `client does not retry a rejected key`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse.Builder().code(401).body("""{"detail":"bad key"}""").build())
            server.start()
            val client = JevClient(JevClient.defaultHttpClient(), server.url("/").toString(), "bad", backoffBaseMs = 0)
            val e = runCatching { client.ask(JevProtocol.buildRequest("m", features, false)) }.exceptionOrNull()
            assertThat(e).isInstanceOf(JevHttpException::class.java)
            assertThat((e as JevHttpException).code).isEqualTo(401)
            assertThat(server.requestCount).isEqualTo(1)
        }
    }
}
