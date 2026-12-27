package app.photon.data.model

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlaceTest {

    private val point = GeoPoint(51.5007, -0.1246)

    private fun assertPlace(link: String, label: String? = null, at: GeoPoint = point) {
        assertEquals(Place(label, at), placeInText(link), link)
        assertEquals(Place(label, at), placeOfLinkAlone(" $link\n"), link)
    }

    @Test
    fun whatPhotonSendsIsReadBack() {
        assertEquals("https://maps.google.com/maps?q=51.500700,-0.124600", mapLink(point))
        assertPlace(mapLink(point))
        val nearNowhere = GeoPoint(0.00001, -0.00001)
        assertPlace(mapLink(nearNowhere), at = nearNowhere)
        assertEquals(nearNowhere, parseGeo(geoUri(nearNowhere)))
    }

    @Test
    fun googleLinksWithCoordinates() {
        // Signal-Android's, which may escape the comma.
        assertPlace("https://maps.google.com/maps?q=51.5007%2C-0.1246")
        assertPlace("https://maps.google.com/?q=51.5007,-0.1246&z=16")
        assertPlace("https://www.google.com/maps?q=loc:51.5007,-0.1246")
        assertPlace("https://www.google.co.uk/maps/search/?api=1&query=51.5007%2C-0.1246")
        assertPlace("https://www.google.com/maps/search/51.5007,+-0.1246?entry=tts")
        assertPlace("https://www.google.com/maps/@51.5007,-0.1246,15z")
        assertPlace("https://maps.google.com/?q=Big+Ben&ll=51.5007,-0.1246", label = "Big Ben")
        assertPlace("https://maps.google.com/maps?q=51.5007,-0.1246(Big+Ben)")
        assertPlace("https://maps.google.com/maps?q=loc:51.5007,-0.1246+(Big+Ben)")
    }

    /** Directions go to where they end, never to the start or the middle of the map. */
    @Test
    fun directionsAreTheirDestinationOrNothing() {
        assertPlace("https://www.google.com/maps/dir/52.1,-1.2/51.5007,-0.1246/@51.8,-0.6,9z")
        assertPlace("https://www.google.com/maps/dir/Oxford/51.5007,-0.1246/@51.8,-0.6,9z/data=!3m1!4b1")
        assertPlace("https://www.google.com/maps/dir/?api=1&origin=52.1,-1.2&destination=51.5007,-0.1246")
        assertPlace("https://maps.google.com/maps?saddr=52.1,-1.2&daddr=51.5007,-0.1246&ll=51.8,-0.6")
        assertPlace("https://maps.apple.com/?saddr=52.1,-1.2&daddr=51.5007,-0.1246")
        listOf(
            "https://www.google.com/maps/dir/51.5007,-0.1246/Heathrow+Airport,+Longford/@51.49,-0.45,12z/data=!3m1!4b1",
            "https://www.google.com/maps/dir/London/Oxford/@51.6,-0.75,10z",
            "https://www.google.com/maps/dir/51.5007,-0.1246//@51.6,-0.75,10z",
            "https://www.google.com/maps/dir//Big+Ben/@51.4,-0.2,12z",
            "https://maps.google.com/maps?saddr=51.5007,-0.1246&daddr=Heathrow&ll=51.49,-0.45",
            "https://maps.apple.com/?saddr=51.5007,-0.1246&daddr=Heathrow&ll=51.49,-0.45",
            "https://www.openstreetmap.org/directions?route=51.5,-0.1;51.7,-1.2#map=10/51.6/-0.7",
        ).forEach { assertNull(placeInText(it), it) }
    }

    /** The map's centre comes first in a place's link; its pin is further on. */
    @Test
    fun aGooglePlaceIsItsPinNotTheMapsCentre() {
        assertPlace(
            "https://www.google.com/maps/place/Big+Ben/@51.6,-0.2,17z/data=!3m1!4b1!4m6!3m5!1s0x4876:0xb7!8m2!3d51.5007!4d-0.1246!16zL20?entry=ttu",
            label = "Big Ben",
        )
        // A dropped pin's name is only its coordinates again.
        assertPlace("https://www.google.com/maps/place/51%C2%B030'02.5%22N+0%C2%B007'28.6%22W/@51.5007,-0.1246,17z")
    }

    @Test
    fun appleAndOpenStreetMapLinks() {
        assertPlace("https://maps.apple.com/?ll=51.5007,-0.1246&q=Big%20Ben", label = "Big Ben")
        assertPlace("https://maps.apple.com/place?coordinate=51.5007,-0.1246&name=Big%20Ben", label = "Big Ben")
        assertPlace("https://www.openstreetmap.org/?mlat=51.5007&mlon=-0.1246#map=17/51.6/-0.2")
        assertPlace("https://www.openstreetmap.org/#map=17/51.5007/-0.1246")
        assertPlace("https://www.openstreetmap.org/?mlat=51.5007&mlon=-0.1246.")
    }

    @Test
    fun aLinkAmongWordsIsAPlaceButNotAlone() {
        val text = "Meet here (https://maps.google.com/maps?q=51.5007,-0.1246). See https://example.com first"
        assertEquals(Place(null, point), placeInText(text))
        assertNull(placeOfLinkAlone(text))
        assertEquals(Place(null, point), placeInText("Big Ben\nLondon\nhttps://maps.google.com/maps?q=51.5007,-0.1246"))
    }

    @Test
    fun otherLinksAreOnlyLinks() {
        listOf(
            // Only Google can say where this goes.
            "https://maps.app.goo.gl/AbCdEf123",
            "https://www.google.com/maps/place/Big+Ben",
            "https://maps.google.com/maps?q=10+Downing+Street,+London",
            "https://www.google.com/search?q=51.5007,-0.1246",
            "https://google.com.example.org/maps?q=51.5007,-0.1246",
            "https://example.com/maps?q=51.5007,-0.1246",
            "https://maps.google.com/maps?q=91,0",
            "https://maps.google.com/maps?q=%zz",
            "https://maps.google.com",
            "https://",
            "51.5007,-0.1246",
            "",
        ).forEach { assertNull(placeInText(it), it) }
        assertNull(placeInText(null))
    }

    /** A message can be built to stall whatever reads it. */
    @Test(timeout = 5_000)
    fun hostileTextIsReadQuickly() {
        placeInText("https://maps.google.com/maps?q=" + "+".repeat(60_000))
        placeInText("https://maps.google.com/maps?q=1".repeat(2_000))
        placeInText("https://maps.google.com/maps?q=1 ".repeat(2_000))
        placeInText("https://maps.google.com/maps?q=51.5,-0.12" + "+".repeat(2_000) + "(" + "+".repeat(2_000))
        placeOfLinkAlone(" ".repeat(60_000) + "x")
    }
}
