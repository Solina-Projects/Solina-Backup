# solina-core — Solina Backup native core (Rust)

Rust implementation of the hot paths of Solina Backup, exposed to Kotlin
through JNI (`com.machiav3lli.backup.SolinaNative` — see
`src/main/java/com/machiav3lli/backup/SolinaNative.kt`).

## What it does

- `sha256File` / `sha256Bytes` — SHA-256 file / byte-array hashing
- `blake3File` — BLAKE3 file hashing
- `aesEncryptFile` / `aesDecryptFile` — AES-256-GCM, output layout
  `nonce (12) || ciphertext || tag (16)`, key = 32 bytes as 64 hex chars
- `zipCreate` / `zipExtract` — ZIP (deflate), entries by file name, zip-slip guarded
- `tarCreate` / `tarExtract` — TAR.GZ, entries by file name
- `copyFileWithHash` — copy + SHA-256 of the copied bytes
- `verifyManifest` — `{"baseDir": "...", "files": [{"path", "sha256"}]}` verification

## Layout

- `Cargo.toml` — crate `solina_core`, edition 2021, `cdylib` + `rlib`
- `Cargo.lock` — committed, so CI resolves the exact same dependency tree
- `src/lib.rs` — pure-Rust functions + JNI bindings + unit tests

## Tests

```sh
cargo test
```

7 unit tests: SHA-256 vectors, file hashing, copy-with-hash, AES round-trip
(incl. wrong-key failure), ZIP round-trip, TAR.GZ round-trip, manifest verify.

## Android build (CI)

```sh
export ANDROID_NDK_HOME=$ANDROID_HOME/ndk/27.2.12479018
cargo ndk -t arm64-v8a -o ../../src/main/jniLibs build --release
```

Produces `src/main/jniLibs/arm64-v8a/libsolina_core.so`, which Gradle packages
into the APK. The `.so` is never committed (see root `.gitignore`).

## Fallback

Every function here has a pure-JVM mirror in
`src/main/java/com/machiav3lli/backup/SolinaFallback.kt` with byte-identical
formats, so the app works with or without the native library. BLAKE3 is the
only exception (no JDK equivalent).
