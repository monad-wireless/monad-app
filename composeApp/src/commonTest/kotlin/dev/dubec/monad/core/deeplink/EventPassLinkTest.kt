package dev.dubec.monad.core.deeplink

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The event QR as a link (2026-12-09): `https://monad.dubec.dev/p/<code>` opened by the phone camera.
 *
 * The code shape is the server's (`[a-z0-9-]{8,64}`, lowercased). The pre-session screens take only
 * an event pass from the slot, so a sticker parked meanwhile still waits for the sign-in.
 */
class EventPassLinkTest {

    @AfterTest
    fun tearDown() = PendingDeepLink.clear()

    @Test
    fun anEventQrParsesToItsCode() {
        assertEquals(DeepLink.EventPass("event-abcdefgh"), DeepLinkParser.parse("https://monad.dubec.dev/p/event-abcdefgh"))
    }

    @Test
    fun theCodeIsLowercasedAndATrailingSlashOrQueryIsDropped() {
        assertEquals(DeepLink.EventPass("event-abcdefgh"), DeepLinkParser.parse("https://monad.dubec.dev/p/EVENT-ABCDEFGH/"))
        assertEquals(DeepLink.EventPass("event-abcdefgh"), DeepLinkParser.parse("https://monad.dubec.dev/p/event-abcdefgh?src=poster"))
    }

    @Test
    fun aMalformedCodeIsNotALink() {
        assertNull(DeepLinkParser.parse("https://monad.dubec.dev/p/short"))
        assertNull(DeepLinkParser.parse("https://monad.dubec.dev/p/event_abcdefgh"))
        assertNull(DeepLinkParser.parse("https://monad.dubec.dev/p/"))
        assertNull(DeepLinkParser.parse("https://example.org/p/event-abcdefgh"))
    }

    @Test
    fun theCanonicalUrlRoundTrips() {
        val link = DeepLink.EventPass("event-abcdefgh")
        assertEquals(link, DeepLinkParser.parse(link.scannedValue))
    }

    @Test
    fun anEventPassIsTakenOnceByTheJoinRoute() {
        PendingDeepLink.parkUrl("https://monad.dubec.dev/p/event-abcdefgh")

        assertEquals(DeepLink.EventPass("event-abcdefgh"), PendingDeepLink.consumeEventPass())
        assertNull(PendingDeepLink.consumeEventPass())
        assertNull(PendingDeepLink.parked.value)
    }

    @Test
    fun aStickerParkedBeforeSignInIsLeftForTheSignedInRoute() {
        PendingDeepLink.parkUrl("https://monad.dubec.dev/d/monad03")

        assertNull(PendingDeepLink.consumeEventPass())
        assertEquals(DeepLink.Device(slug = "monad03"), PendingDeepLink.parked.value)
    }
}
