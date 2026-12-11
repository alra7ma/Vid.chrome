# سجل تقدم بناء تطبيق فيديوهاتك (14 مرحلة)

## المراحل المكتملة
- [x] **المرحلة (1/14): النواة، الهوية البصرية، قاعدة البيانات، المعرض الذكي، مكتشف التكرار، التخزين وفاحص العتاد**
  - الهوية البصرية الفخمة بالوضعين الداكن والفاتح، دعم كامل لاتجاه `RTL`، عزل الأرقام والرموز التقنية `LTR`، تضمين خطوط `Cairo` و`Tajawal` و`JetBrains Mono` في `res/font`، أيقونة تطبيق مخصصة، و4 اختصارات سريعة (`shortcuts.xml`).
  - قاعدة بيانات **Room** تضم الجداول: المشاريع والمسودات (`project_drafts`)، القوالب الشخصية (`personal_templates`)، وصفات الأتمتة (`automation_recipes`)، سجل التنزيلات (`download_history`)، متابعة القوائم (`playlist_watches`)، سكريبتات ومشاهد الملقن (`prompter_scripts`, `prompter_scenes`)، الإشارات المرجعية (`video_bookmarks`)، الوسوم والمفضلة (`video_tags`)، عناصر الخزنة (`vault_items`)، سجل المهام (`task_logs`)، وذاكرة البصمات (`video_hash_cache`).
  - تخزين الإعدادات عبر **Jetpack DataStore**، وإدارة أذونات الوسائط الحديثة لـ Android 13-15 (`READ_MEDIA_VIDEO`, `READ_MEDIA_VISUAL_USER_SELECTED`) مع منتقي النظام ومجلد الحفظ عبر `SAF`.
  - شاشة **الاستوديو** الرئيسية و**المعرض الذكي** مع البحث والفلترة المتقدمة والألبومات التلقائية الذكية (`4K`, `1080p`, `60fps`, طولي/عرضي، ملفات ضخمة، المفضلة) وهيكل التنقل `Navigation Compose` لجميع المراحل.
  - **مكتشف الفيديوهات المكررة الذكي** بـ `SHA-256` و**البصمة البصرية 64-bit Perceptual dHash** على 4 إطارات موزعة، مع **فاحص الملفات الضخمة**، **لوحة إحصائيات البيانات والتخزين**، و**فاحص قدرات الترميز بالعتاد** عبر `MediaCodecList`.
  - إعداد **GitHub Actions** (`.github/workflows/build-apk.yml`) و`README.md` مع تثبيت `applicationId` والتوقيع والرفع التلقائي لـ `versionCode`.

