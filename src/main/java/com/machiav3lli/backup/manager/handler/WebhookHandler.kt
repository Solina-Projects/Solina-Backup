package com.machiav3lli.backup.manager.handler

import com.svix.kotlin.Svix
import com.svix.kotlin.models.ApplicationIn
import com.svix.kotlin.models.MessageIn
import com.svix.kotlin.models.MessageOut
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import timber.log.Timber

/**
 * Outbound webhooks through Svix (https://docs.svix.com).
 *
 * A finished backup/restore batch is posted with `message.create`; Svix signs
 * every delivery (Standard Webhooks), retries failed deliveries and keeps the
 * delivery log, so nothing here has to queue or re-send a webhook.
 *
 * Credentials are read from the environment:
 *  * `SVIX_API_KEY` — Svix API key; empty or missing leaves webhooks disabled.
 *  * `SVIX_APP_ID` — optional Svix application id; defaults to
 *    [DEFAULT_APP_ID], which is created on the first send.
 *
 * See `.env.example` in the repository root.
 */
class WebhookHandler(
    private val apiKey: String = System.getenv(API_KEY_ENV).orEmpty(),
    private val appId: String = System.getenv(APP_ID_ENV)?.takeIf { it.isNotBlank() }
        ?: DEFAULT_APP_ID,
) {
    private val client: Svix? = apiKey.takeIf { it.isNotBlank() }?.let(::Svix)

    // Fire-and-forget deliveries: the work may outlive the caller's batch.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var applicationReady = false

    val isEnabled: Boolean get() = client != null

    /**
     * Reports a finished batch without blocking the caller — a webhook must
     * never fail a backup or restore.
     */
    fun batchFinished(
        batch: String,
        startedAt: Long,
        finishedAt: Long,
        succeeded: Int,
        failed: Int,
        canceled: Int,
    ) {
        if (!isEnabled) return
        scope.launch {
            runCatching {
                sendBatchFinished(batch, startedAt, finishedAt, succeeded, failed, canceled)
            }.onFailure {
                Timber.w(it, "webhook: batch '$batch' was not accepted by Svix")
            }
        }
    }

    /**
     * Posts the batch result to Svix and returns the created message.
     *
     * @return the Svix message, or null when webhooks are not configured.
     */
    suspend fun sendBatchFinished(
        batch: String,
        startedAt: Long,
        finishedAt: Long,
        succeeded: Int,
        failed: Int,
        canceled: Int,
    ): MessageOut? {
        val svix = client ?: return null
        ensureApplication(svix)
        val payload = BatchFinished(batch, startedAt, finishedAt, succeeded, failed, canceled)
        return svix.message.create(
            appId,
            MessageIn(
                eventType = EVENT_BATCH_FINISHED,
                payload = json.encodeToString(BatchFinished.serializer(), payload),
            ),
        )
    }

    /** Creates the Svix application once, so a fresh account works as well. */
    private suspend fun ensureApplication(svix: Svix) {
        if (applicationReady) return
        svix.application.getOrCreate(ApplicationIn(name = APPLICATION_NAME, uid = appId))
        applicationReady = true
    }

    @Serializable
    data class BatchFinished(
        val batch: String,
        val startedAt: Long,
        val finishedAt: Long,
        val succeeded: Int,
        val failed: Int,
        val canceled: Int,
    )

    companion object {
        const val API_KEY_ENV = "SVIX_API_KEY"
        const val APP_ID_ENV = "SVIX_APP_ID"
        const val DEFAULT_APP_ID = "app_solina_backup"
        const val APPLICATION_NAME = "Solina Backup"
        const val EVENT_BATCH_FINISHED = "backup.batch.finished"

        private val json = Json { ignoreUnknownKeys = true }
    }
}
