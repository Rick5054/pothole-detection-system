## Training Strategy

The model is trained using supervised learning on labeled sensor data
collected from real-world driving scenarios.

Training focuses on learning robust temporal patterns that distinguish
pothole-induced road anomalies from normal driving behavior.

### Data Preparation
- Raw sensor streams (accelerometer, gyroscope, GPS) are segmented using
  fixed-length sliding windows.
- Each window is labeled as **pothole** or **non-pothole** based on
  ground-truth annotations.
- Class balancing is applied to reduce bias toward normal road segments.

### Training Setup
- Supervised classification framework
- Mini-batch training with shuffled windows
- Optimizer and loss function selected for stable convergence on
  time-series data

### Validation Strategy
To prevent data leakage and overfitting:
- Training and validation splits are performed **across different drivers**
- No overlapping drive sessions are shared between splits
- This ensures generalization to unseen drivers and routes

### Evaluation Metrics
Model performance is evaluated using:
- Precision (false-positive control)
- Recall (pothole detection sensitivity)
- F1-score (overall balance)

These metrics are chosen to reflect real-world deployment requirements,
where missed detections and false alarms both have operational cost.
