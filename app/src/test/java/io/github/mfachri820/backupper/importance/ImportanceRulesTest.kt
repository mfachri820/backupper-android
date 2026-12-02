package io.github.mfachri820.backupper.importance

import com.google.common.truth.Truth.assertThat
import io.github.mfachri820.backupper.domain.DuplicateCandidate
import io.github.mfachri820.backupper.domain.DuplicateKeeper
import io.github.mfachri820.backupper.domain.FileKind
import io.github.mfachri820.backupper.domain.KeeperRule
import org.junit.Test

class ImportanceRulesTest {

    private val classifier = RuleBasedClassifier()

    private fun features(
        name: String = "IMG_1.jpg",
        kind: FileKind = FileKind.IMAGE,
        role: FolderRole = FolderRole.OTHER,
        ageDays: Long = 10,
        size: Long = 2_000_000,
        favorite: Boolean = false,
        locked: Boolean = false,
        dupElsewhere: Boolean = false,
        dupExtra: Boolean = false,
        backedUp: Boolean = false,
        keyword: String? = null,
    ) = FileFeatures(name, name.substringAfterLast('.', "").ifEmpty { null }, kind, role, size, ageDays, favorite, locked, dupElsewhere, dupExtra, backedUp, keyword)

    // ---- Folder roles ----

    @Test
    fun `folder roles are recognised`() {
        assertThat(FolderRole.of("DCIM/Camera")).isEqualTo(FolderRole.CAMERA)
        assertThat(FolderRole.of("DCIM/Screenshots")).isEqualTo(FolderRole.SCREENSHOTS)
        assertThat(FolderRole.of("Pictures/Screenshots")).isEqualTo(FolderRole.SCREENSHOTS)
        assertThat(FolderRole.of("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images")).isEqualTo(FolderRole.WHATSAPP_RECEIVED)
        assertThat(FolderRole.of("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/Sent")).isEqualTo(FolderRole.WHATSAPP_SENT)
        assertThat(FolderRole.of("WhatsApp/Databases")).isEqualTo(FolderRole.OTHER)
        assertThat(FolderRole.of("Telegram/Telegram Images")).isEqualTo(FolderRole.TELEGRAM)
        assertThat(FolderRole.of("Download")).isEqualTo(FolderRole.DOWNLOADS)
        assertThat(FolderRole.of("Download/Sub")).isEqualTo(FolderRole.DOWNLOADS)
        assertThat(FolderRole.of("Documents/Work")).isEqualTo(FolderRole.DOCUMENTS)
        assertThat(FolderRole.of("Pictures", "Screenshot_2024.png")).isEqualTo(FolderRole.SCREENSHOTS)
    }

    // ---- Rules ----

    @Test
    fun `old screenshots are junk, middle-aged unsure, recent kept`() {
        assertThat(classifier.classifyNow(features(role = FolderRole.SCREENSHOTS, ageDays = 200)).label).isEqualTo(Label.JUNK)
        assertThat(classifier.classifyNow(features(role = FolderRole.SCREENSHOTS, ageDays = 60)).label).isEqualTo(Label.UNSURE)
        assertThat(classifier.classifyNow(features(role = FolderRole.SCREENSHOTS, ageDays = 3)).label).isEqualTo(Label.KEEP)
    }

    @Test
    fun `reasons explain the label`() {
        val v = classifier.classifyNow(features(role = FolderRole.SCREENSHOTS, ageDays = 200))
        assertThat(v.reasons).contains(Reason(ReasonCode.SCREENSHOT_OLD_DAYS, "200"))
        assertThat(v.source).isEqualTo(VerdictSource.RULES)
    }

    @Test
    fun `apks, temp and empty files are junk`() {
        assertThat(classifier.classifyNow(features(name = "app.apk", kind = FileKind.APK)).label).isEqualTo(Label.JUNK)
        assertThat(classifier.classifyNow(features(name = "x.tmp", kind = FileKind.OTHER)).label).isEqualTo(Label.JUNK)
        assertThat(classifier.classifyNow(features(name = "empty.txt", kind = FileKind.DOCUMENT, size = 0)).label).isEqualTo(Label.JUNK)
    }

