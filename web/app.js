const state = {
    allBills: [],
    filteredBills: [],
    activeTab: "consumers", // "consumers" | "high" | "report"
    typeFilter: "ALL",
    searchQuery: "",
    pendingDeleteId: null,
    lastReport: null
};

const els = {
    dbStatusPill: document.getElementById("db-status-pill"),
    dbStatusText: document.getElementById("db-status-text"),
    kpiTotalConsumers: document.getElementById("kpi-total-consumers"),
    kpiBilledPending: document.getElementById("kpi-billed-pending"),
    kpiTotalUnits: document.getElementById("kpi-total-units"),
    kpiHighCount: document.getElementById("kpi-high-count"),
    kpiGrandTotal: document.getElementById("kpi-grand-total"),
    tabHighBadge: document.getElementById("tab-high-badge"),
    tabs: document.querySelectorAll(".tab"),
    viewConsumers: document.getElementById("view-consumers"),
    viewReport: document.getElementById("view-report"),
    searchInput: document.getElementById("search-input"),
    filterChips: document.querySelectorAll(".chip"),
    consumersTbody: document.getElementById("consumers-tbody"),
    emptyState: document.getElementById("empty-state"),
    emptyTitle: document.getElementById("empty-title"),
    emptySubtitle: document.getElementById("empty-subtitle"),
    reportTbody: document.getElementById("report-tbody"),
    reportTotalsGrid: document.getElementById("report-totals-grid"),
    reportGeneratedMeta: document.getElementById("report-generated-meta"),
    // Modals
    modalConsumer: document.getElementById("modal-consumer"),
    formConsumer: document.getElementById("form-consumer"),
    modalConsumerTitle: document.getElementById("modal-consumer-title"),
    consumerMode: document.getElementById("consumer-mode"),
    consumerId: document.getElementById("consumer-id"),
    consumerIdHint: document.getElementById("consumer-id-hint"),
    consumerName: document.getElementById("consumer-name"),
    consumerMeter: document.getElementById("consumer-meter"),
    consumerType: document.getElementById("consumer-type"),
    consumerTypeWarning: document.getElementById("consumer-type-warning"),
    modalUsage: document.getElementById("modal-usage"),
    formUsage: document.getElementById("form-usage"),
    usageConsumerSelect: document.getElementById("usage-consumer-select"),
    usageUnits: document.getElementById("usage-units"),
    usageAutoCalc: document.getElementById("usage-auto-calc"),
    modalBill: document.getElementById("modal-bill"),
    billInvoiceBody: document.getElementById("bill-invoice-body"),
    modalDelete: document.getElementById("modal-delete"),
    deleteConfirmText: document.getElementById("delete-confirm-text"),
    btnConfirmDelete: document.getElementById("btn-confirm-delete"),
    modalTariff: document.getElementById("modal-tariff"),
    toastContainer: document.getElementById("toast-container")
};

let editingOriginalType = null;

async function apiRequest(url, options = {}) {
    const config = {
        headers: { "Content-Type": "application/json" },
        ...options
    };
    const response = await fetch(url, config);
    const data = await response.json().catch(() => ({}));
    if (!response.ok) {
        throw new Error(data.error || `Request failed (${response.status})`);
    }
    return data;
}

