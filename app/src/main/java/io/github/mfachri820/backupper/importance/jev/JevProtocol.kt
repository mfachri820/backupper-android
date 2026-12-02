package io.github.mfachri820.backupper.importance.jev

import io.github.mfachri820.backupper.importance.FileFeatures
import io.github.mfachri820.backupper.importance.ImportanceVerdict
import io.github.mfachri820.backupper.importance.Label
import io.github.mfachri820.backupper.importance.Reason
import io.github.mfachri820.backupper.importance.ReasonCode
import io.github.mfachri820.backupper.importance.SafetyOverrides
import io.github.mfachri820.backupper.importance.VerdictSource
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Request building and answer mapping for TypeSafe's System One API (Jev), checked against
 * docs.typesafe.ai on 2026-12-02 (brief 6.1/6.3). Pure Kotlin so it is unit-testable.
 *
 * Privacy (brief 6.3/6.4): only metadata is sent — never contents or thumbnails. Dates and
 * sizes are pre-bucketed here because Jev is weak at arithmetic and date comparison.
 */
object JevProtocol {
    const val MAX_NAME_CHARS = 120

    data class Thresholds(
        val junkSafeToDelete: Float = 0.85f,
        val junkMaxImportance: Float = 0.30f,
        val junkMinConfidence: Float = 0.60f,
        val keepMinImportance: Float = 0.70f,
        val keepMaxSafeToDelete: Float = 0.30f,
    )

    /** Parsed answers we use. */
    data class Answers(
        val model: String,
        val importanceScore: Double,
        val importanceLevels: Int,
        val importanceConfidence: Double,
        val category: String?,
        val categoryConfidence: Double,
        val safeToDelete: Double,
    ) {
        /** Brief 6.3 step 1: normalise the score to 0..1 using the legend's range. */
        val importance: Float
            get() = if (importanceLevels <= 1) 0.5f else (importanceScore / (importanceLevels - 1)).toFloat().coerceIn(0f, 1f)
    }

    fun sizeBucket(bytes: Long): String = when {
        bytes == 0L -> "empty"
        bytes < 100_000 -> "under_100_kb"
        bytes < 1_000_000 -> "under_1_mb"
        bytes < 10_000_000 -> "1_to_10_mb"
        bytes < 100_000_000 -> "10_to_100_mb"
        bytes < 1_000_000_000 -> "100_mb_to_1_gb"
        else -> "over_1_gb"
    }

    fun ageBucket(days: Long): String = when {
        days < 1 -> "today"
        days < 7 -> "this_week"
        days < 30 -> "this_month"
        days < 180 -> "1_to_6_months"
        days < 365 -> "6_to_12_months"
        days < 3 * 365 -> "over_1_year"
        else -> "over_3_years"
    }

    /** File names are untrusted input: control characters stripped, length capped. */
    fun safeName(name: String): String =
        name.filter { it.code >= 0x20 && it != '\u007F' }.take(MAX_NAME_CHARS)

    fun buildRequest(model: String, f: FileFeatures, sendFileNames: Boolean): JsonObject = buildJsonObject {
        put("model", model)
        putJsonObject("state") {
            if (sendFileNames) put("file_name", safeName(f.name))
            put("extension", f.extension?.take(16) ?: "")
            put("kind", f.kind.name.lowercase())
            put("folder_role", f.role.featureName)
            put("size_bucket", sizeBucket(f.sizeBytes))
            put("age_bucket", ageBucket(f.ageDays))
            put("is_screenshot", f.role.featureName == "screenshots")
            put("has_exact_duplicate_elsewhere", f.hasExactDuplicateElsewhere)
            put("backed_up_to_ssd", f.isBackedUp)
            put("user_favorited", f.isFavorite)
            put("name_matches_keep_keyword", f.keywordHit != null)
        }
        putJsonObject("questions") {
            putJsonObject(Q_IMPORTANCE) {
                put("type", "score")
                put("instructions", "How much would the owner of this phone regret losing this file?")
                putJsonArray("criteria") {
                    add(JsonPrimitive("Worthless: cache, temp or broken files"))
                    add(JsonPrimitive("Low: forwarded media, memes, old installers, stale downloads"))
                    add(JsonPrimitive("Unclear"))
                    add(JsonPrimitive("Probably worth keeping"))
                    add(JsonPrimitive("Irreplaceable: personal photos and videos, IDs, contracts, work or school documents"))
                }
            }
            putJsonObject(Q_CATEGORY) {
                put("type", "choice")
                put("instructions", "What kind of file is this most likely to be?")
                putJsonObject("criteria") {
                    put("personal_photo_or_video", "Taken by the owner with the camera")
                    put("screenshot", "Screen capture")
                    put("forwarded_media_or_meme", "Media received through a messenger or saved from social apps")
                    put("identity_or_legal_document", "ID card, passport, certificate, contract")
                    put("receipt_or_bill", "Receipt, invoice, bank or payment proof")
                    put("work_or_study_file", "Document, spreadsheet, slides or project file")
                    put("installer_or_temp", "APK, archive already extracted, temp or cache file")
                    put("downloaded_media", "Music, movie or video downloaded from the internet")
                    put("other", "None of the above")
                }
            }
            putJsonObject(Q_SAFE) {
                put("type", "noul")
                put("instructions", "Could this file be deleted without the owner ever missing it?")
                putJsonObject("criteria") {
                    put("true", "Disposable or easy to get again")
                    put("false", "Personal, unique or likely needed later")
                }
            }
        }
    }

