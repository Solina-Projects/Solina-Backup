# سولینا بکاپ

**بکاپ اندروید برای برنامه‌ها، عکس‌ها، مخاطبین، پیام‌ها و تنظیمات سیستم — با موتور اصلی Rust.**

سولینا بکاپ بر پایهٔ [Neo Backup](https://github.com/NeoApplications/Neo-Backup)
(نسخهٔ 8.4.0-1، اثر آنتونیوس حازم و مشارکت‌کنندگان) ساخته شده؛ با نام سولینا،
صفحهٔ خانهٔ جدید به سبک Swift و موتور Rust (`rust/solina-core`) برای هش،
رمزنگاری و آرشیو. پروژهٔ اصلی، لایسنس و انتساب آن دست‌نخورده باقی مانده است.

> **وضعیت:** فقط بیلد آزمایشی. از CI هیچ GitHub Release منتشر نمی‌شود؛ APK
> آزمایشی از آرتیفکت‌های ورک‌فلوی `Android CI` گرفته می‌شود. برنامه با شناسهٔ
> `app.solina.backup` نصب می‌شود (بیلد دیباگ: `app.solina.backup.debug`).

## چه کار می‌کند

- **برنامه‌ها** — بکاپ و بازیابی تکی یا دسته‌ای برنامه‌ها و دیتای آن‌ها؛ بکاپ
  زمان‌بندی‌شده با لیست‌های دلخواه. برای دیتای برنامه‌ها روت لازم است.
- **صفحهٔ خانه** — خانه به سبک Swift: کارت وضعیت روت / بدون روت، بکاپ فوری
  (Quick Backup)، نوار پرشدن حافظه با انتخاب محل ذخیرهٔ بکاپ، و دسته‌بندی‌های
  بکاپ (برنامه‌ها، عکس و ویدیو، پیام‌ها، مخاطبین، سیستم) که هرکدام موتور واقعی
  دارند، نه نمایشی.
- **عکس و ویدیو** — کپی DCIM / Pictures / Movies در پوشهٔ `SolinaBackup-media`،
  نوشتن فایل manifest با SHA-256 هر فایل و بازبینی دوباره با هش‌گیری مجدد.
- **مخاطبین** — خروجی vCard (`.vcf`) در پوشهٔ `SolinaBackup`، همراه هش SHA-256
  و فایل کناری `.sha256`.
- **پیام‌ها** — پیامک / MMS و لاگ تماس از طریق پکیج‌های ویژهٔ Neo.
- **سیستم** — اسنپ‌شات تنظیمات (JSON) بدون نیاز به روت، به‌علاوهٔ پکیج‌های ویژهٔ
  Neo که روت می‌خواهند (وای‌فای، والپیپر، اکانت‌ها، بلوتوث).
- **رمزنگاری** — رمزنگاری اختیاری بکاپ با AES-256 (رمز در تنظیمات).

## موتور Rust

کرِیت `rust/solina-core` (با نام `solina_core`) مسیرهای داغ را به Rust پیاده
می‌کند و از طریق JNI در اختیار کاتلین می‌گذارد (`SolinaNative.kt`):

| تابع Rust | کاربرد |
|---|---|
| `sha256File` / `sha256Bytes` | هش یکپارچگی خروجی‌ها و manifestها |
| `blake3File` | هش فایل با BLAKE3 |
| `aesEncryptFile` / `aesDecryptFile` | رمزنگاری فایل با AES-256-GCM |
| `zipCreate` / `zipExtract` | آرشیو ZIP |
| `tarCreate` / `tarExtract` | آرشیو TAR.GZ |
| `copyFileWithHash` | کپی سریع با برگرداندن SHA-256 فایل کپی‌شده |
| `verifyManifest` | بازبینی manifest (وجود هش‌ها و فایل‌ها) |

**جایگزین کاتلین:** برای هر فراخوانی Rust یک پیاده‌سازی خالص JVM در
`SolinaFallback.kt` هست (MessageDigest، `javax.crypto`، `java.util.zip` و یک
خواننده/نویسندهٔ سادهٔ ustar) با فرمت بایت‌به‌بایت یکسان؛ پس اگر
`libsolina_core.so` نباشد، برنامه نه کرش می‌کند و نه بکاپ خراب می‌شود. تنها
استثنا BLAKE3 است که در JDK معادل ندارد — بدون کتابخانهٔ نیتیو،
`blake3File()` مقدار null برمی‌گرداند.

**چه چیزی در کاتلین ماند (و چرا):** رابط کاربری Jetpack Compose، APIهای
اندروید (دسترسی‌ها، SMS / Contacts / MediaStore، WorkManager، نوتیفیکیشن،
Room)، فراخوانی‌های روت / `su` و Shizuku، و کلاینت‌های شبکه/ابری — هیچ‌کدام
بدون از دست دادن فریم‌ورک اندروید به Rust منتقل نمی‌شوند.

### بیلد

CI کتابخانهٔ نیتیو را برای `arm64-v8a` با `cargo-ndk` در `src/main/jniLibs/`
می‌سازد و بعد Gradle را اجرا می‌کند. به‌صورت محلی:

```sh
cargo test --manifest-path rust/solina-core/Cargo.toml   # تست‌های یونیت Rust
export ANDROID_NDK_HOME=$ANDROID_HOME/ndk/27.2.12479018
cd rust/solina-core && cargo ndk -t arm64-v8a -o ../../src/main/jniLibs build --release
```

## سازگاری

فیلدهای نسخهٔ فرمت بکاپ (MAJOR/MINOR) عوض نشده‌اند، پس آرشیوهای ساخته‌شده با
Neo Backup قابل بازیابی‌اند. **اما:** شناسهٔ برنامه از
`com.machiav3lli.backup` به `app.solina.backup` تغییر کرده؛ پس سولینا بکاپ با
فایل‌های تازهٔ Room / DataStore شروع می‌کند — دیتا و زمان‌بندی‌های قدیمی Neo
Backup **منتقل نمی‌شوند**. بعد از نصب، زمان‌بندی‌ها را دوباره بسازید.

- minSdk 26، targetSdk 36، compileSdk 37، کاتلین 2.4.21
- نام برنامه: Solina Backup · رنگ اصلی: بنفش سولینا `#7C3AED`

## انتساب

سولینا بکاپ فورکی از **Neo Backup** (قبلاً OAndBackupX) و آن هم فورکی از
OAndBackup است؛ اثر [آنتونیوس حازم](https://github.com/machiav3lli) و
[مشارکت‌کنندگان](https://github.com/NeoApplications/Neo-Backup/graphs/contributors).
بالادست: https://github.com/NeoApplications/Neo-Backup

لایسنس: [GNU Affero General Public License v3](LICENSE.md). لایسنس بالادست،
هدرهای کپی‌رایت و انتساب‌ها دست‌نخورده‌اند؛ تغییرات سولینا عبارت‌اند از صفحهٔ
خانه، موتور Rust و ری‌برند.
