import argparse
import os
import sys
import json
from datetime import datetime
from pathlib import Path

import pkg_resources
import warnings
import pandas as pd
import numpy as np

from scipy.signal import savgol_filter, welch
from scipy.fft import fft
from scipy.stats import skew, kurtosis

from sklearn.preprocessing import RobustScaler

import matplotlib.pyplot as plt
import seaborn as sns

import tensorflow as tf
from tensorflow.keras import layers
import tensorflow_addons as tfa

from skopt.space import Real, Integer
from skopt import gp_minimize

from azureml.core import Run, Model

# Suppress warnings and force CPU usage
warnings.filterwarnings("ignore", category=RuntimeWarning)
os.environ["CUDA_VISIBLE_DEVICES"] = "-1"
print("🧠 Running on devices:", tf.config.list_physical_devices())

# -----------------------------------------------------------------------------
# Step 0: Save current environment packages (optional)
with open("requirements_frozen.txt", "w") as f:
    for pkg in sorted(pkg_resources.working_set, key=lambda x: x.project_name.lower()):
        f.write(f"{pkg.project_name}=={pkg.version}\n")
print("\n✅ requirements_frozen.txt saved.")

# -----------------------------------------------------------------------------
# Step 1: Setup argparse for CLI arguments
parser = argparse.ArgumentParser()
parser.add_argument("--model_name", type=str, default="potholedetection",
                    help="Model name or code for pothole detection")
parser.add_argument("--input_file", type=str, required=True,
                    help="Full path to the input CSV file")
parser.add_argument("--output_folder", type=str, required=True,
                    help="Path where output results will be saved (AzureML OutputFileDatasetConfig)")
parser.add_argument("--showgraphs", action="store_true",
                    help="Whether to show plots during evaluation")
parser.add_argument("--sequence_length", type=int, default=10,
                    help="Sequence length used for feature extraction")
args, _ = parser.parse_known_args()

# -----------------------------------------------------------------------------
# Step 2: Define the Config class using pathlib
class Config:
    def __init__(self, input_file, output_folder, model_name, show_graphs):
        self.input_file = Path(input_file)
        self.output_folder = Path(output_folder)
        self.model_name = model_name
        self.show_graphs = show_graphs

        # Ensure output folder exists
        try:
            self.output_folder.mkdir(parents=True, exist_ok=True)
        except Exception as e:
            print(f"⚠️ Could not create output folder: {e}")

        print("✅ Config instance created.")
        print("📄 Input file path:", self.input_file.resolve())
        print("🛣️ Model name:", self.model_name)
        print("📤 Output folder:", self.output_folder.resolve())
        print("📊 Show graphs:", self.show_graphs)

        if not self.input_file.exists():
            raise FileNotFoundError(f"❌ Input file not found: {self.input_file}")

    @property
    def input_file_path(self):
        return self.input_file

# Create config instance
config = Config(
    input_file=args.input_file,
    output_folder=args.output_folder,
    model_name=args.model_name,
    show_graphs=args.showgraphs,
)

# -----------------------------------------------------------------------------
# Step 3: Use input file path (Assume Azure ML workspace run context provides workspace info)
print("✅ Azure ML workspace context assumed (provided by the run context).")
file_path = str(config.input_file_path)
print("Using input file path:", file_path)

# -----------------------------------------------------------------------------
# Step 4: Data Loading and Merging Functions
def load_sensor_csv(file_path):
    if not os.path.exists(file_path):
        print(f"❌ File not found: {file_path}")
        return None
    try:
        df = pd.read_csv(file_path)
        df["source_file"] = os.path.basename(file_path)
        # Rename raw accelerometer column if present
        if "accelerometerX" in df.columns:
            df.rename(columns={"accelerometerX": "acc_x_raw"}, inplace=True)
        print(f"✅ Data loaded. Shape: {df.shape}")
        return df
    except Exception as e:
        print(f"❌ Error reading {file_path}: {e}")
        return None

# Global variable to hold combined data
combined_data = None

def merge_combined_data(new_df):
    global combined_data
    if combined_data is not None:
        combined_data = pd.concat([combined_data, new_df], ignore_index=True)
        print(f"📌 Combined data updated. Shape: {combined_data.shape}")
    else:
        combined_data = new_df
        print("📌 Initialized combined_data with the loaded file.")
    return combined_data

