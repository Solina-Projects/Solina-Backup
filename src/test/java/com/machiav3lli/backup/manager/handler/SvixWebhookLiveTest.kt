package com.machiav3lli.backup.manager.handler

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable

/**
 * Sends one real webhook message through Svix.
 *
 * Opt-in: the test only runs when `SVIX_API_KEY` is in the environment (see
 * `.env.example`), so the regular test run stays offline:
 *
 *     SVIX_API_KEY=... ./etc/gradlew-ci.sh testDebugUnitTest --tests '*SvixWebhookLiveTest'
 */
@EnabledIfEnvironmentVariable(named = "SVIX_API_KEY", matches = ".+")
class SvixWebhookLiveTest {
    @Test
    fun `a finished batch is accepted by svix`() = runBlocking {
        val handler = WebhookHandler()
        val now = System.currentTimeMillis()
        val message = handler.sendBatchFinished(
            batch = "live check",
            startedAt = now - 1_000,
            finishedAt = now,
            succeeded = 1,
            failed = 0,
            canceled = 0,
        )
        println("Svix accepted message ${message?.id}")
        assertFalse(message?.id.isNullOrBlank(), "Svix did not return a message id")
    }
}