- [x] **المرحلة (2/14): المشغل الاحترافي (Media3 ExoPlayer)، النقل اللاسلكي Wi-Fi وQR، البث DLNA، ومركز المهام ووصفات الأتمتة**
  - **المشغل الاحترافي (Media3 ExoPlayer)**:
    - إيماءات السحب للسطوع والصوت، الضغط المزدوج لتقديم/تأخير 10 ثوانٍ، التكبير باللمس (Pinch-to-Zoom)، قفل اللمس وقفل الأطفال (فك قفل بالضغط المطول)، تدوير/قلب العرض مؤقتاً، وأوضاع نسبة العرض الفورية (`Fit` / `Fill` / `Zoom` / `16:9`).
    - معاينة مصغرة للقطة أثناء السحب على شريط الزمن، وقص لحظي (`MP4` لآخر 15 ثانية أو نطاق `A-B` عبر `Media3 Transformer`) والتقاط صور متحركة `GIF89a`.
    - إضاءة محيطية ديناميكية (`Ambient Mode`) عبر `Palette API`، تعديل الألوان ووضع راحة العين الليلي، تكرار `A-B`، سرعة التشغيل، تخطي الصمت لحظياً، تعزيز الحوارات الليلية، وحفظ استئناف المشاهدة في Room (`playback_progress`, `ab_loop_bookmarks`).
    - قائمة تشغيل ذكية متواصلة، وضع الصوت فقط لتوفير البطارية، التشغيل بالخلفية عبر `MediaSessionService` مع مؤقت النوم، النافذة العائمة (`Picture-in-Picture`) بأزرار `RemoteAction` مخصصة، تبديل المسارات الصوتية، ومضخم وموازن صوت (`LoudnessEnhancer` و`Equalizer`).
    - الترجمة المزدوجة (`.srt` / `.vtt`)، قائمة نصية تفاعلية مع التظليل والبحث وتعديل التزامن، وضع المذاكرة (`0.8x`) وتصدير مقاطع المراجعة، قطّارة الألوان (`#RRGGBB`)، ومستخرج لوحة الألوان السائدة.
  - **بوابة النقل اللاسلكي Wi-Fi + QR وطابور التنزيل عن بُعد**: خادم HTTP محلي مدمج + رمز `QR` + صفحة ويب لتنزيل الفيديوهات والمشاريع، رفع الملفات من الكمبيوتر، وإرسال روابط التحميل عن بُعد إلى طابور التنزيل (`WifiShareService` Foreground `dataSync`).
  - **البث اللاسلكي للتلفاز الذكي (DLNA / UPnP)**: اكتشاف الشاشات عبر `SSDP` وتوجيه بث الفيديوهات المحلية عبر `AVTransport` SOAP.
  - **مركز المهام الموحد ووصفات الأتمتة السريعة (Pipelines)**: متابعة حية للمهام الجارية، سجل المهام في Room، وبناء وتشغيل سلاسل الأتمتة بضغطة واحدة.

- [x] **المرحلة (3/14): منظومة التحميل الفائقة ومتصفح اقتناص الوسائط**
  - **محركات التحميل الخلفية (`youtubedl-android` + `OkHttp` + `WorkManager`)**: جدولة التحميلات في الخلفية مع إشعار تقدم حي (`ForegroundInfo DATA_SYNC`) وزر إلغاء فوري، فك الروابط المختصرة تلقائياً، والاستئناف بالـ `Byte-Range` للروابط المباشرة مع التحقق من تكامل الحجم (`Content-Length` / `Content-Range`).
  - **أوضاع التحميل والبث المتقدمة**: خيار التحميل الجاهز للمونتاج السريع (`Editor-Ready Mode: H.264 + AAC MP4`)، الدمج المحلي لمسارات DASH المنفصلة عبر `MediaMuxer` بدون إعادة ترميز، تنزيل ودمج بث `HLS/M3U8` مع فك تشفير `AES-128` عبر `Cipher`، أداة تسجيل وحفظ البث المباشر (`Live HLS/RTSP Recorder`)، ومنع تكرار التنزيل الموجود مسبقاً.
  - **متصفح اقتناص الوسائط المدمج (`WebSnifferScreen`)**: `WebView` مزود بمانع الإعلانات والنوافذ المنبثقة (`AdBlockFilter` + `onCreateWindow`) وراصد الشبكة وDOM لاقتناص روابط `MP4/M3U8/MPD` والصوت مع تمرير `Cookies` و`Referer`.
  - **واجهة التنزيلات الكاملة ومتابعة القوائم**: لصق الروابط، سجل الروابط المنسوخة، استيراد دفعة روابط من `.txt`، استقبال الروابط عبر Android `Share Sheet` (`ACTION_SEND`)، معاينة الوصف واستخراج الروابط المذكورة فيه، تحميل الصوت فقط (`M4A/MP3/Opus`)، تحميل مقطع زمني (`Clip Range`)، استخراج وتقسيم الفصول (`Chapters`)، تحميل كل لغات الترجمة وتحويل `VTT → SRT` نظيف، تحميل القوائم بالترقيم الذكي (`01 - Title`)، المراقب الدوري للقوائم والقنوات على Wi-Fi (`PlaylistMonitorWorker`)، وضبط الشبكة (`Wi-Fi Only`, `Max Concurrent 1-4`, `Speed Limit`, `Cloudflare DoH`, `HTTP/SOCKS5 Proxy`, `User-Agent/Referer`) وقوالب التسمية وتنظيم المجلدات.

