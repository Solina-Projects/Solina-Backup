package com.machiav3lli.backup.ui

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.machiav3lli.backup.R
import com.machiav3lli.backup.data.entity.SOLINA_SEED_COLOR
import com.machiav3lli.backup.ui.compose.theme.SolinaTypography
import com.machiav3lli.backup.ui.pages.BackupVolume
import com.machiav3lli.backup.ui.pages.CategoryStats
import com.machiav3lli.backup.ui.pages.OverviewContent
import com.machiav3lli.backup.ui.pages.OverviewUiState
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.rememberDynamicColorScheme
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Screenshot tests for the Home overview.
 *
 * These render the *real* composables (no copies) through Robolectric's native
 * graphics, so a layout regression — clipped Persian ascenders, a bar that
 * contradicts its text, a card that ignores dark mode — shows up as a PNG diff
 * instead of needing a phone. Record with `./gradlew recordRoborazziDebug`,
 * compare with `./gradlew verifyRoborazziDebug`; the PNGs land in
 * `build/outputs/roborazzi/`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [36],
    application = android.app.Application::class,
    qualifiers = "fa-rTL-w412dp-h915dp-xhdpi",
)
class SolinaOverviewScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val defaultLocale: Locale = Locale.getDefault()

    @After
    fun restoreLocale() = Locale.setDefault(defaultLocale)

    /** One run per language × light/dark, at phone width. */
    private fun captureOverview(name: String, dark: Boolean, persian: Boolean) {
        Locale.setDefault(if (persian) Locale.forLanguageTag("fa") else Locale.ENGLISH)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val label = context.getString(R.string.solina_storage_internal)

        composeRule.setContent {
            SolinaTheme(dark = dark, persian = persian) {
                OverviewContent(
                    state = OverviewUiState(
                        rootMode = false,
                        lastBackupMillis = 1_767_200_000_000L,
                        stats = fixtureStats,
                        volume = BackupVolume(
                            label = label,
                            path = "/storage/emulated/0/SolinaBackups",
                            uuid = "emulated-0",
                            isRemovable = false,
                            totalBytes = 32_000_000_000L,
                            freeBytes = 17_400_000_000L,
                        ),
                        storageConfigured = true,
                    ),
                    onRootInfo = {},
                    onQuickBackup = {},
                    onRestore = {},
                    onChooseStorage = {},
                    onOpenCategory = {},
                )
            }
        }
        composeRule.onRoot().captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    @Config(qualifiers = "en-ldltr-w412dp-h915dp-xhdpi")
    fun overviewLightEnglish() = captureOverview("overview_light_en", dark = false, persian = false)

    @Test
    @Config(qualifiers = "en-ldltr-w412dp-h915dp-xhdpi")
    fun overviewDarkEnglish() = captureOverview("overview_dark_en", dark = true, persian = false)

    @Test
    fun overviewLightPersian() = captureOverview("overview_light_fa", dark = false, persian = true)

    @Test
    fun overviewDarkPersian() = captureOverview("overview_dark_fa", dark = true, persian = true)
}

/**
 * The brand theme without the preference stack: screenshot tests must not need
 * DataStore, Koin or an activity, but they must use the same seed colour and
 * the same Persian-safe typography as the app.
 */
@Composable
internal fun SolinaTheme(
    dark: Boolean,
    persian: Boolean,
    content: @Composable () -> Unit,
) {
    val colorScheme = rememberDynamicColorScheme(
        seedColor = Color(SOLINA_SEED_COLOR),
        isDark = dark,
        specVersion = ColorSpec.SpecVersion.SPEC_2025,
        style = PaletteStyle.TonalSpot,
    )
    CompositionLocalProvider(
        LocalLayoutDirection provides if (persian) LayoutDirection.Rtl else LayoutDirection.Ltr
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SolinaTypography,
            content = content,
        )
    }
}

private val fixtureStats = CategoryStats(
    appsCount = 42,
    appsWithBackup = 37,
    backupsTotalBytes = 1_900_000_000L,
    apkTotalBytes = 1_200_000_000L,
    lastBackupMillis = 1_767_200_000_000L,
    smsCount = 1240,
    smsBytes = 2_400_000L,
    mmsCount = 87,
    callLogCount = 310,
    contactsCount = 186,
    mediaCount = 4210,
    mediaBytes = 9_800_000_000L,
    systemSpecials = emptyList(),
)
