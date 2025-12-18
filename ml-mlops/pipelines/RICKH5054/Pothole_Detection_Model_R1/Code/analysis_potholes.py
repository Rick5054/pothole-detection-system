import os
import json
import argparse
import warnings
from pathlib import Path

import pkg_resources
import sys
import pandas as pd
import numpy as np

from scipy.signal import savgol_filter, welch
from scipy.fft import fft
from scipy.stats import skew, kurtosis

from sklearn.model_selection import train_test_split
from sklearn.preprocessing import RobustScaler
from sklearn.utils import class_weight
from sklearn.metrics import classification_report, confusion_matrix

from imblearn.over_sampling import ADASYN

import matplotlib.pyplot as plt
import seaborn as sns

import tensorflow as tf
from tensorflow.keras import layers
import tensorflow_addons as tfa

from skopt.space import Real, Integer, Categorical
from skopt import gp_minimize

from azureml.core import Workspace, Run

# Removed the transformation import since it is no longer needed.
# from transformation import SelectBestPercFeats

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
# Step 1: Setup argparse for CLI arguments (for both preprocessing and evaluation)
parser = argparse.ArgumentParser()
parser.add_argument("--pothole_code", type=str, default="potholedetection", help="Model name or code for pothole detection")
parser.add_argument("--input_file", type=str, required=True, help="Full path to the input CSV file")
# We use --output_folder for folder terminology
parser.add_argument("--output_folder", type=str, required=True, help="Path where output results will be saved (AzureML OutputFileDatasetConfig)")
parser.add_argument("--showgraphs", action="store_true", help="Whether to show plots during evaluation")
parser.add_argument("--sequence_length", type=int, default=10, help="Sequence length used for feature extraction")
args, _ = parser.parse_known_args()

# -----------------------------------------------------------------------------
# Step 2: Define the Config class using pathlib
class Config:
    def __init__(self, input_file, output_folder, pothole_code, show_graphs):
        self.input_file = Path(input_file)
        self.output_folder = Path(output_folder)
        self.pothole_code = pothole_code
        self.show_graphs = show_graphs

        # Ensure output folder exists (if running locally; if mounted in Azure ML, it usually exists)
        try:
            self.output_folder.mkdir(parents=True, exist_ok=True)
        except Exception as e:
            print(f"⚠️ Could not create output folder: {e}")

        print("✅ Config instance created.")
        print("📄 Input file path:", self.input_file.resolve())
        print("🛣️ Pothole code:", self.pothole_code)
        print("📤 Output folder:", self.output_folder.resolve())
        print("📊 Show graphs:", self.show_graphs)

        if not self.input_file.exists():
            raise FileNotFoundError(f"❌ Input file not found: {self.input_file}")

    @property
    def input_file_path(self):
        return self.input_file

# -----------------------------------------------------------------------------
# Step 3: Create a Config instance
config = Config(
    input_file=args.input_file,
    output_folder=args.output_folder,
    pothole_code=args.pothole_code,
    show_graphs=args.showgraphs,
)

# -----------------------------------------------------------------------------
# Step 4: Use input file path (Assume Azure ML workspace run context provides workspace info)
print("✅ Azure ML workspace context assumed (provided by the run context).")
file_path = str(config.input_file_path)
print("Using input file path:", file_path)

# -----------------------------------------------------------------------------
# Step 5: Define Functions for Preprocessing
def load_sensor_csv(file_path):
    if not os.path.exists(file_path):
        print(f"❌ File not found: {file_path}")
        return None
    try:
        df = pd.read_csv(file_path)
        df["source_file"] = os.path.basename(file_path)
        if "accelerometerX" in df.columns:
            df.rename(columns={"accelerometerX": "acc_x_raw"}, inplace=True)
        print(f"✅ Data loaded. Shape: {df.shape}")
        return df
    except Exception as e:
        print(f"❌ Error reading {file_path}: {e}")
        return None

# Global variable to hold the combined data across runs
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

# -----------------------------------------------------------------------------
# Step 6: Main Preprocessing Flow
def preprocess_input():
    df = load_sensor_csv(file_path)
    if df is None:
        return None
    combined_df = merge_combined_data(df)
    try:
        sensor_series = get_sensor_series(combined_df)
    except ValueError as ve:
        print(f"❌ {ve}")
        return None
    print("📋 Columns in dataset:")
    print(combined_df.columns.tolist())
    return sensor_series, combined_df

