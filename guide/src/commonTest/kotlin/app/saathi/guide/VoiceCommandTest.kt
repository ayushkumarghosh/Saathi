package app.saathi.guide

import kotlin.test.*

class VoiceCommandTest {
    @Test fun wholeUtterancesAreCommands() {
        assertEquals(VoiceCommand.stop, voiceCommand("Please stop the guide."))
        assertEquals(VoiceCommand.repeat, voiceCommand("Repeat!"))
        assertEquals(VoiceCommand.stuck, voiceCommand("I’m stuck."))
        assertEquals(VoiceCommand.resume, voiceCommand("Back to step."))
        assertNull(voiceCommand("What does Stop do?"))
        assertNull(voiceCommand("Do not stop."))
    }
}
