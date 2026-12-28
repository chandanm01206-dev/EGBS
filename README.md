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

### Run the Website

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

## REST API Endpoints

- `GET /api/health` — Server and SQLite database status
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
