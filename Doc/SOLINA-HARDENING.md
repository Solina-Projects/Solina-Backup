# Solina Hardening — شاخهٔ solina-hardening

این شاخه ۸ فاز اصلاح را اعمال می‌کند:

1. **رمزنگاری**: PBKDF2 از 2020 به 310,000 تکرار؛ مسیر legacy برای بکاپ‌های قدیمی Neo حفظ شده.
2. **Rust**: AES-256-GCM جریانی chunked (قالب SLIN1: هر چانک ۱MiB با nonce مشتق‌شده از شمارنده) — رفع OOM روی ویدیوهای چند گیگابایتی؛ فایل‌های قدیمی تک‌قطعه‌ای هم رمزگشایی می‌شوند؛ fallback کاتلین بایت‌به‌بایت هم‌گام است.
3. **مدیا**: کپی و SHA-256 در یک گذر (DigestInputStream)، dedup محتوامحور (`name__hash12.ext`)، حذف بازخوانی verify.
4. **خروجی‌های خانه**: رمزنگاری درجا (PBKDF2 + AES-GCM) برای مخاطبین و اسنپ‌شات وقتی گذرواژه تنظیم باشد؛ `decryptExportFile` برای بازخوانی.
5. **مخاطبین**: موتور import vCard با batch insert و دکمهٔ Restore در برگهٔ Contacts؛ خروجی با یک کوئری batch (حذف N+1).
6. **زمان‌بندی**: `SolinaHomeWorker` روزانه (نیازمند باتری سالم)؛ verify به‌صورت on-demand (`verifyLatestMediaManifest`).
7. **CI/امنیت**: بیلد arm64-v8a + x86_64؛ `CommandReceiver` دیگر exported نیست.
8. **کلید**: `KeyWrapper` برای بسته‌بندی کلید با Android Keystore (کلید قابل‌حمل می‌ماند، نسخهٔ روی دیسک بی‌فایده بدون دستگاه).

## باقی‌مانده برای نسخهٔ بعد
- مهاجرت JSON دستی به kotlinx.serialization.
- ریستور اسنپ‌شات سیستم (اعمال تنظیمات) با consent UI.
- ادغام موتور Rust در مسیر بکاپ اپ‌ها (TarUtils) از طریق JNI استریمینگ.