- [x] **المرحلة (4/14): نواة المحرر متعدد المسارات (AndroidX Media3 + MediaMuxer)**
  - **الخط الزمني الاحترافي متعدد المسارات (`MultiTrackTimelinePanel`)**: تكبير وتصغير بالإصبعين (Pinch-to-Zoom)، عرض مصغرات الإطارات (`Filmstrip Thumbnails`) لكل مقطع، شبكة إيقاع مغناطيسية (`Beat-Locked Timeline Grid` قابلة لضبط BPM)، وأداة القص التلقائي بالإيقاع أو الزمن المتكرر.
  - **أدوات التحرير والحفظ والمرونة**: التبديل بين الوضع المغناطيسي (`Ripple Edit` مع إزاحة تلقائية لطبقات الصوت `A1` والملصقات `V2`) والوضع الثابت (`Overwrite`)، نسخ ولصق خصائص المقطع (`Copy/Paste Attributes`)، سجل التراجع والإعادة (`Undo / Redo`)، شبكات الأمان والتكوين (`Rule of Thirds`, `Golden Ratio`, `Reels Safe Zones`)، الحفظ التلقائي للمشاريع في Room (`project_drafts`)، القوالب الشخصية (`personal_templates`)، وتصدير/استيراد حزمة المشروع المحمولة (`.vhproj.json`).
  - **البروكسي السلس والمقاطع المركبة**: توليد نسخة معاينة خفيفة `720p` (`Smart 4K Proxy Editing`) لتحرير سلس مع التصدير بالجودة الأصلية 4K، ودعم المقاطع المركبة (`Compound Clips`: دمج وفك).
  - **الذكاء البصري والتنظيف التلقائي (`VideoAnalyzerEngine`)**: كاشف تغير المشاهد والإطارات السوداء/المتجمدة مع القص التلقائي والتقسيم عند المشاهد، وقص الأشرطة السوداء تلقائياً من الفيديوهات القديمة (`Auto Letterbox/Pillarbox Cropper`).
  - **عمليات القص والدمج والسرعة والحركة (`Media3VideoEditorEngine` + `ReverseBoomerangProcessor`)**: القص الدقيق (`Trim`)، التقسيم (`Split`)، حذف الأجزاء الوسطى، تجميد اللقطة (`Freeze Frame`)، القص السريع الفوري بدون إعادة ترميز (`Lossless Fast Trim` عبر `MediaExtractor` + `MediaMuxer`)، دمج عدة مقاطع فيديو وطبقات صوتية، عكس الفيديو (`Reverse`) ووضع `Boomerang`، السرعة الثابتة (`0.25x .. 8x`) وسلاسة الإطارات البطيئة (`Frame Blending Slow-Mo`)، تدرج السرعة المتغير (`Speed Ramping`)، التدوير والقلب (`Rotate/Flip`)، تثبيت الاهتزاز البرمجي (`Software EIS Motion Smoothing`)، نسب العرض الفورية (`16:9`, `9:16`, `1:1`, `4:5`, `2.35:1`)، حركات الكاميرا (`Ken Burns`, `Pan`, `Jump Punch-In`)، معدلات الإطارات (`24/30/60 FPS`)، تحويل `HDR → SDR` بـ OpenGL، ومُقدّر التصدير الذكي (`RenderEstimator`).

