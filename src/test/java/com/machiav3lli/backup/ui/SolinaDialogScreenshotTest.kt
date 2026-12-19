package com.machiav3lli.backup.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.junit4.createComposeRule
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.machiav3lli.backup.R
import com.machiav3lli.backup.ui.dialogs.ActionsDialogUI
import com.machiav3lli.backup.ui.dialogs.BaseDialog
import com.machiav3lli.backup.ui.dialogs.StringInputDialogUI
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Screenshots of the one dialog container and the two dialog bodies that every
 * screen reuses. `captureScreenRoboImage` is used because a dialog lives in its
 * own window, outside the test's composition root.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [36],
    application = android.app.Application::class,
    qualifiers = "fa-rTL-w412dp-h915dp-xhdpi",
)
class SolinaDialogScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val defaultLocale: Locale = Locale.getDefault()

    @After
    fun restoreLocale() = Locale.setDefault(defaultLocale)

    private fun capture(name: String, dark: Boolean, content: @Composable () -> Unit) {
        Locale.setDefault(Locale.forLanguageTag("fa"))
        composeRule.setContent {
            SolinaTheme(dark = dark, persian = true) {
                BaseDialog(onDismiss = {}) { content() }
            }
        }
        captureScreenRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    fun actionsDialogLightPersian() = capture("dialog_actions_light_fa", dark = false) {
        ActionsDialogUI(
            titleText = stringResource(R.string.solina_mode_nonroot),
            messageText = stringResource(R.string.solina_root_inactive),
            onDismiss = {},
            primaryText = stringResource(R.string.dialog_ok),
        )
    }

    @Test
    fun actionsDialogDarkPersian() = capture("dialog_actions_dark_fa", dark = true) {
        ActionsDialogUI(
            titleText = stringResource(R.string.solina_mode_nonroot),
            messageText = stringResource(R.string.solina_root_inactive),
            onDismiss = {},
            primaryText = stringResource(R.string.dialog_ok),
        )
    }

    @Test
    fun inputDialogLightPersian() = capture("dialog_input_light_fa", dark = false) {
        val open = remember { mutableStateOf(true) }
        StringInputDialogUI(
            titleText = stringResource(R.string.edit_note),
            initValue = "یادداشت نمونه",
            openDialogCustom = open,
        )
    }

    @Test
    fun inputDialogDarkPersian() = capture("dialog_input_dark_fa", dark = true) {
        val open = remember { mutableStateOf(true) }
        StringInputDialogUI(
            titleText = stringResource(R.string.edit_note),
            initValue = "یادداشت نمونه",
            openDialogCustom = open,
        )
    }
}
