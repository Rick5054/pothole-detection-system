# DataCollectionApp (Sensor Data Collector)

## Overview
Android app built with Jetpack Compose that records fused GPS fixes alongside accelerometer and gyroscope readings, lets users mark potholes, visualizes position on an OSMDroid map, and exports the captured samples as CSV files to a user-chosen directory.

## Key Features
- Live map powered by OSMDroid with recenter/zoom and a marker for the latest fix ([app/src/main/java/com/example/datacollectionapp/MainActivity.kt](app/src/main/java/com/example/datacollectionapp/MainActivity.kt)).
- Sensor capture loop (1 Hz) combining GPS location, speed, accelerometer, gyroscope, and a pothole flag into an in-memory list before export.
- Start/stop controls plus a dedicated "Potholes" toggle that marks the next sample.
- CSV export via Storage Access Framework; remembers the last chosen folder and writes `sensor_data_<timestamp>.csv`.
- File browser screen to open, share, or delete saved CSVs in the chosen directory.
- Runtime permission handling for location; optional background location for continuous fixes.

## Data Schema (per sample)
`index, timestamp, latitude, longitude, speed, accelerometerX, accelerometerY, accelerometerZ, gyroX, gyroY, gyroZ, potholes`

## Tech Stack
- Jetpack Compose UI (Material components, Navigation)
- Google Play Services Location (FusedLocationProviderClient)
- OSMDroid for map tiles and marker overlay
- Kotlin coroutines for the sampling loop
- Min SDK 24, Target/Compile SDK 35 (Java 11, Kotlin JVM 11)

## Project Layout
- Core activity, navigation, map, collection loop: [app/src/main/java/com/example/datacollectionapp/MainActivity.kt](app/src/main/java/com/example/datacollectionapp/MainActivity.kt)
- Theme definitions: [app/src/main/java/com/example/datacollectionapp/ui/theme](app/src/main/java/com/example/datacollectionapp/ui/theme)
- Manifest and permissions: [app/src/main/AndroidManifest.xml](app/src/main/AndroidManifest.xml)
- Gradle config: [app/build.gradle.kts](app/build.gradle.kts), [build.gradle.kts](build.gradle.kts), [settings.gradle.kts](settings.gradle.kts)

## Building and Running
1. Open the project in Android Studio (Giraffe+ recommended) with Android Gradle Plugin supporting Compose Compiler 1.5.x.
2. Use JDK 11 and ensure the Android SDK platform for API 35 is installed.
3. Sync Gradle, then run the `app` configuration on a device or emulator with Google Play Services.

## Usage
1. Grant location permission when prompted (background location if continuous tracking is desired).
2. From the Sensor Collector screen, tap **Select CSV Save Path** to choose a folder (persisted for future sessions).
3. Tap **Start** to begin sampling; **Potholes** flags the next record; **Stop** ends sampling and writes a CSV to the chosen folder (or internal app files if none chosen).
4. Use **Show Saved Files** to browse CSVs, then open/share/delete with confirmation.
5. Map controls: **Refresh** requests a fresh fix; **Zoom/Unzoom** toggles zoom level.

## Permissions
Declared in [app/src/main/AndroidManifest.xml](app/src/main/AndroidManifest.xml):
- ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION, ACCESS_BACKGROUND_LOCATION
- INTERNET (for tiles) and HIGH_SAMPLING_RATE_SENSORS

## Notes and Limitations
- Sampling interval is currently 1 second; adjust in `startDataCollection()` if needed.
- CSV is written to SAF-chosen directories; ensure the app retains URI permissions across sessions.
- Map tiles are online by default; OSMDroid caches tiles locally for offline reuse once fetched.

## Testing
- Unit/UI test scaffolding is present via JUnit and Espresso dependencies; no custom tests are defined yet.