- [x] **المرحلة (5/14): مختبر الألوان، الخلفيات المتحركة، ومؤثرات OpenGL ES Shaders الكاملة**
  - **محرك النقاط المفتاحية والانتقالات (`KeyframeEngine` + `GlslShaderCatalog` + `Media3GlEffects`)**: تحريك `POS_X` و`POS_Y` و`SCALE` و`ROTATION` و`OPACITY` بمنحنيات نعومة الحركة (`Linear`, `Ease-In-Out`, `Bounce`, `Spring`)، و7 انتقالات سينمائية بين المقاطع (`Cross-Dissolve`, `Fade`, `Wipe`, `Radial Reveal`, `Slide`, `Zoom`, `Diagonal`).
  - **طبقات PIP، الكروما المتقدمة، المنظور، الأقنعة، وأوضاع المزج (`PipOverlayGlEffect` + `PerspectiveMath`)**: مسار `V2-PIP` على الخط الزمني، إزالة الكروما الخضراء/الزرقاء مع `Spill Suppression` وتنعيم الحواف، التشويه المنظوري بـ 4 زوايا (`4-Corner Keystone Warp` بمصفوفة `3x3 Inverse Homography` قابلة للسحب على الشاشة)، 5 أقنعة هندسية (`Circle`, `Rounded Rect`, `Star`, `Soft Gradient`, `Diagonal Split` مع تنعيم وعكس)، و5 أوضاع مزج (`Normal`, `Screen`, `Multiply`, `Overlay`, `Add`).
  - **مختبر الألوان الاحترافي ومراقب الإشارة (`EditorColorLabSheet` + `ColorMatchEngine` + `CubeLutParser` + `VideoScopesEngine`)**: مطابقة ألوان صورة مرجعية إحصائياً (`Reinhard Color Match`)، مصحّح توازن الأبيض بالقطّارة (`White Balance Eyedropper`)، العزل اللوني الانتقائي (`Color Splash`)، التلوين الثنائي (`Duotone`)، استيراد وتطبيق ملفات `.cube 3D LUTs` + 4 LUTs مدمجة عبر نسيج 2D Atlas ثلاثي الخطية في OpenGL ES، عجلات التصحيح الثلاثية (`Shadows / Midtones / Highlights`)، مقارنة `قبل/بعد` بشريط سحب مباشر، لوحة `RGB Histogram` و`Luma Waveform` عبر `Canvas`، وتحذير البث الآمن `Broadcast Safe Zebra`.
  - **الخلفيات المتحركة المولدة بالـ GPU و23 فلتر Shader**: 6 مولدات GLSL متصلة بالخط الزمني والتصدير (`Animated Gradient`, `Neon Waves`, `Floating Particles`, `Retro Grid`, `Color Nebula`, و**العد التنازلي السينمائي الكلاسيكي 3-2-1**)، بالإضافة إلى 23 فلتر عدسة وحركة وفن وتشويه في OpenGL ES (`Glitch`, `RGB Split`, `Camera Shake`, `Zoom Blur`, `Spin Blur`, `Motion Trails`, `Pixelate`, `Retro VHS`, `Bloom`, `Beat Zoom Pulse` متزامن مع `BPM`, `Atmospheric Dehaze`, `Tilt-Shift`, `Fisheye Correction`, `Low-Light Gamma Lift`, `De-Flicker`, `Water Mirror`, `Kaleidoscope`, `Sketch`, `Comic`, `ASCII Matrix Retro`, `Thermal Vision`, `Night Vision`, `Film Grain & Dust`).

