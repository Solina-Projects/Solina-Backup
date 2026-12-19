#!/usr/bin/env node
/**
 * Solina Backup — outbound webhooks through Svix (https://docs.svix.com).
 *
 * A finished backup/restore batch is one `message.create` call: Svix signs the
 * delivery to the Standard Webhooks spec, retries it and keeps the delivery log,
 * so nothing here queues or re-sends anything.
 *
 * This is the same event contract the app sends from
 * `WebhookHandler.kt`; it is the sender for shells, CI and self-hosters:
 *
 *   SVIX_API_KEY=... node etc/webhooks/send.mjs \
 *       --batch "Backup" --succeeded 12 --failed 0 --canceled 0
 *
 * Environment (see .env.example):
 *   SVIX_API_KEY   Svix API key; missing or empty disables sending
 *   SVIX_APP_ID    application holding the customer endpoints
 *                  (default: app_solina_backup, created on first use)
 *   SVIX_BASE_URL  optional API base URL, e.g. a self-hosted Svix
 */
import { pathToFileURL } from "node:url";
import { Svix } from "svix";

export const EVENT_BATCH_FINISHED = "backup.batch.finished";
export const DEFAULT_APP_ID = "app_solina_backup";
export const APPLICATION_NAME = "Solina Backup";

/**
 * @returns {Svix | null} the client, or null when no API key is configured.
 */
export function createClient(
  apiKey = process.env.SVIX_API_KEY,
  serverUrl = process.env.SVIX_BASE_URL,
) {
  if (!apiKey || apiKey.trim() === "") return null;
  return new Svix(apiKey, serverUrl ? { serverUrl } : undefined);
}

/**
 * Posts one finished batch to Svix, creating the application on first use.
 *
 * @returns {Promise<object | null>} the Svix message, or null when disabled.
 */
export async function sendBatchFinished(
  client,
  {
    appId = process.env.SVIX_APP_ID || DEFAULT_APP_ID,
    batch,
    startedAt = Date.now() - 1000,
    finishedAt = Date.now(),
    succeeded = 0,
    failed = 0,
    canceled = 0,
  },
) {
  if (!client) return null;
  await client.application.getOrCreate({ name: APPLICATION_NAME, uid: appId });
  return client.message.create(appId, {
    eventType: EVENT_BATCH_FINISHED,
    payload: { batch, startedAt, finishedAt, succeeded, failed, canceled },
    // the batch name carries the timestamp, so it identifies the event
    eventId: `batch_${finishedAt}_${batch.replace(/[^A-Za-z0-9_-]/g, "_")}`,
  });
}

function parseArgs(argv) {
  const args = {};
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (!arg.startsWith("--")) continue;
    const key = arg.slice(2);
    if (key === "dry-run") {
      args.dryRun = true;
      continue;
    }
    args[key] = argv[++i];
  }
  return args;
}

async function main() {
  const args = parseArgs(process.argv.slice(2));
  if (!args.batch) {
    console.error(
      'usage: node send.mjs --batch "Backup" [--succeeded N] [--failed N] [--canceled N] [--dry-run]',
    );
    process.exit(2);
  }
  const event = {
    batch: args.batch,
    startedAt: Number(args["started-at"] ?? Date.now() - 1000),
    finishedAt: Number(args["finished-at"] ?? Date.now()),
    succeeded: Number(args.succeeded ?? 0),
    failed: Number(args.failed ?? 0),
    canceled: Number(args.canceled ?? 0),
  };

  if (args.dryRun) {
    console.log(JSON.stringify({ eventType: EVENT_BATCH_FINISHED, payload: event }, null, 2));
    return;
  }

  const client = createClient();
  if (!client) {
    console.error("SVIX_API_KEY is not set — webhooks are disabled (see .env.example).");
    process.exit(1);
  }
  const message = await sendBatchFinished(client, event);
  console.log(`Svix accepted message ${message.id}`);
}

// only run when executed directly, not when imported
if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  main().catch((error) => {
    console.error(`Svix rejected the message: ${error.message}`);
    process.exit(1);
  });
}
