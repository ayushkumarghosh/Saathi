package app.saathi.guide

import kotlin.test.*

class InterruptionAndGestureTest {
    @Test fun illustrateManualSwipesWithoutInventingATarget() {
        fun cue(text: String) = Advice(AdviceKind.info, null, text).illustratedGesture()
        assertEquals(Gesture.swipe_up, cue("Swipe up from Home to open the apps menu."))
        assertEquals(Gesture.swipe_up, cue("ऐप मेन्यू खोलने के लिए नीचे से ऊपर की ओर स्वाइप करें।"))
        assertEquals(Gesture.swipe_down, cue("From the top edge, swipe down."))
        assertNull(cue("Do not swipe up. Tap Home instead."))
        assertNull(cue("ऊपर स्वाइप न करें।"))
        assertNull(Advice(AdviceKind.clarify, null, "Swipe up?").illustratedGesture())
        assertEquals(Gesture.tap, Advice(AdviceKind.highlight, "c0", "Tap Home.", Gesture.tap).illustratedGesture())
    }
}
