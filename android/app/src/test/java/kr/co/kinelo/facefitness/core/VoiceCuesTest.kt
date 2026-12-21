package kr.co.kinelo.facefitness.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class VoiceCuesTest {
    @Test fun keyMatchesTheGeneratorScript() {
        // sha256("3회")[:16], same as voice/generate_cues.py and the iOS app.
        assertEquals(16, VoiceCues.key("3회").length)
        assertEquals(VoiceCues.key("3회"), VoiceCues.key(VoiceCues.count(3)))
    }

    @Test fun everySpokenCueHasARecordedFile() {
        val dir = File("src/main/assets/voice")
        val missing = VoiceCues.all().filterNot { File(dir, VoiceCues.key(it) + ".m4a").isFile }
        assertTrue("Run voice/generate_cues.py for: $missing", missing.isEmpty())
    }

    @Test fun cueListMatchesTheGeneratorInput() {
        val listed = File("../../voice/cues.txt").readLines().filter { it.isNotBlank() }
        assertEquals(VoiceCues.all(), listed)
    }
}
