package kr.co.kinelo.facefitness.core

import java.security.MessageDigest

/**
 * Every sentence the app speaks. Recorded cues ship as assets/voice/<key>.m4a
 * (Supertonic 3, voice F1; see voice/generate_cues.py); anything else falls back
 * to the platform TTS.
 */
object VoiceCues {
    const val SOUND_CHECK = "얼굴을 편안하게 움직여 보세요. 음성 안내가 켜져 있습니다."
    const val MAX_RECORDED_COUNT = 50

    fun brief(movement: Movement) = movement.title + ". " + movement.instructions[1]
    fun full(movement: Movement) = movement.title + ". " + movement.instructions.joinToString(" ")
    fun count(n: Int) = "${n}회"

    fun key(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .take(8).joinToString("") { "%02x".format(it) }

    fun all(): List<String> {
        val movements = Catalog.routines.flatMap { it.movements }.distinctBy { it.id }
        return listOf(SOUND_CHECK) + movements.flatMap { listOf(brief(it), full(it)) } +
            (1..MAX_RECORDED_COUNT).map(::count)
    }
}
