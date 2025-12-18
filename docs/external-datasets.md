# External Datasets Used

## Open-Source Pothole Dataset

**Source:** Publicly available pothole / road anomaly dataset  
**Initial Use Case:** Baseline model training and architecture validation

### Description
This dataset contains time-series sensor data collected from smartphones
mounted in moving vehicles. The signals include accelerometer and gyroscope
readings labeled for road anomalies such as potholes and bumps.

### Role in This Project
- Used during early experimentation and model prototyping
- Helped validate feature extraction, windowing, and CNN-RNN architecture
- Provided a controlled environment before collecting real-world data

### Reason for Transition
While useful for early validation, the dataset lacked:
- Geographic specificity
- Local road characteristics
- Real deployment noise patterns

As a result, the final model was trained and evaluated primarily on
custom-collected Bangalore road data.

> **Note:** The dataset is not included in this repository.
Please refer to the original source for access.
