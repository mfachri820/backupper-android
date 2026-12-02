package io.github.mfachri820.backupper.ui.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import io.github.mfachri820.backupper.R
import kotlin.reflect.KClass
import kotlinx.serialization.Serializable

// Type-safe Navigation Compose routes.
@Serializable data object HomeRoute
@Serializable data object BrowseRoute
@Serializable data object BackupRoute
@Serializable data object SettingsRoute
@Serializable data object TriageRoute
@Serializable data object ViewerRoute
@Serializable data object TrayRoute
@Serializable data object TrashRoute

/** A folder on the primary volume; [path] is volume-relative, "" = storage root. */
@Serializable data class FolderRoute(val path: String)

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
    BROWSE(BrowseRoute, BrowseRoute::class, R.string.nav_browse, R.drawable.ic_nav_browse),
    BACKUP(BackupRoute, BackupRoute::class, R.string.nav_backup, R.drawable.ic_nav_backup),
    SETTINGS(SettingsRoute, SettingsRoute::class, R.string.nav_settings, R.drawable.ic_nav_settings),
}
