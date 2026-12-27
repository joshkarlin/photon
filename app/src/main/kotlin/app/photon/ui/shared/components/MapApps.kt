package app.photon.ui.shared.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import app.photon.data.model.Place
import app.photon.data.model.sixDecimals

/** An installed app that opens places, by its name and what starts it. */
internal data class MapApp(val name: String, val packageName: String, val activity: String)

/**
 * What opens [place] in a map app: its point, pinned with its name, or
 * "Location" without one (`geo:lat,lng?q=lat,lng(name)`, which map apps such
 * as Organic Maps read). A bare `geo:lat,lng` only asks for the map there,
 * with no pin.
 */
internal fun mapIntent(place: Place): Intent {
    val at = sixDecimals(place.point)
    val name = place.label?.trim()?.takeIf { it.isNotEmpty() } ?: LOCATION
    return Intent(Intent.ACTION_VIEW, Uri.parse("geo:$at?q=$at(${Uri.encode(name)})"))
}

/** The installed apps that open [place], by name (the manifest's `queries` lets Photon see them). */
internal fun mapApps(context: Context, place: Place): List<MapApp> {
    val packages = context.packageManager
    return packages
        .queryIntentActivities(mapIntent(place), PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
        .map { MapApp(it.loadLabel(packages).toString(), it.activityInfo.packageName, it.activityInfo.name) }
        .sortedBy { it.name.lowercase() }
}

/** Opens [place] in [app], or in whichever answers; says so when none does. */
internal fun openInMaps(context: Context, place: Place, app: MapApp? = null) {
    val intent = mapIntent(place)
    if (app != null) intent.setClassName(app.packageName, app.activity)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, NO_MAP_APP, Toast.LENGTH_SHORT).show()
    }
}

/** Which of several map [apps] to open a place in: a page over the thread. */
@Composable
internal fun MapAppPage(apps: List<MapApp>, onPick: (MapApp) -> Unit, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    // Touches stop here, not on the messages beneath.
    Box(modifier = Modifier.fillMaxSize().pointerInput(Unit) {}) {
        MenuScreen(title = OPEN_IN, onBack = onClose) {
            apps.forEach { app ->
                MenuRow(app.name) {
                    onPick(app)
                    onClose()
                }
            }
        }
    }
}

internal const val OPEN_IN = "Open In"
internal const val NO_MAP_APP = "No map app installed"
