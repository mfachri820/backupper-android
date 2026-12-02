package io.github.mfachri820.backupper.importance

import io.github.mfachri820.backupper.domain.FileKind

/**
 * Offline, transparent rules (brief 6.2). Always on. Produces a label, a 0..1 importance,
 * a confidence and the reasons behind it. Safety overrides are applied last and also by
 * [SafetyOverrides] so that any future classifier (Jev) obeys them too.
 */
class RuleBasedClassifier(
    private val thresholds: RuleThresholds = RuleThresholds(),
) : ImportanceClassifier {

    override val engineVersion: String = ENGINE_VERSION

    override suspend fun classify(features: FileFeatures): ImportanceVerdict = classifyNow(features)

    fun classifyNow(f: FileFeatures): ImportanceVerdict {
        val reasons = ArrayList<Reason>()
        var label = Label.KEEP
        var importance = 0.6f
        var confidence = 0.3f // "no strong opinion": a candidate for Jev in Phase 5
        var category: String? = null

        fun set(l: Label, imp: Float, conf: Float, cat: String?, vararg r: Reason) {
            label = l
            importance = imp
            confidence = conf
            category = cat
            reasons.addAll(r)
        }

        val isMedia = f.kind == FileKind.IMAGE || f.kind == FileKind.VIDEO
        when {
            f.keywordHit != null ->
                set(Label.KEEP, 0.95f, 0.9f, "identity_or_legal_document", Reason(ReasonCode.KEYWORD_MATCH, f.keywordHit))

            f.sizeBytes == 0L || f.extension in TEMP_EXTENSIONS || f.name.startsWith("~$") ->
                set(Label.JUNK, 0.02f, 0.95f, "installer_or_temp", Reason(ReasonCode.TEMP_OR_EMPTY))

            f.isDuplicateExtra ->
                set(Label.JUNK, 0.1f, 0.9f, null, Reason(ReasonCode.EXACT_DUPLICATE))

            f.kind == FileKind.APK ->
                set(Label.JUNK, 0.15f, 0.85f, "installer_or_temp", Reason(ReasonCode.APK_INSTALLER))

            f.role == FolderRole.CAMERA && isMedia ->
                set(Label.KEEP, 0.9f, 0.8f, "personal_photo_or_video", Reason(ReasonCode.CAMERA_ORIGINAL))

            f.role == FolderRole.SCREENSHOTS || f.role == FolderRole.SCREEN_RECORDINGS -> when {
                f.ageDays > thresholds.screenshotJunkDays ->
                    set(Label.JUNK, 0.25f, 0.7f, "screenshot", Reason(ReasonCode.SCREENSHOT_OLD_DAYS, f.ageDays.toString()))
                f.ageDays > thresholds.screenshotUnsureDays ->
                    set(Label.UNSURE, 0.4f, 0.5f, "screenshot", Reason(ReasonCode.SCREENSHOT_OLD_DAYS, f.ageDays.toString()))
                else -> set(Label.KEEP, 0.55f, 0.4f, "screenshot", Reason(ReasonCode.SCREENSHOT_RECENT))
            }

            f.role == FolderRole.WHATSAPP_SENT ->
                set(Label.JUNK, 0.2f, 0.7f, "forwarded_media_or_meme", Reason(ReasonCode.MESSENGER_SENT_COPY))

            f.role.isMessenger && isMedia -> when {
                f.hasExactDuplicateElsewhere ->
                    set(Label.JUNK, 0.2f, 0.75f, "forwarded_media_or_meme", Reason(ReasonCode.MESSENGER_RECEIVED), Reason(ReasonCode.EXACT_DUPLICATE))
                f.ageDays > thresholds.messengerUnsureDays ->
                    set(Label.UNSURE, 0.35f, 0.5f, "forwarded_media_or_meme", Reason(ReasonCode.MESSENGER_RECEIVED))
                else -> set(Label.KEEP, 0.5f, 0.3f, "forwarded_media_or_meme", Reason(ReasonCode.MESSENGER_RECEIVED))
            }

            f.role == FolderRole.DOWNLOADS && f.ageDays > thresholds.downloadOldDays -> when (f.kind) {
                FileKind.ARCHIVE ->
                    set(Label.JUNK, 0.2f, 0.6f, "installer_or_temp", Reason(ReasonCode.OLD_DOWNLOAD_DAYS, f.ageDays.toString()))
                else ->
                    set(Label.UNSURE, 0.4f, 0.5f, null, Reason(ReasonCode.OLD_DOWNLOAD_DAYS, f.ageDays.toString()))
            }

            f.kind == FileKind.DOCUMENT ->
                set(Label.KEEP, 0.7f, 0.5f, "work_or_study_file", Reason(ReasonCode.DOCUMENT))

            else -> {
                if (f.sizeBytes >= thresholds.largeFileBytes) reasons += Reason(ReasonCode.LARGE_FILE)
            }
        }

        return SafetyOverrides.apply(
            ImportanceVerdict(
                label = label,
                importance = importance,
                category = category,
                confidence = confidence,
                reasons = reasons,
                source = VerdictSource.RULES,
                engineVersion = ENGINE_VERSION,
            ),
            f,
        )
    }

    companion object {
        const val ENGINE_VERSION = "rules-1"
        private val TEMP_EXTENSIONS = setOf("tmp", "temp", "part", "crdownload", "partial", "download")
    }
}

data class RuleThresholds(
    val screenshotUnsureDays: Long = 30,
    val screenshotJunkDays: Long = 180,
    val messengerUnsureDays: Long = 90,
    val downloadOldDays: Long = 90,
    val largeFileBytes: Long = 100_000_000,
)

/** Brief 6.2: these always beat any classifier, applied last. */
object SafetyOverrides {
    fun apply(v: ImportanceVerdict, f: FileFeatures): ImportanceVerdict {
        if (f.isLocked) {
            return v.copy(label = Label.KEEP, importance = maxOf(v.importance, 0.9f), confidence = 1f, reasons = listOf(Reason(ReasonCode.LOCKED)) + v.reasons)
        }
        if (f.isFavorite) {
            return v.copy(label = Label.KEEP, importance = maxOf(v.importance, 0.9f), confidence = 1f, reasons = listOf(Reason(ReasonCode.FAVORITE)) + v.reasons)
        }
        val personalMedia = (f.kind == FileKind.IMAGE || f.kind == FileKind.VIDEO) &&
            (f.role == FolderRole.CAMERA || v.category == "personal_photo_or_video")
        // A personal photo/video that isn't backed up can be UNSURE at most — unless it is an
        // exact duplicate extra (another identical copy is kept, so nothing is lost).
        if (personalMedia && !f.isBackedUp && v.label == Label.JUNK && !f.isDuplicateExtra) {
            return v.copy(label = Label.UNSURE, reasons = v.reasons + Reason(ReasonCode.NOT_BACKED_UP))
        }
        return v
    }
}
