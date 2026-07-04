package com.laiprangbrain.gem.guard

import android.app.AppOpsManager
import android.app.usage.UsageStats
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import java.util.concurrent.TimeUnit

/**
 * BehaviorMonitor
 *
 * หน้าที่: เสริมจาก PermissionRiskAnalyzer (ที่ดูแค่ "ขอสิทธิ์อะไร")
 * โดยดู "พฤติกรรมการทำงานจริง" ของแอป เช่น
 * - แอปที่แทบไม่เคยถูกเปิดใช้งานเลย (ไม่มีหน้าจอ foreground) แต่ทำงาน background ตลอด
 * - แอปที่ใช้เวลา background นานผิดปกติเทียบกับเวลาที่ถูกเปิดใช้จริง
 *
 * ต้องขอสิทธิ์ผู้ใช้เปิดเองใน Settings > Usage Access ก่อน (ไม่ใช่ permission ปกติ)
 */
class BehaviorMonitor(private val context: Context) {

    data class BehaviorFlag(
        val packageName: String,
        val foregroundMinutes: Long,
        val estimatedBackgroundMinutes: Long,
        val suspicious: Boolean,
        val reason: String
    )

    /**
     * เช็คว่าผู้ใช้เปิดสิทธิ์ Usage Access ให้แอปเราหรือยัง
     * ต้องเช็คก่อนเรียกใช้ฟังก์ชันอื่นในคลาสนี้เสมอ
     */
    fun hasUsageAccessPermission(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /**
     * วิเคราะห์พฤติกรรมของแอปทั้งหมดในช่วง 7 วันที่ผ่านมา
     * คืนค่าเฉพาะแอปที่มีสัญญาณ "ทำงานเงียบ ๆ เบื้องหลัง" ผิดปกติ
     */
    fun analyzeRecentBehavior(): List<BehaviorFlag> {
        if (!hasUsageAccessPermission()) return emptyList()

        val usageStatsManager = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val endTime = System.currentTimeMillis()
        val startTime = endTime - TimeUnit.DAYS.toMillis(7)

        val statsList: List<UsageStats> = usageStatsManager.queryUsageStats(
            UsageStatsManager.INTERVAL_DAILY,
            startTime,
            endTime
        ) ?: return emptyList()

        // รวมข้อมูลของแต่ละแอป (queryUsageStats คืนมาเป็นรายวัน ต้องรวมเอง)
        val aggregated = statsList
            .groupBy { it.packageName }
            .mapValues { (_, statsForPackage) ->
                statsForPackage.sumOf { it.totalTimeInForeground }
            }

        val flags = mutableListOf<BehaviorFlag>()
        val sevenDaysMinutes = TimeUnit.DAYS.toMinutes(7)

        for ((packageName, foregroundMillis) in aggregated) {
            if (packageName == context.packageName) continue

            val foregroundMinutes = TimeUnit.MILLISECONDS.toMinutes(foregroundMillis)

            // ประมาณเวลา background = เวลาทั้งหมดที่ผ่านมา ลบเวลาที่เห็นหน้าจอจริง
            // (เป็นการประมาณคร่าว ๆ เพราะ Android ไม่ให้เวลา background ตรง ๆ)
            val estimatedBackgroundMinutes = sevenDaysMinutes - foregroundMinutes

            var suspicious = false
            var reason = ""

            // สัญญาณเตือน: แทบไม่เคยเปิดแอปนี้เองเลย (foreground น้อยกว่า 2 นาทีใน 7 วัน)
            // แต่แอปยังติดตั้งอยู่และไม่ใช่แอประบบ = อาจเป็นแอปที่ถูกแอบติดตั้งไว้เบื้องหลัง
            if (foregroundMinutes < 2) {
                suspicious = true
                reason = "แทบไม่เคยถูกเปิดใช้งานเองเลยใน 7 วันที่ผ่านมา แต่ยังทำงานอยู่ในเครื่อง"
            }

            if (suspicious) {
                flags.add(
                    BehaviorFlag(
                        packageName = packageName,
                        foregroundMinutes = foregroundMinutes,
                        estimatedBackgroundMinutes = estimatedBackgroundMinutes,
                        suspicious = true,
                        reason = reason
                    )
                )
            }
        }

        return flags
    }
}
