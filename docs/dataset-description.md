# Custom Bangalore Road Pothole Dataset

## Overview
This project includes a custom dataset collected using Android smartphones
mounted in real vehicles across Bangalore city roads.

The dataset was designed to capture realistic driving conditions and
urban road irregularities for training and evaluating pothole detection models.

## Data Collection Setup
- **Device:** Android smartphone
- **Sensors Used:**
  - Accelerometer (X, Y, Z)
  - Gyroscope (X, Y, Z)
  - GPS (latitude, longitude, speed)
- **Sampling Rate:** Device-dependent (approx. 50–100 Hz)
- **Mounting:** Vehicle dashboard / fixed position

## Geographic Coverage
- City: Bangalore, India
- Includes highways, arterial roads, and residential streets
- Captures diverse road conditions and vehicle speeds

## Data Collection Apps
Three Android applications were developed:
1. Offline data collection app (raw sensor logging)
2. Offline testing & visualization app (post-processing and validation)
3. Online real-time app integrated with Azure for live inference

## Labeling Strategy
- Combination of manual inspection and heuristic signal thresholds
- Validation using visual inspection and repeated passes over known potholes

## Usage in This Project
- Primary dataset for final model training
- Used for evaluating real-world performance
- Integrated into Azure-based MLOps pipeline

> **Note:** The dataset is private and not included in this repository due to
size, privacy, and location sensitivity.
