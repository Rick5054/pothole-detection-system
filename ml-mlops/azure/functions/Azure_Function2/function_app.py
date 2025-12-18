import os
import json
import logging
import tempfile
import io
import time
from datetime import datetime, timezone, timedelta

import pandas as pd
from azure.storage.blob import BlobServiceClient
from azure.storage.filedatalake import DataLakeServiceClient
from azure.identity import DefaultAzureCredential
from azure.ai.ml import MLClient, Input
from azure.ai.ml.entities import Data
from azure.ai.ml.constants import AssetTypes
from azure.core.exceptions import HttpResponseError, ResourceExistsError
import azure.functions as func
from azure.functions import FunctionApp

app = FunctionApp()

# === Configuration ===
STORAGE_CONN_STR     = os.getenv("AzureWebJobsStorage")
BLOB_CONTAINER_NAME  = os.getenv("BLOB_CONTAINER_NAME", "queueddata")
ADLS_CONN_STR        = os.getenv("ADLS_CONN_STR")
ADLS_FILESYSTEM_NAME = os.getenv("ADLS_FILESYSTEM_NAME", "raw-events")
DATALAKE_CONN_STR    = os.getenv("DATALAKE_CONN_STR")
DATALAKE_FS_NAME     = os.getenv("DATALAKE_CONTAINER_NAME", "final-predictions")

SUBSCRIPTION_ID  = os.getenv("AZURE_SUBSCRIPTION_ID")
RESOURCE_GROUP   = os.getenv("AZURE_RESOURCE_GROUP")
WORKSPACE_NAME   = os.getenv("AZURE_ML_WORKSPACE")
ENDPOINT_NAME    = os.getenv("ENDPOINT_NAME")
DEPLOYMENT_NAME  = os.getenv("ML_DEPLOYMENT_NAME")
SEQUENCE_LENGTH  = int(os.getenv("SEQUENCE_LENGTH", "20"))

# Kolkata timezone
KOLKATA_TZ = timezone(timedelta(hours=5, minutes=30))

# Clients
blob_svc       = BlobServiceClient.from_connection_string(STORAGE_CONN_STR)
blob_container = blob_svc.get_container_client(BLOB_CONTAINER_NAME)

adls_svc = None
adls_fs  = None
if ADLS_CONN_STR:
    adls_svc = DataLakeServiceClient.from_connection_string(ADLS_CONN_STR)
    adls_fs  = adls_svc.get_file_system_client(ADLS_FILESYSTEM_NAME)

credential = DefaultAzureCredential()
ml_client  = MLClient(
    credential=credential,
    subscription_id=SUBSCRIPTION_ID,
    resource_group_name=RESOURCE_GROUP,
    workspace_name=WORKSPACE_NAME
)

# === 1. EventHub → Blob & ADLS Gen2 ===
@app.event_hub_message_trigger(
    arg_name="ev",
    event_hub_name=os.getenv("EVENT_HUB_NAME"),
    connection="EventHubConnection",
    consumer_group=os.getenv("EVENT_HUB_CONSUMER_GROUP")
)
def event_hub_to_blob(ev: func.EventHubEvent):
    body = ev.get_body().decode()
    try:
        data = json.loads(body)
    except json.JSONDecodeError as e:
        logging.error(f"[EventHubToBlob] JSON parse error: {e}")
        return

    records = data if isinstance(data, list) else [data]
    seq_no  = ev.metadata.get("SequenceNumber")

    for rec in records:
        ts_ms = rec.get("timestamp")
        if isinstance(ts_ms, (int, float)):
            dt_utc   = datetime.fromtimestamp(ts_ms/1000.0, tz=timezone.utc)
            dt_local = dt_utc.astimezone(KOLKATA_TZ)
        else:
            dt_local = datetime.now(KOLKATA_TZ)

        date_folder = dt_local.strftime("%Y-%m-%d")
        time_str     = dt_local.strftime("%H%M%S%f")
        raw_uid      = rec.get("userId", "")
        username     = raw_uid.split(",", 1)[0] if "," in raw_uid else (raw_uid or "unknown")
        unique_id    = seq_no or time_str
        blob_path    = f"{date_folder}/{username}/event_{time_str}_{unique_id}.json"
        payload      = json.dumps(rec)

        client = blob_container.get_blob_client(blob_path)
        try:
            client.upload_blob(payload, overwrite=False)
            logging.info(f"[EventHubToBlob] Uploaded: {blob_path}")
        except ResourceExistsError:
            logging.info(f"[EventHubToBlob] Already exists: {blob_path}")

        if adls_fs:
            try:
                fc = adls_fs.get_file_client(blob_path)
                fc.upload_data(payload, overwrite=True)
                logging.info(f"[EventHubToBlob] ADLS upload: {blob_path}")
            except Exception as e:
                logging.error(f"[EventHubToBlob] ADLS upload failed: {e}")

