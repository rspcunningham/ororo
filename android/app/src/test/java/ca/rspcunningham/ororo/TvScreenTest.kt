package ca.rspcunningham.ororo

import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import android.graphics.Canvas
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-mdpi")
class TvScreenTest {
    @get:Rule val ui = createComposeRule()

    @Test fun signInStartsOnEmail() {
        lateinit var view: android.view.View
        ui.setContent { view = LocalView.current; MaterialTheme(colorScheme = darkColorScheme()) { Login {} } }
        ui.onNodeWithText("Email").assertIsDisplayed().assertIsFocused()
        ui.onNodeWithText("Sign in").assertIsDisplayed()
        capture("login", view)
    }

    @Test fun remoteNavigatesHomeAndSearch() {
        val model = TvModel(RuntimeEnvironment.getApplication())
        val catalog = Catalog(listOf(Title(5, "Example", "2026")), listOf(Title(6, "Cinema", "2024")))
        ui.setContent { MaterialTheme(colorScheme = darkColorScheme()) { Browse(model, catalog) } }
        ui.onNodeWithText("Home").assertIsFocused()
        ui.onNodeWithText("Home").performKeyInput { pressKey(Key.DirectionRight) }
        ui.onNodeWithText("Search").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        ui.onNodeWithText("Find a show or movie").assertIsFocused().performTextInput("cinema")
        ui.waitUntil(5000) { ui.onAllNodesWithText("Cinema").fetchSemanticsNodes().isNotEmpty() }
        ui.onAllNodesWithText("Cinema").onFirst().assertIsDisplayed()
    }

    @Test fun remoteOpensFilmFromMyList() {
        val model = TvModel(RuntimeEnvironment.getApplication())
        val film = Title(14, "Example film", "2026")
        val catalog = Catalog(emptyList(), listOf(film))
        model.saved = listOf(film.key)
        ui.setContent { MaterialTheme(colorScheme = darkColorScheme()) { Browse(model, catalog) } }
        ui.onNodeWithText("Home").performKeyInput { pressKey(Key.DirectionDown) }
        ui.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        ui.runOnIdle { org.junit.Assert.assertEquals(film, model.selection?.title) }
    }

    @Test fun downSelectsTheFirstSearchMatch() = selectFirstMatch(false)

    @Test fun immediateKeyboardSearchSelectsTheNewQuery() = selectFirstMatch(true)

    private fun selectFirstMatch(fromKeyboard: Boolean) {
        val model = TvModel(RuntimeEnvironment.getApplication())
        val first = Title(1, "Cinema")
        val catalog = Catalog(emptyList(), listOf(Title(2, "Cinema Two"), first, Title(3, "Cinema Three")))
        ui.setContent { MaterialTheme(colorScheme = darkColorScheme()) { Browse(model, catalog) } }
        ui.onNodeWithText("Home").performKeyInput { pressKey(Key.DirectionRight) }
        ui.onNodeWithText("Search").performKeyInput { pressKey(Key.DirectionCenter) }
        val field = ui.onNode(hasSetTextAction())
        if (fromKeyboard) {
            field.performTextInput("two")
            ui.waitUntil(5000) { ui.onAllNodesWithText("Cinema Two").fetchSemanticsNodes().isNotEmpty() }
            field.performTextReplacement("cinema")
            field.performImeAction()
        } else {
            field.performTextInput("cinema")
            ui.waitUntil(5000) { ui.onAllNodesWithText("Cinema").fetchSemanticsNodes().isNotEmpty() }
            field.performKeyInput { pressKey(Key.DirectionDown) }
        }
        val focused = hasText("Cinema") and isFocused()
        ui.waitUntil(5000) { ui.onAllNodes(focused).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(focused).performKeyInput { pressKey(Key.DirectionCenter) }
        ui.runOnIdle { org.junit.Assert.assertEquals(first, model.selection?.title) }
    }

    private fun capture(name: String, view: android.view.View) {
        val folder = System.getenv("ORORO_SCREENSHOTS") ?: return
        File(folder, "$name.png").outputStream().use {
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            ui.runOnIdle { view.draw(Canvas(bitmap)) }
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
