package com.machiav3lli.backup.ui

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.machiav3lli.backup.NeoApp
import com.machiav3lli.backup.data.dbs.dao.AppInfoDao
import com.machiav3lli.backup.data.dbs.entity.AppInfo
import com.machiav3lli.backup.data.dbs.entity.Backup
import com.machiav3lli.backup.data.entity.BackupsCache
import com.machiav3lli.backup.data.entity.Package
import com.machiav3lli.backup.data.repository.PackageRepository
import com.machiav3lli.backup.ui.pages.AppsContent
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Proxy
import java.time.LocalDateTime
import java.util.Locale

/**
 * Screenshot tests for the app list.
 *
 * These render the *real* header chips and package rows through Robolectric's
 * native graphics, at phone width, so a clipped Persian label, a row that
 * ignores dark mode or a chip that overflows shows up as a PNG diff.
 * Record with `./gradlew recordRoborazziDebug`, compare with
 * `./gradlew verifyRoborazziDebug`.
 *
 * The rows read package and backup data through `NeoApp`, which needs a Koin
 * container: the fixtures below hand it one `Package` per app and a
 * `BackupsCache` with their backups, without a database or a real device.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [36],
    application = android.app.Application::class,
    qualifiers = "fa-rTL-w412dp-h915dp-xhdpi",
)
class SolinaAppsScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val defaultLocale: Locale = Locale.getDefault()

    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Before
    fun bootKoin() {
        stopKoin()
        NeoApp.startup = false
        startKoin {
            allowOverride(true)
            modules(module { single { fixtureRepository() } })
        }
    }

    @After
    fun shutdownKoin() {
        stopKoin()
        NeoApp.startup = true
        Locale.setDefault(defaultLocale)
    }

    /** One run per language × light/dark, at phone width. */
    private fun captureApps(name: String, dark: Boolean, persian: Boolean) {
        Locale.setDefault(if (persian) Locale.forLanguageTag("fa") else Locale.ENGLISH)

        composeRule.setContent {
            SolinaTheme(dark = dark, persian = persian) {
                // the page sits on the activity background in the app
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    AppsContent(
                        packages = fixturePackages(),
                        selected = { false },
                        onClick = {},
                        onLongClick = {},
                        onOpenBlocklist = {},
                        onOpenSortFilter = {},
                    )
                }
            }
        }
        composeRule.onRoot().captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    @Config(qualifiers = "en-ldltr-w412dp-h915dp-xhdpi")
    fun appsLightEnglish() = captureApps("apps_light_en", dark = false, persian = false)

    @Test
    @Config(qualifiers = "en-ldltr-w412dp-h915dp-xhdpi")
    fun appsDarkEnglish() = captureApps("apps_dark_en", dark = true, persian = false)

    @Test
    fun appsLightPersian() = captureApps("apps_light_fa", dark = false, persian = true)

    @Test
    fun appsDarkPersian() = captureApps("apps_dark_fa", dark = true, persian = true)
}

/** The app list only reads package labels and backup dates. */
private fun fixturePackages() = listOf(
    fixtureApp("com.example.messenger", "پیام‌رسان"),
    fixtureApp("com.example.gallery", "گالری"),
    fixtureApp("com.machiav3lli.backup", "Neo Backup"),
    fixtureApp("com.example.weather", "آب‌وهوا"),
    fixtureApp("com.example.dictionary", "واژه‌نامهٔ انگلیسی به فارسی"),
    fixtureApp("com.example.retired", "برنامهٔ غیرفعال", enabled = false),
).toPersistentList()

private fun fixtureApp(
    packageName: String,
    label: String,
    enabled: Boolean = true,
): Package {
    val info = AppInfo(
        packageName = packageName,
        packageLabel = label,
        versionName = "1.4.2",
        versionCode = 142,
        profileId = 0,
        sourceDir = null,
        isSystem = false,
        permissions = emptyList(),
    )
    // installed = false keeps the constructor away from PackageManager lookups
    val pkg = Package(
        ApplicationProvider.getApplicationContext<Application>(),
        info,
    )
    info.installed = true
    info.enabled = enabled
    return pkg
}

private fun fixtureBackup(packageName: String, daysAgo: Long, size: Long) = Backup(
    packageName = packageName,
    packageLabel = "",
    versionName = "1.4.2",
    versionCode = 142,
    profileId = 0,
    isSystem = false,
    backupDate = LocalDateTime.of(2026, 1, 10, 16, 53).minusDays(daysAgo),
    hasApk = true,
    hasAppData = true,
    cpuArch = "arm64-v8a",
    size = size,
)

private val fixtureBackups = listOf(
    fixtureBackup("com.example.messenger", daysAgo = 0, size = 48_000_000L),
    fixtureBackup("com.example.messenger", daysAgo = 6, size = 46_000_000L),
    fixtureBackup("com.example.gallery", daysAgo = 2, size = 310_000_000L),
    fixtureBackup("com.machiav3lli.backup", daysAgo = 1, size = 12_000_000L),
    fixtureBackup("com.example.weather", daysAgo = 3, size = 9_000_000L),
)

private fun fixtureRepository(): PackageRepository {
    val cache = BackupsCache()
    fixtureBackups.groupBy { it.packageName }.forEach { (packageName, backups) ->
        runBlocking { cache.updateBackups(packageName, backups.toSet()) }
    }
    // the repository itself is only a lookup path for the cache above
    val dao = Proxy.newProxyInstance(
        AppInfoDao::class.java.classLoader,
        arrayOf(AppInfoDao::class.java),
    ) { _, _, _ -> null } as AppInfoDao
    return PackageRepository(
        dao,
        ApplicationProvider.getApplicationContext<Application>(),
        cache,
    )
}
