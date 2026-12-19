// Solina Backup — native core (Rust).
//
// Pure-Rust implementations of the hot paths of a backup app: file hashing
// (SHA-256 / BLAKE3), AES-256-GCM file encryption, ZIP / TAR.GZ archives,
// copy-with-hash and backup-manifest verification.
//
// The same logic is exposed two ways:
//   1. Plain Rust functions (unit-tested with `cargo test`), and
//   2. JNI entry points for the Kotlin bridge (SolinaNative.kt).
//
// The Kotlin side always keeps a JVM fallback for every function here, so a
// missing or unloadable native library can never break a backup.

use std::fs::File;
use std::io::{self, BufReader, BufWriter, Read, Write};
use std::path::{Path, PathBuf};

use aes_gcm::aead::{Aead, KeyInit};
use aes_gcm::{Aes256Gcm, Nonce};
use blake3::Hasher as Blake3Hasher;
use flate2::read::GzDecoder;
use flate2::write::GzEncoder;
use flate2::Compression;
use serde::Deserialize;
use sha2::{Digest, Sha256};

/// 12-byte GCM nonce, prepended to every encrypted file:
/// layout is `nonce (12) || ciphertext || tag (16)`.
pub const NONCE_LEN: usize = 12;

/// SHA-256 of an in-memory byte slice, lowercase hex.
pub fn sha256_bytes(data: &[u8]) -> String {
    hex::encode(Sha256::digest(data))
}

/// SHA-256 of a file, lowercase hex.
pub fn sha256_file(path: &Path) -> io::Result<String> {
    let mut file = File::open(path)?;
    let mut hasher = Sha256::new();
    io::copy(&mut file, &mut hasher)?;
    Ok(hex::encode(hasher.finalize()))
}

/// BLAKE3 of a file, lowercase hex.
pub fn blake3_file(path: &Path) -> io::Result<String> {
    let mut file = File::open(path)?;
    let mut hasher = Blake3Hasher::new();
    io::copy(&mut file, &mut hasher)?;
    Ok(hasher.finalize().to_hex().to_string())
}

/// Copy a file and return the SHA-256 of the copied bytes.
pub fn copy_file_with_hash(src: &Path, dst: &Path) -> io::Result<String> {
    let mut input = File::open(src)?;
    let mut output = File::create(dst)?;
    let mut hasher = Sha256::new();
    let mut buf = [0u8; 128 * 1024];
    loop {
        let n = input.read(&mut buf)?;
        if n == 0 {
            break;
        }
        hasher.update(&buf[..n]);
        output.write_all(&buf[..n])?;
    }
    output.flush()?;
    Ok(hex::encode(hasher.finalize()))
}

fn key_from_hex(key_hex: &str) -> Result<[u8; 32], String> {
    let bytes = hex::decode(key_hex).map_err(|e| format!("bad key hex: {e}"))?;
    bytes
        .try_into()
        .map_err(|_| "key must be 32 bytes (64 hex chars)".to_string())
}

/// Magic prefix of chunked AES-GCM files, followed per chunk by
/// "nonce (12) || len u32 BE (4) || ciphertext+tag (len bytes)".
/// Nonces are base_nonce XOR counter_be64, so one key never repeats a nonce.
pub const CHUNK_MAGIC: &[u8; 5] = b"SLIN1";
/// Max plaintext bytes per chunk (1 MiB). Only the last chunk may be smaller.
pub const CHUNK_SIZE: usize = 1024 * 1024;

fn chunk_nonce(base: &[u8; NONCE_LEN], counter: u64) -> [u8; NONCE_LEN] {
    let ctr = counter.to_be_bytes();
    let mut out = [0u8; NONCE_LEN];
    out[..4].copy_from_slice(&base[..4]);
    for (i, b) in ctr.iter().enumerate() {
        out[4 + i] = base[4 + i] ^ b;
    }
    out
}

