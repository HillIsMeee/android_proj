# Repository Guidelines

## Project Structure & Module Organization

The single `:app` module contains a Kotlin counter app built with Jetpack Compose and Material 3.

- `app/src/main/java/com/example/myapplication/` contains `MainActivity.kt`, which hosts `CounterScreen` and its preview. Shared colors, typography, and theme code live in `ui/theme/`.
- `app/src/main/res/` holds strings and styles in `values/`, graphics in `drawable/`, and launcher icons in `mipmap-*/`.
- `app/build.gradle.kts` configures the Android module. Define dependency versions and aliases in `gradle/libs.versions.toml`.

## Build, Test, and Development Commands

Install Android SDK Platform 37. The Gradle daemon uses JDK 25. If PowerShell cannot find Java, set `JAVA_HOME` to Android Studio's `jbr` directory. Keep local SDK paths in the ignored `local.properties` file.

Run the wrapper from the project root in PowerShell.

| Command | Purpose |
| --- | --- |
| `.\gradlew.bat :app:assembleDebug` | Build the debug APK in `app/build/outputs/apk/debug/`. |
| `.\gradlew.bat :app:installDebug` | Install the debug APK on a connected device or emulator. |
| `.\gradlew.bat :app:testDebugUnitTest` | Run local JVM tests. |
| `.\gradlew.bat :app:connectedDebugAndroidTest` | Run instrumented tests on a device or emulator. |
| `.\gradlew.bat :app:lintDebug` | Check the debug variant with Android Lint. |

To launch the app, select an API 24 or newer device in Android Studio and run the `app` configuration.

## Coding Style & Naming Conventions

Follow official Kotlin style with four-space indentation. Use PascalCase for classes and UI composables, camelCase for variables and ordinary functions, and lowercase snake_case for resource names. Give reusable composables a `modifier: Modifier = Modifier` parameter and apply it to the root element.

## Testing Guidelines

Place JUnit 4 tests in `app/src/test/java/` and AndroidJUnit4 tests in `app/src/androidTest/java/`. Mirror the production package. Use Compose UI tests for counter interactions. Name classes `*Test` and describe the expected behavior in methods such as `reset_afterIncrement_displaysZero`. No coverage threshold is configured.

## Commit & Pull Request Guidelines

This checkout has no Git history to establish a commit convention. Prefer short, imperative subjects such as `Add counter reset test`. In pull requests, summarize the change, link relevant issues, list checks run, and include screenshots for visible UI changes.