- [x] **المرحلة (6/14): الذكاء البصري المحلي، الطبقات، المزامنة، والترجمة**
  - **الذكاء البصري وحماية الخصوصية المحلي (`MlKitVisionEngine` + `Stage6ClipVisionGlEffect`)**:
    - التغبيش التلقائي للوجوه عبر **ML Kit Face Detection** مع تتبع المعرّفات وعرض صور مصغرة مقصوصة لكل وجه للسماح باستثناء وجوه محددة من التغبيش، بالإضافة إلى **تغبيش منطقة يدوي متحرك (`ManualBlurZone`)** ومربعات متتبعة.
    - تتبع الأجسام المتحركة عبر **ML Kit Object Detection & Tracking** بلمسة على المعاينة لربط تغبيش أو سهم أو نص فوق أي جسم متحرك طوال المقطع.
  - **إعادة التأطير الذكي وكاشف الابتسامة**:
    - إعادة التأطير الذكي المتتبع للوجه (`Smart Face-Centered Auto Reframe 16:9 → 9:16`) بحركة أفقية ناعمة `EASE_IN_OUT` في المعاينة والتصدير.
    - كاشف أفضل لقطة مبتسمة وعينين مفتوحتين للمصغرات (`Best Smiling Frame Picker`) مع إمكانية إدراج اللقطة كإطار مجمّد مباشرة.
  - **النصوص العربية، الفيديو داخل النص، القوالب والفصول (`Stage6OverlayRenderer` + `STAGE6_COMPOSITOR_FRAGMENT_SHADER`)**:
    - نصوص عربية بالخطوط المدمجة (`Cairo`, `Tajawal`, `JetBrains Mono`) مع حدود وظل وتوهج وحركات ظهور (`الآلة الكاتبة`, `التلاشي`, `الانزلاق`, `النص المنحني`) وقناع **الفيديو المتحرك داخل حروف النص (`Text Matte / Video-Inside-Text`)**.
    - 7 قوالب رسومية متحركة: شاشة بداية، شاشة نهاية، أشرطة تعريفية (`Lower Thirds`)، منبثق متابعة واشتراك، عدّاد إحصائيات، بطاقة اقتباس، و**رمز QR ديناميكي** عبر `ZXing`.
    - شريط تقدم الفصول داخل الفيديو (`In-Video Chapter Progress Bar`) وعرض عناوين المقاطع.
  - **الرسم، المسارات، الختم الزمني وحماية الحقوق**:
    - رسم مسارات وأشكال متجهة (`PathMeasure`) والرسم الحر مباشرة بالإصبع على المعاينة، وختم الوقت والتاريخ المحروق (`HH:MM:SS:FF` / تاريخ)، وعلامة مائية ثابتة أو **متحركة مرتدة لمكافحة القرصنة (`BOUNCING_ANTI_PIRACY`)**.
  - **المزامنة الصوتية ومحرر الترجمة المتكامل (`AudioSyncEngine` + `Stage6SubtitleEngine`)**:
    - مزامنة الكاميرات المتعددة والمايك الخارجي عبر استخراج غلاف `PCM 10ms RMS` ومطابقة **Normalized Pearson Cross-Correlation**.
    - محرر ترجمة مرئي متكامل: استيراد وتصدير `.srt`، الحرق على الفيديو، التقسيم الذكي للأسطر الطويلة، إصلاح تداخل الأوقات، نمط **الكاريوكي المضيء كلمة بكلمة**، الإملاء الصوتي العربي عبر `SpeechRecognizer` مع إذن `RECORD_AUDIO`، ومنسّق فصول يوتيوب (`00:00 Title`).

