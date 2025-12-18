# Android Applications (Data Collection & Monitoring)

This directory contains the Android applications used in the
smartphone-based pothole detection system.

Each app serves a distinct role in the data lifecycle, from
offline data collection to real-time cloud-based inference.

---

## 📱 Applications Overview

### 1️⃣ Offline Data Collection App

Used to collect raw sensor data during normal driving.
This data is later used for training and evaluating the ML models.

<p align="center">
  <img src="images/offline-collection.png" width="40%">
</p>

**Key Capabilities**
- Accelerometer, gyroscope, GPS, speed
- Offline-first operation
- CSV-based session logging

➡️ Details: `offline-data-collection-app/`

---

### 2️⃣ Offline Testing & Visualization App

Used after model training to replay collected data and
visualize detected pothole locations.

<p align="center">
  <img src="images/offline-visualization.png" width="40%">
</p>

**Key Capabilities**
- Load recorded driving sessions
- Display pothole markers on map
- Validate model behavior offline

➡️ Details: `offline-testing-visualization-app/`

---

### 3️⃣ Online Real-Time Azure App

Connects directly to Azure cloud services for live inference.
Sensor data is streamed to the cloud, predictions are returned,
and results are stored for monitoring.

<p align="center">
  <img src="images/online-realtime.png" width="40%">
</p>

**Key Capabilities**
- Real-time sensor streaming
- Azure ML batch/endpoint inference
- Cloud-backed storage and monitoring

➡️ Details: `online-realtime-azure-app/`

---

## 🔑 Design Philosophy

- Smartphone-only sensing
- Offline-first data collection
- Cloud-assisted inference
- Modular app separation for scalability

Each application is documented independently inside its folder.
