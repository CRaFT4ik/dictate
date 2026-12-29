package ru.er_log.dictate.core.models

/** Same revision window, punctuation and cancellation as the other phrase decoder. */
abstract class TinySpeech : PhraseSpeech() {
    protected abstract fun decode(samples: FloatArray): String

    final override fun infer(samples: FloatArray): Hypothesis {
        val tokens = mutableListOf<String>()
        val starts = mutableListOf<Float>()
        for (row in decode(samples).lineSequence()) {
            if (row.isEmpty()) continue
            val split = row.indexOf('\t')
            require(split > 0) { "Invalid TinyASR word" }
            starts += row.substring(0, split).toFloat()
            tokens += row.substring(split + 1)
        }
        return Hypothesis(tokens.joinToString(""), tokens.toTypedArray(), starts.toFloatArray())
    }
}

/** The first choice is the primary language. Changing the filter alone must
 * never change an active decoder or the app's display language. */
fun speechPreferences(value: String?, fallback: String): List<String> =
    value.orEmpty().split(',').filter { it in speechNames }.distinct()
        .ifEmpty { listOf(fallback.takeIf { it in speechNames } ?: "en") }

fun SpeechModel.preferredCode(preferences: List<String>): String =
    preferences.firstOrNull { it in codes } ?: codes.first()

fun SpeechModel.label(code: String): String =
    if (tinyPack == null) language else speechNames.getValue(code)