def get_sensor_series(df):
    if "acc_x_raw" in df.columns:
        print("🔎 Using 'acc_x_raw'")
        return df["acc_x_raw"].values
    elif "acc_x" in df.columns:
        print("🔎 Using 'acc_x'")
        return df["acc_x"].values
    else:
        raise ValueError("No valid accelerometer column found in the dataset.")

def preprocess_input(file_path):
    df = load_sensor_csv(file_path)
    if df is None:
        return None
    combined_df = merge_combined_data(df)
    try:
        sensor_series = get_sensor_series(combined_df)
    except ValueError as ve:
        print(f"❌ {ve}")
        return None
    # Optionally, warn if expected columns are missing
    for col in ["latitude", "longitude", "timestamp", "speed"]:
        if col not in combined_df.columns:
            print(f"⚠️ Warning: Expected column '{col}' not found in data.")
    print("📋 Columns in dataset:")
    print(combined_df.columns.tolist())
    return sensor_series, combined_df

# -----------------------------------------------------------------------------
# Step 5: Noise Cancellation and Feature Engineering
def load_and_preprocess_df(df, process_variance=1e-5, measurement_variance=1e-2, sg_window_length=21, sg_polyorder=3):
    # Check for required columns
    for col in ["latitude", "longitude", "speed", "timestamp"]:
        if col not in df.columns:
            raise ValueError(f"Missing required column: {col}")
            
    df = df.dropna(subset=["latitude", "longitude", "speed"])
    df = df[np.isfinite(df["latitude"]) & np.isfinite(df["longitude"]) & np.isfinite(df["speed"])]
    df["timestamp"] = pd.to_datetime(df["timestamp"], unit="s", errors="coerce")
    df = df.dropna(subset=["timestamp"])
    
    # Rename columns as needed
    rename_dict = {
        "accelerometerX": "acc_x",
        "accelerometerY": "acc_y",
        "accelerometerZ": "acc_z",
        "gyroX": "gyro_x",
        "gyroY": "gyro_y",
        "gyroZ": "gyro_z",
        "potholes": "pothole_label",
    }
    df = df.rename(columns=rename_dict)
    
    # Ensure required sensor columns exist
    for col in ["acc_x", "acc_y", "acc_z", "gyro_x", "gyro_y", "gyro_z", "pothole_label", "speed"]:
        if col not in df.columns:
            print(f"⚠️ Column '{col}' not found. Filling with zeros.")
            df[col] = 0

    df["acc_x_raw"] = df["acc_x"].copy()

    def apply_kalman_filter(series, process_variance=1e-5, measurement_variance=1e-2):
        n = len(series)
        estimates = np.zeros(n)
        error_estimate = 1.0
        error_measure = measurement_variance
        for i in range(n):
            error_estimate += process_variance
            kalman_gain = error_estimate / (error_estimate + error_measure)
            estimate = series[i] if i == 0 else estimates[i - 1]
            estimate += kalman_gain * (series[i] - estimate)
            error_estimate = (1 - kalman_gain) * error_estimate
            estimates[i] = estimate
        return estimates

    sensor_cols = ["acc_x", "acc_y", "acc_z", "gyro_x", "gyro_y", "gyro_z", "speed"]
    for col in sensor_cols:
        if col in df.columns:
            filtered = apply_kalman_filter(df[col].values, process_variance, measurement_variance)
            if len(filtered) >= sg_window_length:
                try:
                    df[col] = savgol_filter(filtered, window_length=sg_window_length, polyorder=sg_polyorder, mode="nearest")
                except Exception as e:
                    print(f"⚠️ Savitzky-Golay filter failed on {col}: {e}")
                    df[col] = filtered
            else:
                df[col] = filtered

    # Engineered features
    df["acc_magnitude"] = np.linalg.norm(df[["acc_x", "acc_y", "acc_z"]], axis=1)
    df["gyro_magnitude"] = np.linalg.norm(df[["gyro_x", "gyro_y", "gyro_z"]], axis=1)
    time_diff = df["timestamp"].diff().dt.total_seconds().fillna(1)
    df["jerk"] = np.gradient(df["acc_magnitude"], time_diff)
    df["speed_diff"] = df["speed"].diff().fillna(0)
    df["speed_jerk"] = np.gradient(df["speed"], time_diff)
    df["relative_acceleration"] = df["acc_magnitude"] / (df["speed"] + 1e-5)
    df["speed_acc_ratio"] = df["speed_diff"] / (df["acc_magnitude"] + 1e-5)

    df.replace([np.inf, -np.inf], np.nan, inplace=True)
    df = df.ffill().bfill().dropna()

    scaler = RobustScaler()
    cols_to_scale = sensor_cols + ["acc_magnitude", "gyro_magnitude", "jerk", "speed_diff", "speed_jerk"]
    df[cols_to_scale] = scaler.fit_transform(df[cols_to_scale])

    mean_val = np.mean(df["acc_magnitude"])
    std_val = np.std(df["acc_magnitude"])
    z_scores = (df["acc_magnitude"] - mean_val) / (std_val + 1e-8)
    df["z_anomaly"] = (np.abs(z_scores) > 3).astype(int)
    df["z_score"] = z_scores
    df["z_diff"] = df["z_score"].diff().fillna(0)
    df["z_diff_anomaly"] = (np.abs(df["z_diff"]) > 2).astype(int)

    window_size = 50
    df["rolling_speed_mean"] = df["speed"].rolling(window=window_size, min_periods=1).mean()
    df["rolling_speed_std"] = df["speed"].rolling(window=window_size, min_periods=1).std()
    df["speed_anomaly"] = (np.abs(df["speed"] - df["rolling_speed_mean"]) > 3 * df["rolling_speed_std"]).astype(int)
    df["speed_zero_flag"] = (df["speed"] < 0.1).astype(int)

    print("✅ Shape after cleaning:", df.shape)
    return df

