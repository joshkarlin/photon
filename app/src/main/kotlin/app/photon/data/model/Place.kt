package app.photon.data.model

import java.net.URLDecoder
import java.util.Locale

/** A point on the globe, in degrees. */
data class GeoPoint(val latitude: Double, val longitude: Double)

/** Somewhere a message shares: its point, and its name if it has one. */
data class Place(val label: String?, val point: GeoPoint)

/**
 * The point in a `geo:` URI ("geo:51.5007,-0.1246", with or without an
 * altitude or parameters); null for anything else, or coordinates off the
 * globe.
 */
internal fun parseGeo(uri: String?): GeoPoint? {
    if (uri == null || !uri.startsWith("geo:", ignoreCase = true)) return null
    val coordinates = uri.substring(4).substringBefore('?').substringBefore(';').split(',')
    if (coordinates.size < 2) return null
    return geoPoint(coordinates[0].trim(), coordinates[1].trim())
}

/** What a location's row holds of its point ([ContentTypes.LOCATION]). */
internal fun geoUri(point: GeoPoint): String = "geo:" + sixDecimals(point)

/** "51.5007, -0.1246": four decimals, about 10m, whatever the device's locale. */
internal fun formatCoordinates(point: GeoPoint): String =
    String.format(Locale.ROOT, "%.4f, %.4f", point.latitude, point.longitude)

/** "51.500700,-0.124600", as links and maps apps take a point: to about 10cm. */
internal fun sixDecimals(point: GeoPoint): String =
    String.format(Locale.ROOT, "%.6f,%.6f", point.latitude, point.longitude)

/**
 * A link that shows [point] on a map in any browser, in the form Signal's
 * own apps send a location. Making it contacts nobody.
 */
internal fun mapLink(point: GeoPoint): String = "https://maps.google.com/maps?q=" + sixDecimals(point)

/**
 * The place the first map link in [text] points at, from the link itself: a
 * Google Maps, Apple Maps or OpenStreetMap one that has its coordinates in
 * it. A shortened link (maps.app.goo.gl) doesn't, and only Google can say
 * where it goes, so it's just a link.
 */
internal fun placeInText(text: String?): Place? {
    if (text == null || "://" !in text) return null
    return LINK.findAll(text).take(MAX_LINKS).firstNotNullOfOrNull { placeOfLink(it.value) }
}

/** The place [text] points at when it's a map link and nothing else. */
internal fun placeOfLinkAlone(text: String?): Place? = text?.trim()?.takeIf(LINK::matches)?.let(::placeOfLink)

private val LINK = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
private const val MAX_LINKS = 10
private const val MAX_LINK_LENGTH = 4_096

private const val NUMBER = """([+-]?\d{1,3}(?:\.\d+)?)"""

/** "51.5,-0.12", maybe after "loc:", and before a name in brackets or a sentence's punctuation. */
private val POINT = Regex("""(?:loc:)?\s*$NUMBER\s*,\s*$NUMBER(?:\s*\([^)]*\))?[\s.,;:!)\]>"']*""")

/** Where the pin is, in a Google link's `data=`; the `@` before it is only the map's centre. */
private val GOOGLE_PIN = Regex("""!3d$NUMBER!4d$NUMBER""")
private val GOOGLE_CENTRE = Regex("""@$NUMBER,$NUMBER""")
private val GOOGLE_HOST = Regex("""(?:maps\.)?google\.[a-z]{2,3}(?:\.[a-z]{2})?""")
private val OSM_CENTRE = Regex("""map=\d+(?:\.\d+)?/$NUMBER/$NUMBER""")
private const val MAX_LABEL_LENGTH = 100

private fun placeOfLink(link: String): Place? {
    if (link.length > MAX_LINK_LENGTH) return null
    val address = link.substringAfter("://")
    val hostEnd = address.indexOfAny(charArrayOf('/', '?', '#')).takeIf { it > 0 } ?: return null
    val host = address.substring(0, hostEnd).lowercase(Locale.ROOT).removePrefix("www.")
    val beforeFragment = address.substring(hostEnd).substringBefore('#')
    val path = decoded(beforeFragment.substringBefore('?'))
    val query = beforeFragment.substringAfter('?', "").split('&')
        .associate { decoded(it.substringBefore('=')) to decoded(it.substringAfter('=', "")) }
    val google = GOOGLE_HOST.matches(host) && (host.startsWith("maps.") || path.startsWith("/maps"))
    val apple = host == "maps.apple.com"
    val openStreetMap = host == "openstreetmap.org" || host == "osm.org"
    return when {
        !google && !apple && !openStreetMap -> null
        isDirections(path, query) -> destination(path, query)?.let { Place(null, it) }
        google -> google(path, query)
        apple -> place(query, points = listOf("ll", "coordinate", "q"), names = listOf("q", "name"))
        else -> {
            val point = pointIn("${query["mlat"]},${query["mlon"]}") ?: OSM_CENTRE.find(address.substringAfter('#', ""))?.point()
            point?.let { Place(null, it) }
        }
    }
}

private fun isDirections(path: String, query: Map<String, String>): Boolean =
    path.startsWith("/maps/dir") || path.startsWith("/directions") || listOf("daddr", "destination").any { it in query }

/**
 * Where a link's directions end; null when it only names that. Its other
 * points are where they start and the middle of the map, which would be the
 * wrong place to open. Google's path lists the stops, then the map ("/@…").
 */
private fun destination(path: String, query: Map<String, String>): GeoPoint? =
    pointIn(path.substringBefore("/@").substringBefore("/data=").substringAfterLast('/'))
        ?: pointIn(query["destination"])
        ?: pointIn(query["daddr"])

private fun google(path: String, query: Map<String, String>): Place? {
    val inPath = GOOGLE_PIN.find(path)?.point() ?: path.split('/').firstNotNullOfOrNull(::pointIn)
    val named = place(query, points = listOf("q", "query", "ll"), names = listOf("q", "query"))
    val point = inPath ?: named?.point ?: GOOGLE_CENTRE.find(path)?.point() ?: return null
    return Place(label(path.substringAfter("/maps/place/", "").substringBefore('/')) ?: named?.label, point)
}

/** The first of [points] that is one, called the first of [names] that is a name. */
private fun place(query: Map<String, String>, points: List<String>, names: List<String>): Place? {
    val point = points.firstNotNullOfOrNull { pointIn(query[it]) } ?: return null
    return Place(names.firstNotNullOfOrNull { label(query[it]) }, point)
}

/** [text] as a place's name: not coordinates, in decimals or in degrees, which a dropped pin has for one. */
private fun label(text: String?): String? =
    text?.trim()?.takeUnless { it.isEmpty() || '°' in it || it.startsWith("@") || pointIn(it) != null }?.take(MAX_LABEL_LENGTH)

private fun pointIn(text: String?): GeoPoint? = text?.trim()?.let(POINT::matchEntire)?.point()

private fun MatchResult.point(): GeoPoint? = geoPoint(groupValues[1], groupValues[2])

private fun geoPoint(latitude: String?, longitude: String?): GeoPoint? {
    val lat = latitude?.toDoubleOrNull()?.takeIf { it in -90.0..90.0 } ?: return null
    val lng = longitude?.toDoubleOrNull()?.takeIf { it in -180.0..180.0 } ?: return null
    return GeoPoint(lat, lng)
}

private fun decoded(text: String): String = try {
    URLDecoder.decode(text, "UTF-8")
} catch (_: IllegalArgumentException) {
    text
}
