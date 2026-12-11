package io.github.yassir.freemcserver.util

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import java.io.File

data class ProcessMetrics(
    val cpuPercent: Float = 0f,
    val ramMb: Int = 0,
    val batteryTempC: Float = 0f,
    val thermalStatus: Int = 0
)

object ProcStats {
    private var lastProcTicks: Long = 0L
    private var lastSampleTimeMs: Long = 0L

    fun sampleProcess(pid: Int?, context: Context): ProcessMetrics {
        val batteryTemp = readBatteryTempC(context)
        val thermalStatus = readThermalStatus(context)
        if (pid == null || pid <= 0) {
            return ProcessMetrics(
                cpuPercent = 0f,
                ramMb = 0,
                batteryTempC = batteryTemp,
                thermalStatus = thermalStatus
            )
        }
        val ramMb = readVmRssMb(pid)
        val cpu = readCpuPercent(pid)
        return ProcessMetrics(
            cpuPercent = cpu,
            ramMb = ramMb,
            batteryTempC = batteryTemp,
            thermalStatus = thermalStatus
        )
    }

    private fun readVmRssMb(pid: Int): Int {
        return try {
            val statusFile = File("/proc/$pid/status")
            if (!statusFile.exists()) return 0
            val line = statusFile.readLines().firstOrNull { it.startsWith("VmRSS:") } ?: return 0
            val kb = line.replace(Regex("[^0-9]"), "").toLongOrNull() ?: 0L
            (kb / 1024L).toInt()
        } catch (_: Exception) {
            0
        }
    }

    private fun readCpuPercent(pid: Int): Float {
        return try {
            val statText = File("/proc/$pid/stat").readText().trim()
            val closeParen = statText.lastIndexOf(')')
            if (closeParen < 0) return 0f
            val fields = statText.substring(closeParen + 2).split(Regex("\\s+"))
            // utime = field 14 (index 11 after state), stime = field 15 (index 12)
            val utime = fields.getOrNull(11)?.toLongOrNull() ?: 0L
            val stime = fields.getOrNull(12)?.toLongOrNull() ?: 0L
            val totalTicks = utime + stime
            val nowMs = System.currentTimeMillis()
            val prevTicks = lastProcTicks
            val prevTime = lastSampleTimeMs
            lastProcTicks = totalTicks
            lastSampleTimeMs = nowMs
            if (prevTime == 0L || nowMs <= prevTime) return 0f
            val elapsedSec = (nowMs - prevTime) / 1000f
            // Linux USER_HZ is typically 100 ticks/sec
            val deltaCpuSec = (totalTicks - prevTicks) / 100f
            val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            ((deltaCpuSec / elapsedSec) * 100f / cores).coerceIn(0f, 100f)
        } catch (_: Exception) {
            0f
        }
    }

    fun readBatteryTempC(context: Context): Float {
        return try {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val tenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
            tenths / 10f
        } catch (_: Exception) {
            0f
        }
    }

    fun readThermalStatus(context: Context): Int {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                pm.currentThermalStatus
            } else {
                0
            }
        } catch (_: Exception) {
            0
        }
    }

    fun isCharging(context: Context): Boolean {
        return try {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
        } catch (_: Exception) {
            false
        }
    }
}
