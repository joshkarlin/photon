package app.photon.ui.shared.components

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.photon.data.model.GeoPoint
import app.photon.data.model.formatCoordinates
import app.photon.ui.theme.PhotonGrid
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Where the phone is, as far as the location page has got. */
internal sealed interface LocationState {
    /** Android withholds the location from Photon. */
    data object NotAllowed : LocationState

    /** Location is switched off for the whole phone. */
    data object Off : LocationState

    data object Finding : LocationState

    /** [within] is how far out it may be, in metres; null when Android doesn't say. */
    data class Found(val point: GeoPoint, val within: Float?) : LocationState
}

/**
 * Sending where the phone is: a page over the thread, from the attachment
 * sheet. It asks for the location permission the first time, then finds the
 * phone while it's on screen and only then, closing in as better fixes come.
 * Nothing goes until Send ([onSend]), which returns to the thread, as Back
 * does. There's no map: loading one would tell a map server where the phone
 * is.
 */
@Composable
internal fun LocationPage(title: String, onSend: (GeoPoint) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    // Null until Android has answered, so no refusal flashes behind its dialog.
    var allowed by remember { mutableStateOf(if (context.mayLocate()) true else null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        allowed = context.mayLocate()
    }
    LaunchedEffect(Unit) { if (allowed == null) permission.launch(LOCATION_PERMISSIONS) }

    var on by remember { mutableStateOf(true) }
    var fix by remember { mutableStateOf<Location?>(null) }
    LifecycleResumeEffect(Unit) {
        // It may have been allowed in Android's settings since.
        if (allowed == false) allowed = context.mayLocate()
        onPauseOrDispose {}
    }
    if (allowed == true) {
        LifecycleResumeEffect(Unit) {
            val manager = context.getSystemService(LocationManager::class.java)
            on = manager.isLocationEnabled
            // Back after a while, the phone may be somewhere else.
            fix = null
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    fix = betterFix(fix, location)
                }

                override fun onProviderEnabled(provider: String) {
                    on = manager.isLocationEnabled
                }

                override fun onProviderDisabled(provider: String) {
                    on = manager.isLocationEnabled
                }
            }
            manager.listen(context, listener)
            onPauseOrDispose { manager.removeUpdates(listener) }
        }
    }
    val found = fix
    val state = when {
        allowed == null -> null
        allowed == false -> LocationState.NotAllowed
        found != null -> LocationState.Found(pointOf(found), found.accuracy.takeIf { found.hasAccuracy() })
        !on -> LocationState.Off
        else -> LocationState.Finding
    }
    LocationContent(title, state, onSend = { onSend(it); onClose() }, onBack = onClose)
}

/** [LocationPage] as it looks in each [state]; nothing yet for null. */
@Composable
internal fun LocationContent(title: String, state: LocationState?, onSend: (GeoPoint) -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LightThemeTokens.colors.background)
            // A page over the thread: touches stop here.
            .pointerInput(Unit) {},
    ) {
        LightTopBar(leftButton = backButton(onBack), center = LightTopBarCenter.Text(title))
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = PhotonGrid.MARGIN.gridUnitsAsDp()),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (state) {
                null -> Unit
                LocationState.NotAllowed -> Line(LOCATION_NOT_ALLOWED)
                LocationState.Off -> Line(LOCATION_OFF)
                LocationState.Finding -> Finding()
                is LocationState.Found -> {
                    Line(accuracyText(state.within))
                    Line(formatCoordinates(state.point), detail = true)
                }
            }
        }
        LightBottomBar(
            items = listOf(
                (state as? LocationState.Found)?.let {
                    LightBarButton.LightIcon(LightIcons.SEND, onClick = { onSend(it.point) }, contentDescription = SEND_LOCATION)
                },
            ),
        )
    }
}

@Composable
private fun Finding() {
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(SLOW_FIX_MS)
        slow = true
    }
    Line(FINDING_LOCATION)
    if (slow) Line(FINDING_IS_SLOW, detail = true)
}

@Composable
private fun Line(text: String, detail: Boolean = false) {
    LightText(
        text = text,
        variant = if (detail) LightTextVariant.Detail else LightTextVariant.Copy,
        lighten = detail,
        align = TextAlign.Center,
    )
}

/** "within 12 m", "within 2 km", rounded up: how far out a location may be. */
internal fun accuracyText(metres: Float?): String = when {
    metres == null -> "found, accuracy unknown"
    metres < 1000 -> "within ${ceil(metres).roundToInt().coerceAtLeast(1)} m"
    else -> "within ${ceil(metres / 1000).roundToInt()} km"
}

/**
 * Which of two fixes to keep: the closer one, unless the phone has moved on
 * (the two are too far apart for both to be right) or it's getting old.
 */
internal fun betterFix(current: Location?, new: Location): Location = when {
    current == null || new.within() <= current.within() -> new
    current.distanceTo(new) > current.within() + new.within() -> new
    new.elapsedRealtimeNanos - current.elapsedRealtimeNanos > FIX_GOES_STALE_NS -> new
    else -> current
}

private fun Location.within(): Float = if (hasAccuracy()) accuracy else Float.MAX_VALUE

/** To six decimals, about 10cm: what every platform is sent. */
private fun pointOf(location: Location) = GeoPoint(roundedToSixDecimals(location.latitude), roundedToSixDecimals(location.longitude))

private fun roundedToSixDecimals(degrees: Double): Double = (degrees * 1e6).roundToLong() / 1e6

/** Approximate location will do: the page says how close it is. */
private fun Context.mayLocate(): Boolean =
    LOCATION_PERMISSIONS.any { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

// The LP3 has no Google Play services, so this is Android's own.
@SuppressLint("MissingPermission") // mayLocate
private fun LocationManager.listen(context: Context, listener: LocationListener) {
    val request = LocationRequest.Builder(FIX_INTERVAL_MS).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).build()
    listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        .filter { it in allProviders }
        .forEach { requestLocationUpdates(it, request, context.mainExecutor, listener) }
}

private val LOCATION_PERMISSIONS =
    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

private const val FIX_INTERVAL_MS = 1_000L
private const val FIX_GOES_STALE_NS = 10_000_000_000L

/** Finding the first satellites can take a minute; by now it's worth saying so. */
internal const val SLOW_FIX_MS = 15_000L

internal const val LOCATION = "Location"
internal const val SEND_LOCATION = "Send location"
internal const val FINDING_LOCATION = "finding where you are…"
internal const val FINDING_IS_SLOW = "this can take a minute, and works best outdoors"
internal const val LOCATION_OFF = "Location is off. Turn it on in the phone's settings."
internal const val LOCATION_NOT_ALLOWED = "Photon isn't allowed your location. Allow it in Settings › About › Permissions."