/// AES-256-GCM file encryption, streaming: never holds the whole plaintext in
/// memory (fixes OOM on multi-GB videos). Chunks of <= 1 MiB, each with its
/// own nonce and tag, prefixed by CHUNK_MAGIC.
pub fn aes_encrypt_file(input: &Path, output: &Path, key_hex: &str) -> Result<(), String> {
    let key = key_from_hex(key_hex)?;
    let cipher = Aes256Gcm::new_from_slice(&key).map_err(|e| e.to_string())?;

    let mut reader = BufReader::new(File::open(input).map_err(|e| e.to_string())?);
    let mut writer = BufWriter::new(File::create(output).map_err(|e| e.to_string())?);
    writer.write_all(CHUNK_MAGIC).map_err(|e| e.to_string())?;

    let mut base_nonce = [0u8; NONCE_LEN];
    getrandom::getrandom(&mut base_nonce).map_err(|e| e.to_string())?;

    let mut counter: u64 = 0;
    let mut buf = vec![0u8; CHUNK_SIZE];
    loop {
        let n = reader.read(&mut buf).map_err(|e| e.to_string())?;
        if n == 0 {
            break;
        }
        let nonce_bytes = chunk_nonce(&base_nonce, counter);
        let ct = cipher
            .encrypt(Nonce::from_slice(&nonce_bytes), &buf[..n])
            .map_err(|e| e.to_string())?;
        writer.write_all(&nonce_bytes).map_err(|e| e.to_string())?;
        writer.write_all(&(ct.len() as u32).to_be_bytes()).map_err(|e| e.to_string())?;
        writer.write_all(&ct).map_err(|e| e.to_string())?;
        counter = counter.wrapping_add(1);
    }
    writer.flush().map_err(|e| e.to_string())?;
    Ok(())
}

/// AES-256-GCM decrypt a file written by aes_encrypt_file (chunked format,
/// also accepts the legacy single-shot "nonce || ciphertext+tag" format).
pub fn aes_decrypt_file(input: &Path, output: &Path, key_hex: &str) -> Result<(), String> {
    let mut random = [0u8; 16];
    getrandom::getrandom(&mut random).map_err(|e| e.to_string())?;
    let tmp = output.with_file_name(format!(".solina-{}", hex::encode(random)));
    let file = std::fs::OpenOptions::new().create_new(true).write(true)
        .open(&tmp).map_err(|e| e.to_string())?;
    let result = decrypt_into(input, file, key_hex).and_then(|_| {
        std::fs::rename(&tmp, output).map_err(|e| e.to_string())
    });
    if result.is_err() {
        let _ = std::fs::remove_file(tmp);
    }
    result
}

fn decrypt_into(input: &Path, file: File, key_hex: &str) -> Result<(), String> {
    let key = key_from_hex(key_hex)?;
    let cipher = Aes256Gcm::new_from_slice(&key).map_err(|e| e.to_string())?;
    let mut reader = BufReader::new(File::open(input).map_err(|e| e.to_string())?);
    let mut writer = BufWriter::new(file);
    let mut head = [0u8; 5];
    let mut head_len = 0usize;
    while head_len < 5 {
        let n = reader.read(&mut head[head_len..]).map_err(|e| e.to_string())?;
        if n == 0 {
            break;
        }
        head_len += n;
    }

    let is_chunked = head_len >= 5 && &head[..5] == CHUNK_MAGIC;
    if !is_chunked {
        // Legacy single-shot: nonce(12) || ciphertext+tag (rest of the file).
        let mut data = head[..head_len].to_vec();
        reader.read_to_end(&mut data).map_err(|e| e.to_string())?;
        if data.len() < NONCE_LEN + 16 {
            return Err("file too short to hold nonce + tag".to_string());
        }
        let (nonce_bytes, ciphertext) = data.split_at(NONCE_LEN);
        let plaintext = cipher
            .decrypt(Nonce::from_slice(nonce_bytes), ciphertext)
            .map_err(|_| "decrypt failed (wrong key or corrupt file)".to_string())?;
        writer.write_all(&plaintext).map_err(|e| e.to_string())?;
        writer.flush().map_err(|e| e.to_string())?;
        return Ok(());
    }

    // Chunked stream.
    loop {
        let mut header = [0u8; NONCE_LEN + 4];
        if reader.read(&mut header[..1]).map_err(|e| e.to_string())? == 0 {
            break;
        }
        reader.read_exact(&mut header[1..]).map_err(|e| e.to_string())?;
        let (nonce_bytes, len_bytes) = header.split_at(NONCE_LEN);
        let len = u32::from_be_bytes([len_bytes[0], len_bytes[1], len_bytes[2], len_bytes[3]])
            as usize;
        if !(16..=CHUNK_SIZE + 16).contains(&len) {
            return Err("chunk length out of range".to_string());
        }
        let mut ct = vec![0u8; len];
        reader.read_exact(&mut ct).map_err(|e| e.to_string())?;
        let plaintext = cipher
            .decrypt(Nonce::from_slice(nonce_bytes), ct.as_ref())
            .map_err(|_| "decrypt failed (wrong key or corrupt file)".to_string())?;
        writer.write_all(&plaintext).map_err(|e| e.to_string())?;
    }
    writer.flush().map_err(|e| e.to_string())?;
    Ok(())
}

