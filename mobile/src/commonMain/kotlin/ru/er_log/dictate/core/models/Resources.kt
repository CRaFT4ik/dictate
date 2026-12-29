package ru.er_log.dictate.core.models

private const val MIB = 1024L * 1024L
const val TINY_RAM_MIB = 192L
val SpeechModel.installBytes get() = diskBytes + archiveBytes + 8_000_000

// One sample per catalog visit. A forecast is advisory, never an install gate.
data class DeviceSpace(val memory: Long = 0, val disk: Long = 0)
enum class Capacity { Disk, Memory, Tight, Fits, Unknown }

fun SpeechModel.capacity(space: DeviceSpace, installed: Boolean, active: Boolean): Capacity {
    if (!installed && space.disk > 0 && space.disk < installBytes)
        return Capacity.Disk
    if (tinyPack == null || space.memory <= 0 || active) return Capacity.Unknown
    return when {
        space.memory < TINY_RAM_MIB * MIB -> Capacity.Memory
        space.memory < TINY_RAM_MIB * MIB * 3 / 2 -> Capacity.Tight
        else -> Capacity.Fits
    }
}
