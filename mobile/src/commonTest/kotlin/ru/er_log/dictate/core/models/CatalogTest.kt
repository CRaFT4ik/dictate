package ru.er_log.dictate.core.models

import kotlin.test.*

class CatalogTest {
    @Test fun oneDownloadSupportsSeveralDecoders() {
        val choices = speechPreferences("unknown,tt,ru,tt,en", "en")
        assertEquals(listOf("tt", "ru", "en"), choices)
        assertEquals("tt", SpeechModel.TINY_TT_BA.preferredCode(choices))
        val pack = SpeechModel.TINY_EN_RU_UK
        assertEquals("ru", pack.preferredCode(choices))
        assertEquals("en", pack.preferredCode(choices.reversed()))
        for (model in SpeechModel.entries) {
            assertEquals(model.archiveBytes, model.parts.sumOf { it.bytes })
            assertEquals(model.diskBytes, model.parts.sumOf { it.disk })
            assertTrue(model.codes.all { it in speechNames })
        }
    }

    @Test fun autoOnlyUsesSelectedAndInstalledTinyLanguages() {
        val main = SpeechModel.TINY_EN_RU_UK
        val second = SpeechModel.TINY_TT_BA
        val choices = listOf("ru", "en", "tt")
        val installed = setOf(main, second)
        assertEquals(mapOf("en" to main, "tt" to second), main.additionalLanguages("ru", choices, installed, true))
        assertEquals(mapOf("en" to main), main.additionalLanguages("ru", choices, setOf(main), true))
        assertTrue(main.additionalLanguages("ru", choices, installed, false).isEmpty())
        assertTrue(main.additionalLanguages("uk", choices, installed, true).isEmpty())
        assertTrue(main.additionalLanguages("ru", listOf("ru"), installed, true).isEmpty())
    }

    @Test fun capacityAccountsForStagingAndUnknownMemory() {
        val model = SpeechModel.TINY_TT_BA
        val mib = 1024L * 1024
        val space = DeviceSpace(300 * mib, model.diskBytes + model.archiveBytes)
        assertEquals(Capacity.Disk, model.capacity(space, false, false))
        assertEquals(Capacity.Fits, model.capacity(space, true, false))
        assertEquals(Capacity.Unknown, model.capacity(DeviceSpace(), false, false))
        assertEquals(Capacity.Memory, model.capacity(DeviceSpace(150 * mib), false, false))
        assertEquals(Capacity.Tight, model.capacity(DeviceSpace(210 * mib), false, false))
    }
}
