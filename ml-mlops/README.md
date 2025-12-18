# ML & MLOps Pipeline

This directory contains the machine learning and deployment pipelines used
for pothole detection from smartphone sensor data.

The focus is on time-series modeling, reproducibility, and scalable inference.

---

## Responsibilities
- Feature extraction from raw sensor data
- Time-series model training
- Batch inference using cloud infrastructure
- Model versioning and deployment workflows

---

## Scope
This module supports both research experimentation and production-oriented
deployment using cloud-based MLOps practices.

---

## Implementation Status

The ML training and Azure inference pipelines have been implemented
and validated in a production-like Azure environment.

At this stage, the repository includes:
- Cleaned training and inference logic
- Feature extraction pipelines
- Azure Function handlers (without credentials)

Full environment-specific configuration and datasets are intentionally
excluded for security and reproducibility reasons.