# -----------------------------------------------------------------------------
# Step 6: Sliding Window Feature Extraction
def extract_sliding_window_features(df, window_size=50, step=25):
    feature_list = []
    for start in range(0, len(df) - window_size + 1, step):
        window = df.iloc[start: start + window_size].copy()
        center_idx = window_size // 2

        # Flatten the 3-axis sensor data for accelerometer and gyroscope
        acc_values = window[["acc_x", "acc_y", "acc_z"]].values.flatten()
        gyro_values = window[["gyro_x", "gyro_y", "gyro_z"]].values.flatten()

        features = {
            "timestamp": window["timestamp"].iloc[center_idx],
            "latitude": window["latitude"].iloc[center_idx],
            "longitude": window["longitude"].iloc[center_idx],
            "acc_mean": np.mean(acc_values),
            "acc_std": np.std(acc_values),
            "acc_min": np.min(acc_values),
            "acc_max": np.max(acc_values),
            "acc_skew": skew(acc_values, nan_policy="omit"),
            "acc_kurtosis": kurtosis(acc_values, nan_policy="omit"),
            "gyro_mean": np.mean(gyro_values),
            "gyro_std": np.std(gyro_values),
            "gyro_min": np.min(gyro_values),
            "gyro_max": np.max(gyro_values),
            "gyro_skew": skew(gyro_values, nan_policy="omit"),
            "gyro_kurtosis": kurtosis(gyro_values, nan_policy="omit"),
            "speed": window["speed"].mean(),
        }

        window["jerk"] = window["acc_z"].diff().fillna(0)
        window["gyro_jerk"] = window["gyro_z"].diff().fillna(0)
        features.update({
            "jerk_mean": window["jerk"].mean(),
            "jerk_std": window["jerk"].std(),
            "gyro_jerk_mean": window["gyro_jerk"].mean(),
            "gyro_jerk_std": window["gyro_jerk"].std(),
        })

        acc_fft = np.abs(fft(window["acc_z"].values))[: window_size // 2]
        gyro_fft = np.abs(fft(window["gyro_z"].values))[: window_size // 2]
        f_acc, Pxx_acc = welch(window["acc_z"].values, fs=50, nperseg=window_size)
        f_gyro, Pxx_gyro = welch(window["gyro_z"].values, fs=50, nperseg=window_size)
        features.update({
            "acc_fft_mean": np.nan_to_num(np.mean(acc_fft)),
            "acc_fft_max": np.nan_to_num(np.max(acc_fft)),
            "gyro_fft_mean": np.nan_to_num(np.mean(gyro_fft)),
            "gyro_fft_max": np.nan_to_num(np.max(gyro_fft)),
            "psd_acc_max": np.nan_to_num(np.max(Pxx_acc)),
            "psd_gyro_max": np.nan_to_num(np.max(Pxx_gyro)),
        })

        z_score = (window["acc_z"] - window["acc_z"].mean()) / (window["acc_z"].std() + 1e-8)
        features.update({
            "z_anomaly_rate": (np.abs(z_score) > 2).sum() / len(window),
            "gyro_z_anomaly_rate": ((np.abs(window["gyro_z"] - window["gyro_z"].mean()) > 2 * window["gyro_z"].std()).sum()) / len(window),
            "speed_anomaly_rate": (window["speed"] < 5).sum() / len(window),
        })

        rolling_size = min(len(window), 5)
        features.update({
            "rolling_acc_mean": window["acc_z"].rolling(rolling_size).mean().iloc[-1],
            "rolling_acc_std": window["acc_z"].rolling(rolling_size).std().iloc[-1],
            "rolling_speed_mean": window["speed"].rolling(rolling_size).mean().iloc[-1],
            "rolling_speed_std": window["speed"].rolling(rolling_size).std().iloc[-1],
        })

        features["pothole_label"] = window["pothole_label"].iloc[center_idx]
        # Record the center index relative to the original df
        features["center_index"] = start + center_idx
        feature_list.append(features)
    return pd.DataFrame(feature_list)

# -----------------------------------------------------------------------------
# Step 7: Create Sequences for Model Input (and record center indices)
def create_sequences(features_df, feature_columns, sequence_length=10):
    features_df = features_df.sort_values(by="timestamp").reset_index(drop=True)
    X_seq = []
    center_indices = []
    for i in range(len(features_df) - sequence_length + 1):
        window_seq = features_df.iloc[i: i + sequence_length][feature_columns].values
        X_seq.append(window_seq)
        center_indices.append(features_df.iloc[i + sequence_length // 2]["center_index"])
    return np.array(X_seq), features_df, center_indices

# -----------------------------------------------------------------------------
# Step 8: Load the Pretrained Model from Azure ML
def load_model_from_azure_fn(model_name):
    try:
        run = Run.get_context()
        ws = run.experiment.workspace
        model = Model(ws, name=model_name)
        model_path = model.download(target_dir="./model", exist_ok=True)
        print(f"[INFO] Model downloaded to: {model_path}")
        # Use tf.saved_model.load to load the model for inference
        return tf.saved_model.load(model_path)
    except Exception as e:
        print(f"[ERROR] Error loading model: {e}", file=sys.stderr)
        sys.exit(1)

# -----------------------------------------------------------------------------
# Step 9: Run Inference Using the Pretrained Model
def run_inference(model, X_seq):
    print(f"[INFO] Inference input shape: {X_seq.shape}, dtype: {X_seq.dtype}")
    try:
        # Ensure input is float32
        X_seq = X_seq.astype(np.float32)
        predictions = model(X_seq)
        if isinstance(predictions, tf.Tensor):
            predictions = predictions.numpy()
        print(f"[DEBUG] Raw predictions shape: {predictions.shape}")
        
        # If showgraphs flag is set, plot histogram of raw prediction scores
        if config.show_graphs:
            plt.figure(figsize=(8, 6))
            plt.hist(predictions.flatten(), bins=50, color='skyblue', edgecolor='black')
            plt.xlabel("Raw Prediction Probability")
            plt.ylabel("Frequency")
            plt.title("Distribution of Raw Model Predictions")
            plt.show()
        return predictions
    except Exception as e:
        print(f"[ERROR] Error during model inference: {e}", file=sys.stderr)
        sys.exit(1)

# -----------------------------------------------------------------------------
# Step 10: Aggregate Overlapping Predictions and Save to CSV
def aggregate_predictions(center_indices, predictions):
    agg_dict = {}
    for idx, pred in zip(center_indices, predictions.flatten()):
        if idx not in agg_dict:
            agg_dict[idx] = []
        agg_dict[idx].append(pred)
    # Aggregate by averaging
    aggregated = {idx: np.mean(preds) for idx, preds in agg_dict.items()}
    return aggregated

# Alternative aggregation: use maximum instead of averaging
def aggregate_predictions_max(center_indices, predictions):
    agg_dict = {}
    for idx, pred in zip(center_indices, predictions.flatten()):
        if idx not in agg_dict:
            agg_dict[idx] = []
        agg_dict[idx].append(pred)
    aggregated = {idx: np.max(preds) for idx, preds in agg_dict.items()}
    return aggregated

def save_aggregated_predictions(features_df, aggregated_preds, output_folder, filename="predictions.csv"):
    inserted_time = datetime.utcnow().strftime("%Y-%m-%d %H:%M:%S")
    rows = []
    for idx, agg_pred in aggregated_preds.items():
        try:
            meta = features_df[features_df["center_index"] == idx].iloc[0]
        except Exception as e:
            print(f"[WARN] Could not find metadata for center index {idx}: {e}")
            continue
        # Adjust threshold as needed; here 0.01817 is used
        binary_outcome = int(agg_pred > 0.01817)
        row = {
            "id": idx,
            "timestamp": meta["timestamp"],
            "latitude": meta["latitude"],
            "longitude": meta["longitude"],
            "predicted_probability": agg_pred,
            "predicted": binary_outcome,
            "inserted_at": inserted_time
        }
        rows.append(row)
    pred_df = pd.DataFrame(rows)
    potholes_df = pred_df[pred_df["predicted"] == 1]
    if potholes_df.empty:
        print("[WARN] No potholes detected. Saving full predictions.")
        final_df = pred_df
    else:
        final_df = potholes_df

    os.makedirs(output_folder, exist_ok=True)
    output_path = os.path.join(output_folder, filename)
    final_df.to_csv(output_path, index=False)
    print(f"[INFO] Aggregated predictions saved to {output_path}")

# -----------------------------------------------------------------------------
# Step 11: Main Execution for Inference Pipeline
def main():
    # Load and preprocess raw sensor data
    preprocess_result = preprocess_input(str(config.input_file))
    if preprocess_result is None:
        sys.exit("[ERROR] Failed to load input data.")
    sensor_series, df_raw = preprocess_result

    try:
        df_clean = load_and_preprocess_df(df_raw,
                                          process_variance=1e-5,
                                          measurement_variance=1e-2,
                                          sg_window_length=21,
                                          sg_polyorder=3)
    except Exception as e:
        sys.exit(f"[ERROR] Preprocessing failed: {e}")
    print("Processed data shape:", df_clean.shape)

    # Extract sliding window engineered features (returns a DataFrame with metadata)
    features_df = extract_sliding_window_features(df_clean, window_size=50, step=25)
    print("Extracted features shape:", features_df.shape)

    # Define the 30 engineered feature columns in same order as training
    feature_columns = [
        "acc_mean", "acc_std", "acc_min", "acc_max", "acc_skew", "acc_kurtosis",
        "jerk_mean", "jerk_std", "gyro_mean", "gyro_std", "gyro_min", "gyro_max",
        "gyro_skew", "gyro_kurtosis", "gyro_jerk_mean", "gyro_jerk_std",
        "acc_fft_mean", "acc_fft_max", "gyro_fft_mean", "gyro_fft_max",
        "psd_acc_max", "psd_gyro_max", "z_anomaly_rate", "gyro_z_anomaly_rate",
        "speed_anomaly_rate", "rolling_acc_mean", "rolling_acc_std",
        "rolling_speed_mean", "rolling_speed_std", "speed"
    ]
    X_seq, features_df_sorted, center_indices = create_sequences(features_df, feature_columns, sequence_length=args.sequence_length)
    print("Sequence shape:", X_seq.shape)
    print(f"Center indices (first 10): {center_indices[:10]}")

    # Load the pretrained model using Azure ML
    model = load_model_from_azure_fn(config.model_name)

    # Run inference to obtain raw predictions
    raw_predictions = run_inference(model, X_seq)

    # Aggregate overlapping predictions using averaging; alternatively, you can use aggregate_predictions_max()
    aggregated_preds = aggregate_predictions(center_indices, raw_predictions)
    print(f"[INFO] Aggregated predictions for {len(aggregated_preds)} center indices.")

    # Save aggregated predictions to the output folder
    save_aggregated_predictions(features_df_sorted, aggregated_preds, str(config.output_folder))

if __name__ == "__main__":
    main()
