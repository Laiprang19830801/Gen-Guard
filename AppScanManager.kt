package com.laiprangbrain.gem.guard

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * AppScanManager
 *
 * หน้าที่: ดึงรายชื่อแอปทั้งหมดที่ติดตั้งในเครื่อง วิเคราะห์ทีละแอปด้วย
 * PermissionRiskAnalyzer แล้วแจ้งเตือนเจ้าของเครื่อง (เฉพาะเครื่องนี้เท่านั้น
 * ไม่มีการส่งข้อมูลออกไปที่อื่น) เมื่อพบแอปที่มีความเสี่ยงเกินเกณฑ์
 */
class AppScanManager(private val context: Context) {

    private val analyzer = PermissionRiskAnalyzer(context)

    companion object {
        const val RISK_THRESHOLD_NOTIFY = 35 // ระดับ "น่าสงสัย" ขึ้นไปถึงจะแจ้งเตือน
        const val CHANNEL_ID = "gem_guard_scan_channel"
        const val WORK_NAME = "gem_guard_periodic_scan"
        private var notificationIdCounter = 1000
    }

    /**
     * สแกนแอปทั้งหมดในเครื่อง คืนค่ารายการที่มีความเสี่ยง (เรียงจากเสี่ยงมากไปน้อย)
     * รันบน Dispatchers.Default เพราะเป็นงาน CPU-bound (วนลูปแอปหลายสิบ-หลายร้อยตัว)
     */
    suspend fun scanAllApps(): List<PermissionRiskAnalyzer.RiskResult> = withContext(Dispatchers.Default) {
        val pm = context.packageManager
        val installedPackages = pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)

        val results = mutableListOf<PermissionRiskAnalyzer.RiskResult>()
        for (packageInfo in installedPackages) {
            val appInfo = packageInfo.applicationInfo ?: continue
            // ข้ามแอปตัวเอง ไม่ต้องสแกนตัวเอง
            if (packageInfo.packageName == context.packageName) continue

            val result = analyzer.analyzeApp(packageInfo, appInfo)
            if (result.riskScore > 0) {
                results.add(result)
            }
        }

        results.sortedByDescending { it.riskScore }
    }

    /**
     * สแกนแล้วแจ้งเตือนทันทีสำหรับแอปที่เกินเกณฑ์ความเสี่ยง
     * เรียกใช้ตอนสแกนแบบ manual (กดปุ่มสแกนเอง) หรือจาก Worker ตอนสแกนอัตโนมัติ
     */
    suspend fun scanAndNotify() {
        val riskyApps = scanAllApps().filter { it.riskScore >= RISK_THRESHOLD_NOTIFY }
        if (riskyApps.isEmpty()) return

        ensureNotificationChannel()
        for (app in riskyApps) {
            sendRiskNotification(app)
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Gem Guard - แจ้งเตือนความปลอดภัย",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "แจ้งเตือนเมื่อพบแอปที่มีพฤติกรรมหรือสิทธิ์การเข้าถึงผิดปกติ"
                enableVibration(true)
            }
            manager.createNotificationChannel(channel)
        }
    }

    /**
     * ส่ง notification หาเจ้าของเครื่องนี้เท่านั้น พร้อมรายละเอียดว่าแอปไหน
     * ขอสิทธิ์อะไรบ้างที่ผิดปกติ เจ้าของเครื่องเป็นคนตัดสินใจเองว่าจะลบหรือดูต่อ
     */
    private fun sendRiskNotification(risk: PermissionRiskAnalyzer.RiskResult) {
        val riskLabel = analyzer.riskLevelLabel(risk.riskScore)

        // แตะ notification แล้วเปิดหน้ารายละเอียดแอปนั้นในตัวจัดการแอปของระบบ
        val appSettingsIntent = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = android.net.Uri.parse("package:${risk.packageName}")
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            risk.packageName.hashCode(),
            appSettingsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val permissionSummary = risk.flaggedPermissions
            .joinToString(", ") { it.substringAfterLast(".") }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("Gem Guard: พบแอป$riskLabel")
            .setContentText("${risk.appName} ขอสิทธิ์ผิดปกติ: $permissionSummary")
            .setStyle(NotificationCompat.BigTextStyle().bigText(
                "${risk.appName} (${risk.packageName})\n" +
                "คะแนนความเสี่ยง: ${risk.riskScore}\n" +
                "สิทธิ์ที่ต้องตรวจสอบ: $permissionSummary\n" +
                "แตะเพื่อดูรายละเอียดแอปนี้"
            ))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(notificationIdCounter++, notification)
    }

    /**
     * ตั้งเวลาสแกนอัตโนมัติทุก 12 ชม. ผ่าน WorkManager
     * เรียกครั้งเดียวตอนแอปเปิดขึ้นครั้งแรก หรือตอนผู้ใช้เปิดใช้ฟีเจอร์นี้
     */
    fun schedulePeriodicScan(intervalHours: Long = 12) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.NOT_REQUIRED) // ทำงาน on-device ล้วน ไม่ต้องใช้เน็ต
            .setRequiresBatteryNotLow(true)
            .build()

        val request = PeriodicWorkRequestBuilder<ScanWorker>(intervalHours, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    fun cancelPeriodicScan() {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }
}

/**
 * Worker ที่ WorkManager จะเรียกทำงานตามรอบเวลาที่ตั้งไว้
 * ทำงานเบื้องหลัง ไม่ต้องเปิดแอปค้างไว้
 */
class ScanWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        return try {
            AppScanManager(applicationContext).scanAndNotify()
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }
}
