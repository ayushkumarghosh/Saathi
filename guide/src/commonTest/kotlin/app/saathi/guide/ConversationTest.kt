package app.saathi.guide

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConversationTest {
    @Test fun separatesSpeakerLeakageFromAUsersReply() {
        val line = "Swipe up from the bottom of the screen to find Clock."
        assertTrue(Conversation.isNarration("Swipe up from the bottom of the screen!", line))
        assertTrue(Conversation.isNarration("From the bottom of your screen", line))
        assertTrue(Conversation.isNarration("नीचे से ऊपर स्वाइप करें", "होम स्क्रीन खोलने के लिए नीचे से ऊपर स्वाइप करें।"))
        assertTrue(Conversation.isNarration("स्क्रीन के नीचे से ऊपर स्वाइप करें और क्लॉक ऐप ढूंढें",
            "स्क्रीन के नीचे से ऊपर स्वाइप करें और Clock ऐप ढूँढें।"))
        assertFalse(Conversation.isNarration("Stop", "Tap Stop to reset the clock."))
        assertFalse(Conversation.isNarration("हाँ", "हाँ या नहीं में बताएँ।"))
        assertFalse(Conversation.isNarration("Swipe up from the bottom of the screen, stop", line))
        assertFalse(Conversation.isNarration("Help me find the camera instead", line))
    }
    @Test fun acceptsWholeRepliesInEitherLanguage() {
        assertTrue(Conversation.yes("Yes, I did!"))
        assertTrue(Conversation.yes("हाँ, हो गया।"))
        assertTrue(Conversation.decline("No, thank you."))
        assertTrue(Conversation.decline("नहीं, और कुछ नहीं चाहिए।"))
        assertFalse(Conversation.decline("No, help me find Clock instead."))
        assertFalse(Conversation.yes("हाँ, लेकिन काम नहीं हुआ।"))
    }

    @Test fun hindiCommandsAreDistinctFromQuestionsAndNegation() {
        assertEquals(VoiceCommand.repeat, Conversation.command("साथी, कृपया दोहराएँ।"))
        assertNull(Conversation.command("गाइड बंद मत करो।"))
        assertNull(Conversation.command("गाइड बंद करने से क्या होगा?"))
    }
}
