package dev.dubec.monad.auth

import dev.dubec.monad.auth.data.dto.GuestJoinRequestDto
import dev.dubec.monad.auth.data.dto.GuestPassPreviewDto
import dev.dubec.monad.auth.domain.EventPassCode
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The same cases as the server's `AccessPassCodeTest`, so the two parsers cannot drift. */
class EventPassCodeTest {

    @Test
    fun thePrintedUrlAndTheBareCodeGiveTheSameCode() {
        val code = "event-abcdefghjkmnpqrstuvw"
        assertEquals(code, EventPassCode.parse(code))
        assertEquals(code, EventPassCode.parse("https://monad.dubec.dev/p/$code"))
    }

    @Test
    fun caseWhitespaceTrailingSlashAndQueryAreIgnored() {
        assertEquals("event-abcdefgh", EventPassCode.parse("  HTTPS://monad.dubec.dev/p/Event-ABCDEFGH/ \n"))
        assertEquals("event-abcdefgh", EventPassCode.parse("https://monad.dubec.dev/p/event-abcdefgh?src=poster"))
    }

    @Test
    fun whatCannotBeACodeIsNull() {
        assertNull(EventPassCode.parse(""))
        assertNull(EventPassCode.parse("short"))
        assertNull(EventPassCode.parse("https://monad.dubec.dev/"))
        assertNull(EventPassCode.parse("MONAD-FP-01 with spaces"))
        assertNull(EventPassCode.parse("drop'table"))
    }

    @Test
    fun theWireNamesMatchTheServer() {
        val json = Json { ignoreUnknownKeys = true }
        val body = json.encodeToString(GuestJoinRequestDto.serializer(), GuestJoinRequestDto("event-abcdefgh", true, "2026-12-03"))
        assertTrue("\"age_confirmed\":true" in body, body)
        assertTrue("\"consent_version\":\"2026-12-03\"" in body, body)

        val preview = json.decodeFromString(
            GuestPassPreviewDto.serializer(),
            """{"label":"Open Day","state":"open","valid_from":"2026-12-11T07:00:00+01:00","valid_to":"2026-12-11T18:00:00+01:00"}""",
        )
        assertEquals("open", preview.state)
        assertEquals("2026-12-11T18:00:00+01:00", preview.validTo)
    }
}
