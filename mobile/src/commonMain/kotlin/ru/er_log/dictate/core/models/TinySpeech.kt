package ru.er_log.dictate.core.models

/** Same revision window, punctuation and cancellation as the other phrase decoder. */
abstract class TinySpeech : PhraseSpeech() {
    abstract fun addLanguage(path: String, code: String)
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

/** The first language is the fallback when the speech is too short to identify. */
fun speechPreferences(value: String?, fallback: String): List<String> =
    value.orEmpty().split(',').filter { it in speechNames }.distinct()
        .ifEmpty {
            val base = fallback.substringBefore('-').substringBefore('_')
            listOf(fallback.takeIf { it in speechNames } ?: base.takeIf { it in speechNames }
                ?: speechNames.keys.firstOrNull { it.startsWith("$base-") } ?: "en")
        }

fun SpeechModel.supportsAll(choices: List<String>) = codes.containsAll(choices)

fun SpeechModel.preferredCode(preferences: List<String>): String =
    preferences.firstOrNull { it in codes } ?: codes.first()

fun SpeechModel.label(code: String): String =
    if (tinyPack == null) language else speechNames.getValue(code)

// Each language has one owner. Prefer the selected pack when installed packs
// overlap. The active language also provides the short-utterance fallback.
fun SpeechModel.additionalLanguages(code: String, choices: List<String>,
    installed: Set<SpeechModel>): Map<String, SpeechModel> {
    if (tinyPack == null || choices.size < 2 || code !in choices) return emptyMap()
    return buildMap {
        for (choice in choices) {
            if (choice == code) continue
            val owner = if (choice in codes) this@additionalLanguages else
                installed.firstOrNull { it.tinyPack != null && choice in it.codes }
            if (owner != null) put(choice, owner)
        }
    }
}

fun SpeechModel.activeLabel(code: String, choices: List<String>, installed: Set<SpeechModel>): String {
    val extra = additionalLanguages(code, choices, installed)
    return if (extra.isEmpty()) label(code) else (listOf(code) + extra.keys).joinToString(" + ") { it.uppercase() }
}

fun SpeechEngine.withLanguages(extra: Map<String, String>): SpeechEngine {
    if (extra.isEmpty()) return this
    try {
        check(this is TinySpeech)
        extra.forEach { (code, path) -> addLanguage(path, code) }
        return this
    } catch (error: Throwable) {
        close()
        throw error
    }
}
