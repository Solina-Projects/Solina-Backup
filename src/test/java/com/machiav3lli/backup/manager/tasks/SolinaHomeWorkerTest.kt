/*
 * Solina Backup: unit tests for the daily Home-engine worker schedule.
 * Based on Neo Backup (AGPL-3.0).
 */
package com.machiav3lli.backup.manager.tasks

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * [SolinaHomeWorker] is only useful if its chain is actually registered, so
 * these tests drive the real WorkManager API with the test initializer.
 *
 * A plain [android.app.Application] is used on purpose: NeoApp's onCreate
 * probes for a root shell, which has no meaning inside a Robolectric test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class SolinaHomeWorkerTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val uniqueName = "solina_home_periodic"

    @Before
    fun setUp() {
        val config = Configuration.Builder()
            .setExecutor(SynchronousExecutor())
            .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
    }

    private fun workInfos(): List<WorkInfo> =
        WorkManager.getInstance(context).getWorkInfosForUniqueWork(uniqueName).get()

    @Test
    fun `enqueueDaily registers exactly one periodic chain`() {
        SolinaHomeWorker.enqueueDaily()
        SolinaHomeWorker.enqueueDaily()

        val infos = workInfos()
        assertEquals(1, infos.size)
        assertTrue(
            "expected an enqueued periodic request, got ${infos.map { it.state }}",
            infos.single().state == WorkInfo.State.ENQUEUED
        )
    }

    @Test
    fun `cancel removes the daily chain`() {
        SolinaHomeWorker.enqueueDaily()

        SolinaHomeWorker.cancel()

        assertTrue(
            "expected the chain to be cancelled, got ${workInfos().map { it.state }}",
            workInfos().all { it.state == WorkInfo.State.CANCELLED }
        )
    }
}
