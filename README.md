# تطبيق فيديوهاتك (Vidyohatek)

تطبيق أندرويد متكامل بمستوى تجاري احترافي لإدارة الفيديوهات، التحميل المتقدم، المونتاج متعدد المسارات بـ **Media3 + OpenGL ES**، هندسة الصوت، الذكاء البصري المحلي **ML Kit**، الأمان والخزنة الخاصة، وأدوات التصوير باللغة العربية الكاملة (`RTL`)، مبني بـ **Kotlin** و**Jetpack Compose** و**Material Design 3** بمعمارية **Clean Architecture + MVVM** (اكتملت جميع المراحل **14/14**).

---

## طريقة رفع المشروع إلى GitHub وبناء ملف الـ APK تلقائياً

1. أنشئ مستودعاً جديداً (Repository) على حسابك في **GitHub**.
2. ارفع جميع ملفات المشروع (تأكد من وجود مجلد `.github/workflows/build-apk.yml` وملف `debug.keystore.base64` في الجذر).
3. بمجرد الرفع (`git push`)، سيبدأ **GitHub Actions** تلقائياً في:
   - تشغيل جميع اختبارات الوحدات وRobolectric (`:app:testDebugUnitTest`).
   - فحص الكود عبر **Android Lint** (`:app:lintDebug`).
   - رفع رقم النسخة (`versionCode`) تلقائياً في كل بناء (`100 + GITHUB_RUN_NUMBER`).
   - توقيع التطبيق بمفتاح ثابت (`Consistent Signing`) ومعرّف حزمة ثابت (`com.aistudio.vidyohatek.kmqxrz`) لضمان التحديث فوق النسخة القديمة بدون حذفها.
   - بناء ملف APK جاهز للتثبيت ورفعه في قسم **Artifacts**.

## مكان تنزيل ملف الـ APK من GitHub

1. افتح مستودعك على GitHub ثم اضغط على تبويب **Actions** من الأعلى.
2. اختر أحدث عملية بناء مكتملة بعلامة صح خضراء (مثل `Build Vidyohatek APK`).
3. انزل إلى قسم **Artifacts** في أسفل الصفحة.
4. اضغط على `vidyohatek-v1.0.xxx-apk` لتنزيل ملف الـ ZIP وبداخله ملف الـ APK القابل للتثبيت على الهاتف مباشرة.

## تثبيت التحديثات فوق النسخة القديمة بدون حذفها

تم ضبط المشروع ليدعم التحديث المباشر فوق أي نسخة سابقة دون طلب إزالة النسخة القديمة:
- **معرّف ثابت:** `applicationId = "com.aistudio.vidyohatek.kmqxrz"` (لا يتغير بين المراحل).
- **رقم نسخة متزايد تلقائياً:** يزداد `versionCode` مع كل تشغيل على GitHub Actions (`100 + GITHUB_RUN_NUMBER`).
- **توقيع رقمي ثابت:** يعتمد البناء تلقائياً على `debug.keystore.base64` المرفق في المستودع لضمان تطابق التوقيع في كل بناء.

### (اختياري) استخدام مفتاح Release الخاص بك عبر GitHub Secrets
إذا أردت إصدار نسخ `Release` بمفتاح رفع دائم خاص بك:
1. أنشئ مفتاحاً مرة واحدة بالأمر:
   ```bash
   keytool -genkey -v -keystore my-upload-key.jks -keyalg RSA -keysize 2048 -validity 10000 -alias upload
   base64 -w 0 my-upload-key.jks
   ```
2. من إعدادات المستودع في GitHub: **Settings → Secrets and variables → Actions → New repository secret**، وأضف:
   - `KEYSTORE_BASE64`: ناتج أمر `base64`.
   - `STORE_PASSWORD`: كلمة مرور المخزن.
   - `KEY_PASSWORD`: كلمة مرور المفتاح.
