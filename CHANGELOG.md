# سجل التغييرات

- **2026-12-24 — تدقيق وإصلاح هيكلي آمن:** توثيق القواعد في `AGENTS.md` وفصل `CHANGELOG.md` وتقليص `README.md`، إزالة `.kotlin/sessions` الفارغ، تقسيم `Stage12VideoColorFilesUnitTest.kt`، توحيد `sanitizeSafeFileName`، وتحصين دورة حياة `WebView` (`onRenderProcessGone` وتدمير غير متكرر وفحوصات البقاء حياً).
- **تحديث آلية التوقيع الثابت في CI:** اعتماد ترتيب حتمي من 4 مستويات لـ `debug.keystore` (`DEBUG_KEYSTORE_BASE64` ← `debug.keystore.base64` ← `actions/cache/restore@v5` ← التوليد مرة واحدة مع `actions/cache/save@v5`)، وإضافة مهمة الجدولة `keep-keystore-cache` كل 5 أيام، وفصل الفحص الصارم عن طباعة البصمة العامة، والتحقق من توقيع الـ APK بـ `apksigner` عند توفره.
- **إصلاح أخطاء التجميع بعد الاستيراد:** إضافة `.env.example` (مطلوب لإضافة Secrets Gradle Plugin)، واستكمال ألوان الواجهة في `Color.kt`، وإصلاح نطاق المتغير والاستيراد في شاشات `WebSniffer`.