fn zip_slip_guard(name: &str) -> Result<PathBuf, String> {
    let path = Path::new(name);
    if path.is_absolute()
        || path
            .components()
            .any(|c| matches!(c, std::path::Component::ParentDir))
    {
        return Err(format!("unsafe archive entry: {name}"));
    }
    Ok(path.to_path_buf())
}

/// Create a ZIP (deflate) archive holding `files` (stored by file name only).
pub fn zip_create(zip_path: &Path, files: &[PathBuf]) -> Result<(), String> {
    let file = File::create(zip_path).map_err(|e| e.to_string())?;
    let mut zip = zip::ZipWriter::new(file);
    let options = zip::write::SimpleFileOptions::default()
        .compression_method(zip::CompressionMethod::Deflated);
    for path in files {
        let name = path
            .file_name()
            .ok_or_else(|| format!("no file name: {}", path.display()))?
            .to_string_lossy()
            .into_owned();
        zip.start_file(name, options).map_err(|e| e.to_string())?;
        let mut input = File::open(path).map_err(|e| e.to_string())?;
        io::copy(&mut input, &mut zip).map_err(|e| e.to_string())?;
    }
    zip.finish().map_err(|e| e.to_string())?;
    Ok(())
}

/// Extract a ZIP archive into `dest_dir` (zip-slip guarded).
pub fn zip_extract(zip_path: &Path, dest_dir: &Path) -> Result<(), String> {
    let file = File::open(zip_path).map_err(|e| e.to_string())?;
    let mut archive = zip::ZipArchive::new(file).map_err(|e| e.to_string())?;
    std::fs::create_dir_all(dest_dir).map_err(|e| e.to_string())?;
    for i in 0..archive.len() {
        let mut entry = archive.by_index(i).map_err(|e| e.to_string())?;
        let Some(name) = entry.enclosed_name() else {
            continue;
        };
        let target = dest_dir.join(zip_slip_guard(&name.to_string_lossy())?);
        if entry.is_dir() {
            std::fs::create_dir_all(&target).map_err(|e| e.to_string())?;
        } else {
            if let Some(parent) = target.parent() {
                std::fs::create_dir_all(parent).map_err(|e| e.to_string())?;
            }
            let mut out = File::create(&target).map_err(|e| e.to_string())?;
            io::copy(&mut entry, &mut out).map_err(|e| e.to_string())?;
        }
    }
    Ok(())
}

/// Create a TAR.GZ archive holding `files` (stored by file name only).
pub fn tar_create(tar_path: &Path, files: &[PathBuf]) -> Result<(), String> {
    let file = File::create(tar_path).map_err(|e| e.to_string())?;
    let encoder = GzEncoder::new(file, Compression::default());
    let mut tar = tar::Builder::new(encoder);
    for path in files {
        let name = path
            .file_name()
            .ok_or_else(|| format!("no file name: {}", path.display()))?
            .to_string_lossy()
            .into_owned();
        tar.append_path_with_name(path, name)
            .map_err(|e| e.to_string())?;
    }
    let encoder = tar.into_inner().map_err(|e| e.to_string())?;
    encoder.finish().map_err(|e| e.to_string())?;
    Ok(())
}