- [x] **المرحلة (7/14): هندسة الصوت الكاملة والإنتاج الإبداعي**
  - **الاستخراج والتحويل والوسوم (`AudioCodecAndTagEngine`)**:
    - استخراج الصوت من الفيديو وتحويله بين الصيغ (`M4A/AAC`, `WAV PCM 16-bit`, `FLAC` بكاتب `fLaC` نقي بدون فقد، و`MP3`/`OGG` عبر `FFmpeg` مع بديل `MediaCodec` التلقائي الآمن) مع اختيار معدل البت (`96..320 kbps`) وتردد العينات (`22050/44100/48000 Hz`).
    - محرر علامات `ID3v2.3` و`Vorbis Comment` وغلاف الألبوم (`APIC` / FLAC `PICTURE` عبر منتقي الصور `PickVisualMedia`), وحفظ مقاطع نغمات الرنين (حتى 30 ثانية في `Ringtones/Vidyohatek` بعلامة `IS_RINGTONE = 1`).
    - قاطع ودامج صوتيات مستقل مع محلل طيف حي 32 نطاقاً (`32-Band Logarithmic FFT Spectrum`) ورسم بياني لطاقة الصوت والموجة.
  - **التنظيف والترميم الطيفي ومعالجات الستيريو والسرعة (`AudioDspProcessor` + `AudioFftAndAnalysisEngine`)**:
    - تداخل صوتي ناعم متساوي القدرة (`Auto Audio Crossfade 200ms`), وحذف الصمت التلقائي (`Jump-Cut PCM`), ومخفّض الضوضاء الطيفي (`STFT Spectral Subtraction`), ومرشح طنين الكهرباء `50Hz/60Hz` (`IIR Biquad Notch`), و`De-Esser (5-8kHz)`, و`De-Click/De-Pop`.
    - معالجة الستيريو `Mid-Side` (كاريوكي عزل الصوت مع حفظ الباس `<140Hz` وتعزيز الصوت البشري بالمنتصف)، وإصلاح الصوت الأحادي (`Dual-Mono Fix`)، وتغيير السرعة بثبات طبقة الصوت (`WSOLA Time-Stretching`)، ومغيّر طبقة الصوت المستقل (`Pitch Shifter ±12 st`).
  - **الماسترينج والفضاء الصوتي والحماية (`ITU-R BS.1770-4`)**:
    - سلسلة `Podcast Mastering 1-Tap` الجاهزة، ضاغط ديناميكي ومحدد قمة (`Compressor + Brickwall Limiter`)، كاشف التشويه (`0 dBFS Clipping Detector`)، تطبيع الشدة القياسي `K-Weighted LUFS` (`يوتيوب -14`, `تيك توك -12`, `بودكاست -16`)، خفض الخلفية التلقائي (`Auto Audio Ducking`), تلاشي `Fade In/Out`, معادل 5 نطاقات `Biquad EQ`, 7 فضاءات صوتية (بما فيها `الراديو القديم 300-3400Hz`), `Vocal Doubler`, وصوت محيطي `8D Spatial Auto-Panner`.
  - **الإنتاج الإبداعي والتسجيل والدبلجة وAudiogram (`StudioRecorderAndTtsEngine` + `AudioSynthesizerEngine` + `AudiogramVideoGenerator`)**:
    - مسجل صوت استوديو مستقل (`AudioRecord`) بمقياس `dBFS` حي وطيف 32 نطاقاً ووضع تسجيل نقي مباشر مع طلب صلاحية `RECORD_AUDIO` وقت التشغيل، وأداة الدبلجة الصوتية المتزامنة مع الفيديو (`ExoPlayer` + `Auto-Ducking`).
    - تمديد الحلقات الصوتية بسلاسة (`Seamless Loop Extender`)، صانع الفواصل الإذاعية (`Radio Bumper Mixer`), مولدات إجرائية (`مطر طبيعي`, `ضوضاء بيضاء`, `ضوضاء بنية`, `ميترونوم BPM`, `خلفية Lo-Fi`), 10 مؤثرات صوتية مدمجة (`SFX Pads`), القارئ الآلي العربي (`TextToSpeech ar-SA → WAV`), ومولّد فيديو **Audiogram Pro MP4** (`MediaCodec` H.264 Canvas + AAC `MediaMuxer`).

