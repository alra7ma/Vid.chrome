package com.example

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.AutomationRecipeEntity
import com.example.data.local.db.PersonalTemplateEntity
import com.example.data.local.db.ProjectDraftEntity
import com.example.data.local.db.PrompterSceneEntity
import com.example.data.local.db.PrompterScriptEntity
import com.example.data.local.db.VideoBookmarkEntity
import com.example.data.local.db.VideoTagEntity
import com.example.data.local.db.VidyohatekDatabase
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.local.media.HardwareCodecInspector
import com.example.data.local.stage11.AesZipShareEngine
import com.example.data.model.DevicePowerThermalState
import com.example.data.model.ExportGuardLevel
import com.example.data.local.stage11.PrivateVaultEngine
import com.example.data.local.stage11.SmartCleanerAndBackupEngine
import com.example.data.local.stage11.ThermalAndBatteryGuard
import com.example.service.FloatingToolboxService
import com.example.core.ui.VidyohatekRoadmapStages
import com.example.core.theme.AppThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import androidx.core.content.FileProvider
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage11SecurityBackupTest {

    @Before
    fun resetFileProviderCache() {
        runCatching {
            val field = FileProvider::class.java.getDeclaredField("sCache")
            field.isAccessible = true
            val cache = field.get(null) as? MutableMap<*, *>
            cache?.clear()
        }
    }


    @Test
    fun privateVault_encryptDecryptRoundtrip_noMediaIsolation_andPinPbkdf2() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, VidyohatekDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val engine = PrivateVaultEngine(context, db.vaultItemDao())

            // 1. Verify .nomedia isolation exists inside private_vault
            assertTrue(engine.hasNoMediaProtection())
            assertTrue(File(engine.getVaultDir(), ".nomedia").exists())

            // 2. Encrypt & decrypt roundtrip
            val sampleBytes = ByteArray(150_000) { idx -> ((idx * 37) and 0xFF).toByte() }
            val plainSrc = File(context.cacheDir, "vault_sample_input.mp4").apply {
                writeBytes(sampleBytes)
            }
            val imported = engine.importFileToVault(plainSrc, "secret_clip.mp4").getOrThrow()
            assertEquals("secret_clip.mp4", imported.displayName)
            assertEquals(sampleBytes.size.toLong(), imported.sizeBytes)

            val encFile = File(engine.getVaultDir(), imported.encryptedFileName)
            assertTrue(encFile.exists())
            assertFalse("Encrypted vault file must differ from plaintext", encFile.readBytes().contentEquals(sampleBytes))

            val decryptedFile = engine.decryptToTempPlaybackFile(imported).getOrThrow()
            assertArrayEquals(sampleBytes, decryptedFile.readBytes())
            assertTrue(File(engine.getTempPlaybackDir(), ".nomedia").exists())

            // Wipe temp cache & permanent delete
            assertTrue(engine.wipeTempPlaybackCache() >= 1)
            engine.deleteVaultItemPermanently(imported).getOrThrow()
            assertFalse(encFile.exists())
            assertTrue(db.vaultItemDao().observeAll().first().isEmpty())

            // 3. PBKDF2 PIN hash & verification
            val hashed = engine.hashPin("4927")
            assertTrue(engine.verifyPin("4927", hashed.saltBase64, hashed.hashBase64))
            assertFalse(engine.verifyPin("0000", hashed.saltBase64, hashed.hashBase64))
            plainSrc.delete()
        } finally {
            db.close()
        }
    }

    @Test
    fun aesZipShareEngine_createsValidAes256PasswordProtectedZip() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, VidyohatekDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val vaultEngine = PrivateVaultEngine(context, db.vaultItemDao())
            val zipEngine = AesZipShareEngine(context, vaultEngine)

            val rawData = "VIDYOHATEK_SENSITIVE_VIDEO_STREAM_DATA_12345".repeat(200).toByteArray()
            val sampleFile = File(context.cacheDir, "sensitive_clip.mp4").apply { writeBytes(rawData) }

            val out = zipEngine.createPasswordProtectedZipFromFiles(
                files = listOf(sampleFile),
                password = "MyStrongPass#11",
                archiveBaseName = "test_aes_archive",
                alsoSaveToDownloads = false
            ).getOrThrow()

            assertTrue(out.zipFile.exists())
            assertTrue(out.zipSizeBytes > 0L)

            val wrongExtractDir = File(context.cacheDir, "zip_wrong_out_${System.currentTimeMillis()}")
            val wrongAttempt = zipEngine.verifyAndExtractEncryptedZip(out.zipFile, "WrongPass", wrongExtractDir)
            assertTrue("Wrong password must fail extraction", wrongAttempt.isFailure)

            val rightExtractDir = File(context.cacheDir, "zip_right_out_${System.currentTimeMillis()}")
            val extracted = zipEngine.verifyAndExtractEncryptedZip(out.zipFile, "MyStrongPass#11", rightExtractDir).getOrThrow()
            assertEquals(1, extracted.size)
            assertArrayEquals(rawData, extracted.first().readBytes())

            sampleFile.delete()
            out.zipFile.delete()
            wrongExtractDir.deleteRecursively()
            rightExtractDir.deleteRecursively()
        } finally {
            db.close()
        }
    }

    @Test
    fun thermalAndBatteryGuard_evaluatesChargingOnlyAndThermalThresholds() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val guard = ThermalAndBatteryGuard(context)

        val coolUnplugged = DevicePowerThermalState(
            batteryPercent = 72,
            isCharging = false,
            batteryTempCelsius = 31.0f,
            thermalStatusCode = 0,
            isHeavyThermalThrottle = false,
            isLowBattery = false
        )
        val normalDecision = guard.evaluateExportSafety(
            thermalSafeGuardEnabled = true,
            chargingOnlyMode = false,
            isHeavyTask = true,
            snapshot = coolUnplugged
        )
        assertTrue(normalDecision.allowed)
        assertEquals(ExportGuardLevel.OK, normalDecision.level)

        val chargingBlocked = guard.evaluateExportSafety(
            thermalSafeGuardEnabled = true,
            chargingOnlyMode = true,
            isHeavyTask = true,
            snapshot = coolUnplugged
        )
        assertFalse(chargingBlocked.allowed)
        assertEquals(ExportGuardLevel.BLOCKED, chargingBlocked.level)

        val hotDevice = coolUnplugged.copy(batteryTempCelsius = 44.5f, thermalStatusCode = 3, isHeavyThermalThrottle = true)
        val thermalBlocked = guard.evaluateExportSafety(
            thermalSafeGuardEnabled = true,
            chargingOnlyMode = false,
            isHeavyTask = true,
            snapshot = hotDevice
        )
        assertFalse(thermalBlocked.allowed)
        assertEquals(ExportGuardLevel.BLOCKED, thermalBlocked.level)

        val warmDevice = coolUnplugged.copy(batteryTempCelsius = 40.5f)
        val warnDecision = guard.evaluateExportSafety(
            thermalSafeGuardEnabled = true,
            chargingOnlyMode = false,
            isHeavyTask = true,
            snapshot = warmDevice
        )
        assertTrue(warnDecision.allowed)
        assertEquals(ExportGuardLevel.WARNING, warnDecision.level)
    }

    @Test
    fun smartCleanerAndBackupEngine_cleansCacheSafely_exportsDiagnostics_andRoundtripsBackupZip() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, VidyohatekDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val settingsStore = SettingsDataStore(context)
            val vaultEngine = PrivateVaultEngine(context, db.vaultItemDao())
            val thermalGuard = ThermalAndBatteryGuard(context)
            val engine = SmartCleanerAndBackupEngine(
                context = context,
                database = db,
                settingsDataStore = settingsStore,
                codecInspector = HardwareCodecInspector(),
                thermalGuard = thermalGuard,
                vaultEngine = vaultEngine
            )

            // Populate dummy cache & vault files
            val generalCacheFile = File(context.cacheDir, "temp_preview.tmp").apply { writeBytes(ByteArray(4096)) }
            val proxyDir = File(context.cacheDir, "proxy_videos").apply { mkdirs() }
            val proxyFile = File(proxyDir, "proxy_720p.mp4").apply { writeBytes(ByteArray(8192)) }
            val protectedVaultFile = File(vaultEngine.getVaultDir(), "vault_keep.vhv").apply { writeBytes(ByteArray(2048)) }

            val before = engine.scanStorageBreakdown()
            assertTrue(before.generalCacheBytes >= 4096L)
            assertTrue(before.proxyVideosBytes >= 8192L)
            assertTrue(before.protectedVaultBytes >= 2048L)

            val freed = engine.cleanSelectedCaches(
                clearGeneralCache = true,
                clearProxyCache = true,
                clearStagingCache = false
            )
            assertTrue(freed >= 12_288L)
            assertFalse(generalCacheFile.exists())
            assertFalse(proxyFile.exists())
            assertTrue("Cleaner must NEVER delete vault files", protectedVaultFile.exists())

            // Seed Room + Settings for full backup export/import
            settingsStore.setThemeMode(AppThemeMode.LIGHT)
            settingsStore.updateStage11Preferences(defaultExportCodec = "HEVC", defaultExportResolution = "4K", defaultExportFps = 60)
            db.projectDraftDao().insert(ProjectDraftEntity(title = "مشروع تجريبي", sourceUri = "content://media/1", aspectRatio = "9:16"))
            db.personalTemplateDao().insert(PersonalTemplateEntity(name = "قالب ريلز", category = "سريع", targetCodec = "HEVC"))
            db.automationRecipeDao().insert(AutomationRecipeEntity(name = "ضغط تلقائي", triggerType = "MANUAL"))
            val sid = db.prompterDao().insertScript(PrompterScriptEntity(title = "مقدمة الحلقة"))
            db.prompterDao().insertScene(PrompterSceneEntity(scriptId = sid, orderIndex = 0, heading = "مشهد 1", bodyText = "أهلاً بكم"))
            db.videoBookmarkDao().insert(VideoBookmarkEntity(videoUri = "content://media/1", videoTitle = "فيديو", positionMs = 5000L, label = "نقطة"))
            db.videoTagDao().upsert(VideoTagEntity(videoUri = "content://media/1", tagName = "مونتاج", isFavorite = true))

            val diag = engine.generateDiagnosticReport(alsoSaveToDownloads = false).getOrThrow()
            assertTrue(diag.file.exists())
            assertTrue(diag.previewText.contains("Vidyohatek Diagnostic Report"))

            val backupOut = engine.exportFullBackupZip(destinationUri = null).getOrThrow()
            assertTrue(backupOut.zipFile.exists())
            assertTrue(backupOut.itemsCount >= 6)

            // Wipe DB tables and alter settings, then restore from backup ZIP
            db.projectDraftDao().getAllOnce().forEach { db.projectDraftDao().deleteById(it.id) }
            db.personalTemplateDao().getAllOnce().forEach { db.personalTemplateDao().deleteById(it.id) }
            db.automationRecipeDao().getAllOnce().forEach { db.automationRecipeDao().deleteById(it.id) }
            db.prompterDao().getScriptsOnce().forEach { db.prompterDao().deleteScriptById(it.id) }
            settingsStore.setThemeMode(AppThemeMode.DARK)

            val restored = engine.importFullBackupZipFile(backupOut.zipFile)
            assertEquals(1, restored.projectsRestored)
            assertEquals(1, restored.templatesRestored)
            assertEquals(1, restored.recipesRestored)
            assertEquals(1, restored.scriptsRestored)
            assertEquals(2, restored.bookmarksAndTagsRestored)

            val restoredSettings = settingsStore.settingsFlow.first()
            assertEquals(AppThemeMode.LIGHT, restoredSettings.themeMode)
            assertEquals("HEVC", restoredSettings.defaultExportCodec)
            assertEquals("4K", restoredSettings.defaultExportResolution)
            assertEquals(60, restoredSettings.defaultExportFps)
        } finally {
            db.close()
        }
    }

    @Test
    fun manifestAndRoadmap_stage11RegisteredAndCompleted() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager

        val svcInfo = pm.getServiceInfo(
            ComponentName(context, FloatingToolboxService::class.java),
            PackageManager.GET_META_DATA
        )
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE, svcInfo.foregroundServiceType)

        val pkgInfo = pm.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS or PackageManager.GET_PROVIDERS)
        val perms = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertTrue(perms.contains(android.Manifest.permission.SYSTEM_ALERT_WINDOW))
        assertTrue(perms.contains(android.Manifest.permission.FOREGROUND_SERVICE_SPECIAL_USE))

        val providers = pkgInfo.providers?.map { it.authority }.orEmpty()
        assertTrue(providers.any { it.endsWith(".fileprovider") })

        val stage11 = VidyohatekRoadmapStages.first { it.stageNumber == 11 }
        assertTrue(stage11.isCompleted)
    }
}
