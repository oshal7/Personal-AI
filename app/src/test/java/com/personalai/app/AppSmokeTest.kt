package com.personalai.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.personalai.app.data.db.AppDatabase
import com.personalai.app.data.db.RecordingEntity
import com.personalai.app.data.db.RecordingStatus
import com.personalai.app.domain.model.ModelRegistry
import com.personalai.app.domain.model.ThemeMode
import com.personalai.app.journal.Insights
import com.personalai.app.journal.TodoDraft
import com.personalai.app.quick.QuickTalkActivity
import com.personalai.app.service.RecordingService
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Opens the real app, with its real database, to catch crashes that tests of single classes miss. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppSmokeTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<PersonalAiApplication>().apply {
        // Always set on a phone, where the chat model's libraries are; Robolectric leaves it empty.
        applicationInfo.nativeLibraryDir = "none"
    }

    @Test
    fun `every tab opens and a recording shows its results`() {
        runBlocking {
            val id = app.database.recordingDao().insert(
                RecordingEntity(
                    title = "Recording",
                    audioFileName = null,
                    createdAtMillis = System.currentTimeMillis(),
                    durationMillis = 95_000,
                    status = RecordingStatus.TRANSCRIBED,
                    transcript = "कल सुबह 10 बजे Rahul को call करना है about the contract.",
                )
            )
            app.recordingRepository.saveInsights(
                id,
                Insights(
                    title = "Office and errands",
                    summary = "I had a good client meeting.",
                    notes = listOf("The client liked the design"),
                    todos = listOf(TodoDraft("Call Rahul", "कल सुबह 10 बजे"), TodoDraft("Buy medicines")),
                ),
            )
            app.recordingRepository.saveRefined(id, "I will call Rahul about the contract tomorrow at 10.", 1)
            app.recordingRepository.setStatus(id, RecordingStatus.DONE)
            val overdue = System.currentTimeMillis() - 60_000
            app.taskRepository.addTask("Water the plants", 0, overdue)
            app.userPreferences.setSuggestions(listOf("Plan a vegetarian dinner for Neha", "Draft a message to Rahul about the contract"))
            for (model in listOf(ModelRegistry.default, ModelRegistry.defaultSpeech)) {
                app.modelRepository.localFile(model).apply { parentFile?.mkdirs(); writeText("model") }
            }
        }

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            waitFor("Office and errands")
            waitFor("Plan a vegetarian dinner")
            scenario.capture("home")
            openTab(R.string.tab_notes)
            waitFor("The client liked the design")
            scenario.capture("notes")
            openTab(R.string.tab_tasks)
            waitFor("Call Rahul")
            waitFor("Buy medicines")
            scenario.capture("tasks")
            app.modelRepository.delete(ModelRegistry.default)
            openTab(R.string.tab_ask)
            waitFor("Set up your offline assistant")
            scenario.capture("setup")
            openTab(R.string.tab_home)
            waitFor("Office and errands")
            compose.onNodeWithText("Office and errands").performClick()
            waitFor("I had a good client meeting.")
            waitFor("Call Rahul")
            waitFor("I will call Rahul about the contract tomorrow at 10.")
            scenario.capture("recording")
            compose.onNodeWithText(app.getString(R.string.transcript_original)).performScrollTo().performClick()
            waitFor("को call करना है")
        }
    }

    @Test
    fun `settings, languages and memories`() {
        runBlocking { app.memoryRepository.add("Has a sister, Neha, who is vegetarian") }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            compose.onNodeWithContentDescription(app.getString(R.string.settings_open)).performClick()
            waitFor(app.getString(R.string.settings_language_add))
            compose.onNodeWithText(app.getString(R.string.settings_language_add)).performClick()
            waitFor("ไทย")
            compose.onNodeWithText("Thai").performClick()
            waitFor("Remove Thai", inDescription = true)
            assertEquals(listOf("en", "hi", "th"), runBlocking { app.userPreferences.languages.first().map { it.code } })
            scenario.capture("settings")
            compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(app.getString(R.string.settings_theme_dark)))
            compose.onNodeWithText(app.getString(R.string.settings_theme_dark)).performClick()
            compose.waitUntil(5_000) { compose.onAllNodes(hasText(app.getString(R.string.settings_theme_dark)) and isSelected()).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(ThemeMode.DARK, runBlocking { app.userPreferences.themeMode.first() })
            scenario.capture("theme")
            compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(app.getString(R.string.settings_theme_system)))
            compose.onNodeWithText(app.getString(R.string.settings_theme_system)).performClick()
            compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(app.getString(R.string.memory_title)))
            compose.onNodeWithText(app.getString(R.string.memory_title)).performClick()
            waitFor("Has a sister, Neha")
            scenario.capture("memory")
        }
    }

    @Test
    fun `a photo shared from another app opens in a chat`() {
        // Any file will do: the chat only checks that the model is there before it opens.
        val model = app.modelRepository.localFile(ModelRegistry.default).apply { parentFile?.mkdirs(); writeText("model") }
        val photo = File(app.cacheDir, "photo.jpg").apply {
            outputStream().use { Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF6C63FF.toInt()) }.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        }
        val share = Intent(app, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("image/jpeg")
            .putExtra(Intent.EXTRA_STREAM, Uri.fromFile(photo)).putExtra(Intent.EXTRA_TEXT, "What colour is this?")
        ActivityScenario.launch<MainActivity>(share).use { scenario ->
            waitFor("What colour is this?")
            waitFor(app.getString(R.string.photo_needs_download))
            compose.waitUntil(5_000) { compose.onAllNodes(hasContentDescription(app.getString(R.string.photo))).fetchSemanticsNodes().isNotEmpty() }
            scenario.capture("photo")

            val density = app.resources.displayMetrics.density
            val keyboardTop = scenario.showSystemBars(keyboardDp = 300)
            compose.waitUntil(5_000) {
                compose.onNode(hasSetTextAction()).fetchSemanticsNode().boundsInWindow.bottom <= keyboardTop
            }
            assertTrue(compose.onNodeWithContentDescription(app.getString(R.string.chat_open_history)).fetchSemanticsNode().boundsInWindow.top >= 24 * density)
            scenario.capture("keyboard")
        }
        model.delete()
    }

    @Test
    fun `the recorder covers the app until it is minimised`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            app.recorder.started(1)
            repeat(48) { app.recorder.progress(12_000L + it * 100, (it % 12) / 12f) ; compose.waitForIdle() }
            waitFor(app.getString(R.string.recorder_listening))
            scenario.capture("recorder")
            compose.onNodeWithContentDescription(app.getString(R.string.recorder_minimize)).performClick()
            waitFor(app.getString(R.string.recording_in_progress))
            scenario.capture("recording-behind")
            app.recorder.finished()
        }
    }

    @Test
    fun `quick talk without microphone access asks for it and records nothing`() {
        ActivityScenario.launch(QuickTalkActivity::class.java).use {
            compose.waitForIdle()
            assertNull(app.recorder.active.value)
            assertNull(shadowOf(app).nextStartedService)
        }
    }

    @Test
    fun `quick talk starts recording by itself`() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        ActivityScenario.launch(QuickTalkActivity::class.java).use {
            assertEquals(RecordingService::class.java.name, shadowOf(app).nextStartedService.component?.className)
        }
    }

    @Test
    fun `an existing database upgrades and keeps its tasks`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.openOrCreateDatabase("personal_ai.db", Context.MODE_PRIVATE, null).use { old ->
            old.execSQL("CREATE TABLE chat_messages (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, role TEXT NOT NULL, content TEXT NOT NULL, timestampMillis INTEGER NOT NULL, sessionId INTEGER NOT NULL DEFAULT 0)")
            old.execSQL("CREATE TABLE chat_sessions (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, lastMessagePreview TEXT NOT NULL, createdAtMillis INTEGER NOT NULL, updatedAtMillis INTEGER NOT NULL, spaceId INTEGER)")
            old.execSQL("CREATE TABLE tasks (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, sourceSessionId INTEGER NOT NULL, isDone INTEGER NOT NULL, createdAtMillis INTEGER NOT NULL, reminderAtMillis INTEGER)")
            old.execSQL("CREATE TABLE spaces (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, skillFileName TEXT, skillContent TEXT NOT NULL, createdAtMillis INTEGER NOT NULL)")
            old.execSQL("INSERT INTO tasks (title, sourceSessionId, isDone, createdAtMillis) VALUES ('Old task', 1, 0, 5)")
            old.version = 4
        }
        val database = AppDatabase.create(context)
        assertEquals(listOf("Old task"), database.taskDao().observeAll().first().map { it.title })
        assertEquals(emptyList<Any>(), database.memoryDao().observeAll().first())
        assertNull(database.recordingDao().getById(1))
        database.close()
    }

    private fun openTab(label: Int) = compose.onNode(hasText(app.getString(label)) and isSelectable()).performClick()

    private fun waitFor(text: String, inDescription: Boolean = false) =
        compose.waitUntil(5_000) { compose.onAllNodes(if (inDescription) hasContentDescription(text) else hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    /** Pretends the phone has a status bar, navigation buttons and an open keyboard. Returns where the keyboard starts. */
    private fun ActivityScenario<MainActivity>.showSystemBars(keyboardDp: Int): Float {
        val density = app.resources.displayMetrics.density
        fun px(dp: Int) = (dp * density).toInt()
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, px(24), 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(48)))
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, px(keyboardDp)))
            .setVisible(WindowInsetsCompat.Type.ime(), true)
            .build()
        var height = 0
        onActivity {
            height = it.window.decorView.height
            it.window.decorView.dispatchApplyWindowInsets(insets.toWindowInsets())
        }
        return height - px(keyboardDp).toFloat()
    }

    /** Saves pictures of the screens when run with SCREENSHOT_DIR set. */
    private fun ActivityScenario<MainActivity>.capture(name: String) {
        val dir = System.getenv("SCREENSHOT_DIR") ?: return
        compose.waitForIdle()
        onActivity { activity ->
            val view = activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
