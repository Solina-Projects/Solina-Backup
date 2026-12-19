# Solina Backup

**Android backup for apps, photos, contacts, messages and system settings — with a Rust native core.**

Solina Backup is based on [Neo Backup](https://github.com/NeoApplications/Neo-Backup)
(8.4.0-1, by Antonios Hazim and contributors), rebranded under the Solina name
with a new Swift-style Home overview and a Rust engine (`rust/solina-core`)
for hashing, encryption and archives. The original project, its license and its
attribution are kept intact — see [Attribution](#attribution) below.

> **Status:** test builds only. No GitHub Release is published from CI; test
> APKs come from the `Android CI` workflow artifacts. The app is installed as
> `app.solina.backup` (debug builds: `app.solina.backup.debug`).

## What it does

- **Apps** — backup / restore individual apps and their data, one at a time or
  in batches; scheduled backups with custom lists. Requires root for app data.
- **Home overview** — a Swift-style home screen: root / non-root status card,
  Quick Backup, storage-fill bar with backup-location choice, and backup
  categories (apps, photos & videos, messages, contacts, system), each backed
  by a real engine — not a mock.
- **Photos & videos** — copies DCIM / Pictures / Movies into a
  `SolinaBackup-media` folder, writes a manifest JSON with a SHA-256 per file
  and re-verifies it by re-hashing.
- **Contacts** — exports a vCard (`.vcf`) into a `SolinaBackup` folder, hashed
  with SHA-256, with a `.sha256` sidecar file.
- **Messages** — SMS / MMS and call logs via Neo's special packages.
- **System** — a no-root settings snapshot (JSON) plus Neo's root-only special
  packages (Wi-Fi, wallpaper, accounts, bluetooth).
- **Encryption** — optional AES-256 backup encryption (password in settings).

## Recovery

1. Choose a writable location outside source albums. Grant both photo and video access. Keep internal space for the largest file and its encrypted copy.
2. Check the privacy label and keep the export password separately. Earlier unencrypted exports stay readable.
3. Retry after fixing permissions or space. Repeating a media run reads the sources and reuses matching objects.
4. To migrate media, copy the entire `SolinaBackup-media` folder, including its indexes. Select the parent folder as the backup root. Use Photos and videos → Media history and recovery. Restored files are readable in a new folder. Multiple snapshots may share one object.
5. For contacts, pick the VCF or encrypted export, review the count and confirm insertion. The importer may duplicate existing entries. The system JSON is a report. App private data requires root.

New password-protected app archives use a SOLINAKDF2 header with a separate nonce for each archive. Use this build or a compatible newer reader. Legacy headers and headerless archives remain supported. Test recovery on a separate profile or device. Preserve any `.solina-restore-*` directories after an interrupted restore.

## The Rust core

`rust/solina-core` (crate `solina_core`, edition 2021) implements the hot paths
in Rust and exposes them to Kotlin through JNI (`SolinaNative.kt`):

| Rust | Used for |
|---|---|
| `sha256File` / `sha256Bytes` | integrity hashes of exports and manifests |
| `blake3File` | BLAKE3 file hashing |
| `aesEncryptFile` / `aesDecryptFile` | AES-256-GCM file encryption (chunked SLIN1, legacy read support) |
| `zipCreate` / `zipExtract` | ZIP (deflate) archives |
| `tarCreate` / `tarExtract` | TAR.GZ archives |
| `copyFileWithHash` | fast copy returning the SHA-256 of the copy |
| `verifyManifest` | manifest JSON verification (hashes present, files exist) |

**Kotlin fallback:** every Rust call has a pure-JVM equivalent in
`SolinaFallback.kt` (MessageDigest, `javax.crypto`, `java.util.zip`, Apache Commons Compress) with interoperable formats, so a missing
`libsolina_core.so` can never crash the app or break a backup. The only
exception is BLAKE3, which has no JDK equivalent — `blake3File()` returns
null without the native library.

**What stayed in Kotlin (and why):** Jetpack Compose UI, Android framework
APIs (permissions, SMS / Contacts / MediaStore providers, WorkManager,
notifications, Room), root / `su` and Shizuku binder calls, and cloud/network
clients — none of these can move to Rust without losing the Android framework.

### Building

CI builds the native library for `arm64-v8a` with `cargo-ndk` into
`src/main/jniLibs/` before Gradle runs, then runs `./gradlew
:testDebugUnitTest :assembleDebug`. Locally:

```sh
cargo test --manifest-path rust/solina-core/Cargo.toml   # Rust unit tests
# Android cross-build (needs the NDK):
export ANDROID_NDK_HOME=$ANDROID_HOME/ndk/27.2.12479018
cd rust/solina-core && cargo ndk -t arm64-v8a -o ../../src/main/jniLibs build --release
```

## Compatibility

Backup-format MAJOR/MINOR version fields are unchanged, so archives created
by Neo Backup stay restorable. **But:** the applicationId changed from
`com.machiav3lli.backup` to `app.solina.backup`, so Solina Backup starts with
fresh Room / DataStore / preference files — old Neo Backup data and schedules
do **not** migrate. Re-create your schedules after installing.

- minSdk 26, targetSdk 36, compileSdk 37, Kotlin 2.4.21, Compose BOM 2026.11.01
- App name: Solina Backup · accent: Solina purple `#7C3AED` · launcher icon:
  original white backup glyph on purple

## Attribution

Solina Backup is a fork of **Neo Backup** (formerly OAndBackupX), itself a
fork of OAndBackup, by [Antonios Hazim](https://github.com/machiav3lli) and
[contributors](https://github.com/NeoApplications/Neo-Backup/graphs/contributors).
Upstream: https://github.com/NeoApplications/Neo-Backup

Licensed under the [GNU Affero General Public License v3](LICENSE.md).
The upstream LICENSE, copyright headers and attributions are kept intact;
the Solina changes are the Home overview, the Rust core and the rebrand.

See also: [FAQ](FAQ.md) · [TROUBLESHOOTING](TROUBLESHOOTING.md) ·
[SECURITY](SECURITY.md)

## Contributors

<a href="https://github.com/Solina-Projects/Solina-Backup/graphs/contributors">
  <img src="https://contrib.rocks/image?repo=Solina-Projects/Solina-Backup" />
</a>
