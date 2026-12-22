package com.personalai.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.personalai.app.data.db.AppDatabase
import com.personalai.app.data.db.RecordingEntity
import com.personalai.app.data.db.RecordingStatus
import com.personalai.app.journal.Insights
import com.personalai.app.journal.TodoDraft
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Opens the real app, with its real database, to catch crashes that tests of single classes miss. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppSmokeTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<PersonalAiApplication>()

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
        }

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            waitFor("Office and errands")
            scenario.capture("journal")
            openTab(R.string.tab_notes)
            waitFor("The client liked the design")
            scenario.capture("notes")
            openTab(R.string.tab_tasks)
            waitFor("Call Rahul")
            waitFor("Buy medicines")
            scenario.capture("tasks")
            openTab(R.string.tab_chat)
            compose.waitForIdle()
            scenario.capture("chat")
            openTab(R.string.tab_journal)
            waitFor("Office and errands")
            compose.onNodeWithText("Office and errands").performClick()
            waitFor("I had a good client meeting.")
            waitFor("Call Rahul")
            scenario.capture("recording")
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
        database.close()
    }

    private fun openTab(label: Int) = compose.onNodeWithText(app.getString(label)).performClick()

    private fun waitFor(text: String) =
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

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
