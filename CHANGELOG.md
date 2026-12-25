# سجل التغييرات

- **2026-12-24 — تحسين الصيانة وإزالة التحذيرات:** ترقية `EditedMediaItemSequence` إلى `Builder` في `5` ملفات، إزالة `!!` في `LocalWifiHttpServer.kt`، استبدال `Locale` و`inline` الزائد و`else` الزائد، حذف `android:extractNativeLibs` المتكرر من `AndroidManifest.xml`، وإضافة خريطة البنية والصيانة في `README.md`.
- **2026-12-24 — إصلاح خطأ `UnsafeOptInUsageError` في Lint:** إضافة `@OptIn(UnstableApi::class)` على `onGetSession` في `VidyohatekPlaybackService.kt`.
- **2026-12-24 — معالجة خطأ `HTTP 429` في CI:** إضافة مرآة Google الرسمية لـ Maven Central في `settings.gradle.kts`، وإعادة المحاولة التلقائية (3 محاولات) لمهمة `testDebugUnitTest`، وترقية إجراءات GitHub Actions إلى `v6` المتوافقة مع `Node.js 24`.
- **2026-12-24 — تدقيق وإصلاح هيكلي آمن:** توثيق القواعد في `AGENTS.md` وفصل `CHANGELOG.md` وتقليص `README.md`، إزالة `.kotlin/sessions` الفارغ، تقسيم `Stage12VideoColorFilesUnitTest.kt`، توحيد `sanitizeSafeFileName`، وتحصين دورة حياة `WebView` (`onRenderProcessGone` وتدمير غير متكرر وفحوصات البقاء حياً).
- **تحديث آلية التوقيع الثابت في CI:** اعتماد ترتيب حتمي من 4 مستويات لـ `debug.keystore` (`DEBUG_KEYSTORE_BASE64` ← `debug.keystore.base64` ← `actions/cache/restore@v5` ← التوليد مرة واحدة مع `actions/cache/save@v5`)، وإضافة مهمة الجدولة `keep-keystore-cache` كل 5 أيام، وفصل الفحص الصارم عن طباعة البصمة العامة، والتحقق من توقيع الـ APK بـ `apksigner` عند توفره.
- **إصلاح أخطاء التجميع بعد الاستيراد:** إضافة `.env.example` (مطلوب لإضافة Secrets Gradle Plugin)، واستكمال ألوان الواجهة في `Color.kt`، وإصلاح نطاق المتغير والاستيراد في شاشات `WebSniffer`.
