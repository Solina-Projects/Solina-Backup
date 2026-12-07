# Build environment

This project builds with the Gradle wrapper only. No JDK or Android SDK is
committed, and the setup script needs **no root**: everything lands in
`~/.cache/solina-build` (override with `SOLINA_BUILD_TOOLS`).

```bash
./etc/setup-build-env.sh          # JDK 21 + Android SDK + local.properties
./etc/gradlew-ci.sh :compileDebugKotlin
./etc/gradlew-ci.sh :assembleDebug
```

`local.properties` is git-ignored; the setup script rewrites it to point at the
SDK it installed.

## The project is a single module

There is **no `:app` module**. The root project is the app, so the tasks are
`:compileDebugKotlin`, `:assembleDebug`, `:lintDebug` — not `:app:...`.

## Why a wrapper script

`gradle.properties` requests a large heap:

```properties
org.gradle.jvmargs=-Xmx6g
```

That is fine on a developer machine, but containers and small VMs frequently
cap the whole cgroup at 4 GiB (this project's CI sandbox does). The Gradle
daemon is then OOM-killed while Kotlin compiles, and the only message is:

```
Gradle build daemon disappeared unexpectedly (it may have been killed or may have crashed)
```

No compiler error is printed, and the daemon log ends in the middle of a normal
task, which makes it look like a Kotlin problem. It is not.

`etc/gradlew-ci.sh` therefore runs Gradle with:

* `-Xmx2400m` Gradle heap (`GRADLE_HEAP` to override),
* `--max-workers=1` and `-Dorg.gradle.parallel=false` (`GRADLE_WORKERS`),
* `-Dkotlin.compiler.execution.strategy=in-process`, so no second Kotlin daemon
  with its own heap is started.

If a build still dies with "daemon disappeared", check the real ceiling first:

```bash
cat /sys/fs/cgroup/memory.max        # cgroup v2, bytes
free -m
```

and lower `GRADLE_HEAP` to roughly half of what is available.

## SDK versions

`build.gradle.kts` compiles against SDK 37 (minor 1), so the setup script
installs `platforms;android-37.1` and `build-tools;37.0.0`. If the project's
`compileSdk` changes, override the packages:

```bash
SDK_PLATFORM="platforms;android-36.1" SDK_BUILD_TOOLS="build-tools;36.0.0" ./etc/setup-build-env.sh
```

Available packages: `$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager --list`.

## Native part

The Rust engine (`rust/`) and its JNI libraries in `src/main/jniLibs/`
(git-ignored) are only needed for a full APK. `:compileDebugKotlin` does not
require them, which makes it the fastest useful check for UI/Kotlin changes.

## Screenshot tests (Roborazzi)

`src/test/screenshots/` holds the visual baselines for the app's own screens.
The tests render the real composables through Robolectric's native graphics, so
they need no emulator, no device and no root.

```bash
./etc/gradlew-ci.sh recordRoborazziDebug    # after an intended UI change
./etc/gradlew-ci.sh verifyRoborazziDebug    # what CI runs: fails on a pixel diff
./etc/gradlew-ci.sh testDebugUnitTest       # ordinary unit tests
```

Covered today: the Home overview in English and Persian, light and dark
(`SolinaOverviewScreenshotTest`), and the shared dialog container with the
actions and text-input bodies (`SolinaDialogScreenshotTest`).

What each piece of the setup is for, so it is not "magic config":

* **Vintage engine.** The project runs unit tests on the JUnit Platform with
  Jupiter, but Robolectric only drives tests through a JUnit 4 `@RunWith`
  runner. Without `junit-vintage-engine` the screenshot classes are compiled
  and then silently not discovered ("No tests found for given includes").
* **`isIncludeAndroidResources = true`.** Robolectric can only inflate real
  resources and the merged manifest — and therefore only `stringResource` — if
  the unit test task is given them.
* **`java.awt.headless=true`.** Roborazzi draws its diff images with AWT; on a
  build machine without an X server the font manager fails to initialise.
* **`application = android.app.Application::class`.** The tests must not boot
  `NeoApp` (Koin, WorkManager, the native engine). They also do not use
  `AppTheme`, because that reads the preference stack; they use the same seed
  colour (`SOLINA_SEED_COLOR`) and `SolinaTypography` directly.
* **Baselines are committed.** They live next to the tests, not under `build/`,
  so a review shows the pixels that changed. Re-record deliberately, then look
  at the PNGs before committing them.
