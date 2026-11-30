package app.saathi.guide

import kotlin.test.*

class GuideProgressTest {
    private val a = Screen(listOf("Page A"), emptyList(), false)
    private val b = a.copy(headings = listOf("Page B"))
    private val progress = GuideProgress()

    @Test fun onlyRepeatedObservedAttemptsOnAnUnchangedScreenTriggerRecovery() {
        repeat(20) { assertFalse(progress.settled(a)) }
        progress.attempted(a, "Open")
        assertFalse(progress.settled(a))
        assertFalse(progress.settled(a))
        progress.attempted(a, "Open")
        assertTrue(progress.settled(a))
        assertTrue(progress.allowRecovery(a))
        assertFalse(progress.allowRecovery(a))
    }

    @Test fun detourNeedsToRepeatItsActionBeforeItCountsAsALoop() {
        progress.attempted(a, "Wrong row")
        progress.settled(b)
        assertFalse(progress.repeatsRoute(b, "Back"))
        progress.attempted(b, "Back")
        progress.settled(a)
        assertFalse(progress.repeatsRoute(a, "Right row"))
        assertTrue(progress.repeatsRoute(a, "Wrong row"))
    }

    @Test fun privateHandoffDropsAttemptsAndConfirmedMilestonesSurviveRecovery() {
        progress.confirmed.add("Reached A")
        progress.attempted(a, "Open")
        progress.discardAttempts()
        assertFalse(progress.settled(b))
        assertTrue(progress.allowRecovery(b))
        progress.newEvidence()
        assertTrue(progress.allowRecovery(b))
        assertEquals(setOf("Reached A"), progress.confirmed)
    }
}
