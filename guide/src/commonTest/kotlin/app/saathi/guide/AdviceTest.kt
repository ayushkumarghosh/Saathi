package app.saathi.guide

import kotlin.test.*

class AdviceTest {
    private val toggle = Control("c0", "Example switch (off)", "Switch", true)
    private val original = Screen(listOf("Settings"), listOf(toggle), false)
    private val point = Advice(AdviceKind.highlight, "c0", "Tap the switch.")

    @Test fun verifiesCurrentTarget() {
        assertTrue(point.validFor(original, original))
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
}
