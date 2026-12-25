# تطبيق فيديوهاتك (Vidyohatek)

تطبيق أندرويد متكامل لإدارة الفيديوهات، التحميل المتقدم، المونتاج متعدد المسارات بـ **Media3 + OpenGL ES**، هندسة الصوت، الذكاء البصري المحلي **ML Kit**، الأمان والخزنة الخاصة، وأدوات التصوير باللغة العربية الكاملة (`RTL`)، مبني بـ **Kotlin** و**Jetpack Compose** و**Material Design 3** بمعمارية **Clean Architecture + MVVM** (اكتملت جميع المراحل **14/14**).

## طريقة رفع المشروع إلى GitHub وبناء ملف الـ APK تلقائياً

1. أنشئ مستودعاً جديداً (Repository) على حسابك في **GitHub** وارفع ملفات المشروع مع `.github/workflows/build-apk.yml`.
2. عند `git push` أو التشغيل اليدوي، ينفّذ **GitHub Actions**:
   - تجهيز مفتاح التوقيع الثابت `debug.keystore` وفق الاستراتيجية الحتمية أدناه.
   - تشغيل اختبارات الوحدات وRobolectric (`:app:testDebugUnitTest`) وفحص Android Lint (`:app:lintDebug`).
   - رفع `versionCode` تلقائياً (`100 + GITHUB_RUN_NUMBER`).
   - بناء وتوقيع `app-debug.apk` بمعرّف ثابت (`com.aistudio.vidyohatek.kmqxrz`) والتحقق منه عبر `apksigner` ورفعه ضمن **Artifacts**.

## مكان تنزيل ملف الـ APK من GitHub

افتح تبويب **Actions** ← اختر أحدث تشغيل ناجح (`Build Vidyohatek APK`) ← نزّل `vidyohatek-v1.0.xxx-apk` من قسم **Artifacts**.

## آلية التوقيع الثابت والتحديث المباشر

- **الهوية:** `applicationId = "com.aistudio.vidyohatek.kmqxrz"` و`namespace = "com.example"`.
- **إعداد التوقيع:** يبقى `signingConfigs.debugConfig` مرتبطاً بـ `${rootDir}/debug.keystore` (`android` / `androiddebugkey`) مع الإبقاء على `signingConfigs.release` دون حذف.

### الترتيب الحتمي لاختيار `debug.keystore` في CI

1. **سر المستودع `secrets.DEBUG_KEYSTORE_BASE64`**: إزالة المسافات عبر `tr -d '[:space:]'` ثم `base64 -d`.
2. **ملف `debug.keystore.base64` في جذر المستودع** إن وُجد وكان غير فارغ.
3. **استعادة `.ci-cache/debug.keystore`** عبر `actions/cache/restore@v5` بمفتاح `vidyohatek-debug-keystore-v1`.
4. **التوليد مرة واحدة عند الغياب** (`keytool -genkeypair`؛ `PKCS12`، `RSA 2048`، `10000` يوم، `CN=Android Debug,O=Android,C=US`) مع الحفظ عبر `actions/cache/save@v5` عند `save_cache == 'true'`.

بعد تجهيز المفتاح يُنفَّذ فحص صارم مستقل (`keytool -list >/dev/null`) ثم طباعة البصمة العامة فقط (`Alias name:` و`SHA256:`).

### تجديد الكاش وقيوده

- جدولة `cron: '0 3 */5 * *'` ومهمة مستقلة `keep-keystore-cache` (`if: github.event_name == 'schedule'`) تنفّذ `actions/cache/restore@v5` فقط، مع حراسة مهمة البناء بـ `if: github.event_name != 'schedule'`.
- قد يوقف GitHub الجداول الزمنية بعد **60 يوماً** من عدم النشاط، كما قد يُحذف الكاش عند امتلاء حصة **10 GB**.
- ضبط `DEBUG_KEYSTORE_BASE64` في **GitHub Secrets** هو الضمان الدائم لاحقاً. لا تضع أبداً قيماً سرية أو Base64 خام في المستودع أو التوثيق.
- عند اختلاف توقيع نسخة قديمة مثبّتة، احذفها **مرة واحدة فقط بعد النسخ الاحتياطي**.

### خريطة البنية والصيانة

| المسار | الدور |
| --- | --- |
| `gradle/libs.versions.toml` | إدارة مركزية موحّدة لإصدارات المكتبات والإضافات (`AGP`، `Kotlin`، `KSP`، `Media3`، `Room`). |
| `app/src/main/java/com/example/di/` | حقن الاعتماديات اليدوي (`AppContainer.kt` و`GatewayContainer.kt`). |
| `app/src/main/java/com/example/core/` | الثيم، المكونات المشتركة، التنقل، وأدوات الحماية (`CoroutineGuards` و`MemoryAndStorageGuards`). |
| `app/src/main/java/com/example/data/` | قواعد بيانات `Room`، المحركات المحلية، الشبكة/التحميل، والمستودعات (`repository/`). |
| `app/src/main/java/com/example/feature/` | شاشات الميزات مع `ViewModel` وحالة `UiState` مستقلة لكل ميزة. |
| `app/src/main/java/com/example/service/` و`worker/` | الخدمات الخلفية (`MediaSessionService`، مسجل الشاشة، `Wi-Fi`) ومهام `WorkManager`. |
| `.github/workflows/build-apk.yml` | الاختبارات، `Lint`، البناء، وتوقيع `APK` الثابت مع جدولة تجديد الكاش. |

### التوثيق

- القواعد الدائمة للمشروع: `AGENTS.md`.
- سجل التغييرات: `CHANGELOG.md`.