if __name__ == "__main__":
    result = preprocess_input()
    if result is not None:
        sensor_series, combined_df = result

    try:
        combined_data
    except NameError:
        raise Exception("combined_data is not defined. Please load your sensor data.")

    # -----------------------------------------------------------------------------
    # Step 7: Tuning and Feature Extraction
    def tuning_cost(params):
        process_variance, measurement_variance, sg_window_length, sg_polyorder = params
        sg_window_length = int(sg_window_length)
        if sg_window_length % 2 == 0:
            sg_window_length += 1
        sg_polyorder = int(sg_polyorder)
        if sg_polyorder >= sg_window_length:
            return 1e6

        def apply_kalman_filter(series, process_variance=1e-5, measurement_variance=1e-2):
            n = len(series)
            estimates = np.zeros(n)
            error_estimate = 1.0
            for i in range(n):
                error_estimate += process_variance
                kalman_gain = error_estimate / (error_estimate + measurement_variance)
                estimate = series[i] if i == 0 else estimates[i - 1]
                estimate += kalman_gain * (series[i] - estimate)
                error_estimate = (1 - kalman_gain) * error_estimate
                estimates[i] = estimate
            return estimates

        df_local = combined_data.copy()
        sensor_cols = ["acc_x", "acc_y", "acc_z", "gyro_x", "gyro_y", "gyro_z", "speed"]
        for col in sensor_cols:
            if col in df_local.columns:
                filtered = apply_kalman_filter(df_local[col].values, process_variance, measurement_variance)
                if len(filtered) >= sg_window_length:
                    try:
                        df_local[col] = savgol_filter(filtered, window_length=sg_window_length, polyorder=sg_polyorder, mode="nearest")
                    except Exception as e:
                        return 1e6
                else:
                    df_local[col] = filtered

        kalman_filtered = apply_kalman_filter(sensor_series, process_variance, measurement_variance)
        try:
            sg_filtered = savgol_filter(kalman_filtered, window_length=sg_window_length, polyorder=sg_polyorder, mode="nearest")
        except Exception as e:
            return 1e6

        residual = sensor_series - sg_filtered
        mae = np.mean(np.abs(residual))
        nis = np.mean(((sensor_series - sg_filtered) ** 2) / measurement_variance)
        nis_error = np.abs(nis - 1)
        if np.isnan(mae) or np.isnan(nis) or np.isnan(nis_error) or np.isinf(mae) or np.isinf(nis) or np.isinf(nis_error):
            return 1e6
        return mae + nis_error

    space = [
        Real(1e-6, 1e-3, prior="log-uniform", name="process_variance"),
        Real(1e-3, 1e-1, prior="log-uniform", name="measurement_variance"),
        Integer(7, 51, name="sg_window_length"),
        Integer(1, 5, name="sg_polyorder"),
    ]
    result_optimization = gp_minimize(tuning_cost, space, n_calls=50, random_state=42)
    opt_process_variance = result_optimization.x[0]
    opt_measurement_variance = result_optimization.x[1]
    opt_sg_window_length = int(result_optimization.x[2])
    if opt_sg_window_length % 2 == 0:
        opt_sg_window_length += 1
    opt_sg_polyorder = int(result_optimization.x[3])

    print("\nOptimized Filtering Parameters:")
    print(" Process Variance:", opt_process_variance)
    print(" Measurement Variance:", opt_measurement_variance)
    print(" SG Window Length:", opt_sg_window_length)
    print(" SG Polyorder:", opt_sg_polyorder)

    # -----------------------------------------------------------------------------
    # Step 8: Feature Extraction
    def load_and_preprocess_df(df, process_variance=1e-5, measurement_variance=1e-2, sg_window_length=21, sg_polyorder=3):
        df = df.dropna(subset=["latitude", "longitude", "speed"])
        df = df[np.isfinite(df["latitude"]) & np.isfinite(df["longitude"]) & np.isfinite(df["speed"])]
        df["timestamp"] = pd.to_datetime(df["timestamp"], unit="s", errors="coerce")
        df = df.dropna(subset=["timestamp"])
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
        required_cols = ["acc_x", "acc_y", "acc_z", "gyro_x", "gyro_y", "gyro_z", "pothole_label", "speed"]
        for col in required_cols:
            if col not in df.columns:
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
                    df[col] = savgol_filter(filtered, window_length=sg_window_length, polyorder=sg_polyorder, mode="nearest")
                else:
                    df[col] = filtered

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

    def extract_sliding_window_features(df, window_size=50, step=25):
        feature_list = []
        for start in range(0, len(df) - window_size + 1, step):
            window = df.iloc[start: start + window_size].copy()
            center_idx = window_size // 2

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
            feature_list.append(features)
        return pd.DataFrame(feature_list)

    def create_sequences(features_df, feature_columns, sequence_length=10):
        features_df = features_df.sort_values(by="timestamp").reset_index(drop=True)
        X_seq = [features_df.iloc[i: i + sequence_length][feature_columns].values for i in range(len(features_df) - sequence_length + 1)]
        return np.array(X_seq), features_df

    # Preprocess data using optimized filtering parameters
    combined_data_processed = load_and_preprocess_df(
        combined_data,
        process_variance=opt_process_variance,
        measurement_variance=opt_measurement_variance,
        sg_window_length=opt_sg_window_length,
        sg_polyorder=opt_sg_polyorder,
    )
    print("Processed data shape:", combined_data_processed.shape)

    features_df = extract_sliding_window_features(combined_data_processed, window_size=50, step=25)
    print("Extracted features shape:", features_df.shape)

    feature_columns = [
        "acc_mean", "acc_std", "acc_min", "acc_max", "acc_skew", "acc_kurtosis",
        "jerk_mean", "jerk_std", "gyro_mean", "gyro_std", "gyro_min", "gyro_max",
        "gyro_skew", "gyro_kurtosis", "gyro_jerk_mean", "gyro_jerk_std",
        "acc_fft_mean", "acc_fft_max", "gyro_fft_mean", "gyro_fft_max",
        "psd_acc_max", "psd_gyro_max", "z_anomaly_rate", "gyro_z_anomaly_rate",
        "speed_anomaly_rate", "rolling_acc_mean", "rolling_acc_std",
        "rolling_speed_mean", "rolling_speed_std", "speed"
    ]
    sequence_length = args.sequence_length
    X_seq, features_df = create_sequences(features_df, feature_columns, sequence_length=sequence_length)
    print("Sequence shape:", X_seq.shape)

    # -----------------------------------------------------------------------------
    # Step 7: Create Labels and Train-Test Split
    y_seq = []
    for i in range(len(features_df) - sequence_length + 1):
        seq = features_df.iloc[i: i + sequence_length]
        y_seq.append(1 if seq["pothole_label"].max() >= 1 else 0)
    y_seq = np.array(y_seq)
    print("Labels shape:", y_seq.shape)

    X_train_seq, X_val_seq, y_train_seq, y_val_seq = train_test_split(X_seq, y_seq, test_size=0.2, random_state=42)

    # -----------------------------------------------------------------------------
    # Step 8: Apply ADASYN Resampling on Training Data
    adasyn = ADASYN(sampling_strategy=1.0, random_state=42)
    X_train_resampled, y_train_resampled = adasyn.fit_resample(
        X_train_seq.reshape(X_train_seq.shape[0], -1), y_train_seq
    )
    X_train_resampled = X_train_resampled.reshape(-1, X_train_seq.shape[1], X_train_seq.shape[2])

    class_weights_seq = class_weight.compute_class_weight("balanced", classes=np.unique(y_train_seq), y=y_train_seq)
    class_weights_seq = dict(enumerate(class_weights_seq))
    print("Train sequence shape:", X_train_seq.shape, "Validation sequence shape:", X_val_seq.shape)

    # -----------------------------------------------------------------------------
    # Step 9: Build, Train and Evaluate the Hybrid Model
    def build_optimized_hybrid_model(input_shape):
        inputs = tf.keras.Input(shape=input_shape)
        x = layers.Conv1D(filters=128, kernel_size=3, activation="relu", padding="same")(inputs)
        x = layers.BatchNormalization()(x)
        x = layers.MaxPooling1D(pool_size=2)(x)
        x = layers.Dropout(0.3)(x)
        x = layers.Bidirectional(layers.LSTM(64, return_sequences=True, dropout=0.3))(x)
        x = layers.Bidirectional(layers.LSTM(64, dropout=0.3))(x)
        x = layers.Dense(64, activation="relu")(x)
        x = layers.BatchNormalization()(x)
        x = layers.Dropout(0.4)(x)
        outputs = layers.Dense(1, activation="sigmoid")(x)
        model = tf.keras.Model(inputs, outputs)
        focal_loss = tfa.losses.SigmoidFocalCrossEntropy()
        model.compile(
            optimizer=tf.keras.optimizers.Adam(learning_rate=0.0005),
            loss=focal_loss,
            metrics=["accuracy", tf.keras.metrics.Recall(name="recall"), tf.keras.metrics.Precision(name="precision")],
            steps_per_execution=1,
        )
        return model

    input_shape = (X_train_resampled.shape[1], X_train_resampled.shape[2])
    hybrid_model = build_optimized_hybrid_model(input_shape)
    history = hybrid_model.fit(
        X_train_resampled,
        y_train_resampled,
        epochs=50,
        batch_size=64,
        validation_data=(X_val_seq, y_val_seq),
        verbose=1,
    )
    loss, acc, recall, precision = hybrid_model.evaluate(X_val_seq, y_val_seq, verbose=0)
    print("\n📝 **Model Evaluation:**")
    print(f"🔹 Loss: {loss:.4f}")
    print(f"🔹 Accuracy: {acc:.4f}")
    print(f"🔹 Recall: {recall:.4f}")
    print(f"🔹 Precision: {precision:.4f}")

    y_pred_prob = hybrid_model.predict(X_val_seq).flatten()
    y_pred = (y_pred_prob >= 0.5).astype(int)
    print("\n📌 **Classification Report:**")
    print(classification_report(y_val_seq, y_pred))

    # -----------------------------------------------------------------------------
    # Step 10: Save Model Evaluation Results
    import matplotlib.pyplot as plt
    import seaborn as sns
    from sklearn.metrics import classification_report, confusion_matrix

    def save_model_evaluation_results(model, history, X_val, y_val, config, threshold=0.5, model_name="CNN-BiLSTM"):
        loss, acc, recall, precision = model.evaluate(X_val, y_val, verbose=0)
        y_pred_prob = model.predict(X_val).flatten()
        y_pred = (y_pred_prob >= threshold).astype(int)
        report = classification_report(y_val, y_pred, output_dict=True)
        cm = confusion_matrix(y_val, y_pred)
        results = {
            "loss": float(loss),
            "accuracy": float(acc),
            "precision": float(precision),
            "recall": float(recall),
            "threshold": threshold,
            "classification_report": report,
            "confusion_matrix": cm.tolist(),
        }
        json_path = config.output_folder / f"{model_name}_evaluation_results.json"
        with open(json_path, "w") as f:
            json.dump(results, f, indent=4)
        print(f"📁 Saved evaluation results to: {json_path}")

        cm_path = config.output_folder / f"{model_name}_confusion_matrix.png"
        plt.figure(figsize=(6,5))
        sns.heatmap(cm, annot=True, fmt="d", cmap="Blues", xticklabels=["Non-Pothole", "Pothole"], yticklabels=["Non-Pothole", "Pothole"])
        plt.xlabel("Predicted")
        plt.ylabel("Actual")
        plt.title(f"{model_name} Confusion Matrix")
        plt.tight_layout()
        plt.savefig(cm_path)
        if config.show_graphs:
            plt.show()
        plt.close()

        curve_path = config.output_folder / f"{model_name}_training_curves.png"
        plt.figure(figsize=(12,4))
        plt.subplot(1,2,1)
        plt.plot(history.history["loss"], label="Train Loss", color="blue")
        plt.plot(history.history["val_loss"], label="Val Loss", color="red")
        plt.title("Loss Curve")
        plt.xlabel("Epoch")
        plt.ylabel("Loss")
        plt.legend()
        plt.subplot(1,2,2)
        plt.plot(history.history["accuracy"], label="Train Accuracy", color="blue")
        plt.plot(history.history["val_accuracy"], label="Val Accuracy", color="red")
        plt.title("Accuracy Curve")
        plt.xlabel("Epoch")
        plt.ylabel("Accuracy")
        plt.legend()
        plt.tight_layout()
        plt.savefig(curve_path)
        if config.show_graphs:
            plt.show()
        plt.close()
        print(f"📉 Saved training curves to: {curve_path}")

    save_model_evaluation_results(
        model=hybrid_model,
        history=history,
        X_val=X_val_seq,
        y_val=y_val_seq,
        config=config,
        threshold=0.5,
        model_name="CNN-BiLSTM",
    )

# -----------------------------------------------------------------------------  
# Step 11: Save Model using Native TensorFlow Save (No MLflow)

import os
import shutil
import tensorflow as tf

# Paths
output_results_path = os.path.join(args.output_folder, "cnn_bilstm_results")
final_model_dir = os.path.join("./outputs", "model")  # <-- Key for AzureML
temp_model_dir = "./model_temp"

# Ensure clean directories
os.makedirs(output_results_path, exist_ok=True)
os.makedirs(temp_model_dir, exist_ok=True)
os.makedirs(final_model_dir, exist_ok=True)

# Save Model Locally
tf.keras.models.save_model(hybrid_model, temp_model_dir, save_format="tf")
print(f"✅ Model saved locally at: {temp_model_dir}")

# Copy to AzureML Outputs folder
shutil.copytree(temp_model_dir, final_model_dir, dirs_exist_ok=True)
print(f"✅ Model copied to AzureML Outputs at: {final_model_dir}")