# === 2. Timer → Aggregate & Submit to ML ===
@app.timer_trigger(schedule="0 */1 * * * *", arg_name="mytimer")
def timer_trigger(mytimer: func.TimerRequest):
    records, blob_names = [], []
    for blob in blob_container.list_blobs():
        if not blob.name.endswith(".json"):
            continue
        try:
            raw = blob_container.download_blob(blob.name).readall()
            js  = json.loads(raw)
            records.extend(js if isinstance(js, list) else [js])
            blob_names.append(blob.name)
        except Exception as e:
            logging.error(f"[TimerTrigger] parse failed for {blob.name}: {e}")

    if not records:
        logging.info("[TimerTrigger] No records.")
        return

    df = pd.json_normalize(records)
    expected = [
        "timestamp", "latitude", "longitude", "speed",
        "accelerometerX","accelerometerY","accelerometerZ",
        "gyroX","gyroY","gyroZ"
    ]
    missing = [c for c in expected if c not in df.columns]
    if missing:
        logging.error(f"[TimerTrigger] Missing cols: {missing}")
        return

    df["timestamp"] = df["timestamp"].astype(float) / 1000.0
    df = df.sort_values("timestamp").reset_index(drop=True)
    if len(df) < SEQUENCE_LENGTH:
        logging.warning(f"[TimerTrigger] Only {len(df)} < {SEQUENCE_LENGTH}; skip")
        return

    df = df[expected]
    df.insert(0, "index", range(len(df)))
    df.rename(columns={
        "accelerometerX": "acc_x_raw",
        "accelerometerY": "acc_y_raw",
        "accelerometerZ": "acc_z_raw"
    }, inplace=True)
    df["acc_x"], df["acc_y"], df["acc_z"] = df["acc_x_raw"], df["acc_y_raw"], df["acc_z_raw"]

    ts_local = datetime.now(timezone.utc).strftime("%Y%m%d%H%M%S")
    local_fp = os.path.join(tempfile.gettempdir(), f"input-{ts_local}.csv")
    df.to_csv(local_fp, index=False)

    try:
        ml_data = Data(
            path=local_fp,
            type=AssetTypes.URI_FILE,
            name=f"ml_input_csv_{ts_local}",
            description="Batch CSV",
            datastore="queueddata_datastore"
        )
        uploaded = ml_client.data.create_or_update(ml_data)
        logging.info(f"[TimerTrigger] Data asset: {uploaded.name}")

        job = ml_client.batch_endpoints.invoke(
            endpoint_name=ENDPOINT_NAME,
            deployment_name=DEPLOYMENT_NAME,
            inputs={"input_file": Input(type="uri_file", path=uploaded.path)},
            parameters={"sequence_length": SEQUENCE_LENGTH}
        )
        logging.info(f"[TimerTrigger] Submitted job: {job.name}")

        # delete processed blobs immediately
        for name in blob_names:
            try:
                blob_container.delete_blob(name)
                logging.info(f"[TimerTrigger] Deleted blob: {name}")
            except Exception as e:
                logging.error(f"[TimerTrigger] Delete failed: {e}")

    except HttpResponseError as e:
        logging.error(f"[TimerTrigger] ML invoke error: {e.message}")
    finally:
        try:
            os.remove(local_fp)
        except:
            pass

# === 3. Blob Trigger: Predictions → ADLS with retries ===
@app.blob_trigger(
    arg_name="myblob",
    path="output-location/azureml/{runId}/output_folder/predictions.csv",
    connection="AzureWebJobsStorage"
)
def data_lake_writer(myblob: func.InputStream):
    logging.info(f"[DataLakeWriter] Blob: {myblob.name}")
    raw = myblob.read().decode().strip()
    if not raw:
        logging.warning("[DataLakeWriter] Empty; skip")
        return

    df = pd.read_csv(io.StringIO(raw))
    df["predicted"]   = 1
    kol_tz            = timezone(timedelta(hours=5, minutes=30))
    df["inserted_at"] = datetime.now(kol_tz).strftime("%Y-%m-%d %H:%M:%S %z")
    df = df[["id","timestamp","latitude","longitude","predicted","inserted_at"]]
    out = df.to_csv(index=False).encode()

    if not DATALAKE_CONN_STR:
        logging.error("[DataLakeWriter] No DATALAKE_CONN_STR")
        return

    try:
        dls = DataLakeServiceClient.from_connection_string(DATALAKE_CONN_STR)
        fs  = dls.get_file_system_client(DATALAKE_FS_NAME)

        ts_str    = datetime.now(kol_tz).strftime("%Y%m%d_%H%M%S")
        adls_path = f"predictions/{ts_str}_{os.path.basename(myblob.name)}"
        file_c    = fs.get_file_client(adls_path)

        for attempt in range(3):
            try:
                file_c.upload_data(out, overwrite=True)
                logging.info(f"[DataLakeWriter] Uploaded to ADLS: {adls_path}")
                break
            except Exception as e:
                logging.error(f"[DataLakeWriter] Attempt {attempt+1} failed: {e}")
                time.sleep(2 ** attempt)
        else:
            logging.error(f"[DataLakeWriter] All retries failed for {adls_path}")

    except Exception as e:
        logging.error(f"[DataLakeWriter] ADLS init failed: {e}")