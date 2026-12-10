package dev.dubec.monad.profile

import dev.dubec.monad.auth.domain.GuestAccount
import dev.dubec.monad.profile.data.dto.ContributionDto
import dev.dubec.monad.profile.data.dto.HistoryEntryDto
import dev.dubec.monad.profile.data.dto.ProfileStatsDto
import dev.dubec.monad.profile.domain.Progress
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The progress page's rules (2026-12-10) and the guest test it depends on. */
class ProgressTest {

    private fun stats(points: Float, vararg done: String, available: Float? = null) = ProfileStatsDto(
        pointsTotal = points,
        pointsAvailable = available,
        questsCompleted = done.size,
        history = done.map { HistoryEntryDto(quest = it, completedAt = "2026-12-11T10:00:00+01:00", points = 10f) },
    )

    @Test
    fun aNewAccountIsLevelOneWithNothingEarned() {
        val p = Progress.from(stats(0f))
        assertEquals(1, p.level.number)
        assertEquals(2, p.nextLevel?.number)
        assertEquals(0, p.badgesEarned)
    }

    @Test
    fun aVisitorWhoFinishesBothEventQuestsReachesLevelFour() {
        val p = Progress.from(stats(100f, Progress.RADIO_HUNT, Progress.COUNTING))
        assertEquals(4, p.level.number)
        val earned = p.badges.filter { it.earned }.map { it.id }.toSet()
        assertEquals(setOf("first_quest", "radio_hunt", "counting", "answer"), earned)
    }

    @Test
    fun theLevelReadsLifetimePointsNotTheShownFigure() {
        val p = Progress.from(stats(120f, available = 5f))
        assertEquals(4, p.level.number)
        assertEquals(5f, p.pointsShown)
    }

    @Test
    fun theShownFigureFallsBackToLifetimePoints() {
        assertEquals(60f, Progress.from(stats(60f)).pointsShown)
    }

    @Test
    fun theTopLevelHasNoNextLevelAndAFullBar() {
        val p = Progress.from(stats(5000f))
        assertEquals(Progress.LEVELS.size, p.level.number)
        assertNull(p.nextLevel)
        assertEquals(1f, p.level.fraction(5000f))
    }

    @Test
    fun theBarIsTheFractionAcrossTheCurrentLevel() {
        val level = Progress.levelFor(75f) // Antenna, 50..100
        assertEquals(0.5f, level.fraction(75f))
    }

    @Test
    fun measurementBadgesComeFromTheContribution() {
        val p = Progress.from(
            ProfileStatsDto(contribution = ContributionDto(dwells = 3, dwellSeconds = 1800, distinctPoints = 10)),
        )
        val earned = p.badges.filter { it.earned }.map { it.id }.toSet()
        assertEquals(setOf("statue", "surveyor", "patience"), earned)
    }

    @Test
    fun aServerWithoutTheAvailableFieldStillParses() {
        val json = Json { ignoreUnknownKeys = true }
        val dto = json.decodeFromString(ProfileStatsDto.serializer(), """{"points_total": 40, "quests_completed": 1}""")
        assertNull(dto.pointsAvailable)
        assertEquals(40f, Progress.from(dto).pointsShown)
    }

    @Test
    fun onlyTheReservedDomainIsAGuest() {
        assertTrue(GuestAccount.isGuest("guest-0123456789abcdef@guest.monad.invalid"))
        assertTrue(GuestAccount.isGuest(" Guest-AB@GUEST.MONAD.INVALID "))
        assertFalse(GuestAccount.isGuest("someone@stuba.sk"))
        assertFalse(GuestAccount.isGuest("guest@monad.invalid"))
        assertFalse(GuestAccount.isGuest(null))
    }
}
