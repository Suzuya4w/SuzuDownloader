package com.suzu.downloader.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.suzu.downloader.data.local.AppDatabase
import com.suzu.downloader.orchestrator.QueueOrchestrator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * BroadcastReceiver pemicu jadwal unduhan dari AlarmManager.
 * Mampu membangunkan perangkat dari Doze Mode (layar mati / sleep) tepat waktu
 * berkat alarm RTC_WAKEUP & setAndAllowWhileIdle.
 * Juga menangani ACTION_BOOT_COMPLETED untuk mengeksekusi jadwal yang terlewat saat HP dimatikan.
 */
class ScheduleAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val database = AppDatabase.getInstance(context.applicationContext)
                val dao = database.downloadHistoryDao()
                val now = System.currentTimeMillis()

                // 1. Aktifkan seluruh tugas SCHEDULED yang sudah jatuh tempo
                dao.activateScheduledTasks(now)

                // 2. Picu QueueOrchestrator untuk memeriksa slot kosong dan mendispatch unduhan
                QueueOrchestrator.dispatchNext(context.applicationContext)

                // 3. Jika baru menyala (BOOT_COMPLETED), pasang ulang alarm untuk tugas yang jadwalnya masih di masa depan
                if (intent?.action == Intent.ACTION_BOOT_COMPLETED || intent?.action == "android.intent.action.QUICKBOOT_POWERON") {
                    val activeQueue = dao.getActiveQueueList()
                    val futureScheduled = activeQueue.filter { it.status == "SCHEDULED" && (it.scheduledTime ?: 0L) > now }
                    for (task in futureScheduled) {
                        task.scheduledTime?.let {
                            QueueOrchestrator.scheduleTrigger(context.applicationContext, it)
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                pendingResult.finish()
            }
        }
    }
}
