# Pothole Detection App

An Android application that collects sensor data (accelerometer, gyroscope) and location information to detect potholes on roads. The app sends this data to Azure Event Hub for further processing and analysis.

## Features

- Anonymous authentication using Firebase
- Real-time location tracking on OpenStreetMap
- Sensor data collection (accelerometer, gyroscope)
- Batch upload of data to Azure Event Hub
- Simple UI with start/stop functionality

## Tech Stack

- **Language**: Kotlin
- **Build System**: Gradle Kotlin DSL
- **Minimum SDK**: API 24 (Android 7.0 Nougat)
- **Architecture**: MVVM
- **Authentication**: Firebase Authentication (Anonymous)
- **Sensor APIs**: Android SensorManager, LocationManager
- **Networking**: OkHttp
- **Event Hub**: Azure Event Hub
- **Maps**: osmdroid (OpenStreetMap)
- **JSON**: Kotlinx Serialization

## Setup

### Prerequisites

- Android Studio Electric Eel or higher
- Android SDK
- Firebase project with Anonymous Authentication enabled
- Azure Event Hub namespace and event hub

### Configuration

1. Clone the repository
2. Add your Firebase `google-services.json` file to the app directory
3. Update `local.properties` with your Azure Event Hub configuration:

```
eventhub.name=YOUR_EVENT_HUB_NAME
eventhub.namespace=YOUR_EVENT_HUB_NAMESPACE
eventhub.connection.string=YOUR_CONNECTION_STRING
```

## Usage

1. Launch the app
2. Grant the required permissions (location, sensors)
3. Press the START button to begin collecting data
4. Move around to collect sensor readings and location data
5. Press the STOP button to send all collected data to Azure Event Hub

## Data Format

Each data point contains:
- index: Sequential number
- timestamp: Milliseconds since epoch
- latitude/longitude: GPS coordinates
- speed: Current speed in m/s
- accelerometerX/Y/Z: Acceleration values in m/s²
- gyroX/Y/Z: Rotation values in rad/s
- userId: Anonymous user ID from Firebase

## Architecture

The app follows the MVVM (Model-View-ViewModel) architecture:

- **View**: MainActivity.kt, activity_main.xml
- **ViewModel**: MainViewModel.kt
- **Model**: SensorData.kt, FirebaseAuthManager.kt, LocationTracker.kt, SensorService.kt, EventHubClient.kt

## License

This project is licensed under the MIT License - see the LICENSE file for details. 