/// Extract a TAR.GZ archive into `dest_dir`.
pub fn tar_extract(tar_path: &Path, dest_dir: &Path) -> Result<(), String> {
    let file = File::open(tar_path).map_err(|e| e.to_string())?;
    let decoder = GzDecoder::new(file);
    let mut tar = tar::Archive::new(decoder);
    std::fs::create_dir_all(dest_dir).map_err(|e| e.to_string())?;
    let mut count = 0;
    for entry in tar.entries().map_err(|e| e.to_string())? {
        let mut item = entry.map_err(|e| e.to_string())?;
        let path = item.path().map_err(|e| e.to_string())?.into_owned();
        if !item.header().entry_type().is_file() || path.components().count() != 1
            || !matches!(path.components().next(), Some(std::path::Component::Normal(_))) {
            return Err("unsupported TAR entry".to_string());
        }
        let mut output = std::fs::OpenOptions::new().create_new(true).write(true)
            .open(dest_dir.join(path)).map_err(|e| e.to_string())?;
        let size = item.size();
        if io::copy(&mut item, &mut output).map_err(|e| e.to_string())? != size {
            return Err("short TAR entry".to_string());
        }
        count += 1;
    }
    if count == 0 { return Err("empty or incomplete TAR".to_string()); }
    io::copy(&mut tar.into_inner(), &mut io::sink()).map_err(|e| e.to_string())?;
    Ok(())
}

#[derive(Debug, Deserialize)]
struct ManifestFile {
    path: String,
    sha256: String,
}

#[derive(Debug, Deserialize)]
struct Manifest {
    #[serde(rename = "baseDir", default)]
    base_dir: Option<String>,
    files: Vec<ManifestFile>,
}

/// Verify a backup manifest (JSON):
/// `{"baseDir": "/optional/prefix", "files": [{"path": "...", "sha256": "..."}]}`.
/// Relative paths are resolved against `baseDir` when present. Returns false
/// (not an error) when any file is missing or its hash mismatches.
pub fn verify_manifest(manifest_json: &str) -> Result<bool, String> {
    let manifest: Manifest =
        serde_json::from_str(manifest_json).map_err(|e| format!("bad manifest JSON: {e}"))?;
    if manifest.files.is_empty() {
        return Ok(false);
    }
    for entry in &manifest.files {
        let path = Path::new(&entry.path);
        let resolved: PathBuf = if path.is_absolute() {
            path.to_path_buf()
        } else if let Some(base) = &manifest.base_dir {
            Path::new(base).join(path)
        } else {
            path.to_path_buf()
        };
        let actual = match sha256_file(&resolved) {
            Ok(h) => h,
            Err(_) => return Ok(false),
        };
        if !actual.eq_ignore_ascii_case(&entry.sha256) {
            return Ok(false);
        }
    }
    Ok(true)
}

//------------------------------------------------------------------------------------------ JNI
//
// Kotlin bridge class: com.machiav3lli.backup.SolinaNative
// (kept in sync with SolinaNative.kt — same class path, same method names).

mod jni_bridge {
    use super::*;
    use jni::objects::{JByteArray, JClass, JObjectArray, JString};
    use jni::sys::{jboolean, jstring};
    use jni::JNIEnv;

    fn jstr(env: &mut JNIEnv, value: &str) -> jstring {
        match env.new_string(value) {
            Ok(s) => s.into_raw(),
            Err(_) => std::ptr::null_mut(),
        }
    }

    fn get_string(env: &mut JNIEnv, s: &JString) -> Option<String> {
        env.get_string(s).ok().map(|j| j.into())
    }

    fn get_string_array(env: &mut JNIEnv, arr: &JObjectArray) -> Option<Vec<String>> {
        let len = env.get_array_length(arr).ok()?;
        let mut out = Vec::with_capacity(len as usize);
        for i in 0..len {
            let obj = env.get_object_array_element(arr, i).ok()?;
            let js = JString::from(obj);
            out.push(env.get_string(&js).ok()?.into());
        }
        Some(out)
    }

    #[no_mangle]
    pub extern "system" fn Java_com_machiav3lli_backup_SolinaNative_nativeAvailable(
        _env: JNIEnv,
        _class: JClass,
    ) -> jboolean {
        1
    }

    #[no_mangle]
    pub extern "system" fn Java_com_machiav3lli_backup_SolinaNative_nativeSha256File(
        mut env: JNIEnv,
        _class: JClass,
        path: JString,
    ) -> jstring {
        match get_string(&mut env, &path).and_then(|p| sha256_file(Path::new(&p)).ok()) {
            Some(hash) => jstr(&mut env, &hash),
            None => std::ptr::null_mut(),
        }
    }

    #[no_mangle]
    pub extern "system" fn Java_com_machiav3lli_backup_SolinaNative_nativeBlake3File(
        mut env: JNIEnv,
        _class: JClass,
        path: JString,
    ) -> jstring {
        match get_string(&mut env, &path).and_then(|p| blake3_file(Path::new(&p)).ok()) {
            Some(hash) => jstr(&mut env, &hash),
            None => std::ptr::null_mut(),
        }
    }

