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
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.workDataOf
import kotlinx.coroutines.flow.first
import com.machiav3lli.backup.ui.pages.ExportResult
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
        val category = inputData.getString("category")
        val mediaPermission = if (Build.VERSION.SDK_INT >= 33) {
            hasPermission(ctx, Manifest.permission.READ_MEDIA_IMAGES) &&
                hasPermission(ctx, Manifest.permission.READ_MEDIA_VIDEO)
        } else hasPermission(ctx, Manifest.permission.READ_EXTERNAL_STORAGE)
        val results = mutableListOf<kotlin.Result<ExportResult>>()
        val destination = runCatching { com.machiav3lli.backup.utils.backupDirConfigured }.getOrNull()
            ?: return Result.failure()
        fun record(key: String, result: kotlin.Result<ExportResult>) {
            results.add(result)
            val success = result.getOrNull()?.verified == true
            val editor = ctx.getSharedPreferences("solina_results", Context.MODE_PRIVATE).edit()
                .putBoolean("$destination/$key/failed", !success)
            if (success) editor.putLong("$destination/$key/time", System.currentTimeMillis())
            editor.apply()
        }
        if (category == null || category == "system") record("system", writeSystemSnapshot(ctx))
        if (category == "contacts" || category == null && hasPermission(ctx, Manifest.permission.READ_CONTACTS))
            record("contacts", exportContactsVCard(ctx))
        if (category == "media" || category == null && mediaPermission) {
            if (!mediaPermission) return Result.failure()
            record("media", copyMediaToBackup(ctx) { done, total ->
                if (isStopped) throw kotlinx.coroutines.CancellationException()
                if (done == total || done % 10 == 0)
                    setProgressAsync(workDataOf("done" to done, "total" to total))
            })
        }
        val error = results.firstOrNull { it.isFailure }?.exceptionOrNull()
        if (error != null || results.isEmpty()) return Result.failure(
            workDataOf("error" to error?.message?.take(160))
        )
        val item = results.last().getOrThrow()
        return Result.success(workDataOf(
            "count" to item.count, "bytes" to item.bytes, "name" to item.fileName,
            "hash" to item.sha256, "verified" to item.verified
        ))
    }

    private fun hasPermission(ctx: Context, perm: String) =
        ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED

    companion object {
        const val TAG = "solina_exports"
        private const val NAME = "solina_home_periodic"

        suspend fun submit(
            context: Context,
            category: String,
            progress: (Int, Int) -> Unit = { _, _ -> },
        ): kotlin.Result<ExportResult> = runCatching {
            val manager = WorkManager.getInstance(context.applicationContext)
            val work = OneTimeWorkRequestBuilder<SolinaHomeWorker>()
                .addTag(TAG)
                .setInputData(workDataOf("category" to category)).build()
            val name = "solina_manual_$category"
            manager.enqueueUniqueWork(name, ExistingWorkPolicy.KEEP, work).result.get()
            val id = manager.getWorkInfosForUniqueWork(name).get()
                .firstOrNull { !it.state.isFinished }?.id ?: work.id
            val info = checkNotNull(manager.getWorkInfoByIdFlow(id).first { state ->
                if (state != null) progress(state.progress.getInt("done", 0), state.progress.getInt("total", 0))
                state?.state?.isFinished == true
            })
            val data = info.outputData
            check(info.state == WorkInfo.State.SUCCEEDED) { data.getString("error") ?: "Export failed" }
            ExportResult(data.getInt("count", 0), data.getLong("bytes", 0),
                checkNotNull(data.getString("name")), data.getString("hash"), data.getBoolean("verified", false))
        }

        fun enqueueDaily() {
            val req = PeriodicWorkRequestBuilder<SolinaHomeWorker>(24, TimeUnit.HOURS)
                .addTag(TAG)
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