package io.github.mfachri820.backupper.ui.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import io.github.mfachri820.backupper.R
import kotlin.reflect.KClass
import kotlinx.serialization.Serializable

// Type-safe Navigation Compose routes.
@Serializable data object HomeRoute
@Serializable data object BrowseRoute
@Serializable data object ExploreRoute
@Serializable data object BackupRoute
@Serializable data object SettingsRoute
@Serializable data object TrayRoute
@Serializable data object TrashRoute

/** A folder on the primary volume; [path] is volume-relative, "" = storage root. */
@Serializable data class FolderRoute(val path: String)

/** Swipe-card triage over a FileSource (encoded with FileSource.encode()). */
@Serializable data class TriageRoute(val source: String)

/** Full-screen viewer over a FileSource, opened at [startId]. */
@Serializable data class ViewerRoute(val source: String, val startId: Long)

/** Selectable grid for a smart group or the Decide-later inbox. */
@Serializable data class GroupRoute(val source: String)

/** Browse a backup drive starting at [path] (e.g. "Backupper"). */
@Serializable data class DriveBrowseRoute(val driveId: String, val path: String)

/** All files of one kind; [kind] is a FileKind name. */
@Serializable data class KindRoute(val kind: String)

/** Destinations shown in the bottom navigation bar. */
enum class TopLevelDestination(
    val route: Any,
    val routeClass: KClass<*>,
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
) {
    HOME(HomeRoute, HomeRoute::class, R.string.nav_home, R.drawable.ic_nav_home),
    EXPLORE(ExploreRoute, ExploreRoute::class, R.string.nav_explore, R.drawable.ic_nav_explore),
    BROWSE(BrowseRoute, BrowseRoute::class, R.string.nav_browse, R.drawable.ic_nav_browse),
    BACKUP(BackupRoute, BackupRoute::class, R.string.nav_backup, R.drawable.ic_nav_backup),
    SETTINGS(SettingsRoute, SettingsRoute::class, R.string.nav_settings, R.drawable.ic_nav_settings),
}
