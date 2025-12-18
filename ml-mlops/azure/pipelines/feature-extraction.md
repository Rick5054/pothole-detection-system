# Feature Extraction Pipeline

Raw sensor streams are transformed into fixed-length sliding windows
to enable time-series learning.

## Steps
- Signal denoising and normalization
- Sliding window segmentation
- Feature vector construction
- Driver-wise data separation

This pipeline ensures consistency between training and inference.
