package android.app
/** Whoever wants to know in which window it is. There's only one. */
class Activity

object ActivityManager {
    class MemoryInfo { var totalMem = 0L }
    fun getMemoryInfo(into: MemoryInfo) { into.totalMem = (java.lang.management.ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean).totalMemorySize }
}
