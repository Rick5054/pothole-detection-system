Pipeline Flow (High-Level)
1. Data Ingestion & Cleaning

Load and merge multiple CSV files collected from smartphone sensors

Remove missing or corrupted entries

Standardize timestamps and column naming across devices

This step ensures consistent and reliable time-series inputs for downstream processing.

2. Feature Engineering & Sequencing

Smooth raw sensor signals using:

Kalman Filtering

Savitzky–Golay Filtering

Compute derived features such as:

Acceleration magnitude

Jerk (rate of change of acceleration)

Distance-based motion indicators

Anomaly-sensitive signal transformations

Segment data into overlapping sliding windows

Group windows into ordered time-series sequences for temporal modeling

This stage converts noisy mobile sensor data into structured sequences suitable for deep learning.

3. Modeling & Validation

Train a hybrid CNN–BiLSTM model:

CNN layers capture local vibration patterns

BiLSTM layers model temporal dependencies across driving windows

Tune classification thresholds to balance:

False positives (road noise)

False negatives (missed potholes)

Run TPOT AutoML as a benchmark to compare against classical ML pipelines

The CNN–BiLSTM model consistently outperformed automated baselines on real-world data.

🗺️ Training Data Used

The model was trained and evaluated using real-world driving data collected in Bangalore, including:

Bellary Road (highway driving conditions)

MAHE (Manipal Academy of Higher Education) surrounding roads

These routes include a mix of:

Smooth highways

Patched urban roads

Severe pothole zones

This diversity was critical for strong model generalization.

📷 Sample Training Data (Real Roads)
<p align="center"> <img src="images/TrainingData1_Bangalore.png" width="32%"> <img src="images/TrainingData2_Highway_Bellary_Road.png" width="32%"> <img src="images/TrainingData3_Around_MAHE_potholes.png" width="32%"> </p>
📈 Model Performance (Bangalore Roads)
Classification Report (Per Class)
Class	Precision	Recall	F1-Score	Support
0 (Non-Pothole)	0.9843	0.9952	0.9898	631
1 (Pothole)	0.9063	0.7436	0.8169	39
📉 Training Loss & Accuracy
<p align="center"> <img src="images/Loss and Accuracy curve.png" width="70%"> </p>
🧩 Confusion Matrix
<p align="center"> <img src="images/Confusion Matrix.png" width="60%"> </p>
🧠 Interpretation of Results

The model achieves very high precision and recall for normal road segments, indicating strong stability and low false-alarm rates.

For pothole detection:

Precision remains high (>0.90), meaning most detected potholes are real.

Recall is lower due to varying vehicle speed, road texture, and sensor noise.

This trade-off was intentionally chosen to reduce false positives in real-world deployment.

Overall, the results demonstrate strong real-world performance on Bangalore road conditions using smartphone-only sensing.

🚗 Real-World Validation

The model successfully detected potholes across:

Highway driving scenarios

Dense urban roads

Repeated passes over known pothole locations

Captured road images and trajectory-level predictions are included above.

Note: Raw datasets and GPS traces are not included in this repository due to privacy, licensing, and size constraints.

✅ Summary

This pipeline validates that:

Smartphone sensors can reliably detect potholes without specialized hardware

Time-series deep learning models generalize across real driving conditions

Cost-efficient, scalable deployment is feasible using batch inference and cloud pipelines