ML Pipeline: Pothole Detection (R1)
1. Problem Context

Road surface degradation such as potholes significantly affects vehicle safety, ride comfort, and infrastructure maintenance costs. Traditional road inspection methods are manual, infrequent, and expensive, making them unsuitable for large-scale or continuous monitoring.

This project focuses on designing a smartphone-based pothole detection model using time-series sensor data, enabling scalable, low-cost, and real-world deployable road condition monitoring.

2. Data Collection & Inputs

The system relies exclusively on commodity smartphone sensors, avoiding specialized hardware.

Sensor Inputs

Accelerometer (X, Y, Z)

Gyroscope (X, Y, Z)

GPS (latitude, longitude)

Vehicle speed

Timestamped sequential data

Data is collected during real-world driving sessions across varied road conditions, speeds, and surface qualities.

3. Data Preprocessing Pipeline

Raw mobile sensor data is inherently noisy and device-dependent. The following preprocessing steps are applied:

3.1 Noise Reduction

Kalman Filtering for smoothing sensor trajectories

Savitzky–Golay filtering to preserve signal shape while reducing high-frequency noise

3.2 Signal Normalization

Axis-wise normalization to reduce device orientation bias

Speed-based normalization to handle varying vehicle velocities

3.3 Sliding Window Segmentation

Fixed-length overlapping windows

Preserves temporal continuity

Enables event-level classification rather than point-wise prediction

This windowing strategy is critical for handling non-stationary driving signals.

4. Feature Engineering

Within each sliding window, the pipeline extracts both time-domain and statistical features, including:

Mean, variance, RMS

Peak-to-peak amplitude

Zero-crossing rate

Energy and entropy measures

These features are designed to capture abrupt vertical and rotational disturbances caused by potholes.

5. Model Architecture

The final model adopts a hybrid deep learning architecture:

CNN + BiLSTM

CNN layers capture localized spatial patterns in sensor signals

Bidirectional LSTM layers model temporal dependencies across driving windows

This architecture balances:

sensitivity to short-duration pothole events

robustness against normal road irregularities

6. Training Strategy

Supervised learning with labeled pothole and non-pothole segments

Balanced sampling to address class imbalance

Early stopping to prevent overfitting

Cross-validation across multiple driving sessions

The model is trained to prioritize recall, ensuring pothole events are not missed, even at the cost of occasional false positives.

7. Evaluation & Results

The model demonstrates strong real-world performance:

High recall on pothole events

Low false-negative rate in mixed road conditions

Stable predictions across varying speeds and devices

The results indicate suitability for deployment in production environments, particularly when paired with conservative post-processing thresholds.

8. Deployment Considerations

The model is designed for:

Batch inference on cloud infrastructure

Streaming or near-real-time inference via lightweight APIs

Integration with mobile and fleet-based monitoring systems

Inference outputs are structured for downstream analytics and alerting.

9. Limitations & Future Improvements

Device heterogeneity may introduce sensor bias

Extreme driving behavior can affect signal quality

Future work includes adaptive thresholding and personalized calibration

10. Summary

This ML pipeline demonstrates that smartphone-only sensing combined with time-series deep learning can reliably detect potholes in real-world conditions. The design emphasizes deployability, scalability, and robustness, making it suitable for urban infrastructure monitoring and intelligent transportation systems.

📌 Notes

This document summarizes the R1 production pipeline

Full training and inference code is provided in the corresponding ML repository

Dataset details and cloud orchestration are documented separately