package ru.er_log.dictate.core.models

import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal fun SpeechModel.isComplete(directory: File): Boolean {
    var total = 0L
    for (name in files) {
        val length = File(directory, name).length()
        if (length == 0L) return false
        total += length
    }
    return total == diskBytes
}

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
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    archive.inputStream().buffered().use { input ->
        TarArchiveInputStream(BZip2CompressorInputStream(input)).use { tar ->
            while (true) {
                val entry = tar.nextEntry ?: break
                require(entry.name.startsWith(model.id + "/"))
                val name = entry.name.substringAfter('/')
                require(".." !in name.split('/'))
                // Only write the expected flat files, never sample audio, scripts or links.
                if (name !in model.files) continue
                require(entry.isFile && !entry.isLink && !entry.isSymbolicLink)
                val file = File(staged, name)
                require(file.createNewFile())
                file.outputStream().use { out ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = tar.read(buffer)
                        if (n < 0) break
                        total += n
                        require(total <= model.diskBytes)
                        out.write(buffer, 0, n)
                    }
                }
            }
        }
    }
    require(model.isComplete(staged))
}

internal suspend fun inflatePart(archive: File, staged: File, part: ModelPart) {
    staged.mkdirs()
    val destination = staged.resolve(checkNotNull(part.output))
    java.util.zip.GZIPInputStream(archive.inputStream().buffered()).use { input ->
        destination.outputStream().use { out ->
            val buffer = ByteArray(64 * 1024)
            var remaining = part.disk
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                remaining -= count
                require(remaining >= 0)
                out.write(buffer, 0, count)
            }
            require(remaining == 0L)
        }
    }
}
