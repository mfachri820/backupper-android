package io.github.mfachri820.backupper.importance

/** What a folder is used for, derived from its path. Drives rules, groups and Jev features. */
enum class FolderRole(val featureName: String) {
    CAMERA("camera"),
    SCREENSHOTS("screenshots"),
    SCREEN_RECORDINGS("screen_recordings"),
    WHATSAPP_RECEIVED("whatsapp_received"),
    WHATSAPP_SENT("whatsapp_sent"),
    TELEGRAM("telegram"),
    OTHER_MESSENGER("other_messenger"),
    DOWNLOADS("downloads"),
    DOCUMENTS("documents"),
    PICTURES("pictures"),
    MUSIC("music"),
    MOVIES("movies"),
    APP_MEDIA("app_media"),
    OTHER("other"),
    ;

    val isMessenger: Boolean
        get() = this == WHATSAPP_RECEIVED || this == WHATSAPP_SENT || this == TELEGRAM || this == OTHER_MESSENGER

    companion object {
        private val otherMessengers = listOf("signal", "viber", "line", "kakaotalk", "wechat", "messenger", "instagram", "snapchat")

        /** [parentPath] is volume-relative, e.g. "DCIM/Camera" or "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/Sent". */
        fun of(parentPath: String, fileName: String = ""): FolderRole {
            val p = parentPath.lowercase()
            val segments = p.split('/')
            val last = segments.lastOrNull().orEmpty()
            return when {
                "whatsapp" in p && "/media" in "/$p" ->
                    if (last == "sent" || "/sent/" in "$p/") WHATSAPP_SENT else WHATSAPP_RECEIVED
                "telegram" in p -> TELEGRAM
                otherMessengers.any { m -> segments.any { it == m || it.endsWith(".$m") } } -> OTHER_MESSENGER
                segments.any { it == "screenshots" } || fileName.lowercase().startsWith("screenshot") -> SCREENSHOTS
                segments.any { it == "screenrecorder" || it == "screen recordings" || it == "screenrecordings" } -> SCREEN_RECORDINGS
                p == "dcim/camera" || p.startsWith("dcim/camera/") || p == "dcim" || p.startsWith("dcim/100") -> CAMERA
                segments.first() == "download" || segments.first() == "downloads" -> DOWNLOADS
                segments.first() == "documents" -> DOCUMENTS
                segments.first() == "pictures" || segments.first() == "dcim" -> PICTURES
                segments.first() == "music" || segments.first() == "podcasts" || segments.first() == "audiobooks" -> MUSIC
                segments.first() == "movies" -> MOVIES
                p.startsWith("android/media/") -> APP_MEDIA
                else -> OTHER
            }
        }
    }
}
