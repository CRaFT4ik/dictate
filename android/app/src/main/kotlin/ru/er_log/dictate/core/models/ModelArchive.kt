package ru.er_log.dictate.core.models

import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal fun isCompleteModel(directory: File) =
    listOf("am/final.mdl", "conf/model.conf", "graph/Gr.fst", "graph/HCLr.fst", "ivector/final.ie")
        .all { File(directory, it).length() > 0 }

// Only a verified archive may reach the installer. Keep it outside the live model.
internal suspend fun downloadArchive(
    input: InputStream,
    archive: File,
    bytes: Long,
    sha256: String,
    progress: suspend (Long) -> Unit,
) {
    val digest = MessageDigest.getInstance("SHA-256")
    var received = 0L
    val buffer = ByteArray(64 * 1024)
    archive.outputStream().use { out ->
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buffer)
            if (n < 0) break
            received += n
            require(received <= bytes)
            digest.update(buffer, 0, n)
            out.write(buffer, 0, n)
            progress(received)
        }
    }
    require(received == bytes && digest.digest().joinToString("") { "%02x".format(it) } == sha256)
}

internal suspend fun extractModel(archive: File, staged: File, model: SpeechModel) {
    check(staged.mkdirs())
    val prefix = staged.canonicalPath + File.separator
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    ZipInputStream(archive.inputStream().buffered()).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            if (entry.isDirectory) continue
            require(entry.name.startsWith(model.id + "/"))
            val file = File(staged, entry.name.substringAfter('/'))
            require(file.canonicalPath.startsWith(prefix))
            file.parentFile?.mkdirs()
            file.outputStream().use { out ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = zip.read(buffer)
                    if (n < 0) break
                    total += n
                    require(total <= model.diskBytes)
                    out.write(buffer, 0, n)
                }
            }
        }
    }
    require(total == model.diskBytes && isCompleteModel(staged))
}