function escapeHtml(value) {
    return String(value ?? "")
        .replace(/&/g, "&amp;")
        .replace(/</g, "&lt;")
        .replace(/>/g, "&gt;")
        .replace(/"/g, "&quot;")
        .replace(/'/g, "&#39;");
}

function formatRs(amount) {
    if (amount === null || amount === undefined) {
        return "—";
    }
    return `Rs ${Number(amount).toFixed(2)}`;
}

function showToast(message, type = "info") {
    const toast = document.createElement("div");
    toast.className = `toast toast-${type}`;
    toast.textContent = message;
    els.toastContainer.appendChild(toast);
    setTimeout(() => {
        toast.remove();
    }, 3600);
}

function openModal(modalEl) {
    modalEl.classList.remove("hidden");
}

function closeModal(modalEl) {
    modalEl.classList.add("hidden");
}

async function refreshHealth() {
    try {
        const health = await apiRequest("/api/health");
        els.dbStatusPill.classList.remove("offline");
        els.dbStatusPill.classList.add("online");
        els.dbStatusText.textContent = `SQLite Ready (${health.consumerCount})`;
        els.dbStatusPill.title = `SQLite database: ${health.dbPath}`;
    } catch {
        els.dbStatusPill.classList.remove("online");
        els.dbStatusPill.classList.add("offline");
        els.dbStatusText.textContent = "Server Offline";
    }
}

async function loadData() {
    try {
        const report = await apiRequest("/api/report");
        state.lastReport = report;
        state.allBills = report.bills || [];
        updateKpis(report);
        applyClientFilters();
        renderReportView(report);
        await refreshHealth();
    } catch (err) {
        showToast(err.message, "error");
    }
}

function updateKpis(report) {
    els.kpiTotalConsumers.textContent = report.totalConsumers;
    els.kpiBilledPending.textContent = `${report.billedConsumers} billed • ${report.pendingConsumers} pending`;
    els.kpiTotalUnits.textContent = report.totalUnits;
    els.kpiHighCount.textContent = report.highConsumptionCount;
    els.kpiGrandTotal.textContent = formatRs(report.grandTotal);
    els.tabHighBadge.textContent = report.highConsumptionCount;
}

function applyClientFilters() {
    const query = state.searchQuery.trim().toLowerCase();
    state.filteredBills = state.allBills.filter((item) => {
        if (state.activeTab === "high" && !item.highConsumption) {
            return false;
        }
        if (state.typeFilter !== "ALL" && item.consumerType !== state.typeFilter) {
            return false;
        }
        if (query) {
            const matchesId = String(item.id).includes(query);
            const matchesName = item.name.toLowerCase().includes(query);
            const matchesMeter = item.meterNumber.toLowerCase().includes(query);
            if (!matchesId && !matchesName && !matchesMeter) {
                return false;
            }
        }
        return true;
    });
    renderConsumersTable();
}

function renderConsumersTable() {
    const rows = state.filteredBills;
    if (rows.length === 0) {
        els.consumersTbody.innerHTML = "";
        els.emptyState.classList.remove("hidden");
        if (state.allBills.length === 0) {
            els.emptyTitle.textContent = "No consumers registered yet";
            els.emptySubtitle.textContent =
                "Add your first electricity consumer or load sample records to explore slab billing and reports.";
            document.getElementById("btn-empty-seed").classList.remove("hidden");
        } else if (state.activeTab === "high") {
            els.emptyTitle.textContent = "No high-consumption consumers (> 300 units)";
            els.emptySubtitle.textContent =
                "Consumers whose recorded usage exceeds 300 units will appear here automatically.";
            document.getElementById("btn-empty-seed").classList.add("hidden");
        } else {
            els.emptyTitle.textContent = "No matching consumers";
            els.emptySubtitle.textContent = "Try clearing your search query or tariff filter.";
            document.getElementById("btn-empty-seed").classList.add("hidden");
        }
        return;
    }

    els.emptyState.classList.add("hidden");
    els.consumersTbody.innerHTML = rows
        .map((bill) => {
            const typeBadge =
                bill.consumerType === "DOMESTIC"
                    ? '<span class="badge badge-domestic">DOMESTIC</span>'
                    : '<span class="badge badge-commercial">COMMERCIAL</span>';

            let statusBadge = '<span class="badge badge-nousage">No Usage</span>';
            if (bill.status === "BILLED") {
                statusBadge = '<span class="badge badge-billed">Billed</span>';
            } else if (bill.status === "PENDING_BILL") {
                statusBadge = '<span class="badge badge-pending">Pending Calc</span>';
            }

            const highBadge = bill.highConsumption
                ? '<span class="badge badge-high">&gt;300u</span>'
                : "";

            const unitsText =
                bill.unitsConsumed !== null && bill.unitsConsumed !== undefined
                    ? `${bill.unitsConsumed} u`
                    : "Not entered";

            const billText = bill.billAmount !== null ? formatRs(bill.billAmount) : "—";
            const calcLabel = bill.status === "BILLED" ? "View Bill" : "Calculate";

            return `
                <tr class="${bill.highConsumption ? "row-high" : ""}">
                    <td><span class="id-pill">#${bill.id}</span></td>
                    <td><strong>${escapeHtml(bill.name)}</strong>${highBadge}</td>
                    <td>${escapeHtml(bill.meterNumber)}</td>
                    <td>${typeBadge}</td>
                    <td class="num">${escapeHtml(unitsText)}</td>
                    <td class="num"><strong>${escapeHtml(billText)}</strong></td>
                    <td>${statusBadge}</td>
                    <td class="actions-col no-print">
                        <div class="row-actions">
                            <button type="button" class="btn btn-secondary btn-sm" data-action="usage" data-id="${bill.id}">
                                Usage
                            </button>
                            <button type="button" class="btn btn-primary btn-sm" data-action="bill" data-id="${bill.id}" ${
                                bill.unitsConsumed === null ? "disabled title='Enter usage first'" : ""
                            }>
                                ${calcLabel}
                            </button>
                            <button type="button" class="btn btn-secondary btn-sm" data-action="edit" data-id="${bill.id}">
                                Edit
                            </button>
                            <button type="button" class="btn btn-ghost btn-sm" data-action="delete" data-id="${bill.id}">
                                Delete
                            </button>
                        </div>
                    </td>
                </tr>
            `;
        })
        .join("");
}

function renderReportView(report) {
    const bills = report.bills || [];
    if (bills.length === 0) {
        els.reportTbody.innerHTML =
            '<tr><td colspan="8" style="text-align:center;color:#64748b;padding:28px;">No consumers in database yet.</td></tr>';
    } else {
        els.reportTbody.innerHTML = bills
            .map((bill) => {
                const units = bill.unitsConsumed !== null ? `${bill.unitsConsumed} u` : "N/A";
                const energy = bill.energyCharge !== null ? formatRs(bill.energyCharge) : "—";
                const fixed = bill.billAmount !== null ? formatRs(bill.fixedCharge) : "—";
                const total = bill.billAmount !== null ? formatRs(bill.billAmount) : "No Bill";
                return `
                    <tr class="${bill.highConsumption ? "row-high" : ""}">
                        <td>#${bill.id}</td>
                        <td><strong>${escapeHtml(bill.name)}</strong></td>
                        <td>${escapeHtml(bill.meterNumber)}</td>
                        <td>${escapeHtml(bill.consumerType)}</td>
                        <td class="num">${escapeHtml(units)}</td>
                        <td class="num">${escapeHtml(energy)}</td>
                        <td class="num">${escapeHtml(fixed)}</td>
                        <td class="num"><strong>${escapeHtml(total)}</strong></td>
                    </tr>
                `;
            })
            .join("");
    }

    els.reportTotalsGrid.innerHTML = `
        <div class="report-stat"><span>Total Consumers</span><strong>${report.totalConsumers}</strong></div>
        <div class="report-stat"><span>Billed Consumers</span><strong>${report.billedConsumers}</strong></div>
        <div class="report-stat"><span>Pending (No Usage/Bill)</span><strong>${report.pendingConsumers}</strong></div>
        <div class="report-stat"><span>High Consumption (&gt;300u)</span><strong>${report.highConsumptionCount}</strong></div>
        <div class="report-stat"><span>Total Units Consumed</span><strong>${report.totalUnits} units</strong></div>
        <div class="report-stat"><span>Total Billing Amount</span><strong>${formatRs(report.grandTotal)}</strong></div>
    `;
}

function switchTab(tabName) {
    state.activeTab = tabName;
    els.tabs.forEach((btn) => {
        const isActive = btn.dataset.tab === tabName;
        btn.classList.toggle("active", isActive);
        btn.setAttribute("aria-selected", String(isActive));
    });

    if (tabName === "report") {
        els.viewConsumers.classList.add("hidden");
        els.viewReport.classList.remove("hidden");
    } else {
        els.viewReport.classList.add("hidden");
        els.viewConsumers.classList.remove("hidden");
        applyClientFilters();
    }
}

function openCreateConsumerModal() {
    els.consumerMode.value = "create";
    els.modalConsumerTitle.textContent = "Add New Consumer";
    els.consumerId.value = "";
    els.consumerId.disabled = false;
    els.consumerIdHint.classList.remove("hidden");
    els.consumerName.value = "";
    els.consumerMeter.value = "";
    els.consumerType.value = "DOMESTIC";
    editingOriginalType = null;
    els.consumerTypeWarning.classList.add("hidden");
    openModal(els.modalConsumer);
    els.consumerName.focus();
}

function openEditConsumerModal(id) {
    const bill = state.allBills.find((b) => b.id === id);
    if (!bill) return;

    els.consumerMode.value = "edit";
    els.modalConsumerTitle.textContent = `Edit Consumer #${bill.id}`;
    els.consumerId.value = bill.id;
    els.consumerId.disabled = true;
    els.consumerIdHint.classList.add("hidden");
    els.consumerName.value = bill.name;
    els.consumerMeter.value = bill.meterNumber;
    els.consumerType.value = bill.consumerType;
    editingOriginalType = bill.consumerType;
    els.consumerTypeWarning.classList.add("hidden");
    openModal(els.modalConsumer);
    els.consumerName.focus();
}

function openUsageModal(preselectedId = null) {
    if (state.allBills.length === 0) {
        showToast("Please add at least one consumer first.", "error");
        openCreateConsumerModal();
        return;
    }

    els.usageConsumerSelect.innerHTML = state.allBills
        .map(
            (b) =>
                `<option value="${b.id}">#${b.id} — ${escapeHtml(b.name)} (${escapeHtml(b.meterNumber)})</option>`
        )
        .join("");

    if (preselectedId !== null) {
        els.usageConsumerSelect.value = String(preselectedId);
    }

    const selectedBill = state.allBills.find((b) => b.id === Number(els.usageConsumerSelect.value));
    els.usageUnits.value =
        selectedBill && selectedBill.unitsConsumed !== null ? selectedBill.unitsConsumed : "";

    openModal(els.modalUsage);
    els.usageUnits.focus();
}

async function calculateAndShowBill(id) {
    try {
        const bill = await apiRequest(`/api/consumers/${id}/calculate`, { method: "POST" });
        await loadData();
        renderInvoiceModal(bill);
    } catch (err) {
        showToast(err.message, "error");
    }
}

function renderInvoiceModal(bill) {
    const slabsHtml = (bill.slabBreakdown || [])
        .map(
            (slab) => `
            <tr>
                <td>${escapeHtml(slab.label)}</td>
                <td class="num">${slab.units}</td>
                <td class="num">${formatRs(slab.rate)}</td>
                <td class="num">${formatRs(slab.amount)}</td>
            </tr>
        `
        )
        .join("");

    els.billInvoiceBody.innerHTML = `
        <div class="invoice-top">
            <div>
                <h3>ELECTRICITY BILL INVOICE</h3>
                <p class="invoice-sub">Electricity Bill Generation System (EBGS)</p>
            </div>
            <span class="badge ${bill.consumerType === "DOMESTIC" ? "badge-domestic" : "badge-commercial"}">
                ${escapeHtml(bill.consumerType)}
            </span>
        </div>

        <div class="invoice-meta-grid">
            <div><span>Consumer ID</span><strong>#${bill.id}</strong></div>
            <div><span>Consumer Name</span><strong>${escapeHtml(bill.name)}</strong></div>
            <div><span>Meter Number</span><strong>${escapeHtml(bill.meterNumber)}</strong></div>
            <div><span>Units Consumed</span><strong>${bill.unitsConsumed} units</strong></div>
            <div><span>Calculated At</span><strong>${escapeHtml(bill.calculatedAt || "Just now")}</strong></div>
            <div><span>Consumption Flag</span><strong>${
                bill.highConsumption ? "High Consumption (> 300 units)" : "Normal Consumption"
            }</strong></div>
        </div>

        <table class="data-table">
            <thead>
                <tr>
                    <th>Tariff Slab</th>
                    <th class="num">Units</th>
                    <th class="num">Rate / Unit</th>
                    <th class="num">Charge</th>
                </tr>
            </thead>
            <tbody>
                ${slabsHtml}
                <tr>
                    <td><strong>Total Energy Charge</strong></td>
                    <td class="num"><strong>${bill.unitsConsumed}</strong></td>
                    <td class="num">—</td>
                    <td class="num"><strong>${formatRs(bill.energyCharge)}</strong></td>
                </tr>
                <tr>
                    <td>Fixed Monthly Charge (${escapeHtml(bill.consumerType)})</td>
                    <td class="num">—</td>
                    <td class="num">—</td>
                    <td class="num">${formatRs(bill.fixedCharge)}</td>
                </tr>
            </tbody>
        </table>

        <div class="invoice-total-box">
            <span>Total Payable Bill Amount</span>
            <strong>${formatRs(bill.billAmount)}</strong>
        </div>
    `;

    openModal(els.modalBill);
}

function openDeleteModal(id) {
    const bill = state.allBills.find((b) => b.id === id);
    if (!bill) return;
    state.pendingDeleteId = id;
    els.deleteConfirmText.textContent = `Delete consumer #${bill.id} (${bill.name}, Meter ${bill.meterNumber}) and their SQLite bill record?`;
    openModal(els.modalDelete);
}

async function generateFullReport() {
    try {
        const report = await apiRequest("/api/report/generate", { method: "POST" });
        state.lastReport = report;
        state.allBills = report.bills || [];
        updateKpis(report);
        applyClientFilters();
        renderReportView(report);
        els.reportGeneratedMeta.textContent = `Generated at ${new Date().toLocaleString()} • All usage records recalculated and saved to SQLite.`;
        switchTab("report");
        showToast("Batch bill calculation & summary report completed.", "success");
    } catch (err) {
        showToast(err.message, "error");
    }
}

async function seedSampleData() {
    try {
        const result = await apiRequest("/api/seed", { method: "POST" });
        await loadData();
        if (result.created > 0) {
            showToast(`Loaded ${result.created} sample consumer(s) into SQLite.`, "success");
        } else {
            showToast("Sample consumers are already present in the database.", "info");
        }
    } catch (err) {
        showToast(err.message, "error");
    }
}

function exportReportCsv() {
    const report = state.lastReport;
    if (!report || !report.bills || report.bills.length === 0) {
        showToast("No report data to export.", "error");
        return;
    }
    const headers = ["ID", "Name", "Meter Number", "Type", "Units", "Energy Charge", "Fixed Charge", "Total Bill"];
    const lines = [headers.join(",")];
    for (const b of report.bills) {
        const row = [
            b.id,
            `"${String(b.name).replace(/"/g, '""')}"`,
            `"${String(b.meterNumber).replace(/"/g, '""')}"`,
            b.consumerType,
            b.unitsConsumed ?? "",
            b.energyCharge ?? "",
            b.billAmount !== null ? b.fixedCharge : "",
            b.billAmount ?? ""
        ];
        lines.push(row.join(","));
    }
    const blob = new Blob([lines.join("\n")], { type: "text/csv;charset=utf-8;" });
    const url = URL.createObjectURL(blob);
    const link = document.createElement("a");
    link.href = url;
    link.download = "ebgs-billing-report.csv";
    link.click();
    URL.revokeObjectURL(url);
}

// Event Listeners
document.getElementById("btn-add-consumer").addEventListener("click", openCreateConsumerModal);
document.getElementById("btn-empty-add").addEventListener("click", openCreateConsumerModal);
document.getElementById("btn-seed-demo").addEventListener("click", seedSampleData);
document.getElementById("btn-empty-seed").addEventListener("click", seedSampleData);
document.getElementById("btn-quick-usage").addEventListener("click", () => openUsageModal());
document.getElementById("btn-generate-report").addEventListener("click", generateFullReport);
document.getElementById("btn-run-batch").addEventListener("click", generateFullReport);
document.getElementById("btn-export-csv").addEventListener("click", exportReportCsv);
document.getElementById("btn-print-report").addEventListener("click", () => window.print());
document.getElementById("btn-print-invoice").addEventListener("click", () => {
    document.body.classList.add("printing-invoice");
    window.print();
});

window.addEventListener("afterprint", () => {
    document.body.classList.remove("printing-invoice");
});
document.getElementById("btn-tariff-info").addEventListener("click", () => openModal(els.modalTariff));

els.tabs.forEach((tab) => {
    tab.addEventListener("click", () => switchTab(tab.dataset.tab));
});

els.searchInput.addEventListener("input", (e) => {
    state.searchQuery = e.target.value;
    applyClientFilters();
});

els.filterChips.forEach((chip) => {
    chip.addEventListener("click", () => {
        state.typeFilter = chip.dataset.type;
        els.filterChips.forEach((c) => c.classList.toggle("active", c === chip));
        applyClientFilters();
    });
});

els.consumersTbody.addEventListener("click", (e) => {
    const btn = e.target.closest("button[data-action]");
    if (!btn) return;
    const id = Number(btn.dataset.id);
    const action = btn.dataset.action;

    if (action === "usage") openUsageModal(id);
    else if (action === "bill") calculateAndShowBill(id);
    else if (action === "edit") openEditConsumerModal(id);
    else if (action === "delete") openDeleteModal(id);
});

els.consumerType.addEventListener("change", () => {
    if (els.consumerMode.value === "edit" && editingOriginalType !== els.consumerType.value) {
        els.consumerTypeWarning.classList.remove("hidden");
    } else {
        els.consumerTypeWarning.classList.add("hidden");
    }
});

els.usageConsumerSelect.addEventListener("change", () => {
    const selectedBill = state.allBills.find((b) => b.id === Number(els.usageConsumerSelect.value));
    els.usageUnits.value =
        selectedBill && selectedBill.unitsConsumed !== null ? selectedBill.unitsConsumed : "";
});

els.formConsumer.addEventListener("submit", async (e) => {
    e.preventDefault();
    const mode = els.consumerMode.value;
    const payload = {
        name: els.consumerName.value.trim(),
        meterNumber: els.consumerMeter.value.trim(),
        consumerType: els.consumerType.value
    };

    try {
        if (mode === "create") {
            const rawId = els.consumerId.value.trim();
            if (rawId !== "") {
                payload.id = Number(rawId);
            }
            const created = await apiRequest("/api/consumers", {
                method: "POST",
                body: JSON.stringify(payload)
            });
            closeModal(els.modalConsumer);
            await loadData();
            showToast(`Consumer #${created.id} (${created.name}) added.`, "success");
        } else {
            const id = Number(els.consumerId.value);
            const updated = await apiRequest(`/api/consumers/${id}`, {
                method: "PUT",
                body: JSON.stringify(payload)
            });
            closeModal(els.modalConsumer);
            await loadData();
            showToast(`Consumer #${updated.id} updated.`, "success");
        }
    } catch (err) {
        showToast(err.message, "error");
    }
});

els.formUsage.addEventListener("submit", async (e) => {
    e.preventDefault();
    const id = Number(els.usageConsumerSelect.value);
    const units = Number(els.usageUnits.value);
    const autoCalc = els.usageAutoCalc.checked;

    try {
        const updated = await apiRequest(`/api/consumers/${id}/usage`, {
            method: "POST",
            body: JSON.stringify({ units })
        });
        closeModal(els.modalUsage);

        if (autoCalc) {
            await calculateAndShowBill(id);
            showToast(`Saved ${units} units & calculated bill for #${id}.`, "success");
        } else {
            await loadData();
            showToast(`Saved ${updated.unitsConsumed} units for #${id}.`, "success");
        }
    } catch (err) {
        showToast(err.message, "error");
    }
});

els.btnConfirmDelete.addEventListener("click", async () => {
    if (state.pendingDeleteId === null) return;
    const id = state.pendingDeleteId;
    try {
        await apiRequest(`/api/consumers/${id}`, { method: "DELETE" });
        state.pendingDeleteId = null;
        closeModal(els.modalDelete);
        await loadData();
        showToast(`Consumer #${id} deleted from database.`, "success");
    } catch (err) {
        showToast(err.message, "error");
    }
});

document.querySelectorAll("[data-close]").forEach((btn) => {
    btn.addEventListener("click", () => {
        const target = document.getElementById(btn.dataset.close);
        if (target) closeModal(target);
    });
});

document.querySelectorAll(".modal-backdrop").forEach((backdrop) => {
    backdrop.addEventListener("click", (e) => {
        if (e.target === backdrop) {
            closeModal(backdrop);
        }
    });
});

document.addEventListener("keydown", (e) => {
    if (e.key === "Escape") {
        document.querySelectorAll(".modal-backdrop:not(.hidden)").forEach(closeModal);
    }
});

loadData();
