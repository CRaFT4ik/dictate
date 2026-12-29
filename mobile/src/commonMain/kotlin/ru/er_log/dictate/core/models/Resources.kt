package ru.er_log.dictate.core.models

private const val MIB = 1024L * 1024L

// One sample per catalog visit. A forecast is advisory, never an install gate.
data class DeviceSpace(val memory: Long = 0, val disk: Long = 0)
enum class Capacity { Disk, Memory, Tight, Fits, Unknown }

fun SpeechModel.capacity(space: DeviceSpace, installed: Boolean, active: Boolean): Capacity {
    if (!installed && space.disk > 0 && space.disk < diskBytes + archiveBytes + 8_000_000)
        return Capacity.Disk
    if (tinyPack == null || space.memory <= 0 || active) return Capacity.Unknown
    return when {
        space.memory < 192 * MIB -> Capacity.Memory
        space.memory < 288 * MIB -> Capacity.Tight
        else -> Capacity.Fits
    }
}
