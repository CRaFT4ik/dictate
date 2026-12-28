package ru.er_log.dictate.core.updates

import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal const val RELEASES = "https://github.com/CRaFT4ik/dictate/releases"
internal const val VERSION_OFFSET = 1000

// The feed carries identifiers, never an arbitrary URL or a path to install.
internal data class Release(val build: Int, val tag: String, val filename: String, val bytes: Long, val sha: String) {
    init {
        require(build in 1..(Int.MAX_VALUE - VERSION_OFFSET))
        require(tag.matches(Regex("dictate-build-[0-9]+")))
        require(filename == "Dictate-android.apk" || filename == "Dictate-android-arm64-v8a.apk")
        require(bytes in 1..(128L shl 20) && sha.matches(Regex("[a-f0-9]{64}")))
    }

    val url get() = "$RELEASES/download/$tag/$filename"
    val versionCode get() = VERSION_OFFSET + build

    suspend fun copyVerified(input: InputStream, output: OutputStream, progress: suspend (Int) -> Unit) {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        var last = -1
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            require(total <= bytes)
            digest.update(buffer, 0, n)
            output.write(buffer, 0, n)
            val percent = (total * 100 / bytes).toInt()
            if (percent > last) {
                progress(percent)
                last = percent
            }
        }
        require(total == bytes && digest.digest().joinToString("") { "%02x".format(it) } == sha)
    }
}
