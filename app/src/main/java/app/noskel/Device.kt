package app.noskel

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
import java.io.File

/** What matters about the phone for running a model. [bandwidth] is measured, in GB/s. */
data class Device(val name: String, val chip: String, val ram: Long, val disk: Long, val cores: Long, val bandwidth: Double) {
    val threads get() = java.lang.Long.bitCount(cores)

    companion object {
        fun ram(context: Context): Long = memory(context).totalMem
        fun freeRam(context: Context): Long = memory(context).availMem
        fun disk(context: Context): Long = StatFs(context.filesDir.path).availableBytes
        private fun memory(context: Context) = ActivityManager.MemoryInfo().also {
            context.getSystemService(ActivityManager::class.java).getMemoryInfo(it)
        }

        fun name(): String = if (Build.MODEL.startsWith(Build.MANUFACTURER, true)) Build.MODEL
        else Build.MANUFACTURER.replaceFirstChar(Char::uppercase) + " " + Build.MODEL

        fun chip(): String {
            val id = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else Build.HARDWARE
            return CHIPS[id.uppercase()] ?: id
        }

        /** Bit mask of the cores worth using: one slow core holds all the others back. */
        fun fastCores(): Long {
            val n = Runtime.getRuntime().availableProcessors()
            fun read(i: Int, file: String) = runCatching { File("/sys/devices/system/cpu/cpu$i/$file").readText().trim().toLong() }.getOrNull()
            val capacity = List(n) { read(it, "cpu_capacity") }
            return if (capacity.all { it != null } && capacity.toSet().size > 1) pick(capacity.map { it!! }, .45)
            else pick(List(n) { read(it, "cpufreq/cpuinfo_max_freq") ?: 1 }, .7)
        }

        /** Cores that reach [share] of the best one, at most six so that Android keeps some for itself. */
        fun pick(power: List<Long>, share: Double): Long = power.withIndex()
            .filter { it.value >= power.max() * share }
            .sortedByDescending { it.value }.take(if (power.size > 4) 6 else maxOf(1, power.size - 1))
            .fold(0L) { mask, core -> mask or (1L shl core.index) }

        private val CHIPS = mapOf(
            "SM8350" to "Snapdragon 888", "SM8450" to "Snapdragon 8 Gen 1", "SM8475" to "Snapdragon 8+ Gen 1",
            "SM8550" to "Snapdragon 8 Gen 2", "SM8650" to "Snapdragon 8 Gen 3", "SM8750" to "Snapdragon 8 Elite",
            "SM8850" to "Snapdragon 8 Elite Gen 5", "SM8635" to "Snapdragon 8s Gen 3", "SM8735" to "Snapdragon 8s Gen 4",
            "SM7475" to "Snapdragon 7+ Gen 2", "SM7675" to "Snapdragon 7+ Gen 3", "SM7450" to "Snapdragon 7 Gen 1",
            "SM7550" to "Snapdragon 7 Gen 3", "SM6450" to "Snapdragon 6 Gen 1", "SM7325" to "Snapdragon 778G",
            "MT6983" to "Dimensity 9000", "MT6985" to "Dimensity 9200", "MT6989" to "Dimensity 9300", "MT6991" to "Dimensity 9400",
            "MT6897" to "Dimensity 8300", "MT6899" to "Dimensity 8400", "S5E9925" to "Exynos 2200", "S5E9945" to "Exynos 2400",
            "S5E9955" to "Exynos 2500", "S5E8845" to "Exynos 1480", "S5E8855" to "Exynos 1580",
        )
    }
}
