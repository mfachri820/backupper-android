package io.github.mfachri820.backupper.ui.importance

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.data.db.VerdictEntity
import io.github.mfachri820.backupper.domain.SmartGroup
import io.github.mfachri820.backupper.importance.Label
import io.github.mfachri820.backupper.importance.Reason
import io.github.mfachri820.backupper.importance.ReasonCode

/** Human-readable reason, written by our code from the reason code (brief 6.2). */
@Composable
fun reasonText(reason: Reason): String {
    val n = reason.arg?.toIntOrNull() ?: 0
    return when (reason.code) {
        ReasonCode.LOCKED -> stringResource(R.string.reason_locked)
        ReasonCode.FAVORITE -> stringResource(R.string.reason_favorite)
        ReasonCode.CAMERA_ORIGINAL -> stringResource(R.string.reason_camera)
        ReasonCode.NOT_BACKED_UP -> stringResource(R.string.reason_not_backed_up)
        ReasonCode.BACKED_UP -> stringResource(R.string.reason_backed_up)
        ReasonCode.SCREENSHOT_OLD_DAYS -> if (n >= 60) {
            pluralStringResource(R.plurals.reason_screenshot_old_months, n / 30, n / 30)
        } else {
            pluralStringResource(R.plurals.reason_screenshot_old_days, n, n)
        }
        ReasonCode.SCREENSHOT_RECENT -> stringResource(R.string.reason_screenshot_recent)
        ReasonCode.MESSENGER_RECEIVED -> stringResource(R.string.reason_messenger_received)
        ReasonCode.MESSENGER_SENT_COPY -> stringResource(R.string.reason_messenger_sent)
        ReasonCode.EXACT_DUPLICATE -> stringResource(R.string.reason_duplicate)
        ReasonCode.APK_INSTALLER -> stringResource(R.string.reason_apk)
        ReasonCode.OLD_DOWNLOAD_DAYS -> pluralStringResource(R.plurals.reason_old_download_months, maxOf(1, n / 30), maxOf(1, n / 30))
        ReasonCode.TEMP_OR_EMPTY -> stringResource(R.string.reason_temp)
        ReasonCode.KEYWORD_MATCH -> stringResource(R.string.reason_keyword, reason.arg.orEmpty())
        ReasonCode.DOCUMENT -> stringResource(R.string.reason_document)
        ReasonCode.LARGE_FILE -> stringResource(R.string.reason_large)
        ReasonCode.USER_PATTERN_KEEP -> stringResource(R.string.reason_user_pattern)
        ReasonCode.JEV_CATEGORY -> stringResource(R.string.reason_jev_category, categoryText(reason.arg))
        ReasonCode.JEV_SAFE_TO_DELETE_PERCENT -> stringResource(R.string.reason_jev_safe, n)
    }
}

@Composable
fun categoryText(category: String?): String = when (category) {
    "personal_photo_or_video" -> stringResource(R.string.category_personal)
    "screenshot" -> stringResource(R.string.category_screenshot)
    "forwarded_media_or_meme" -> stringResource(R.string.category_forwarded)
    "identity_or_legal_document" -> stringResource(R.string.category_identity)
    "receipt_or_bill" -> stringResource(R.string.category_receipt)
    "work_or_study_file" -> stringResource(R.string.category_work)
    "installer_or_temp" -> stringResource(R.string.category_installer)
    "downloaded_media" -> stringResource(R.string.category_downloaded)
    else -> stringResource(R.string.category_other)
}

@Composable
fun LabelChip(label: Label, modifier: Modifier = Modifier) {
    val (text, bg, fg) = when (label) {
        Label.JUNK -> Triple(stringResource(R.string.label_junk), MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
        Label.UNSURE -> Triple(stringResource(R.string.label_unsure), MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
        Label.KEEP -> Triple(stringResource(R.string.label_keep), MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
    }
    Text(
        text,
        color = fg,
        style = MaterialTheme.typography.labelMedium,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/** Label chip followed by the reasons as short lines. */
@Composable
fun VerdictSummary(verdict: VerdictEntity?, textColor: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    if (verdict == null) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LabelChip(verdict.label)
        Reason.decodeAll(verdict.reasons).forEach { r ->
            Text("• " + reasonText(r), style = MaterialTheme.typography.bodySmall, color = textColor)
        }
    }
}

fun SmartGroup.titleRes(): Int = when (this) {
    SmartGroup.DUPLICATES -> R.string.group_duplicates
    SmartGroup.LARGE -> R.string.group_large
    SmartGroup.BIG_VIDEOS -> R.string.group_big_videos
    SmartGroup.SCREENSHOTS -> R.string.group_screenshots
    SmartGroup.OLD_DOWNLOADS -> R.string.group_old_downloads
    SmartGroup.APKS -> R.string.group_apks
    SmartGroup.MESSENGER_RECEIVED -> R.string.group_messenger_received
    SmartGroup.MESSENGER_SENT -> R.string.group_messenger_sent
    SmartGroup.JUNK_FILES -> R.string.group_junk_files
    SmartGroup.LIKELY_JUNK -> R.string.group_likely_junk
    SmartGroup.BACKED_UP -> R.string.group_backed_up
    SmartGroup.SIMILAR -> R.string.group_similar
    SmartGroup.BLURRY -> R.string.group_blurry
}

/** Icon for the group's tile on Home. */
fun SmartGroup.iconRes(): Int = when (this) {
    SmartGroup.DUPLICATES -> R.drawable.ic_copies
    SmartGroup.LARGE -> R.drawable.ic_file
    SmartGroup.BIG_VIDEOS -> R.drawable.ic_play
    SmartGroup.SCREENSHOTS -> R.drawable.ic_screenshot
    SmartGroup.OLD_DOWNLOADS -> R.drawable.ic_download
    SmartGroup.APKS -> R.drawable.ic_apk
    SmartGroup.MESSENGER_RECEIVED, SmartGroup.MESSENGER_SENT -> R.drawable.ic_chat
    SmartGroup.JUNK_FILES -> R.drawable.ic_delete
    SmartGroup.LIKELY_JUNK -> R.drawable.ic_spark
    SmartGroup.BACKED_UP -> R.drawable.ic_nav_backup
    SmartGroup.SIMILAR -> R.drawable.ic_nav_explore
    SmartGroup.BLURRY -> R.drawable.ic_image
}

fun SmartGroup.descriptionRes(): Int = when (this) {
    SmartGroup.DUPLICATES -> R.string.group_duplicates_desc
    SmartGroup.LARGE -> R.string.group_large_desc
    SmartGroup.BIG_VIDEOS -> R.string.group_big_videos_desc
    SmartGroup.SCREENSHOTS -> R.string.group_screenshots_desc
    SmartGroup.OLD_DOWNLOADS -> R.string.group_old_downloads_desc
    SmartGroup.APKS -> R.string.group_apks_desc
    SmartGroup.MESSENGER_RECEIVED -> R.string.group_messenger_received_desc
    SmartGroup.MESSENGER_SENT -> R.string.group_messenger_sent_desc
    SmartGroup.JUNK_FILES -> R.string.group_junk_files_desc
    SmartGroup.LIKELY_JUNK -> R.string.group_likely_junk_desc
    SmartGroup.BACKED_UP -> R.string.group_backed_up_desc
    SmartGroup.SIMILAR -> R.string.group_similar_desc
    SmartGroup.BLURRY -> R.string.group_blurry_desc
}
