package ru.er_log.dictate.core.models

import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelArchiveTest {
    @get:Rule val temp = TemporaryFolder()
    private val hash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

    @Test fun verifiesBytesAndProgress() = runBlocking {
        val file = temp.newFile()
        var received = 0L
        downloadArchive("abc".byteInputStream(), file, 3, hash) { received = it }
        assertEquals(3L, received)
        assertEquals("abc", file.readText())
    }

    @Test fun rejectsTruncatedOversizedAndCorruptFiles() {
        for (text in listOf("ab", "abcd", "xyz")) {
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { downloadArchive(text.byteInputStream(), temp.newFile(), 3, hash) {} }
            }
        }
    }

    @Test fun cancellationStopsTransfer() {
        val file = temp.newFile()
        val bytes = ByteArray(150000)
        assertThrows(CancellationException::class.java) {
            runBlocking {
                downloadArchive(bytes.inputStream(), file, bytes.size.toLong(), hash) {
                    throw CancellationException()
                }
            }
        }
        assertTrue(file.length() < bytes.size)
    }

    @Test fun rejectsPathOutsideStaging() {
        val file = temp.newFile()
        val model = SpeechModel.RU
        TarArchiveOutputStream(BZip2CompressorOutputStream(file.outputStream())).use {
            it.putArchiveEntry(TarArchiveEntry(model.id + "/../escape").apply { size = 1 })
            it.write(1)
            it.closeArchiveEntry()
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { extractModel(file, temp.root.resolve("stage"), model) }
        }
        assertFalse(temp.root.resolve("escape").exists())
    }
}