    #[no_mangle]
    pub extern "system" fn Java_com_machiav3lli_backup_SolinaNative_nativeSha256Bytes(
        mut env: JNIEnv,
        _class: JClass,
        data: JByteArray,
    ) -> jstring {
        match env.convert_byte_array(&data) {
            Ok(bytes) => {
                let hash = sha256_bytes(&bytes);
                jstr(&mut env, &hash)
            }
            Err(_) => std::ptr::null_mut(),
        }
    }

    fn bool_result(res: Result<(), String>) -> jboolean {
        if res.is_ok() {
            1
        } else {
            0
        }
    }

    #[no_mangle]
    pub extern "system" fn Java_com_machiav3lli_backup_SolinaNative_nativeAesEncryptFile(
        mut env: JNIEnv,
        _class: JClass,
        input: JString,
        output: JString,
        key_hex: JString,
    ) -> jboolean {
        let res = (|| -> Result<(), String> {
            let input = get_string(&mut env, &input).ok_or("bad input path")?;
            let output = get_string(&mut env, &output).ok_or("bad output path")?;
            let key_hex = get_string(&mut env, &key_hex).ok_or("bad key")?;
            aes_encrypt_file(Path::new(&input), Path::new(&output), &key_hex)
        })();
        bool_result(res)
    }

    #[no_mangle]
    pub extern "system" fn Java_com_machiav3lli_backup_SolinaNative_nativeAesDecryptFile(
        mut env: JNIEnv,
        _class: JClass,
        input: JString,
        output: JString,
        key_hex: JString,
    ) -> jboolean {
        let res = (|| -> Result<(), String> {
            let input = get_string(&mut env, &input).ok_or("bad input path")?;
            let output = get_string(&mut env, &output).ok_or("bad output path")?;
            let key_hex = get_string(&mut env, &key_hex).ok_or("bad key")?;
            aes_decrypt_file(Path::new(&input), Path::new(&output), &key_hex)
        })();
        bool_result(res)
    }

    #[no_mangle]
    pub extern "system" fn Java_com_machiav3lli_backup_SolinaNative_nativeZipCreate(
        mut env: JNIEnv,
        _class: JClass,
        zip_path: JString,
        files: JObjectArray,
    ) -> jboolean {
        let res = (|| -> Result<(), String> {
            let zip_path = get_string(&mut env, &zip_path).ok_or("bad zip path")?;
            let files = get_string_array(&mut env, &files).ok_or("bad file list")?;
            let paths: Vec<PathBuf> = files.iter().map(PathBuf::from).collect();
            zip_create(Path::new(&zip_path), &paths)
        })();
        bool_result(res)
    }

    #[no_mangle]
    pub extern "system" fn Java_com_machiav3lli_backup_SolinaNative_nativeZipExtract(
        mut env: JNIEnv,
        _class: JClass,
        zip_path: JString,
        dest_dir: JString,
    ) -> jboolean {
        let res = (|| -> Result<(), String> {
            let zip_path = get_string(&mut env, &zip_path).ok_or("bad zip path")?;
            let dest_dir = get_string(&mut env, &dest_dir).ok_or("bad dest dir")?;
            zip_extract(Path::new(&zip_path), Path::new(&dest_dir))
        })();
        bool_result(res)
    }

    #[no_mangle]
    pub extern "system" fn Java_com_machiav3lli_backup_SolinaNative_nativeTarCreate(
        mut env: JNIEnv,
        _class: JClass,
        tar_path: JString,
        files: JObjectArray,
    ) -> jboolean {
        let res = (|| -> Result<(), String> {
            let tar_path = get_string(&mut env, &tar_path).ok_or("bad tar path")?;
            let files = get_string_array(&mut env, &files).ok_or("bad file list")?;
            let paths: Vec<PathBuf> = files.iter().map(PathBuf::from).collect();
            tar_create(Path::new(&tar_path), &paths)
        })();
        bool_result(res)
    }