    @Test
    fun `keywords keep a file whatever else applies`() {
        val v = classifier.classifyNow(features(name = "passport.jpg", role = FolderRole.DOWNLOADS, ageDays = 500, keyword = "passport"))
        assertThat(v.label).isEqualTo(Label.KEEP)
        assertThat(v.reasons.first().code).isEqualTo(ReasonCode.KEYWORD_MATCH)
    }

    @Test
    fun `camera originals are kept`() {
        assertThat(classifier.classifyNow(features(role = FolderRole.CAMERA, ageDays = 900)).label).isEqualTo(Label.KEEP)
    }

    @Test
    fun `messenger media with a duplicate elsewhere is junk`() {
        val v = classifier.classifyNow(features(role = FolderRole.WHATSAPP_RECEIVED, dupElsewhere = true))
        assertThat(v.label).isEqualTo(Label.JUNK)
    }

    @Test
    fun `an unremarkable file is kept with low confidence`() {
        val v = classifier.classifyNow(features(kind = FileKind.AUDIO, role = FolderRole.MUSIC))
        assertThat(v.label).isEqualTo(Label.KEEP)
        assertThat(v.confidence).isLessThan(0.5f)
    }

    // ---- Safety overrides ----

    @Test
    fun `locked and favourite files are always kept`() {
        assertThat(classifier.classifyNow(features(name = "a.apk", kind = FileKind.APK, locked = true)).label).isEqualTo(Label.KEEP)
        assertThat(classifier.classifyNow(features(role = FolderRole.SCREENSHOTS, ageDays = 400, favorite = true)).label).isEqualTo(Label.KEEP)
    }

    @Test
    fun `personal media that is not backed up is never junk`() {
        val junk = ImportanceVerdict(Label.JUNK, 0.1f, "personal_photo_or_video", 0.9f, emptyList(), VerdictSource.JEV, "x")
        val f = features(role = FolderRole.CAMERA)
        assertThat(SafetyOverrides.apply(junk, f).label).isEqualTo(Label.UNSURE)
        assertThat(SafetyOverrides.apply(junk, f.copy(isBackedUp = true)).label).isEqualTo(Label.JUNK)
    }

    @Test
    fun `reasons survive encode and decode`() {
        val reasons = listOf(Reason(ReasonCode.SCREENSHOT_OLD_DAYS, "200"), Reason(ReasonCode.APK_INSTALLER))
        assertThat(Reason.decodeAll(Reason.encodeAll(reasons))).isEqualTo(reasons)
        assertThat(Reason.decodeAll("BOGUS;APK_INSTALLER")).containsExactly(Reason(ReasonCode.APK_INSTALLER))
    }

    // ---- Duplicate keeper ----

    private val camera = DuplicateCandidate(1, "DCIM/Camera", modifiedAt = 100, width = 4000, height = 3000, isLocked = false)
    private val whatsapp = DuplicateCandidate(2, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images", 50, 1600, 1200, false)
    private val download = DuplicateCandidate(3, "Download", 300, 4000, 3000, false)

    @Test
    fun `keeper prefers the camera copy over messenger copies`() {
        assertThat(DuplicateKeeper.choose(listOf(whatsapp, download, camera), KeeperRule.PREFER_CAMERA)).isEqualTo(1L)
        assertThat(DuplicateKeeper.extras(listOf(whatsapp, download, camera), KeeperRule.PREFER_CAMERA)).containsExactly(2L, 3L)
    }

    @Test
    fun `keeper rules newest oldest and resolution`() {
        val g = listOf(camera, whatsapp, download)
        assertThat(DuplicateKeeper.choose(g, KeeperRule.NEWEST)).isEqualTo(3L)
        assertThat(DuplicateKeeper.choose(g, KeeperRule.OLDEST)).isEqualTo(2L)
        assertThat(DuplicateKeeper.choose(g, KeeperRule.HIGHEST_RESOLUTION)).isEqualTo(1L) // tie with 3 → camera wins
    }

    @Test
    fun `a locked copy is always the keeper and is never an extra`() {
        val lockedWa = whatsapp.copy(isLocked = true)
        val g = listOf(camera, lockedWa, download)
        assertThat(DuplicateKeeper.choose(g, KeeperRule.PREFER_CAMERA)).isEqualTo(2L)
        assertThat(DuplicateKeeper.extras(g, KeeperRule.PREFER_CAMERA)).containsExactly(1L, 3L)
    }
}
