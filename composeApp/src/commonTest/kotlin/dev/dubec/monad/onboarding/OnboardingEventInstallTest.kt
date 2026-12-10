package dev.dubec.monad.onboarding

import dev.dubec.monad.onboarding.presentation.OnboardingState
import dev.dubec.monad.onboarding.presentation.OnboardingStep
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * An install opened by an event QR runs the onboarding without the consent page (2026-12-09): the
 * join screen shows the same text and records the consent. The page list drives the pager, the
 * page label and the last-page check, so all three must follow it.
 */
class OnboardingEventInstallTest {

    private val eventRun = OnboardingState(steps = OnboardingStep.entries - OnboardingStep.TERMS)

    @Test
    fun theDefaultRunHasEveryPage() {
        assertEquals(OnboardingStep.entries, OnboardingState().steps)
        assertEquals(OnboardingStep.entries.size, OnboardingState().totalPages)
    }

    @Test
    fun anEventRunGoesFromTheCameraStraightToTheLastPage() {
        assertEquals(
            listOf(OnboardingStep.WELCOME, OnboardingStep.BLUETOOTH, OnboardingStep.CAMERA, OnboardingStep.COMPLETE),
            (0 until eventRun.totalPages).map { eventRun.copy(currentPage = it).currentStep },
        )
    }

    @Test
    fun theLastPageOfAnEventRunIsTheCompletePage() {
        val last = eventRun.copy(currentPage = eventRun.totalPages - 1)
        assertTrue(last.isLastPage)
        assertEquals(OnboardingStep.COMPLETE, last.currentStep)
    }
}
