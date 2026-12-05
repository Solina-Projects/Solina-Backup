/*
 * Solina Backup: periodic worker for the Home overview engines.
 * Based on Neo Backup (AGPL-3.0).
 */
package com.machiav3lli.backup.manager.tasks

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.machiav3lli.backup.ui.pages.copyMediaToBackup
import com.machiav3lli.backup.ui.pages.exportContactsVCard
import com.machiav3lli.backup.ui.pages.writeSystemSnapshot
import java.util.concurrent.TimeUnit

/**
 * Runs the Home engines (media / contacts / system) once per day. Each
 * engine runs only when its permission is actually granted; a failure in
 * one category never cancels the others.
 */
class SolinaHomeWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        runCatching { writeSystemSnapshot(ctx) }
        if (hasPermission(ctx, Manifest.permission.READ_CONTACTS)) {
            runCatching { exportContactsVCard(ctx) }
        }
        val mediaPermission = if (Build.VERSION.SDK_INT >= 33) {
            hasPermission(ctx, Manifest.permission.READ_MEDIA_IMAGES) &&
                hasPermission(ctx, Manifest.permission.READ_MEDIA_VIDEO)
        } else {
            hasPermission(ctx, Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        if (mediaPermission) {
            runCatching { copyMediaToBackup(ctx) { _, _ -> /* progress only */ } }
        }
        return Result.success()
    }

    private fun hasPermission(ctx: Context, perm: String) =
        ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED

    companion object {
        private const val NAME = "solina_home_periodic"

        fun enqueueDaily() {
            val req = PeriodicWorkRequestBuilder<SolinaHomeWorker>(24, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder().setRequiresBatteryNotLow(true).build()
                )
                .build()
            WorkManager.getInstance().enqueueUniquePeriodicWork(
                NAME, ExistingPeriodicWorkPolicy.UPDATE, req
            )
        }

        fun cancel() {
            WorkManager.getInstance().cancelUniqueWork(NAME)
        }
    }
}