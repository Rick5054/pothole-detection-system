# Azure Cloud Architecture (MLOps)

This section documents the Azure-based cloud infrastructure used for the pothole detection system.
The deployment is production-oriented and was used for real batch inference, event-driven ingestion,
and model execution.

---

## 🔷 Azure Resource Group Overview

<p align="center">
  <img src="image/resource-group-overview.png" width="95%">
</p>

This resource group hosts all core services required for the system:
- Azure Machine Learning Workspace
- Azure Functions
- Event Hub Namespace
- Storage Account
- Container Registry
- Application Insights
- Key Vault

---

## 🔁 Event-Driven Ingestion Pipeline

<p align="center">
  <img src="image/eventhub-pipeline.png" width="90%">
</p>

Sensor data and inference triggers are ingested using **Azure Event Hub**, enabling scalable,
decoupled ingestion from mobile and batch sources.

---

## ⚙️ Azure Function App (Orchestration Layer)

<p align="center">
  <img src="image/function-app.png" width="90%">
</p>

Azure Functions are used to:
- Orchestrate data movement
- Trigger ML batch inference
- Handle pre/post-processing logic

This enables a serverless, cost-efficient execution model.

---

## 🧠 Azure ML Pipeline & Batch Inference

<p align="center">
  <img src="image/azure-ml-pipeline.png" width="95%">
</p>

Azure Machine Learning is used for:
- Managing trained models
- Executing batch inference pipelines
- Isolating compute environments
- Tracking experiments and runs

Batch inference is preferred over real-time endpoints to optimize cost and scalability.

---

## 🔐 Security & Observability

- **Key Vault** for secrets and credentials
- **Managed Identity** for service-to-service authentication
- **Application Insights** for monitoring and diagnostics
- **Log Analytics** for centralized logging

---

## ✅ Design Rationale

- Event-driven ingestion for scalability
- Batch inference for cost efficiency
- Fully serverless orchestration
- Cloud-native MLOps practices
- Separation of compute, storage, and orchestration layers

This architecture is suitable for research deployments, startup pilots, and municipal-scale rollouts.
