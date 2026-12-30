# Electricity Bill Generation System (EBGS)

A Java 17 Electricity Bill Generation System featuring both an interactive console CLI and an embedded web portal backed by SQLite persistence.

## Features

- **Consumer Management**: Register consumers (`DOMESTIC` or `COMMERCIAL`), edit details, search by ID/name/meter number, filter by category, and delete accounts.
- **Usage & Validation**: Record electricity units consumed with `InvalidUnitException` validation rejecting negative inputs.
- **Slab-Wise Billing Calculation**:
  - **Domestic**: Rs 3/unit (0–100), Rs 5/unit (101–300), Rs 7/unit (>300) + Rs 50 fixed charge.
  - **Commercial**: Rs 6/unit (0–100), Rs 8/unit (101–300), Rs 10/unit (>300) + Rs 150 fixed charge.
- **Itemized Invoices & Reports**: View/print itemized slab invoices, filter high-consumption accounts (>300 units), run batch recalculations, and export CSV summary reports.
- **SQLite Persistence**: Shared relational database (`data/ebgs.db`) keeps both CLI and web interfaces synchronized.

## Quick Start (Windows)

### Run the Website Locally

```powershell
cd "c:\projects\EGBS - Copy"
.\run-web.bat
```

Then open `http://localhost:8080` in your browser (or pass `--port=8081`).

### Run the Console CLI

```powershell
cd "c:\projects\EGBS - Copy"
.\run-cli.bat
```

### Build Only

```powershell
.\build.bat
```

## 24/7 Cloud Hosting (Docker / Render / Railway / Fly.io)

This repository includes a multi-stage `Dockerfile`, `render.yaml`, and `railway.toml`. `WebServer` automatically reads the cloud provider's `PORT` environment variable and binds to `0.0.0.0` when running in a container or PaaS environment.

> **SQLite Persistence Note:** Container filesystems reset on redeploy unless you attach a persistent volume mounted at `/app/data` (with `EBGS_DB_PATH=/app/data/ebgs.db`).

### Option 1: Deploy on Render (via `render.yaml`)

1. Push this repository to GitHub.
2. Open [Render Dashboard](https://dashboard.render.com/) -> **New +** -> **Blueprint** (or **Web Service** -> **Docker**).
3. Select your `EGBS` GitHub repository (`render.yaml` configures Docker runtime and `/api/health` automatically).
4. Optional for persistent SQLite data across redeploys: on a paid Render plan, attach a **Disk** mounted at `/app/data`.

### Option 2: Deploy on Railway (via `railway.toml`)

1. Open [Railway](https://railway.app/) -> **New Project** -> **Deploy from GitHub repo** -> select `EGBS`.
2. Railway automatically builds using `Dockerfile` and checks `/api/health`.
3. Add a **Volume** mounted at `/app/data` to preserve `ebgs.db` across deployments.

### Option 3: Deploy on Fly.io

```bash
fly launch
fly volumes create ebgs_data --size 1
# Mount ebgs_data at /app/data in fly.toml, then:
fly deploy
```

### Run Locally with Docker

```bash
docker build -t ebgs-web .
docker run -d --name ebgs-web -p 8080:8080 -v ebgs_data:/app/data ebgs-web
```

## REST API Endpoints

- `GET /api/health` — Server and SQLite database status (`200` healthy / `503` unhealthy)
- `GET /api/consumers` — List/filter consumers (`q`, `type`, `highConsumption`)
- `POST /api/consumers` — Create a consumer
- `GET /api/consumers/{id}` — Fetch consumer bill & slab breakdown
- `PUT /api/consumers/{id}` — Update consumer details
- `DELETE /api/consumers/{id}` — Delete consumer
- `POST /api/consumers/{id}/usage` — Record units consumed
- `POST /api/consumers/{id}/calculate` — Calculate individual bill
- `GET /api/high-consumption` — List consumers exceeding 300 units
- `GET /api/report` — Fetch current billing summary
- `POST /api/report/generate` — Recalculate all pending bills & generate summary
- `POST /api/seed` — Load 5 sample consumers