    #[no_mangle]
    pub extern "system" fn Java_com_machiav3lli_backup_SolinaNative_nativeTarExtract(
        mut env: JNIEnv,
        _class: JClass,
        tar_path: JString,
        dest_dir: JString,
    ) -> jboolean {
        let res = (|| -> Result<(), String> {
            let tar_path = get_string(&mut env, &tar_path).ok_or("bad tar path")?;
            let dest_dir = get_string(&mut env, &dest_dir).ok_or("bad dest dir")?;
            tar_extract(Path::new(&tar_path), Path::new(&dest_dir))
        })();
        bool_result(res)
    }

    #[no_mangle]
    pub extern "system" fn Java_com_machiav3lli_backup_SolinaNative_nativeCopyFileWithHash(
        mut env: JNIEnv,
        _class: JClass,
        src: JString,
        dst: JString,
    ) -> jstring {
        match (|| -> Option<String> {
            let src = get_string(&mut env, &src)?;
            let dst = get_string(&mut env, &dst)?;
            copy_file_with_hash(Path::new(&src), Path::new(&dst)).ok()
        })() {
            Some(hash) => jstr(&mut env, &hash),
            None => std::ptr::null_mut(),
        }
    }

    #[no_mangle]
    pub extern "system" fn Java_com_machiav3lli_backup_SolinaNative_nativeVerifyManifest(
        mut env: JNIEnv,
        _class: JClass,
        manifest_json: JString,
    ) -> jboolean {
        match get_string(&mut env, &manifest_json).and_then(|j| verify_manifest(&j).ok()) {
            Some(true) => 1,
            _ => 0,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    fn tmp_dir(tag: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!("solina_core_test_{tag}"));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        dir
    }

    fn write_file(dir: &Path, name: &str, content: &[u8]) -> PathBuf {
        let path = dir.join(name);
        let mut f = File::create(&path).unwrap();
        f.write_all(content).unwrap();
        path
    }

    #[test]
    fn sha256_known_vectors() {
        assert_eq!(
            sha256_bytes(b""),
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        );
        assert_eq!(
            sha256_bytes(b"abc"),
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        );
    }

    #[test]
    fn sha256_and_blake3_file() {
        let dir = tmp_dir("hash");
        let path = write_file(&dir, "a.txt", b"hello solina");
        assert_eq!(sha256_file(&path).unwrap(), sha256_bytes(b"hello solina"));
        assert_eq!(blake3_file(&path).unwrap().len(), 64);
        assert!(sha256_file(&dir.join("missing")).is_err());
    }

    #[test]
    fn copy_with_hash_round_trip() {
        let dir = tmp_dir("copy");
        let src = write_file(&dir, "src.bin", b"copy me please");
        let dst = dir.join("dst.bin");
        let hash = copy_file_with_hash(&src, &dst).unwrap();
        assert_eq!(hash, sha256_bytes(b"copy me please"));
        assert_eq!(std::fs::read(&dst).unwrap(), b"copy me please");
    }

    #[test]
    fn aes_round_trip_and_wrong_key() {
        let dir = tmp_dir("aes");
        let plain = write_file(&dir, "plain.txt", b"secret backup bytes");
        let enc = dir.join("enc.bin");
        let dec = dir.join("dec.txt");
        let key = "00".repeat(32);
        aes_encrypt_file(&plain, &enc, &key).unwrap();
        assert_ne!(std::fs::read(&enc).unwrap(), b"secret backup bytes");
        aes_decrypt_file(&enc, &dec, &key).unwrap();
        assert_eq!(std::fs::read(&dec).unwrap(), b"secret backup bytes");
        assert!(aes_decrypt_file(&enc, &dec, &"ff".repeat(32)).is_err());
    }

    #[test]
    fn zip_round_trip() {
        let dir = tmp_dir("zip");
        let a = write_file(&dir, "a.txt", b"aaa");
        let b = write_file(&dir, "b.txt", b"bbb");
        let zip_path = dir.join("out.zip");
        zip_create(&zip_path, &[a, b]).unwrap();
        let out = dir.join("unzipped");
        zip_extract(&zip_path, &out).unwrap();
        assert_eq!(std::fs::read(out.join("a.txt")).unwrap(), b"aaa");
        assert_eq!(std::fs::read(out.join("b.txt")).unwrap(), b"bbb");
    }

    #[test]
    fn tar_round_trip() {
        let dir = tmp_dir("tar");
        let a = write_file(&dir, "a.txt", b"aaa");
        let b = write_file(&dir, "b.txt", b"bbb");
        let tar_path = dir.join("out.tar.gz");
        tar_create(&tar_path, &[a, b]).unwrap();
        let out = dir.join("untarred");
        tar_extract(&tar_path, &out).unwrap();
        assert_eq!(std::fs::read(out.join("a.txt")).unwrap(), b"aaa");
        assert_eq!(std::fs::read(out.join("b.txt")).unwrap(), b"bbb");
    }

    #[test]
    fn aes_chunked_round_trip_multichunk() {
        let dir = tmp_dir("aes_chunked");
        // 2.5 MiB of deterministic pseudo-random data => more than 2 chunks.
        let mut plain = Vec::with_capacity(2_621_440);
        let mut x: u32 = 0x12345678;
        for _ in 0..2_621_440 {
            x = x.wrapping_mul(1664525).wrapping_add(1013904223);
            plain.push((x >> 24) as u8);
        }
        let plain_path = write_file(&dir, "big.bin", &plain);
        let enc = dir.join("big.enc");
        let dec = dir.join("big.dec");
        let key = "ab".repeat(32);
        aes_encrypt_file(&plain_path, &enc, &key).unwrap();
        assert_eq!(&std::fs::read(&enc).unwrap()[..5], &b"SLIN1"[..]);
        aes_decrypt_file(&enc, &dec, &key).unwrap();
        assert_eq!(std::fs::read(&dec).unwrap(), plain);
        assert!(aes_decrypt_file(&enc, &dec, &"cd".repeat(32)).is_err());
    }

    #[test]
    fn short_chunk_header_preserves_previous_output() {
        let dir = tmp_dir("short_chunk");
        let enc = write_file(&dir, "short.enc", b"SLIN1abc");
        let dst = write_file(&dir, "out", b"old");
        assert!(aes_decrypt_file(&enc, &dst, &"00".repeat(32)).is_err());
        assert_eq!(std::fs::read(dst).unwrap(), b"old");
    }

    #[test]
    fn persian_tar_round_trip() {
        let dir = tmp_dir("persian_tar");
        let name = format!("{}.jpg", "ب".repeat(60));
        let source = write_file(&dir, &name, b"photo");
        let archive = dir.join("photos.tar.gz");
        tar_create(&archive, &[source]).unwrap();
        let out = dir.join("out");
        tar_extract(&archive, &out).unwrap();
        assert_eq!(std::fs::read(out.join(name)).unwrap(), b"photo");
    }

    #[test]
    fn aes_legacy_format_still_decrypts() {
        use aes_gcm::aead::Aead;
        let dir = tmp_dir("aes_legacy");
        let plain_path = write_file(&dir, "p.txt", b"legacy secret");
        let key = "00".repeat(32);
        let cipher = Aes256Gcm::new_from_slice(&[0u8; 32]).unwrap();
        let nonce_bytes = [7u8; 12];
        let ct = cipher.encrypt(Nonce::from_slice(&nonce_bytes), &b"legacy secret"[..]).unwrap();
        let mut legacy = nonce_bytes.to_vec();
        legacy.extend_from_slice(&ct);
        let legacy_path = dir.join("legacy.enc");
        std::fs::write(&legacy_path, &legacy).unwrap();
        let dec = dir.join("legacy.dec");
        aes_decrypt_file(&legacy_path, &dec, &key).unwrap();
        assert_eq!(std::fs::read(&dec).unwrap(), std::fs::read(&plain_path).unwrap());
    }

    #[test]
    fn manifest_verify() {
        let dir = tmp_dir("manifest");
        let a = write_file(&dir, "a.txt", b"aaa");
        let hash = sha256_file(&a).unwrap();
        let ok = serde_json::json!({
            "baseDir": dir.to_string_lossy(),
            "files": [{ "path": "a.txt", "sha256": hash }]
        })
        .to_string();
        assert!(verify_manifest(&ok).unwrap());
        let tampered = serde_json::json!({
            "baseDir": dir.to_string_lossy(),
            "files": [{ "path": "a.txt", "sha256": "00".repeat(32) }]
        })
        .to_string();
        assert!(!verify_manifest(&tampered).unwrap());
        let missing = serde_json::json!({
            "baseDir": dir.to_string_lossy(),
            "files": [{ "path": "nope.txt", "sha256": hash }]
        })
        .to_string();
        assert!(!verify_manifest(&missing).unwrap());
    }
}