    /** Parses a 200 response body. Throws [JevProtocolException] if an expected answer is missing. */
    fun parseAnswers(root: JsonObject): Answers {
        val answers = root["answers"]?.asObject() ?: throw JevProtocolException("no answers")
        val imp = answers[Q_IMPORTANCE]?.asObject() ?: throw JevProtocolException("no importance answer")
        val cat = answers[Q_CATEGORY]?.asObject()
        val safe = answers[Q_SAFE]?.asObject() ?: throw JevProtocolException("no safe_to_delete answer")
        val legend = imp["legend"]?.asObject()
        return Answers(
            model = root["model"]?.jsonPrimitive?.content ?: "unknown",
            importanceScore = imp["score"].num() ?: throw JevProtocolException("no score"),
            importanceLevels = legend?.size ?: 5,
            importanceConfidence = imp["confidence"].num() ?: 0.0,
            category = cat?.get("choice")?.jsonPrimitive?.content,
            categoryConfidence = cat?.get("confidence").num() ?: 0.0,
            safeToDelete = safe["noul"].num()?.coerceIn(0.0, 1.0) ?: throw JevProtocolException("no noul"),
        )
    }

    /**
     * Brief 6.3: answers → label, reasons written by our code, then safety overrides last.
     */
    fun toVerdict(a: Answers, f: FileFeatures, t: Thresholds, engineVersion: String, rulesReasons: List<Reason>): ImportanceVerdict {
        val importance = a.importance
        val label = when {
            a.safeToDelete >= t.junkSafeToDelete && importance <= t.junkMaxImportance && a.importanceConfidence >= t.junkMinConfidence -> Label.JUNK
            importance >= t.keepMinImportance && a.safeToDelete <= t.keepMaxSafeToDelete -> Label.KEEP
            else -> Label.UNSURE
        }
        val reasons = ArrayList<Reason>()
        a.category?.let { reasons += Reason(ReasonCode.JEV_CATEGORY, it) }
        reasons += Reason(ReasonCode.JEV_SAFE_TO_DELETE_PERCENT, (a.safeToDelete * 100).toInt().toString())
        reasons += rulesReasons.filter { it.code != ReasonCode.JEV_CATEGORY && it.code != ReasonCode.JEV_SAFE_TO_DELETE_PERCENT }
        val v = ImportanceVerdict(
            label = label,
            importance = importance,
            category = a.category,
            confidence = a.importanceConfidence.toFloat().coerceIn(0f, 1f),
            reasons = reasons,
            source = VerdictSource.JEV,
            engineVersion = engineVersion,
        )
        return SafetyOverrides.apply(v, f)
    }

    private fun JsonElement.asObject(): JsonObject? = this as? JsonObject
    private fun JsonElement?.num(): Double? = (this as? JsonPrimitive)?.let { it.doubleOrNull ?: it.booleanOrNull?.let { b -> if (b) 1.0 else 0.0 } }

    const val Q_IMPORTANCE = "importance"
    const val Q_CATEGORY = "category"
    const val Q_SAFE = "safe_to_delete"
}

class JevProtocolException(message: String) : Exception(message)
