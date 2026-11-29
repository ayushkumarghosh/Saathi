package app.saathi.guide

import kotlin.test.*

class AdviceTest {
    private val toggle = Control("c0", "Example switch (off)", "Switch", true)
    private val original = Screen(listOf("Settings"), listOf(toggle), false)
    private val point = Advice(AdviceKind.highlight, "c0", "Tap the switch.", Gesture.tap)

    @Test fun verifiesCurrentTarget() {
        assertTrue(point.validFor(original, original))
        assertFalse(point.copy(gesture = null).validFor(original, original))
        assertFalse(point.copy(targetId = "c9").validFor(original, original))
        assertFalse(point.validFor(original, original.copy(controls = listOf(toggle.copy(label = "Other")))))
        val disabled = original.copy(controls = listOf(toggle.copy(actionable = false)))
        assertFalse(point.validFor(disabled, disabled))
    }

    @Test fun otherInstructionsCannotAddressAControl() {
        assertFalse(point.copy(kind = AdviceKind.clarify).validFor(original, original))
        assertFalse(Advice(AdviceKind.scroll, null, "Scroll down.").validFor(original, original))
        assertTrue(Advice(AdviceKind.clarify, null, "What would you like to change?").validFor(original, original))
    }

    @Test fun changedFieldFocusInvalidatesOldAdvice() {
        val field = Control("c0", "Destination", "TextField", true)
        val before = original.copy(controls = listOf(field))
        val focused = before.copy(controls = listOf(field.copy(states = listOf("focused"))))
        assertTrue(point.validFor(before, before))
        assertFalse(point.validFor(before, focused))
        assertFalse(point.copy(kind = AdviceKind.sign_in).validFor(focused, focused))
    }

    @Test fun signInRequiresACurrentVisibleTapTarget() {
        val screen = original.copy(surface = "app", controls = listOf(Control("c0", "Continue with SSO", "Button", true)))
        val entry = Advice(AdviceKind.sign_in, "c0", "Tap to sign in privately.", Gesture.tap)
        assertTrue(entry.validFor(screen, screen))
        assertFalse(entry.copy(targetId = "c8").validFor(screen, screen))
        assertFalse(entry.copy(gesture = Gesture.swipe_up).validFor(screen, screen))
        assertFalse(entry.validFor(screen, original))
    }

    @Test fun rejectsScrollingPastAReportedBoundary() {
        val bottom = original.copy(scrollable = true, scrollGestures = listOf(Gesture.swipe_down))
        val back = Advice(AdviceKind.scroll, null, "Swipe down.", Gesture.swipe_down)
        assertTrue(back.validFor(bottom, bottom))
        assertFalse(back.copy(gesture = Gesture.swipe_up).validFor(bottom, bottom))
        val old = bottom.copy(scrollGestures = null)
        assertTrue(back.validFor(old, old))
    }
}