- [x] **المرحلة (8/14): صناعة المحتوى الآلية، الضغط الذكي، والتغليف السريع**
  - **صناعة المحتوى الآلية ومزامنة الإيقاع (`CanvasVideoCreationEngine` + `BeatSyncAndHighlightEngine`)**:
    - صانع الفيديو من الصور (`Slideshow`) مع إعادة الترتيب والمدة المخصصة والتسميات و5 انتقالات (`Ken Burns`, `Crossfade`, `Slide`, `Zoom Pulse`, `Wipe`) وقوالب ريلز جاهزة، مع **كاشف قمم الإيقاع (`BeatSyncDetector`)** عبر تحليل تدفق الطاقة الصوتية `20ms PCM RMS` ومزامنة مدة الشرائح مع `BPM`.
    - شبكة تجميع الصور المتحركة (`Photo Collage Video Grid`: تقسيم ثنائي، ثلاثي، رباعي `2x2`، وسداسي `3x2`).
    - صانع الملخص التلقائي من مجلد كامل عبر `SAF DocumentFile` (`AutoFolderHighlightPlanner`) مع تخطيط اللقطات تلقائياً وتصديرها عبر `Media3 Transformer`.
  - **استوديو Time-Lapse وStop-Motion والنص لريلز والبرومو والمؤقتات (`TimeLapseStopMotionTab`)**:
    - استوديو التصوير الفاصل وإيقاف الحركة عبر **CameraX** (`PreviewView` + `ImageCapture`) مع طلب صلاحية `CAMERA` وقت التشغيل، طبقة البصلة الشفافة (`Onion Skin`) للقطة السابقة، مؤقت التقاط آلي، ودعم استيراد الصور والتجميع بسرعة `6..60 FPS`.
    - محوّل النصوص والمقالات إلى ريلز آلي (`Text-to-Video Reels Generator`) مع تقسيم ذكي للبطاقات العربية وتعليق صوتي اختياري عبر `ArabicTtsSynthesizer`.
    - صانع الملخص التشويقي السريع (`Fast Promo Maker`) ومولّد أشرطة التقدم والعدادات التنازلية (`3-2-1`, `10s`, `Linear Bar`, `Circular Ring` مع دعم كروما خضراء/زرقاء أو خلفية داكنة).
  - **الضاغط الذكي والتغليف السريع وLossless MediaMuxer (`SmartCompressorEngine` + `LosslessVideoToolsEngine` + `Stage8BatchWorker`)**:
    - ضاغط فيديو بالعتاد (`H.264 AVC` و`HEVC / H.265` لتوفير ~50% من الحجم) مع ضبط الدقة ومعدل الإطارات، قوالب المنصات (`واتساب`, `إنستغرام`, `تيك توك`, `يوتيوب`, `تيليجرام`), وميزة **الحجم المستهدف بالميجابايت (`10MB / 25MB / 100MB / مخصص`)** مع معاينة فورية متوقعة للحجم قبل التنفيذ (`CompressionEstimator`).
    - التصدير متعدد المقاسات دفعة واحدة (`16:9 + 9:16 + 1:1`), وختم المقدمة والخاتمة جماعياً (`Batch Intro/Outro Stamping`).
    - مقسم الفيديو الاحترافي لـ 6 أوضاع بدون إعادة ترميز (`حالات 30ث`, `ستوري 60ث`, `مدة ثابتة`, `N أجزاء متساوية`, `حسب أقصى حجم MB`, `حسب طوابع الفصول`).
    - أدوات `Lossless MediaMuxer`: تغيير الحاوية (`MP4/MOV/MKV`), استبدال الصوت الفوري بدون إعادة ترميز الفيديو، تصحيح التدوير (`0°/90°/180°/270°`), ومُعيد ترتيب ذرة `moov` النقي **`Mp4FastStartRelocator`** (`MP4 Fast-Start` مع تحديث `stco`/`co64`)، مع جدولة مستمرة بالخلفية عبر **WorkManager (`Stage8BatchWorker`)**.

---

## خطة المراحل القادمة (9 - 14)
- [ ] **المرحلة (9/14):** المُلقّن الاحترافي (Teleprompter) للسكريبتات والمشاهد
- [ ] **المرحلة (10/14):** القوالب الشخصية وإدارة المشاريع المتقدمة
- [ ] **المرحلة (11/14):** خزنة الفيديو المشفرة
- [ ] **المرحلة (12/14):** الأتمتة الذكية ومراقبة المجلدات
- [ ] **المرحلة (13/14):** تحويل GIF المتقدم وأدوات المطورين والنسخ الاحتياطي
- [ ] **المرحلة (14/14):** الصقل النهائي واختبارات الأداء والإطلاق
