package com.laiprangbrain.gem.guard

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager

/**
 * PermissionRiskAnalyzer
 *
 * หน้าที่: วิเคราะห์ permission ที่แอปแต่ละตัวขอ แล้วให้คะแนนความเสี่ยง
 * โดยเทียบกับ "หมวดหมู่" ที่ระบบ Android รายงานมา (ApplicationInfo.category)
 *
 * แนวคิด: แอปที่ควรทำงานง่าย ๆ (เครื่องคิดเลข, ไฟฉาย, วอลเปเปอร์ ฯลฯ)
 * แต่กลับขอ permission กลุ่มอ่อนไหว (ไมค์, กล้อง, ตำแหน่ง, SMS, Accessibility)
 * ถือว่าผิดปกติและมีความเสี่ยงสูงว่าอาจเป็นแอปสอดแนม/สตอล์กเกอร์แวร์ปลอมตัว
 */
class PermissionRiskAnalyzer(private val context: Context) {

    // Permission กลุ่มอ่อนไหวที่ต้องจับตาเป็นพิเศษ พร้อมน้ำหนักความเสี่ยง
    private val sensitivePermissionWeights: Map<String, Int> = mapOf(
        "android.permission.RECORD_AUDIO" to 25,
        "android.permission.CAMERA" to 20,
        "android.permission.READ_SMS" to 30,
        "android.permission.RECEIVE_SMS" to 25,
        "android.permission.READ_CALL_LOG" to 30,
        "android.permission.READ_CONTACTS" to 15,
        "android.permission.ACCESS_FINE_LOCATION" to 15,
        "android.permission.ACCESS_BACKGROUND_LOCATION" to 25,
        "android.permission.SYSTEM_ALERT_WINDOW" to 20,
        "android.permission.PACKAGE_USAGE_STATS" to 20,
        "android.permission.BIND_ACCESSIBILITY_SERVICE" to 30,
        "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" to 25,
        "android.permission.READ_PHONE_STATE" to 10,
        "android.permission.FOREGROUND_SERVICE" to 5
    )

    // หมวดหมู่แอปที่ "ไม่ควร" ต้องการ permission อ่อนไหวเลย ถ้าขอ = โบนัสความเสี่ยงเพิ่ม
    private val lowNeedCategories = setOf(
        ApplicationInfo.CATEGORY_PRODUCTIVITY,
        ApplicationInfo.CATEGORY_IMAGE,
        ApplicationInfo.CATEGORY_AUDIO
    )

    data class RiskResult(
        val packageName: String,
        val appName: String,
        val riskScore: Int,
        val flaggedPermissions: List<String>,
        val isSystemApp: Boolean,
        val category: Int
    )

    /**
     * วิเคราะห์แอปตัวเดียว คืนค่าคะแนนความเสี่ยง 0-100+
     */
    fun analyzeApp(packageInfo: PackageInfo, appInfo: ApplicationInfo): RiskResult {
        val pm = context.packageManager
        val appName = pm.getApplicationLabel(appInfo).toString()
        val isSystemApp = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0

        val requestedPermissions = packageInfo.requestedPermissions?.toList() ?: emptyList()
        val flagged = mutableListOf<String>()
        var score = 0

        for (permission in requestedPermissions) {
            val weight = sensitivePermissionWeights[permission] ?: continue
            flagged.add(permission)
            score += weight
        }

        // โบนัสความเสี่ยง: แอปหมวดที่ไม่ควรต้องการ permission อ่อนไหว แต่ดันขอ
        val category = appInfo.category
        if (category in lowNeedCategories && flagged.isNotEmpty()) {
            score += 20
        }

        // โบนัสความเสี่ยง: ขอหลาย permission อ่อนไหวพร้อมกัน (สัญญาณสอดแนมชัดเจน)
        if (flagged.size >= 3) {
            score += 15
        }

        // แอประบบ (system app) ที่ verified แล้วมักไม่ใช่ตัวปัญหา ลดคะแนนลงเล็กน้อย
        if (isSystemApp) {
            score = (score * 0.5).toInt()
        }

        return RiskResult(
            packageName = packageInfo.packageName,
            appName = appName,
            riskScore = score,
            flaggedPermissions = flagged,
            isSystemApp = isSystemApp,
            category = category
        )
    }

    /**
     * แปลระดับความเสี่ยงเป็นข้อความอ่านง่ายสำหรับแสดงผลในแจ้งเตือน
     */
    fun riskLevelLabel(score: Int): String = when {
        score >= 60 -> "อันตรายสูง"
        score >= 35 -> "น่าสงสัย"
        score >= 15 -> "ควรตรวจสอบ"
        else -> "ปกติ"
    }
}
