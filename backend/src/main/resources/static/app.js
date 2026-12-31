(function () {
  "use strict";

  const SESSION_KEY = "zamp-invoice-session";
  const state = { token: null, user: null, runs: [], vendors: [], pos: [], currentSection: "overview", selectedRunId: null };

  const $ = (id) => document.getElementById(id);
  const els = {};

  document.addEventListener("DOMContentLoaded", () => {
    cache();
    bind();
    restore();
  });

  function cache() {
    [
      "loginView","dashboardView","loginForm","loginEmail","loginPassword","loginButton","loginError","togglePassword",
      "signupForm","showSignupButton","showLoginButton","signupName","signupEmail","signupPassword","signupVendorLegalName","signupVendorGstin","signupVendorDomain","signupVendorPhone","signupError","signupSuccess","signupButton",
      "mainNavigation","sidebarUsername","sidebarRole","userInitials","logoutButton","breadcrumbRole","pageTitle","roleBadge",
      "overviewSection","uploadSection","runsSection","runDetailSection","vendorsSection","posSection","analyticsSection",
      "uploadForm","invoiceFile","uploadButton","uploadStatus","refreshRunsButton","runsTableBody","runsEmpty",
      "backToRunsButton","runDetailContent","refreshVendorsButton","vendorsTableBody","refreshPosButton","posTableBody",
      "refreshAnalyticsButton","analyticsContent","toastContainer",
      "manualPoForm","poNumber","poVendorGstin","poVendorName","poTotalAmount","poCurrency","poIssueDate","poStatus","manualPoStatus",
      "poUploadForm","poFile","poUploadButton","poUploadStatus","poExtractionResult",
      "resetDbButton","resetDbStatus"
    ].forEach(id => els[id] = $(id));
  }

  function bind() {
    els.loginForm.addEventListener("submit", login);
    els.togglePassword.addEventListener("click", () => {
      const p = els.loginPassword;
      p.type = p.type === "password" ? "text" : "password";
      els.togglePassword.textContent = p.type === "password" ? "Show" : "Hide";
    });
    document.querySelectorAll(".demo-login").forEach(btn => btn.addEventListener("click", () => {
      els.loginEmail.value = btn.dataset.email || "";
      els.loginPassword.value = btn.dataset.password || "";
      els.loginPassword.focus();
    }));
    if (els.showSignupButton) els.showSignupButton.addEventListener("click", () => {
      els.loginForm.classList.add("hidden");
      els.signupForm.classList.remove("hidden");
      els.loginError.classList.add("hidden");
      els.signupError.classList.add("hidden");
      els.signupSuccess.classList.add("hidden");
    });
    if (els.showLoginButton) els.showLoginButton.addEventListener("click", () => {
      els.signupForm.classList.add("hidden");
      els.loginForm.classList.remove("hidden");
      els.signupError.classList.add("hidden");
      els.signupSuccess.classList.add("hidden");
    });
    if (els.signupForm) els.signupForm.addEventListener("submit", signupVendor);
    els.logoutButton.addEventListener("click", logout);
    els.uploadForm.addEventListener("submit", uploadInvoice);
    els.refreshRunsButton.addEventListener("click", () => loadRuns(true));
    els.refreshVendorsButton.addEventListener("click", () => loadVendors(true));
    els.refreshPosButton.addEventListener("click", () => loadPos(true));
    els.refreshAnalyticsButton.addEventListener("click", () => loadAnalytics(true));
    els.backToRunsButton.addEventListener("click", () => navigate("runs"));
    if (els.manualPoForm) els.manualPoForm.addEventListener("submit", saveManualPo);
    if (els.poUploadForm) els.poUploadForm.addEventListener("submit", uploadPoPdf);
    if (els.resetDbButton) els.resetDbButton.addEventListener("click", resetDatabaseAndSeed);
  }

  function restore() {
    try {
      const saved = JSON.parse(sessionStorage.getItem(SESSION_KEY));
      if (saved && saved.token && saved.user) {
        state.token = saved.token;
        state.user = saved.user;
        showDashboard();
        return;
      }
    } catch (_) { sessionStorage.removeItem(SESSION_KEY); }
    showLogin();
  }

  async function login(e) {
    e.preventDefault();
    setLoading(els.loginButton, true, "Signing in...");
    els.loginError.classList.add("hidden");
    try {
      const res = await api("/api/auth/login", {
        method: "POST",
        body: JSON.stringify({ email: els.loginEmail.value.trim(), password: els.loginPassword.value }),
        headers: { "Content-Type": "application/json" },
        auth: false
      });
      state.token = res.token;
      state.user = { userId: res.userId, name: res.name, email: res.email, role: res.role, vendorId: res.vendorId };
      sessionStorage.setItem(SESSION_KEY, JSON.stringify({ token: state.token, user: state.user }));
      els.loginForm.reset();
      showDashboard();
    } catch (err) {
      els.loginError.textContent = err.message || "Login failed";
      els.loginError.classList.remove("hidden");
    } finally {
      setLoading(els.loginButton, false, "Sign in");
    }
  }

  async function signupVendor(e) {
    e.preventDefault();
    setLoading(els.signupButton, true, "Submitting...");
    els.signupError.classList.add("hidden");
    els.signupSuccess.classList.add("hidden");
    try {
      await api("/api/auth/signup", {
        method: "POST",
        body: JSON.stringify({
          name: els.signupName.value.trim(),
          email: els.signupEmail.value.trim(),
          password: els.signupPassword.value,
          role: "VENDOR",
          vendorLegalName: els.signupVendorLegalName.value.trim(),
          vendorGstin: els.signupVendorGstin.value.trim() || null,
          vendorEmailDomain: els.signupVendorDomain.value.trim() || null,
          vendorContactPhone: els.signupVendorPhone.value.trim() || null
        }),
        headers: { "Content-Type": "application/json" },
        auth: false
      });
      els.signupForm.reset();
      els.signupSuccess.textContent = "Signup submitted. Your account is pending admin approval. You can sign in after approval.";
      els.signupSuccess.classList.remove("hidden");
    } catch (err) {
      els.signupError.textContent = err.message || "Signup failed";
      els.signupError.classList.remove("hidden");
    } finally {
      setLoading(els.signupButton, false, "Submit for approval");
    }
  }

  function logout() {
    sessionStorage.removeItem(SESSION_KEY);
    state.token = null; state.user = null; state.runs = []; state.vendors = []; state.pos = [];
    showLogin();
    toast("Signed out", "Session cleared.");
  }

  function showLogin() {
    els.dashboardView.classList.add("hidden");
    els.loginView.classList.remove("hidden");
    if (els.signupForm) els.signupForm.classList.add("hidden");
    if (els.loginForm) els.loginForm.classList.remove("hidden");
  }

  function showDashboard() {
    els.loginView.classList.add("hidden");
    els.dashboardView.classList.remove("hidden");
    els.sidebarUsername.textContent = state.user.name || state.user.email;
    els.sidebarRole.textContent = humanRole(state.user.role);
    els.userInitials.textContent = initials(state.user.name || state.user.email);
    els.roleBadge.textContent = state.user.role;
    els.breadcrumbRole.textContent = (state.user.role || "").replace("_", " ");
    if (els.resetDbButton) els.resetDbButton.classList.toggle("hidden", state.user.role !== "ADMIN");
    buildNav();
    navigate("overview");
  }

  function buildNav() {
    const items = {
      ADMIN: [
        { id: "overview", label: "Overview" },
        { id: "upload", label: "Upload invoice" },
        { id: "runs", label: "Runs" },
        { id: "vendors", label: "Vendors" },
        { id: "pos", label: "Purchase orders" },
        { id: "analytics", label: "Analytics" }
      ],
      AP_EMPLOYEE: [
        { id: "overview", label: "Overview" },
        { id: "upload", label: "Upload invoice" },
        { id: "runs", label: "Runs" },
        { id: "vendors", label: "Vendors" },
        { id: "pos", label: "Purchase orders" },
        { id: "analytics", label: "Analytics" }
      ],
      VENDOR: [
        { id: "overview", label: "Overview" },
        { id: "upload", label: "Upload invoice" },
        { id: "runs", label: "My runs" }
      ]
    }[state.user.role] || [{ id: "overview", label: "Overview" }];

    els.mainNavigation.innerHTML = "";
    items.forEach(item => {
      const b = document.createElement("button");
      b.type = "button";
      b.textContent = item.label;
      b.dataset.section = item.id;
      b.addEventListener("click", () => navigate(item.id));
      els.mainNavigation.appendChild(b);
    });
  }

  async function navigate(section) {
    state.currentSection = section;
    const map = {
      overview: els.overviewSection,
      upload: els.uploadSection,
      runs: els.runsSection,
      runDetail: els.runDetailSection,
      vendors: els.vendorsSection,
      pos: els.posSection,
      analytics: els.analyticsSection
    };
    Object.keys(map).forEach(k => map[k].classList.toggle("hidden", k !== section));
    els.mainNavigation.querySelectorAll("button").forEach(b => b.classList.toggle("active", b.dataset.section === section));
    const titles = { overview:"Overview", upload:"Upload invoice", runs: state.user.role==="VENDOR"?"My runs":"Runs", runDetail:"Decision trace", vendors:"Vendors", pos:"Purchase orders", analytics:"Analytics" };
    els.pageTitle.textContent = titles[section] || "Overview";

    try {
      if (section === "overview") await loadOverview();
      if (section === "runs") await loadRuns();
      if (section === "vendors") await loadVendors();
      if (section === "pos") await loadPos();
      if (section === "analytics") await loadAnalytics();
      if (section === "runDetail" && state.selectedRunId) await loadRunDetail(state.selectedRunId);
    } catch (err) {
      toast("Error", err.message, true);
    }
  }

  async function loadOverview() {
    await loadRuns(false);
    const runs = state.runs || [];
    const counts = { total: runs.length, APPROVE:0, REVIEW:0, HOLD:0, REJECT:0 };
    runs.forEach(r => { if (counts[r.finalOutcome] !== undefined) counts[r.finalOutcome]++; });
    const role = state.user.role;
    const cards = [
      { label: "Total runs", value: counts.total, meta: "All processed invoices" },
      { label: "Approved", value: counts.APPROVE, meta: "Passed checks" },
      { label: "Review / Hold", value: counts.REVIEW + counts.HOLD, meta: "Needs attention" },
      { label: "Rejected", value: counts.REJECT, meta: "Not payable / duplicate" }
    ];
    els.overviewSection.innerHTML = `
      <div class="section-heading">
        <div>
          <p class="eyebrow">DASHBOARD</p>
          <h1>${role === "VENDOR" ? "Vendor overview" : "Operations overview"}</h1>
          <p class="muted">Track invoice processing outcomes and decisions.</p>
        </div>
        <button class="button button-primary" id="quickUploadBtn" type="button">+ Upload invoice</button>
      </div>
      <div class="stats-grid">
        ${cards.map(c => `<div class="stat-card"><div class="stat-label">${escapeHtml(c.label)}</div><div class="stat-value">${c.value}</div><div class="stat-meta">${escapeHtml(c.meta)}</div></div>`).join("")}
      </div>
      <div class="table-card panel">
        <h3>Recent runs</h3>
        ${runs.length ? `<div class="table-scroll"><table><thead><tr><th>Run</th><th>Status</th><th>Outcome</th><th>Created</th></tr></thead><tbody>
          ${runs.slice(0,5).map(r => `<tr><td><code>${shortId(r.id)}</code></td><td>${badge(r.runStatus)}</td><td>${badge(r.finalOutcome || "-")}</td><td>${fmtDate(r.createdAt)}</td></tr>`).join("")}
        </tbody></table></div>` : `<p class="muted">No runs yet. Upload an invoice to start.</p>`}
      </div>`;
    const q = document.getElementById("quickUploadBtn");
    if (q) q.addEventListener("click", () => navigate("upload"));
  }

  async function uploadInvoice(e) {
    e.preventDefault();
    const files = Array.from(els.invoiceFile.files || []);
    if (!files.length) return;
    setLoading(els.uploadButton, true, "Processing...");
    els.uploadStatus.textContent = files.length > 1 ? `Uploading and processing ${files.length} invoices...` : "Uploading and processing invoice...";
    try {
      const fd = new FormData();
      files.forEach(f => fd.append("file", f));
      const res = await api("/api/invoices/upload", { method: "POST", body: fd, auth: true });

      if (res && Array.isArray(res.results)) {
        const ok = res.results.filter(r => r.runId).length;
        els.uploadStatus.innerHTML = `Processed <strong>${res.count}</strong> invoice(s). <span class="muted">Click "View" to see each invoice's processing details.</span>`;
        toast("Invoices processed", `${ok} result(s) received`);
        await loadRuns(false);

        const old = document.getElementById("uploadResults");
        if (old) old.remove();
        const wrap = document.createElement("div");
        wrap.id = "uploadResults";
        wrap.style.marginTop = "12px";
        wrap.innerHTML = `
          <div class="table-scroll"><table>
            <thead><tr><th>#</th><th>File</th><th>Status</th><th>Outcome</th><th>Run ID</th><th></th></tr></thead>
            <tbody>
              ${res.results.map((r, i) => `
                <tr>
                  <td>${i + 1}</td>
                  <td>${escapeHtml(r.fileName || r.originalFileName || "-")}</td>
                  <td>${badge(r.status || "FAILED")}</td>
                  <td>${badge(r.outcome || "-")}</td>
                  <td><code>${r.runId ? shortId(r.runId) : "-"}</code></td>
                  <td>${r.runId ? `<button class="button button-ghost button-sm" data-view-run="${escapeHtml(r.runId)}">View</button>` : `<span class="muted small-note">${escapeHtml(r.error || "Failed")}</span>`}</td>
                </tr>`).join("")}
            </tbody>
          </table></div>`;
        wrap.querySelectorAll("[data-view-run]").forEach(btn => {
          btn.addEventListener("click", async () => {
            state.selectedRunId = btn.getAttribute("data-view-run");
            await navigate("runDetail");
          });
        });
        els.uploadStatus.after(wrap);
      } else {
        els.uploadStatus.textContent = `Done. Run ${res.runId} → ${res.outcome}`;
        toast("Invoice processed", `Outcome: ${res.outcome}`);
        state.selectedRunId = res.runId;
        await loadRuns(false);
        await navigate("runDetail");
      }
    } catch (err) {
      els.uploadStatus.textContent = "Error: " + err.message;
      toast("Upload failed", err.message, true);
    } finally {
      setLoading(els.uploadButton, false, "Upload & process");
      els.uploadForm.reset();
    }
  }

  async function loadRuns(showToast) {
    const path = state.user.role === "VENDOR" ? "/api/my/runs" : "/api/runs";
    state.runs = await api(path);
    if (!Array.isArray(state.runs)) state.runs = [];
    renderRuns();
    if (showToast) toast("Refreshed", "Runs updated.");
  }

  function renderRuns() {
    const rows = state.runs || [];
    els.runsTableBody.innerHTML = rows.map(r => `
      <tr>
        <td><code>${shortId(r.id)}</code></td>
        <td>${badge(r.runStatus)}</td>
        <td>${badge(r.finalOutcome || "-")}</td>
        <td>${r.overallConfidence ?? "-"}</td>
        <td>${fmtDate(r.createdAt)}</td>
        <td class="align-right"><button class="button button-quiet" data-run-id="${r.id}" data-action="view-run">View</button></td>
      </tr>`).join("");
    els.runsEmpty.classList.toggle("hidden", rows.length > 0);
    els.runsTableBody.querySelectorAll("[data-action='view-run']").forEach(btn => {
      btn.addEventListener("click", async () => {
        state.selectedRunId = btn.dataset.runId;
        await navigate("runDetail");
      });
    });
  }

  async function loadRunDetail(runId) {
    els.runDetailContent.innerHTML = `<div class="panel"><p class="muted">Loading run details...</p></div>`;
    const data = await api(`/api/runs/${runId}`);
    const run = data.run || {};
    const ex = (data.extractedInvoices || [])[0] || {};
    const checks = data.checks || [];
    const stages = data.stages || [];
    const decision = data.decision || {};
    const reviewActions = data.reviewActions || [];
    const canReview = ["ADMIN","AP_EMPLOYEE"].includes(state.user.role);
    const showActions = canReview;

    els.runDetailContent.innerHTML = `
      <div class="stats-grid" style="margin-bottom:18px;">
        <div class="stat-card"><div class="stat-label">Outcome</div><div class="stat-value" style="font-size:28px;">${badge(decision.outcome || run.finalOutcome || "-")}</div><div class="stat-meta">${escapeHtml(decision.decisiveReason || "")}</div></div>
        <div class="stat-card"><div class="stat-label">Status</div><div class="stat-value" style="font-size:28px;">${badge(run.runStatus || "-")}</div><div class="stat-meta">Run ${shortId(run.id)}</div></div>
        <div class="stat-card"><div class="stat-label">Confidence</div><div class="stat-value">${run.overallConfidence ?? "-"}</div><div class="stat-meta">Extraction confidence</div></div>
        <div class="stat-card"><div class="stat-label">Checks</div><div class="stat-value">${checks.length}</div><div class="stat-meta">${checks.filter(c=>c.result!=="PASS").length} issue(s)</div></div>
      </div>

      <div class="detail-grid">
        <div class="detail-card">
          <h3>Extracted invoice</h3>
          <div class="kv">
            <div class="k">Document type</div><div class="v">${escapeHtml(ex.documentType || "-")}</div>
            <div class="k">Invoice number</div><div class="v">${escapeHtml(ex.invoiceNumberRaw || "-")}</div>
            <div class="k">Invoice date</div><div class="v">${escapeHtml(ex.invoiceDate || "-")}</div>
            <div class="k">PO reference</div><div class="v">${escapeHtml(ex.poNumberRaw || "-")}</div>
            <div class="k">Vendor GSTIN</div><div class="v">${escapeHtml(ex.gstin || "-")}</div>
            <div class="k">Billed to</div><div class="v">${escapeHtml(ex.billedCompanyName || "-")}</div>
            <div class="k">Currency</div><div class="v">${escapeHtml(ex.currency || "-")}</div>
            <div class="k">Subtotal</div><div class="v">${escapeHtml(String(ex.subtotalAmount ?? "-"))}</div>
            <div class="k">Tax</div><div class="v">${escapeHtml(String(ex.taxAmount ?? "-"))}</div>
            <div class="k">Total</div><div class="v"><strong>${escapeHtml(String(ex.totalAmount ?? "-"))}</strong></div>
          </div>
        </div>

        <div class="detail-card">
          <h3>Decision</h3>
          <div class="kv">
            <div class="k">Outcome</div><div class="v">${badge(decision.outcome || "-")}</div>
            <div class="k">Decisive reason</div><div class="v">${escapeHtml(decision.decisiveReason || "-")}</div>
            <div class="k">Next action</div><div class="v">${escapeHtml(decision.nextAction || "-")}</div>
          </div>
          <p class="muted" style="margin-top:14px; line-height:1.7;">${escapeHtml(decision.explanationSummary || "")}</p>
          ${showActions ? `
          <div style="margin-top:18px; border-top:1px solid var(--line); padding-top:16px;">
            <div class="eyebrow">REVIEW ACTION</div>
            <p class="muted" style="margin-bottom:10px;">Admin/AP can override the decision.</p>
            <textarea id="reviewComment" class="field" style="width:100%; min-height:72px; padding:10px 12px; border:1px solid var(--line); border-radius:10px; background:var(--surface); margin-bottom:10px;" placeholder="Optional comment..."></textarea>
            <div style="display:flex; gap:8px; flex-wrap:wrap;">
              <button class="button button-primary" id="approveRunBtn" type="button">Approve</button>
              <button class="button button-quiet" id="holdRunBtn" type="button">Hold</button>
              <button class="button button-danger" id="rejectRunBtn" type="button">Reject</button>
            </div>
          </div>` : ``}
        </div>
      </div>

      ${reviewActions.length ? `
      <div class="detail-card" style="margin-bottom:18px;">
        <h3>Review history</h3>
        <div class="trace-list">
          ${reviewActions.map(a => `
            <div class="trace-item">
              <div class="trace-top"><span class="trace-name">${escapeHtml(a.action || "")}</span><span class="muted" style="font-size:11px;">${fmtDate(a.createdAt)}</span></div>
              <div class="trace-msg">${escapeHtml(a.comment || "No comment")}</div>
            </div>`).join("")}
        </div>
      </div>` : ""}

      <div class="detail-grid" style="margin-top:18px;">
        <div class="detail-card">
          <h3>Checks</h3>
          <div class="trace-list">
            ${checks.map(c => `
              <div class="trace-item">
                <div class="trace-top"><span class="trace-name">${escapeHtml(c.checkCode || "")}</span>${badge(c.result || "")}</div>
                <div class="trace-msg">${escapeHtml(c.message || "")}</div>
              </div>`).join("") || '<p class="muted">No checks recorded.</p>'}
          </div>
        </div>

        <div class="detail-card">
          <h3>Stage trace</h3>
          <div class="trace-list">
            ${stages.map(s => `
              <div class="trace-item">
                <div class="trace-top"><span class="trace-name">${escapeHtml(s.stageName || "")}</span>${badge(s.status || "")}</div>
                <div class="trace-msg">${escapeHtml(s.message || "")}</div>
              </div>`).join("") || '<p class="muted">No stages recorded.</p>'}
          </div>
        </div>
      </div>`;

    const approveBtn = document.getElementById("approveRunBtn");
    const rejectBtn = document.getElementById("rejectRunBtn");
    const holdBtn = document.getElementById("holdRunBtn");
    async function doReview(action) {
      const comment = (document.getElementById("reviewComment")?.value || "").trim();
      try {
        await api(`/api/runs/${runId}/review-action`, {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ action, comment })
        });
        toast("Review saved", `Run ${action.toLowerCase()}d.`);
        await loadRuns(false);
        await loadRunDetail(runId);
        await loadAnalytics(false).catch(()=>{});
      } catch (e) {
        toast("Error", e.message, true);
      }
    }
    if (approveBtn) approveBtn.addEventListener("click", () => doReview("APPROVE"));
    if (rejectBtn) rejectBtn.addEventListener("click", () => doReview("REJECT"));
    if (holdBtn) holdBtn.addEventListener("click", () => doReview("HOLD"));
  }

  async function loadVendors(showToast) {
    state.vendors = await api("/api/vendors");
    els.vendorsTableBody.innerHTML = (state.vendors || []).map(v => `
      <tr>
        <td><strong>${escapeHtml(v.legalName || "")}</strong><div class="muted">${escapeHtml(v.emailDomain || "")}</div></td>
        <td>${escapeHtml(v.gstin || "-")}</td>
        <td>${badge(v.status || "-")}</td>
        <td>${escapeHtml(v.contactPhone || "-")}</td>
        <td class="align-right">
          ${v.status !== "APPROVED" ? `<button class="button button-quiet" data-vendor-approve="${v.id}">Approve</button>` : ""}
          ${v.status !== "BLOCKED" ? `<button class="button button-quiet" data-vendor-block="${v.id}">Block</button>` : ""}
        </td>
      </tr>`).join("");
    els.vendorsTableBody.querySelectorAll("[data-vendor-approve]").forEach(b => b.addEventListener("click", () => vendorAction(b.dataset.vendorApprove, "approve")));
    els.vendorsTableBody.querySelectorAll("[data-vendor-block]").forEach(b => b.addEventListener("click", () => vendorAction(b.dataset.vendorBlock, "block")));
    if (showToast) toast("Refreshed", "Vendors updated.");
  }

  async function vendorAction(id, action) {
    try {
      await api(`/api/vendors/${id}/${action}`, { method: "PATCH" });
      toast("Vendor updated", `Vendor ${action}d.`);
      await loadVendors(false);
    } catch (e) { toast("Error", e.message, true); }
  }

  async function loadPos(showToast) {
    state.pos = await api("/api/purchase-orders");
    const vendorMap = Object.fromEntries((state.vendors || []).map(v => [v.id, v.legalName]));
    if (!state.vendors.length && state.user.role !== "VENDOR") {
      try { state.vendors = await api("/api/vendors"); } catch (_) {}
    }
    const vmap = Object.fromEntries((state.vendors || []).map(v => [v.id, v.legalName]));
    els.posTableBody.innerHTML = (state.pos || []).map(p => `
      <tr>
        <td><strong>${escapeHtml(p.poNumber || "")}</strong></td>
        <td>${escapeHtml(vmap[p.vendorId] || p.vendorId || "-")}</td>
        <td>${escapeHtml(String(p.totalAmount ?? "-"))} ${escapeHtml(p.currency || "")}</td>
        <td>${escapeHtml(String(p.amountRemaining ?? "-"))}</td>
        <td>${badge(p.status || "-")}</td>
        <td><button class="button button-ghost button-sm" data-po-invoices="${escapeHtml(p.id)}" data-po-number="${escapeHtml(p.poNumber || "")}">View PDFs</button></td>
      </tr>`).join("");
    els.posTableBody.querySelectorAll("[data-po-invoices]").forEach(btn => {
      btn.addEventListener("click", () => loadPoInvoices(btn.getAttribute("data-po-invoices"), btn.getAttribute("data-po-number")));
    });
    if (showToast) toast("Refreshed", "Purchase orders updated.");
  }

  async function loadPoInvoices(poId, poNumber) {
    const box = document.getElementById("poInvoicesResult");
    if (!box) return;
    box.innerHTML = `<p class="muted">Loading invoices for ${escapeHtml(poNumber || "")}...</p>`;
    box.scrollIntoView({ behavior: "smooth", block: "start" });
    try {
      const items = await api(`/api/purchase-orders/${encodeURIComponent(poId)}/invoices`);
      if (!items.length) {
        box.innerHTML = `<div class="table-card panel"><h3>Invoices for ${escapeHtml(poNumber || "")}</h3><p class="muted">No invoices found for this PO.</p></div>`;
        box.scrollIntoView({ behavior: "smooth", block: "start" });
        return;
      }
      box.innerHTML = `
        <div class="table-card panel">
          <h3>Invoices used for ${escapeHtml(poNumber || "")}</h3>
          <p class="muted" style="margin-bottom:10px;">Click the PDF name to open the original uploaded invoice.</p>
          <div class="table-scroll"><table>
            <thead><tr><th>Invoice</th><th>File (PDF)</th><th>Total</th><th>Outcome</th><th>Run</th><th></th></tr></thead>
            <tbody>
              ${items.map(it => {
                const fileUrl = it.invoiceFileId ? `/api/files/${encodeURIComponent(it.invoiceFileId)}/download?access_token=${encodeURIComponent(state.token || "")}` : "";
                return `
                <tr>
                  <td>${escapeHtml(it.invoiceNumber || "-")}</td>
                  <td>${it.fileName ? `<a class="button button-ghost button-sm" href="${fileUrl}" target="_blank" rel="noopener">${escapeHtml(it.fileName)}</a>` : "-"}</td>
                  <td>${escapeHtml(String(it.totalAmount ?? "-"))} ${escapeHtml(it.currency || "")}</td>
                  <td>${badge(it.outcome || "-")}</td>
                  <td><code>${shortId(it.runId)}</code></td>
                  <td>${it.runId ? `<button class="button button-ghost button-sm" data-view-run="${escapeHtml(it.runId)}">View run</button>` : ""}</td>
                </tr>`; }).join("")}
            </tbody>
          </table></div>
        </div>`;
      box.scrollIntoView({ behavior: "smooth", block: "start" });
      box.querySelectorAll("[data-view-run]").forEach(btn => {
        btn.addEventListener("click", async () => {
          state.selectedRunId = btn.getAttribute("data-view-run");
          await navigate("runDetail");
        });
      });
    } catch (e) {
      box.innerHTML = `<p class="muted">Error: ${escapeHtml(e.message)}</p>`;
    }
  }

  async function saveManualPo(e) {
    e.preventDefault();
    els.manualPoStatus.textContent = "Saving PO...";
    try {
      const body = {
        poNumber: els.poNumber.value.trim(),
        vendorName: els.poVendorName.value.trim(),
        vendorGstin: els.poVendorGstin.value.trim(),
        currency: els.poCurrency.value.trim() || "INR",
        totalAmount: Number(els.poTotalAmount.value),
        amountRemaining: Number(els.poTotalAmount.value),
        amountBilled: 0,
        status: els.poStatus.value,
        issueDate: els.poIssueDate.value || null
      };
      const res = await api("/api/purchase-orders/manual", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(body)
      });
      if (res.saved) {
        els.manualPoStatus.textContent = "Saved: " + (res.po?.poNumber || body.poNumber);
        toast("PO saved", res.message || "Purchase order created");
        els.manualPoForm.reset();
        els.poCurrency.value = "INR";
        await loadPos(false);
      } else {
        const missing = (res.missingFields || []).join(", ");
        els.manualPoStatus.textContent = (res.message || "Not saved") + (missing ? " Missing: " + missing : "");
        toast("PO not saved", missing || res.message, true);
      }
    } catch (err) {
      els.manualPoStatus.textContent = "Error: " + err.message;
      toast("Error", err.message, true);
    }
  }

  async function uploadPoPdf(e) {
    e.preventDefault();
    const file = els.poFile.files[0];
    if (!file) return;
    setLoading(els.poUploadButton, true, "Extracting...");
    els.poUploadStatus.textContent = "Uploading and extracting PO...";
    els.poExtractionResult.innerHTML = "";
    try {
      const fd = new FormData();
      fd.append("file", file);
      const res = await api("/api/purchase-orders/upload", { method: "POST", body: fd, auth: true });
      els.poUploadStatus.textContent = res.message || (res.saved ? "PO saved" : "PO not saved");
      const missing = (res.missingFields || []).join(", ");
      els.poExtractionResult.innerHTML = `
        <div class="trace-item">
          <div class="trace-top"><span class="trace-name">Extraction result</span>${badge(res.saved ? "APPROVED" : "REVIEW")}</div>
          <div class="trace-msg"><strong>Saved:</strong> ${res.saved ? "Yes" : "No"}</div>
          <div class="trace-msg"><strong>Missing:</strong> ${escapeHtml(missing || "None")}</div>
          ${res.po ? `<div class="trace-msg"><strong>PO:</strong> ${escapeHtml(res.po.poNumber || "")} | Total: ${escapeHtml(String(res.po.totalAmount || ""))} | Remaining: ${escapeHtml(String(res.po.amountRemaining || ""))}</div>` : ""}
        </div>
        <pre class="json" style="margin-top:10px;">${escapeHtml(JSON.stringify(res.extracted || res, null, 2))}</pre>`;
      if (res.saved) {
        toast("PO saved", res.po?.poNumber || "PO created");
        els.poUploadForm.reset();
        await loadPos(false);
      } else {
        toast("PO needs details", missing || "Missing fields", true);
      }
    } catch (err) {
      els.poUploadStatus.textContent = "Error: " + err.message;
      toast("PO upload failed", err.message, true);
    } finally {
      setLoading(els.poUploadButton, false, "Upload & extract PO");
    }
  }

  async function resetDatabaseAndSeed() {
    const ok = window.confirm(
      "This will TRUNCATE all tables (runs, invoices, vendors, users, POs, etc.) and repopulate the database with only demo purchase orders.\n\n" +
      "• 100 purchase orders will be created\n" +
      "• Each PO will have 2-5 line items (mixed qty/price/tax)\n" +
      "• Admin/AP/Vendor demo users will be recreated\n\n" +
      "Continue?"
    );
    if (!ok) return;

    if (els.resetDbStatus) els.resetDbStatus.textContent = "Resetting database and seeding 100 purchase orders...";
    setLoading(els.resetDbButton, true, "Resetting...");
    try {
      const res = await api("/api/admin/reset-database", { method: "POST" });
      const msg = `Done. Created ${res.purchaseOrdersCreated} POs with ${res.poLineItemsCreated} line items (vendors: ${res.vendorsReseeded}, users: ${res.usersReseeded}).`;
      if (els.resetDbStatus) els.resetDbStatus.textContent = msg;
      toast("Database reset", msg);
      // Clear stale local state; server-side data was wiped/reseeded.
      state.runs = [];
      state.vendors = [];
      state.pos = [];
      await loadPos(false);
    } catch (err) {
      if (els.resetDbStatus) els.resetDbStatus.textContent = "Error: " + err.message;
      toast("Reset failed", err.message, true);
    } finally {
      setLoading(els.resetDbButton, false, "Reset DB & Seed 100 POs");
    }
  }

  async function loadAnalytics(showToast) {
    await loadRuns(false);
    const runs = state.runs || [];
    const total = runs.length;
    const byOutcome = { APPROVE:0, REVIEW:0, HOLD:0, REJECT:0 };
    runs.forEach(r => { if (byOutcome[r.finalOutcome] !== undefined) byOutcome[r.finalOutcome]++; });
    const avgConf = total ? (runs.reduce((s,r)=>s + Number(r.overallConfidence || 0),0)/total).toFixed(1) : "0";
    const completed = runs.filter(r => r.runStatus === "COMPLETED").length;
    const cards = [
      { label:"Total processed", value: total, meta:"All runs" },
      { label:"Completed", value: completed, meta:"Finished runs" },
      { label:"Approved", value: byOutcome.APPROVE, meta: total ? ((byOutcome.APPROVE/total)*100).toFixed(0)+"%" : "0%" },
      { label:"Review", value: byOutcome.REVIEW, meta:"Needs human review" },
      { label:"Hold", value: byOutcome.HOLD, meta:"Missing/waiting" },
      { label:"Rejected", value: byOutcome.REJECT, meta:"Not payable" },
      { label:"Avg confidence", value: avgConf, meta:"Extraction confidence" },
      { label:"Auto-clear rate", value: total ? ((byOutcome.APPROVE/total)*100).toFixed(0)+"%" : "0%", meta:"Approved / total" }
    ];
    els.analyticsContent.innerHTML = cards.map(c => `
      <div class="stat-card"><div class="stat-label">${escapeHtml(c.label)}</div><div class="stat-value">${escapeHtml(String(c.value))}</div><div class="stat-meta">${escapeHtml(c.meta)}</div></div>
    `).join("");
    if (showToast) toast("Refreshed", "Analytics updated.");
  }

  async function api(path, opts = {}) {
    const headers = Object.assign({}, opts.headers || {});
    if (opts.auth !== false && state.token) headers["Authorization"] = "Bearer " + state.token;
    const res = await fetch(path, { ...opts, headers });
    if (res.status === 401) {
      logout();
      throw new Error("Session expired. Please login again.");
    }
    const text = await res.text();
    let data = null;
    try { data = text ? JSON.parse(text) : null; } catch (_) { data = text; }
    if (!res.ok) {
      const msg = (data && data.error) || (data && data.message) || (typeof data === "string" ? data : "Request failed");
      throw new Error(msg + (res.status ? ` (${res.status})` : ""));
    }
    return data;
  }

  function badge(value) {
    const v = String(value || "-");
    return `<span class="badge ${escapeHtml(v)}">${escapeHtml(v)}</span>`;
  }
  function fmtDate(v) { if (!v) return "-"; try { return new Date(v).toLocaleString(); } catch { return v; } }
  function shortId(id) { if (!id) return "-"; return String(id).slice(0, 8); }
  function initials(name) { return (name || "U").split(/[\s@._-]+/).filter(Boolean).slice(0,2).map(s=>s[0].toUpperCase()).join(""); }
  function humanRole(role) { return ({ADMIN:"Admin", AP_EMPLOYEE:"AP Employee", VENDOR:"Vendor"})[role] || role || ""; }
  function escapeHtml(s) { return String(s ?? "").replace(/&/g,"&amp;").replace(/</g,"&lt;").replace(/>/g,"&gt;").replace(/"/g,"&quot;").replace(/'/g,"&#039;"); }
  function setLoading(btn, loading, text) { btn.disabled = loading; btn.querySelector("span") ? btn.querySelector("span").textContent = text : btn.textContent = text; }
  function toast(title, message, isError) {
    const t = document.createElement("div");
    t.className = "toast" + (isError ? " error" : "");
    t.innerHTML = `<strong>${escapeHtml(title)}</strong><span>${escapeHtml(message || "")}</span>`;
    els.toastContainer.appendChild(t);
    setTimeout(() => t.remove(), 3500);
  }
})();
