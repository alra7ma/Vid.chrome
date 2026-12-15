package com.example

import android.content.Context
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.LayoutDirection
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.VidyohatekDatabase
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.local.media.DeviceVideoScanner
import com.example.data.local.media.DuplicateDetectorEngine
import com.example.data.local.media.HardwareCodecInspector
import com.example.data.local.media.MediaPermissionsManager
import com.example.data.local.media.StorageAnalyzer
import com.example.data.repository.MediaRepository
import com.example.data.repository.StudioRepository
import com.example.data.repository.SystemServiceGateway
import com.example.data.local.stage11.PrivateVaultEngine
import com.example.data.local.stage11.SmartCleanerAndBackupEngine
import com.example.data.local.stage11.ThermalAndBatteryGuard
import com.example.data.local.tasks.TaskCenterManager
import com.example.core.ui.VidyohatekRoadmapStages
import com.example.feature.gallery.GalleryScreen
import com.example.feature.gallery.GalleryViewModel
import com.example.feature.settings.SettingsScreen
import com.example.feature.settings.SettingsViewModel
import com.example.feature.studio.StudioScreen
import com.example.feature.studio.StudioViewModel
import com.example.feature.tools.ToolsHubScreen
import com.example.core.theme.VidyohatekTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage13MainScreensComposeUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: VidyohatekDatabase
    private lateinit var settingsStore: SettingsDataStore
    private lateinit var studioRepo: StudioRepository
    private lateinit var mediaRepo: MediaRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, VidyohatekDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settingsStore = SettingsDataStore(context)
        runBlocking {
            settingsStore.updateStage11Preferences(
                thermalSafeGuardEnabled = true,
                heavyExportChargingOnly = false
            )
        }
        val perms = MediaPermissionsManager(context)
        studioRepo = StudioRepository(
            projectDraftDao = db.projectDraftDao(),
            personalTemplateDao = db.personalTemplateDao(),
            automationRecipeDao = db.automationRecipeDao(),
            downloadHistoryDao = db.downloadHistoryDao(),
            playlistWatchDao = db.playlistWatchDao(),
            prompterDao = db.prompterDao(),
            vaultItemDao = db.vaultItemDao(),
            taskLogDao = db.taskLogDao(),
            settingsDataStore = settingsStore
        )
        mediaRepo = MediaRepository(
            context = context,
            permissionsManager = perms,
            videoScanner = DeviceVideoScanner(context, perms),
            duplicateEngine = DuplicateDetectorEngine(context, db.videoHashCacheDao()),
            storageAnalyzer = StorageAnalyzer(),
            codecInspector = HardwareCodecInspector(),
            videoTagDao = db.videoTagDao(),
            bookmarkDao = db.videoBookmarkDao(),
            taskLogDao = db.taskLogDao()
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun studioScreen_appliesRtlLayout_createsDraft_andTriggersToolNavigation() {
        val studioVm = StudioViewModel(studioRepo, mediaRepo)
        var openedEditor = false
        var openedCompressor = false
        var observedLayoutDirection: LayoutDirection? = null

        composeTestRule.setContent {
            VidyohatekTheme {
                observedLayoutDirection = LocalLayoutDirection.current
                val snackbar = remember { SnackbarHostState() }
                StudioScreen(
                    viewModel = studioVm,
                    snackbarHostState = snackbar,
                    onOpenGallery = {},
                    onPlayVideo = {},
                    onOpenLatestPlayer = {},
                    onOpenWifiShare = {},
                    onOpenDlnaCast = {},
                    onOpenTaskCenter = {},
                    onOpenDownloader = {},
                    onOpenWebSniffer = {},
                    onOpenDuplicates = {},
                    onOpenStorageDashboard = {},
                    onOpenLargeFiles = {},
                    onOpenCodecInspector = {},
                    onOpenEditor = { openedEditor = true },
                    onOpenCompressor = { openedCompressor = true }
                )
            }
        }
        composeTestRule.waitForIdle()

        assertEquals(LayoutDirection.Rtl, observedLayoutDirection)
        composeTestRule.onNodeWithTag("studio_screen_list").assertIsDisplayed()
        composeTestRule.onNodeWithText("استوديو فيديوهاتك • المرحلة \u2066${VidyohatekRoadmapStages.count { it.isCompleted }}\u2069").assertIsDisplayed()

        // Open quick draft dialog, enter Arabic title, and save into Room
        composeTestRule.onNodeWithTag("hero_new_draft_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("draft_title_input").performTextInput("مشروع تجريبي")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("confirm_create_draft_button")
            .assertIsEnabled()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            runBlocking { db.projectDraftDao().observeAll().first().any { it.title == "مشروع تجريبي" } }
        }

        // Scroll to tool cards and verify click callbacks
        composeTestRule.onNodeWithTag("studio_screen_list")
            .performScrollToNode(hasTestTag("studio_tool_editor"))
        composeTestRule.onNodeWithTag("studio_tool_editor").performClick()
        composeTestRule.waitForIdle()
        assertTrue(openedEditor)

        composeTestRule.onNodeWithTag("studio_screen_list")
            .performScrollToNode(hasTestTag("studio_tool_compressor"))
        composeTestRule.onNodeWithTag("studio_tool_compressor").performClick()
        composeTestRule.waitForIdle()
        assertTrue(openedCompressor)
    }

    @Test
    fun galleryScreen_supportsSearchFilterToggleSmartAlbums_andEmptyState() {
        val galleryVm = GalleryViewModel(mediaRepo, studioRepo)

        composeTestRule.setContent {
            VidyohatekTheme {
                val snackbar = remember { SnackbarHostState() }
                GalleryScreen(
                    viewModel = galleryVm,
                    snackbarHostState = snackbar,
                    onPlayVideo = {},
                    onCastVideo = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("gallery_search_input")
            .assertIsDisplayed()
            .performTextInput("رحلة")
        composeTestRule.waitForIdle()
        assertEquals("رحلة", galleryVm.uiState.value.filter.query)

        composeTestRule.onNodeWithTag("gallery_filter_toggle_button")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("فلاتر متقدمة").assertIsDisplayed()

        // Collapse filters and scroll grid so the empty-state card is visible in default viewport
        composeTestRule.onNodeWithTag("gallery_filter_toggle_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("smart_album_ULTRA_HD_4K").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("gallery_video_grid").performTouchInput {
            swipeUp()
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("لا توجد فيديوهات مفهرسة حالياً").assertIsDisplayed()
    }

    @Test
    fun toolsHubScreen_rendersToolCardsAndFiresCallbacks() {
        var editorClicked = false
        var downloaderClicked = false
        var vaultClicked = false

        composeTestRule.setContent {
            VidyohatekTheme {
                ToolsHubScreen(
                    onOpenEditor = { editorClicked = true },
                    onOpenVault = { vaultClicked = true },
                    onOpenPlayer = {},
                    onOpenWifiShare = {},
                    onOpenDlnaCast = {},
                    onOpenTaskCenter = {},
                    onOpenDownloader = { downloaderClicked = true },
                    onOpenWebSniffer = {},
                    onOpenDuplicates = {},
                    onOpenStorageDashboard = {},
                    onOpenLargeFiles = {},
                    onOpenCodecInspector = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("tools_hub_screen").assertIsDisplayed()

        composeTestRule.onNodeWithTag("tools_open_editor").performClick()
        composeTestRule.waitForIdle()
        assertTrue(editorClicked)

        composeTestRule.onNodeWithTag("tools_hub_screen")
            .performScrollToNode(hasTestTag("tools_open_vault"))
        composeTestRule.onNodeWithTag("tools_open_vault").performClick()
        composeTestRule.waitForIdle()
        assertTrue(vaultClicked)

        composeTestRule.onNodeWithTag("tools_hub_screen")
            .performScrollToNode(hasTestTag("tools_open_downloader"))
        composeTestRule.onNodeWithTag("tools_open_downloader").performClick()
        composeTestRule.waitForIdle()
        assertTrue(downloaderClicked)
    }

    @Test
    fun settingsScreen_togglesGuardsAndShowsPrimaryActionButtons() {
        val vaultEngine = PrivateVaultEngine(context, db.vaultItemDao())
        val thermalGuard = ThermalAndBatteryGuard(context)
        val cleanerEngine = SmartCleanerAndBackupEngine(
            context = context,
            database = db,
            settingsDataStore = settingsStore,
            codecInspector = HardwareCodecInspector(),
            thermalGuard = thermalGuard,
            vaultEngine = vaultEngine
        )
        val settingsVm = SettingsViewModel(
            systemServiceGateway = SystemServiceGateway(context),
            studioRepository = studioRepo,
            mediaRepository = mediaRepo,
            thermalGuard = thermalGuard,
            cleanerAndBackupEngine = cleanerEngine,
            taskCenterManager = TaskCenterManager(db.taskLogDao())
        )
        var vaultOpened = false

        composeTestRule.setContent {
            VidyohatekTheme {
                val snackbar = remember { SnackbarHostState() }
                SettingsScreen(
                    viewModel = settingsVm,
                    snackbarHostState = snackbar,
                    onOpenVault = { vaultOpened = true }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_open_vault_button")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        assertTrue(vaultOpened)

        composeTestRule.onNodeWithTag("settings_screen")
            .performScrollToNode(hasTestTag("settings_thermal_guard_switch"))
        composeTestRule.onNodeWithTag("settings_thermal_guard_switch")
            .assertIsOn()
            .performClick()

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            runCatching {
                composeTestRule.onNodeWithTag("settings_thermal_guard_switch").assertIsOff()
            }.isSuccess
        }

        composeTestRule.onNodeWithTag("settings_charging_only_switch")
            .assertIsOff()
            .performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            runCatching {
                composeTestRule.onNodeWithTag("settings_charging_only_switch").assertIsOn()
            }.isSuccess
        }

        composeTestRule.onNodeWithTag("settings_screen")
            .performScrollToNode(hasTestTag("settings_smart_clean_button"))
        composeTestRule.onNodeWithTag("settings_smart_clean_button")
            .assertIsDisplayed()
            .assertIsEnabled()

        composeTestRule.onNodeWithTag("settings_screen")
            .performScrollToNode(hasTestTag("settings_export_backup_button"))
        composeTestRule.onNodeWithTag("settings_export_backup_button")
            .assertIsDisplayed()
            .assertIsEnabled()

        composeTestRule.onNodeWithTag("settings_screen")
            .performScrollToNode(hasTestTag("settings_export_diagnostics_button"))
        composeTestRule.onNodeWithTag("settings_export_diagnostics_button")
            .assertIsDisplayed()
            .assertIsEnabled()
    }
}
