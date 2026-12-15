package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.ProjectDraftEntity
import com.example.data.local.db.VidyohatekDatabase
import com.example.data.local.media.HardwareCodecInspector
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    private lateinit var context: Context
    private lateinit var database: VidyohatekDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, VidyohatekDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun app_name_is_arabic_vidyohatek() {
        val appName = context.getString(R.string.app_name)
        assertEquals("فيديوهاتك", appName)
    }

    @Test
    fun room_database_inserts_and_observes_project_draft() = runBlocking {
        val dao = database.projectDraftDao()
        dao.insert(
            ProjectDraftEntity(
                title = "إعلان منتج جديد",
                sourceUri = "content://media/external/video/media/42",
                aspectRatio = "9:16"
            )
        )
        val items = dao.observeAll().first()
        assertEquals(1, items.size)
        assertEquals("إعلان منتج جديد", items.first().title)
    }

    @Test
    fun hardware_codec_inspector_runs_without_crashing() = runBlocking {
        val inspector = HardwareCodecInspector()
        val codecs = inspector.inspectDeviceVideoCodecs()
        assertTrue(codecs.size >= 0)
    }
}
