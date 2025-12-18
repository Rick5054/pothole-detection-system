# DataTestingApp2 (Offline App)

An Android application built with Kotlin and the Gradle Kotlin DSL. The project is structured as a single `app` module and is set up for offline-first usage. Generated artifacts indicate Data Binding is enabled and AndroidX Navigation is present.

## Overview
- Kotlin + AndroidX, Gradle Kotlin DSL (`*.kts`).
- Offline-friendly design: works without constant network access.
- Data Binding artifacts present (enables binding layouts to observable data).
- Navigation artifacts present (Jetpack Navigation graphs and safe args where applicable).
- Uses a Gradle Version Catalog for dependency management.

## Requirements
- Android Studio Ladybug (2024.2) or newer.
- Android Gradle Plugin (AGP) 8.x (handled by the project’s Gradle wrapper).
- JDK 17 (configure in Android Studio or your environment).
- Android SDK and platform tools (configured via `local.properties`).

## Project Structure
```
.
├─ build.gradle.kts                 # Root Gradle config (Kotlin DSL)
├─ settings.gradle.kts              # Includes `:app` module, plugin management
├─ gradle/                          # Gradle version catalog + wrapper
│  ├─ libs.versions.toml            # Centralized dependency versions
│  └─ wrapper/gradle-wrapper.properties
├─ app/
│  ├─ build.gradle.kts              # App module build config
│  └─ src/
│     ├─ main/                      # App code, resources, manifest
│     ├─ test/                      # Unit tests
│     └─ androidTest/               # Instrumented tests
└─ gradlew / gradlew.bat            # Gradle wrapper scripts
```

Key files:
- Root scripts: `build.gradle.kts`, `settings.gradle.kts`
- App module: `app/build.gradle.kts`, `app/src/main`
- Version catalog: `gradle/libs.versions.toml`
- SDK path and local config: `local.properties`

## Quick Start
### Open in Android Studio
1. File → Open → select the project folder.
2. Let Gradle sync complete.
3. Choose a device/emulator and Run.

### Command Line
On macOS/Linux:
```bash
./gradlew help
./gradlew assembleDebug
./gradlew installDebug
./gradlew clean
```
On Windows (PowerShell or Cmd):
```bat
gradlew.bat help
gradlew.bat assembleDebug
gradlew.bat installDebug
gradlew.bat clean
```

APK outputs are under `app/build/outputs/apk/`.

## Testing
- Unit tests:
  ```bash
  ./gradlew testDebugUnitTest
  ```
- Instrumented tests (requires a device/emulator):
  ```bash
  ./gradlew connectedDebugAndroidTest
  ```

## Build Variants
- Default variants: `debug` and `release`.
- Release builds (unsigned by default here):
  ```bash
  ./gradlew assembleRelease
  ```

## Signing Release Builds
1. Create a keystore (Android Studio Wizard or `keytool`).
2. Add a signingConfig in `app/build.gradle.kts` and reference secure values from `~/.gradle/gradle.properties` or environment variables.
3. Build:
   ```bash
   ./gradlew assembleRelease
   ```

## Dependency Management (Version Catalog)
Dependencies and versions are centralized in `gradle/libs.versions.toml`. Update versions there to propagate across the build.

## Code & Resources
- Source: `app/src/main/java`
- Resources: `app/src/main/res`
- Manifest: `app/src/main/AndroidManifest.xml`
- Unit tests: `app/src/test`
- Instrumented tests: `app/src/androidTest`

## Offline Behavior
This application is designed to be functional without a constant network connection. Typical patterns include:
- Persisting data locally (e.g., via Room or files) so the UI remains usable offline.
- Deferring network operations until connectivity is available (e.g., via WorkManager) if implemented in the module.

Note: Review `app/build.gradle.kts` and `app/src/main` to see the specific libraries and persistence approach used.

## Linting & Quality
Common tasks (availability depends on plugin setup):
```bash
./gradlew lint
./gradlew detekt          # if Detekt is configured
./gradlew ktlintCheck     # if KtLint plugin is present
```

## Troubleshooting
- Gradle sync requires JDK 17:
  - Android Studio: Settings → Build, Execution, Deployment → Gradle → Gradle JDK = 17.
  - Or set `org.gradle.java.home` in `gradle.properties` to a JDK 17 path.
- Android SDK not found:
  - Ensure `local.properties` contains a valid `sdk.dir=...` path.
- Emulator/device not detected:
  - Start the Android emulator from Device Manager or connect a physical device with USB debugging.
- Windows path length issues:
  - Consider enabling long paths: search “Enable Win32 long paths” in Windows settings/group policy, and/or `git config --system core.longpaths true`.
- Clean caches if builds behave unexpectedly:
  ```bash
  ./gradlew clean
  ./gradlew cleanBuildCache
  ```

## Contributing
- Use feature branches and clear commit messages.
- Keep dependencies and Gradle plugins up to date via the version catalog.
- Write unit tests for core logic and instrumented tests for UI/integration where applicable.

## License
No license file is included. All rights reserved unless a license is added to the repository.
