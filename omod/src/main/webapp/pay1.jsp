<%@ page pageEncoding="UTF-8" contentType="text/html; charset=UTF-8" %>
<%@ include file="/WEB-INF/template/include.jsp" %>
<openmrs:require anyPrivilege="Manage Global Properties,View Cashier Bills" otherwise="/login.htm" redirect="/module/billing/pay1.form" />
<%@ include file="/WEB-INF/template/header.jsp" %>
<%-- MediHealth: Pay1 connection, bills sent to Pay1 and the reconciliation, in the legacy UI (Administration > Pay1).
     Administrators see everything; staff with "View Cashier Bills" see only their PHC's reconciliation.
     All data comes from /ws/rest/v1/billing/api/pay1 (see Pay1RestController), which checks the privileges again. --%>
<style>

  #pay1 { --brand:#005d5d; --brand-dark:#004144; --ok:#198038; --ok-bg:#defbe6; --bad:#da1e28; --bad-bg:#fff1f1;
          --wait:#8a6a00; --wait-bg:#fcf4d6; --ink:#161616; --muted:#525252; --line:#e0e0e0; --bg:#f4f4f4; --card:#fff; }
  #pay1, #pay1 * { box-sizing:border-box; }
  #pay1 { margin:0; font-family:"IBM Plex Sans","Segoe UI",Roboto,Arial,sans-serif; color:var(--ink); background:var(--bg); font-size:14px; }
  #pay1 .pay1-bar { background:var(--brand); color:#fff; padding:12px 16px; display:flex; align-items:center; gap:16px; }
  #pay1 .pay1-bar a { color:#fff; text-decoration:none; opacity:.9; font-size:13px; }
  #pay1 .pay1-bar h1 { font-size:16px; font-weight:600; margin:0; flex:1; }
  #pay1 main { max-width:880px; margin:0 auto; padding:20px 16px 48px; }
  #pay1 .card { background:var(--card); border:1px solid var(--line); padding:20px; margin-bottom:16px; }
  #pay1 h2 { font-size:15px; margin:0 0 4px; }
  #pay1 p.hint { color:var(--muted); margin:0 0 16px; font-size:13px; line-height:1.45; }
  #pay1 .status { display:flex; align-items:center; gap:14px; padding:16px 20px; border-left:6px solid var(--line); }
  #pay1 .status .dot { width:14px; height:14px; border-radius:50%; background:#a8a8a8; flex:none; }
  #pay1 .status b { font-size:16px; display:block; }
  #pay1 .status span { color:var(--muted); font-size:13px; }
  #pay1 .status.ok { border-left-color:var(--ok); background:var(--ok-bg); } #pay1 .status.ok .dot { background:var(--ok); }
  #pay1 .status.bad { border-left-color:var(--bad); background:var(--bad-bg); } #pay1 .status.bad .dot { background:var(--bad); }
  #pay1 .status.wait { border-left-color:var(--wait); background:var(--wait-bg); } #pay1 .status.wait .dot { background:var(--wait); animation:pulse 1s infinite; }
  @keyframes pulse { 50% { opacity:.3; } }
  #pay1 .grid { display:grid; grid-template-columns:1fr 1fr; gap:14px 16px; }
  @media (max-width:640px) { #pay1 .grid { grid-template-columns:1fr; } }
  #pay1 label { display:block; font-size:12px; color:var(--muted); margin-bottom:4px; }
  #pay1 input { width:100%; padding:10px 12px; border:none; border-bottom:1px solid #8d8d8d; background:#f4f4f4; font:inherit; color:var(--ink); }
  #pay1 input:focus { outline:2px solid var(--brand); outline-offset:-2px; }
  #pay1 .row { display:flex; gap:10px; flex-wrap:wrap; margin-top:18px; }
  #pay1 button { font:inherit; padding:10px 18px; border:1px solid var(--brand); background:var(--brand); color:#fff; cursor:pointer; min-height:40px; }
  #pay1 button.secondary { background:#fff; color:var(--brand); }
  #pay1 button:disabled { opacity:.5; cursor:default; }
  #pay1 button:hover:not(:disabled) { background:var(--brand-dark); color:#fff; }
  #pay1 .msg { margin-top:12px; font-size:13px; } #pay1 .msg.bad { color:var(--bad); } #pay1 .msg.ok { color:var(--ok); }
  #pay1 table { width:100%; border-collapse:collapse; font-size:13px; margin-top:12px; }
  #pay1 th, #pay1 td { text-align:left; padding:8px 10px; border-bottom:1px solid var(--line); vertical-align:top; }
  #pay1 th { width:38%; color:var(--muted); font-weight:500; background:#fafafa; }
  #pay1 .pill { display:inline-block; padding:2px 10px; border-radius:12px; font-size:12px; font-weight:600; }
  #pay1 .pill.PENDING { background:var(--wait-bg); color:var(--wait); } #pay1 .pill.COMPLETED { background:var(--ok-bg); color:var(--ok); }
  #pay1 .pill.FAILED, #pay1 .pill.REVERSED { background:var(--bad-bg); color:var(--bad); }
  #pay1 .pill.EXPIRED { background:#e8e8e8; color:#525252; }
  #pay1 .check { display:flex; align-items:center; gap:8px; font-size:14px; } #pay1 .check input { width:auto; }
  #pay1 .pill.REVERSED { background:var(--bad-bg); color:var(--bad); }
  #pay1 .hidden { display:none; }
  #pay1 code { background:#f2f4f8; padding:1px 5px; font-size:12px; }
  #pay1 h3 { font-size:13px; margin:18px 0 6px; color:var(--muted); font-weight:600; text-transform:uppercase; letter-spacing:.04em; }
  #pay1 table.map th, #pay1 table.map td, #pay1 table.list th, #pay1 table.list td { width:auto; background:none; }
  #pay1 table.map thead th, #pay1 table.list thead th { background:#fafafa; color:var(--muted); font-weight:500; }
  #pay1 table.map input { padding:6px 8px; }
  #pay1 table.list tbody tr { cursor:pointer; } #pay1 table.list tbody tr:hover { background:#edf5f5; }
  #pay1 .num { text-align:right; white-space:nowrap; }
  #pay1 .small { font-size:12px; color:var(--muted); }
  #pay1 ul.issues { margin:8px 0 0; padding-left:20px; } #pay1 ul.issues li { margin:3px 0; }
  #pay1 ul.issues.bad li { color:var(--bad); } #pay1 ul.issues.warn li { color:var(--wait); }
  #pay1 .scroll { overflow-x:auto; }
  #pay1 pre { background:#f2f4f8; padding:12px; font-size:12px; overflow-x:auto; white-space:pre-wrap; word-break:break-all; }
  #pay1 details summary { cursor:pointer; color:var(--brand); margin-top:14px; }
  #pay1 .tiles { display:grid; grid-template-columns:repeat(auto-fit,minmax(150px,1fr)); gap:10px; margin-top:14px; }
  #pay1 .tile { border:1px solid var(--line); padding:12px 14px; background:#fafafa; }
  #pay1 .tile .k { font-size:12px; color:var(--muted); } #pay1 .tile .v { font-size:20px; font-weight:600; margin-top:4px; font-variant-numeric:tabular-nums; }
  #pay1 .tile .s { font-size:12px; color:var(--muted); margin-top:2px; }
  #pay1 .tile.bad { border-color:var(--bad); background:var(--bad-bg); } #pay1 .tile.bad .v { color:var(--bad); }
  #pay1 .tile.ok .v { color:var(--ok); }
  #pay1 select { padding:10px 12px; border:none; border-bottom:1px solid #8d8d8d; background:#f4f4f4; font:inherit; width:100%; }
  #pay1 tr.flag td { background:var(--bad-bg); }
  #pay1 .golive-head { display:flex; align-items:center; gap:12px; padding:12px 14px; border-left:6px solid var(--line); margin-top:12px; }
  #pay1 .golive-head.ok { border-left-color:var(--ok); background:var(--ok-bg); } #pay1 .golive-head.bad { border-left-color:var(--bad); background:var(--bad-bg); }
  #pay1 .golive-head b { font-size:15px; }
  #pay1 .pill.GREY { background:#e8e8e8; color:#525252; }
  #pay1 table.map td.login input { min-width:130px; } #pay1 table.map td.login input + input { margin-top:6px; }
  @media print {
    #banner, #userBar, #popupTray, .pay1-bar, #app, #denied, #reconCard .row, #reconCard .grid, #reconMsg { display:none !important; }
    body, #pay1 { background:#fff; } #pay1 main { max-width:none; padding:0; } #pay1 .card { border:none; padding:0; }
    #pay1 #reconAll { display:block !important; } #pay1 details > summary { display:none; }
  }

  #pay1 { background:var(--bg); padding:0 0 24px; }
  #pay1 main { padding-top:12px; }
  #pay1 .pay1-bar { border-radius:2px; }

</style>
<div id="pay1">
<div class="pay1-bar">
  <h1 id="pay1Title">Pay1 (MediHealth)</h1>
  <a id="home" href="#">MediHealth home →</a>
</div>
<main>
  <div id="denied" class="card hidden"></div>

  <div id="app" class="hidden">
    <div class="card hidden" id="testBanner" style="border-left:6px solid #f1620e;background:#fff2e8">
      <b style="color:#b8460b">TEST MODE: Pay1 is simulated.</b>
      <span class="small">Nothing is sent to Pay1 and no money moves. Use "Simulate patient payment" in "Bills sent to Pay1" to test. QA only: switch it off before real use.</span>
    </div>
    <div class="card status" id="status">
      <div class="dot"></div>
      <div><b id="statusTitle">Not tested yet</b><span id="statusText">Press "Test connection" to check that MediHealth can reach Pay1.</span></div>
    </div>

    <div class="card" id="goLiveCard">
      <h2>Go-live check</h2>
      <p class="hint">What still has to change before real patients pay through Pay1. On QA the test values are flagged on purpose:
        the real Biller IDs, terminal IDs and departments come from Pay1. This only reads the settings below; it changes nothing.</p>
      <div class="row" style="margin-top:0"><button id="goLiveBtn" class="secondary">Check again</button></div>
      <div id="goLiveMsg" class="msg"></div>
      <div id="goLiveBody"></div>
    </div>

    <div class="card">
      <h2>Connection settings</h2>
      <p class="hint">Given by Pay1 when MediHealth is onboarded. The password is stored encrypted on the server and never shown again;
        leave it empty to keep the saved one. A PHC with its own Pay1 login (in Departments and terminals) uses that instead.
        Each PHC needs its own Biller ID there; the general Biller ID is used only if you allow it.</p>
      <div class="grid">
        <div><label for="baseUrl">Pay1 address</label><input id="baseUrl" autocomplete="off" spellcheck="false"></div>
        <div><label for="billerId">General Biller ID (optional)</label><input id="billerId" autocomplete="off" spellcheck="false"></div>
        <div><label for="username">Username</label><input id="username" autocomplete="off" spellcheck="false"></div>
        <div><label for="password">Password <span id="pwSaved"></span></label><input id="password" type="password" autocomplete="new-password"></div>
      </div>
      <div class="row">
        <label class="check" style="margin-right:auto"><input type="checkbox" id="testMode"> Test mode: simulated Pay1 (QA only)</label>
        <button id="testBtn">Test connection</button>
        <button id="saveBtn" class="secondary">Save settings</button>
      </div>
      <div id="settingsMsg" class="msg"></div>
    </div>

    <div class="card hidden" id="detailsCard">
      <h2>What Pay1 answered</h2>
      <table id="details"></table>
    </div>

    <div class="card">
      <h2>Departments and terminals</h2>
      <p class="hint">Every bill line sent to Pay1 must name a Pay1 department, and every PHC needs its own Pay1 Biller ID and terminal ID.
        Pay1 gives these when MediHealth is onboarded. Pick from Pay1's list or type the name exactly as Pay1 gave it.
        A PHC without its own Biller ID cannot send bills to Pay1, and Pay1 cannot be chosen at Start visit there.
        Tick <b>Pay1 only (no cash)</b> for a PHC that is ready: from then on every new visit there is paid through Pay1, Start visit and the cashier offer only Pay1,
        and no cash or other payment can be recorded; a bill is marked paid only when Pay1 confirms the payment.</p>
      <div id="mapMsg" class="msg"></div>
      <div id="mapBody" class="hidden">
        <h3>Our service types → Pay1 department</h3>
        <div class="scroll"><table class="map" id="typesTable"></table></div>
        <div class="grid" style="margin-top:12px">
          <div><label for="defaultDepartment">Pay1 department for anything not listed above (optional)</label><input id="defaultDepartment" list="pay1Depts"></div>
          <div><label for="channelName">Channel name sent to Pay1</label><input id="channelName"></div>
        </div>
        <h3>PHCs → Pay1 Biller ID, login and terminal</h3>
        <p class="hint" style="margin:0 0 4px">Fill in a PHC's own Pay1 login only if Pay1 gave that facility its own account; otherwise leave it empty and the general login is used.
          Passwords are stored encrypted and never shown again: leave the password empty to keep the saved one, and clear the username to remove a login.</p>
        <div class="scroll"><table class="map" id="phcTable"></table></div>
        <h3>Registration and revisit fees (paid at Records through Pay1)</h3>
        <p class="hint" style="margin:0 0 4px">A new patient pays the registration fee, a returning patient the revisit fee, before vital signs. Records makes the Pay1 bill from the patient chart after Start visit; MediHealth decides which fee from the patient's earlier visits. Walk-in lab patients pay only the lab test fee; non-paying visits pay nothing.</p>
        <div class="grid">
          <div><label for="feeRegistration">Registration fee (new patient)</label><select id="feeRegistration"></select></div>
          <div><label for="feeRevisit">Revisit fee (returning patient)</label><select id="feeRevisit"></select></div>
        </div>
        <label class="check" style="margin-top:12px"><input type="checkbox" id="useGeneralBiller"> Let PHCs without their own Biller ID use the general one (not recommended: Pay1 gives one per facility)</label>
        <datalist id="pay1Depts"></datalist>
        <div class="row"><button id="saveMapBtn">Save departments, Biller IDs, logins, terminals and fees</button></div>
        <div id="saveMapMsg" class="msg"></div>
      </div>
    </div>

    <div class="card" id="sendCard">
      <h2>Sending bills to Pay1</h2>
      <p class="hint">When this is on, every new PENDING bill of a visit whose payment method is <b>Pay1</b> (chosen when the visit is started) is sent to Pay1 by itself (checked every minute), so the patient can pay it from their Pay1 account. Bills of cash, exempted or other visits are never sent. Only bills created from the time below are sent; older bills never are. The amount sent is the bill amount; the patient pays Pay1's transaction fee.</p>
      <div class="grid">
        <div><label class="check"><input type="checkbox" id="autoSend"> Send new bills to Pay1 automatically</label></div>
        <div><label for="sendFrom">Send bills created from</label><input id="sendFrom" type="datetime-local"></div>
        <div><label for="delayMinutes">Wait before sending (minutes; time to correct a bill)</label><input id="delayMinutes" type="number" min="0" max="120"></div>
        <div><label for="expiryDays">Unpaid bills expire after (days; Pay1 cannot cancel a bill)</label><input id="expiryDays" type="number" min="1" max="365"></div>
        <div style="grid-column:1/-1"><label for="callbackUrl">Pay1 callback address (give it to Pay1; they call it when a patient pays. MediHealth also checks every minute by itself)</label><input id="callbackUrl" spellcheck="false" placeholder="https://…/medihealth/ws/rest/v1/billing/api/pay1/callback"></div>
      </div>
      <div class="row"><button id="saveSendBtn">Save sending settings</button></div>
      <div id="sendMsg" class="msg"></div>
      <h3 style="margin-top:22px">Bills sent to Pay1</h3>
      <div class="row">
        <select id="invStatus" style="max-width:220px"><option value="">All</option><option>PENDING</option><option>COMPLETED</option><option>FAILED</option><option>REVERSED</option><option>EXPIRED</option></select>
        <button id="invBtn" class="secondary">Refresh</button>
      </div>
      <div id="invMsg" class="msg"></div>
      <div class="scroll"><table class="list hidden" id="invTable" style="cursor:default"></table></div>
    </div>

    <div class="card">
      <h2>Preview a bill for Pay1</h2>
      <p class="hint">Shows exactly what MediHealth would send to Pay1 for a bill, and anything missing. <b>Nothing is sent.</b></p>
      <div class="grid">
        <div><label for="billQ">Receipt number or patient name (empty = latest bills)</label><input id="billQ" autocomplete="off"></div>
        <div style="align-self:end"><button id="billsBtn" class="secondary">Find bills</button></div>
      </div>
      <div id="billsMsg" class="msg"></div>
      <div class="scroll"><table class="list hidden" id="billsTable"></table></div>
      <div id="preview" class="hidden"></div>
    </div>

    <div class="card">
      <h2>Look up a Pay1 bill</h2>
      <p class="hint">Type a Pay1 reference or a MediHealth invoice ID to see its status on Pay1 (uses the saved settings).</p>
      <div class="grid">
        <div><label for="reference">Reference or invoice ID</label><input id="reference" autocomplete="off" spellcheck="false"></div>
        <div style="align-self:end"><button id="lookupBtn">Look up</button></div>
      </div>
      <div id="lookupMsg" class="msg"></div>
      <table id="lookup" class="hidden"></table>
    </div>
  </div>

  <div class="card hidden" id="reconCard">
    <h2>Pay1 reconciliation</h2>
    <p class="hint">Compares what <b>Pay1 says was paid</b> with the <b>Pay1 payments on MediHealth bills</b>, per PHC (Biller ID), and lists every bill that does not match. Use it each day to match the money Pay1 settles. Days run midnight to midnight, <span id="reconZone">Lagos time</span>. Patients pay Pay1's fee, so Pay1 should settle the full amounts below.</p>
    <div class="grid">
      <div><label for="reconFrom">From</label><input id="reconFrom" type="date"></div>
      <div><label for="reconTo">To (included)</label><input id="reconTo" type="date"></div>
      <div id="reconPhcBox"><label for="reconPhc">PHC</label><select id="reconPhc"><option value="">All PHCs</option></select></div>
    </div>
    <div class="row">
      <button id="reconBtn">Show</button>
      <button id="reconToday" class="secondary">Today</button>
      <button id="reconYesterday" class="secondary">Yesterday</button>
      <a id="reconCsv" href="#"><button class="secondary" type="button">Download for Excel (CSV)</button></a>
      <button id="reconPrint" class="secondary">Print</button>
    </div>
    <div id="reconMsg" class="msg"></div>
    <div id="reconOut"></div>
  </div>
</main>
</div>
<script>
(function () {
  var ctx = '${pageContext.request.contextPath}';
  // ?view=reconciliation (link under Administration): only the reconciliation
  var reconOnly = /[?&]view=reconciliation\b/.test(location.search);
  var api = ctx + '/ws/rest/v1/billing/api/pay1';
  var $ = function (id) { return document.getElementById(id); };
  $('home').href = ctx + '/spa/home';

  function esc(v) { return String(v == null ? '' : v).replace(/[&<>"]/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]; }); }
  function call(method, path, body) {
    return fetch(api + path, {
      method: method, credentials: 'same-origin',
      headers: { 'Content-Type': 'application/json', 'Accept': 'application/json' },
      body: body ? JSON.stringify(body) : undefined
    }).then(function (r) {
      return r.json().catch(function () { return {}; }).then(function (j) {
        if (r.status === 401) throw { login: true };
        if (!r.ok) throw { message: (typeof j.error === 'string' ? j.error : (j.error && j.error.message)) || ('Error ' + r.status) };
        return j;
      });
    });
  }
  function typed() {
    return { baseUrl: $('baseUrl').value, username: $('username').value, billerId: $('billerId').value, password: $('password').value, testMode: $('testMode').checked };
  }
  function setStatus(kind, title, text) {
    $('status').className = 'card status ' + kind;
    $('statusTitle').textContent = title;
    $('statusText').textContent = text;
  }
  function rows(table, list) {
    table.innerHTML = list.map(function (r) { return '<tr><th>' + esc(r[0]) + '</th><td>' + r[1] + '</td></tr>'; }).join('');
  }
  function fill(s) {
    $('baseUrl').value = s.baseUrl || '';
    $('username').value = s.username || '';
    $('billerId').value = s.billerId || '';
    $('password').value = '';
    $('pwSaved').textContent = s.passwordSaved ? '(saved)' : '(not saved yet)';
    $('testMode').checked = !!s.testMode; window.__pay1Test = !!s.testMode;
    $('testBanner').classList.toggle('hidden', !s.testMode);
  }
  function busy(on) { ['testBtn', 'saveBtn', 'lookupBtn'].forEach(function (id) { $(id).disabled = on; }); }
  function fail(e, where) {
    if (e && e.login) {
      location.href = ctx + '/spa/login?redirect=' + encodeURIComponent(location.pathname);
      return;
    }
    where.className = 'msg bad';
    where.textContent = (e && e.message) || 'Something went wrong';
  }

  call('GET', '/settings').then(function (s) {
    if (reconOnly) { $('pay1Title').textContent = 'Pay1 reconciliation'; document.title = 'Pay1 reconciliation'; }
    else $('app').classList.remove('hidden');
    fill(s);
    loadMapping();
    if (!reconOnly) loadReadiness();
    loadRecon().catch(function () {});
  }).catch(function (e) {
    if (e && e.login) return fail(e);
    // not an administrator: staff with "View Cashier Bills" still get their PHC's reconciliation
    document.title = 'Pay1 reconciliation';
    document.querySelector('#pay1 .pay1-bar h1').textContent = 'Pay1 reconciliation';
    loadRecon().catch(function () {
      document.title = 'Pay1 connection';
      $('reconCard').classList.add('hidden');
      $('denied').classList.remove('hidden');
      $('denied').innerHTML = '<h2>No access</h2><p class="hint">' + esc(e.message) + '</p>';
    });
  });

  $('testBtn').onclick = function () {
    busy(true); $('settingsMsg').textContent = '';
    setStatus('wait', 'Testing…', 'MediHealth is calling Pay1 now.');
    call('POST', '/test', typed()).then(function (t) {
      var c = t.check || {};
      if (t.connected) {
        setStatus('ok', 'Connected to Pay1', 'Merchant ' + (t.merchant || '?') + ' · answered in ' + c.millis + ' ms · ' + new Date().toLocaleString());
      } else {
        setStatus('bad', 'Not connected', c.error || 'Pay1 did not accept the request');
      }
      var list = [
        ['Result', t.connected ? '<span class="pill COMPLETED">Connected</span>' : '<span class="pill REVERSED">Failed</span>'],
        ['Pay1 address', '<code>' + esc(t.address) + '</code>'],
        ['Merchant', esc(t.merchant)],
        ['Biller ID', t.billerId ? esc(t.billerId) : '<i>not set (needed later to send bills)</i>'],
        ['HTTP status', esc(c.httpStatus || 'no answer')],
        ['Response time', esc(c.millis) + ' ms'],
        ['Pay1 message', esc(c.pay1Message || '–')]
      ];
      if (c.error) list.push(['Problem', '<span style="color:var(--bad)">' + esc(c.error) + '</span>']);
      if (t.departments) list.push(['Pay1 departments', esc(t.departments.join(', ') || 'none')]);
      if (t.services) list.push(['Pay1 services', esc(t.services.join(', ') || 'none')]);
      rows($('details'), list);
      $('detailsCard').classList.remove('hidden');
    }).catch(function (e) {
      setStatus('bad', 'Not connected', (e && e.message) || 'Test failed');
      fail(e, $('settingsMsg'));
    }).then(function () { busy(false); });
  };

  $('saveBtn').onclick = function () {
    busy(true); $('settingsMsg').textContent = '';
    call('POST', '/settings', typed()).then(function (s) {
      setTimeout(function () { if (typeof loadInvoices === 'function') loadInvoices(); }, 300);
      fill(s);
      $('settingsMsg').className = 'msg ok';
      $('settingsMsg').textContent = 'Saved.' + (s.problem ? ' Still needed: ' + s.problem + '.' : ' Press "Test connection" to check it.');
      loadReadiness();
    }).catch(function (e) { fail(e, $('settingsMsg')); }).then(function () { busy(false); });
  };

  $('lookupBtn').onclick = function () {
    busy(true); $('lookupMsg').textContent = ''; $('lookup').classList.add('hidden');
    call('POST', '/lookup', { reference: $('reference').value }).then(function (r) {
      var t = r.transaction;
      if (!t) {
        $('lookupMsg').className = 'msg bad';
        $('lookupMsg').textContent = (r.check && r.check.error) || 'Not found on Pay1';
        return;
      }
      rows($('lookup'), [
        ['Status', '<span class="pill ' + esc(t.status) + '">' + esc(t.status) + '</span>'],
        ['Invoice ID', esc(t.invoiceID)], ['Pay1 reference', esc(t.reference)],
        ['Amount', esc(t.currency) + ' ' + esc(t.totalAmount)], ['Customer ID', esc(t.customerID)],
        ['Channel / method', esc(t.channelName) + ' / ' + esc(t.paymentMethod)],
        ['Payment reference', esc(t.paymentReference || '– (not paid yet)')], ['Created on Pay1', esc(t.createdAt)]
      ]);
      $('lookup').classList.remove('hidden');
    }).catch(function (e) { fail(e, $('lookupMsg')); }).then(function () { busy(false); });
  };
  $('reference').addEventListener('keydown', function (e) { if (e.key === 'Enter') $('lookupBtn').click(); });

  // ---- Step 2: departments, terminals, preview ----
  function money(v) { return v == null ? '' : Number(v).toLocaleString('en-NG', { minimumFractionDigits: 0, maximumFractionDigits: 2 }); }
  function loadMapping() {
    $('mapMsg').className = 'msg'; $('mapMsg').textContent = 'Loading…';
    call('GET', '/mapping').then(function (m) {
      $('mapMsg').textContent = m.pay1Departments ? '' :
        'Could not read Pay1\'s department list (' + ((m.pay1Check && m.pay1Check.error) || 'no connection') + '); you can still type the names.';
      $('pay1Depts').innerHTML = (m.pay1Departments || []).map(function (d) { return '<option value="' + esc(d) + '">'; }).join('');
      $('typesTable').innerHTML = '<thead><tr><th>Our service type</th><th class="num">Priced services</th><th>Pay1 department</th></tr></thead><tbody>' +
        m.types.map(function (t) {
          return '<tr><td>' + esc(t.label) + '</td><td class="num">' + (t.services == null ? '<span class="small">stock items</span>' : esc(t.services)) +
            '</td><td><input data-type="' + esc(t.key) + '" list="pay1Depts" value="' + esc(t.pay1Department || '') + '" placeholder="not mapped"></td></tr>';
        }).join('') + '</tbody>';
      var reconSel = $('reconPhc'), reconKeep = reconSel.value;
      reconSel.innerHTML = '<option value="">All PHCs</option>' + m.phcs.map(function (p) { return '<option value="' + esc(p.uuid) + '">' + esc(p.name) + '</option>'; }).join('');
      reconSel.value = reconKeep;
      $('phcTable').innerHTML = '<thead><tr><th>PHC</th><th>Cash points</th><th>Pay1 Biller ID (one per facility)</th><th>Own Pay1 login (optional)</th><th>Pay1 terminal ID</th><th>Payment</th></tr></thead><tbody>' +
        m.phcs.map(function (p) {
          return '<tr><td>' + esc(p.name) + '</td><td class="small">' + esc(p.cashPoints.join(', ')) +
            '</td><td><input data-biller="' + esc(p.uuid) + '" value="' + esc(p.billerId || '') + '" placeholder="needed to use Pay1" aria-label="Pay1 Biller ID for ' + esc(p.name) + '"></td>' +
            '<td class="login"><input data-login-user="' + esc(p.uuid) + '" value="' + esc(p.loginUsername || '') + '" placeholder="general login" autocomplete="off" spellcheck="false" aria-label="Pay1 username for ' + esc(p.name) + '">' +
            '<input type="password" data-login-pw="' + esc(p.uuid) + '" autocomplete="new-password" placeholder="' + (p.loginPasswordSaved ? 'password saved' : 'password') + '" aria-label="Pay1 password for ' + esc(p.name) + '"></td>' +
            '<td><input data-phc="' + esc(p.uuid) + '" value="' + esc(p.terminalId || '') + '" placeholder="not set" aria-label="Pay1 terminal ID for ' + esc(p.name) + '"></td>' +
            '<td><label class="check" style="white-space:nowrap"><input type="checkbox" data-pay1only="' + esc(p.uuid) + '"' + (p.pay1OnlySince ? ' checked' : '') + ' aria-label="Pay1 only (no cash) at ' + esc(p.name) + '"> Pay1 only (no cash)</label>' +
            (p.pay1OnlySince ? '<div class="small">since ' + esc(when(p.pay1OnlySince)) + '</div>' : '') + '</td></tr>';
        }).join('') + '</tbody>';
      var feeOpts = '<option value="">not set</option>' + (m.feeServices || []).map(function (f) { return '<option value="' + esc(f.uuid) + '">' + esc(f.name) + (f.type ? ' (' + esc(f.type) + ')' : '') + '</option>'; }).join('');
      $('feeRegistration').innerHTML = feeOpts; $('feeRevisit').innerHTML = feeOpts;
      $('feeRegistration').value = (m.visitFees || {}).registration || ''; $('feeRevisit').value = (m.visitFees || {}).revisit || '';
      $('useGeneralBiller').checked = !!m.useGeneralBiller;
      $('defaultDepartment').value = m.defaultDepartment || '';
      $('channelName').value = m.channelName || '';
      $('mapBody').classList.remove('hidden');
    }).catch(function (e) { fail(e, $('mapMsg')); });
  }
  $('saveMapBtn').onclick = function () {
    var departments = {}, terminals = {}, billers = {};
    document.querySelectorAll('input[data-biller]').forEach(function (i) { if (i.value.trim()) billers[i.getAttribute('data-biller')] = i.value.trim(); });
    document.querySelectorAll('input[data-type]').forEach(function (i) { if (i.value.trim()) departments[i.getAttribute('data-type')] = i.value.trim(); });
    document.querySelectorAll('input[data-phc]').forEach(function (i) { if (i.value.trim()) terminals[i.getAttribute('data-phc')] = i.value.trim(); });
    var pay1Only = [];
    document.querySelectorAll('input[data-pay1only]').forEach(function (i) { if (i.checked) pay1Only.push(i.getAttribute('data-pay1only')); });
    var logins = {};
    document.querySelectorAll('input[data-login-user]').forEach(function (i) {
      var uuid = i.getAttribute('data-login-user'), pw = document.querySelector('input[data-login-pw="' + uuid + '"]');
      logins[uuid] = { username: i.value.trim(), password: pw ? pw.value : '' };
    });
    $('saveMapBtn').disabled = true; $('saveMapMsg').textContent = '';
    call('POST', '/mapping', { departments: departments, terminals: terminals, billers: billers, logins: logins, pay1Only: pay1Only, visitFees: { registration: $('feeRegistration').value, revisit: $('feeRevisit').value }, useGeneralBiller: $('useGeneralBiller').checked, defaultDepartment: $('defaultDepartment').value, channelName: $('channelName').value })
      .then(function () { $('saveMapMsg').className = 'msg ok'; $('saveMapMsg').textContent = 'Saved.'; loadMapping(); loadReadiness(); })
      .catch(function (e) { fail(e, $('saveMapMsg')); })
      .then(function () { $('saveMapBtn').disabled = false; });
  };

  $('billsBtn').onclick = function () {
    $('billsMsg').textContent = ''; $('billsTable').classList.add('hidden'); $('preview').classList.add('hidden');
    call('GET', '/bills?q=' + encodeURIComponent($('billQ').value)).then(function (list) {
      if (!list.length) { $('billsMsg').className = 'msg bad'; $('billsMsg').textContent = 'No bills found'; return; }
      $('billsTable').innerHTML = '<thead><tr><th>Receipt</th><th>Patient</th><th>Cash point</th><th>Status</th><th class="num">Total (₦)</th><th>Date</th></tr></thead><tbody>' +
        list.map(function (b) {
          return '<tr data-bill="' + esc(b.uuid) + '"><td>' + esc(b.receiptNumber) + '</td><td>' + esc(b.patient) + '</td><td>' + esc(b.cashPoint) +
            '</td><td>' + esc(b.status) + '</td><td class="num">' + money(b.total) + '</td><td class="small">' + esc(b.dateCreated ? new Date(b.dateCreated).toLocaleString('en-GB', { dateStyle: 'medium', timeStyle: 'short' }) : '') + '</td></tr>';
        }).join('') + '</tbody>';
      $('billsTable').classList.remove('hidden');
      document.querySelectorAll('tr[data-bill]').forEach(function (tr) { tr.onclick = function () { preview(tr.getAttribute('data-bill')); }; });
    }).catch(function (e) { fail(e, $('billsMsg')); });
  };
  $('billQ').addEventListener('keydown', function (e) { if (e.key === 'Enter') $('billsBtn').click(); });


  // ---- go-live check (gap F): what still has to change before real use
  var PILL = {
    biller: { own: ['COMPLETED', 'Own'], general: ['PENDING', 'General'], missing: ['REVERSED', 'Missing'] },
    login: { own: ['COMPLETED', 'Own'], general: ['GREY', 'General'] },
    terminal: { set: ['COMPLETED', 'Set'], missing: ['PENDING', 'Missing'], test: ['REVERSED', 'Test value'] },
    cash: { pay1Only: ['COMPLETED', 'Pay1 only'], allowed: ['REVERSED', 'Cash allowed'] }
  };
  function pill(kind, v) { var x = (PILL[kind] || {})[v] || ['GREY', v]; return '<span class="pill ' + x[0] + '">' + esc(x[1]) + '</span>'; }
  function loadReadiness() {
    $('goLiveMsg').className = 'msg'; $('goLiveMsg').textContent = 'Checking…';
    return call('GET', '/readiness').then(function (r) {
      $('goLiveMsg').textContent = '';
      var html = '<div class="golive-head ' + (r.ready ? 'ok' : 'bad') + '" data-testid="golive-head"><b>' +
        (r.ready ? 'Ready for real use' : 'Not ready for real use: ' + r.problems + (r.problems === 1 ? ' thing' : ' things') + ' to fix') + '</b></div>';
      var bad = r.issues.filter(function (i) { return i.level === 'bad'; }), warn = r.issues.filter(function (i) { return i.level !== 'bad'; });
      if (bad.length) html += '<ul class="issues bad">' + bad.map(function (i) { return '<li>' + esc(i.text) + '</li>'; }).join('') + '</ul>';
      if (warn.length) html += '<ul class="issues warn">' + warn.map(function (i) { return '<li>' + esc(i.text) + '</li>'; }).join('') + '</ul>';
      html += '<div class="scroll"><table class="map" id="goLiveTable"><thead><tr><th>PHC</th><th>Biller ID</th><th>Login</th><th>Terminal ID</th><th>Payment</th><th>Status</th></tr></thead><tbody>' +
        r.phcs.map(function (p) {
          return '<tr data-phc-name="' + esc(p.name) + '"><td>' + esc(p.name) + (p.notes.length ? '<div class="small">' + p.notes.map(esc).join('<br>') + '</div>' : '') +
            '</td><td>' + pill('biller', p.biller) + '</td><td>' + pill('login', p.login) + '</td><td>' + pill('terminal', p.terminal) +
            '</td><td>' + pill('cash', p.cash) + '</td><td>' + (p.ready ? '<span class="pill COMPLETED">Ready</span>' : '<span class="pill REVERSED">Not ready</span>') + '</td></tr>';
        }).join('') + '</tbody></table></div>';
      $('goLiveBody').innerHTML = html;
    }).catch(function (e) { fail(e, $('goLiveMsg')); });
  }
  $('goLiveBtn').onclick = function () { loadReadiness(); };

  // ---- step 3: sending bills
  function when(v) { return v ? new Date(v).toLocaleString('en-GB', { dateStyle: 'medium', timeStyle: 'short' }) : ''; }
  function loadSending() {
    call('GET', '/sending').then(function (s) {
      $('autoSend').checked = !!s.autoSend; $('delayMinutes').value = s.delayMinutes;
      $('sendFrom').value = s.sendFrom ? s.sendFrom.replace(' ', 'T') : '';
      $('expiryDays').value = s.expiryDays || 7;
      $('callbackUrl').value = s.callbackUrl || (location.origin + '/medihealth/ws/rest/v1/billing/api/pay1/callback');
    }).catch(function (e) { fail(e, $('sendMsg')); });
  }
  $('saveSendBtn').onclick = function () {
    $('saveSendBtn').disabled = true; $('sendMsg').textContent = '';
    call('POST', '/sending', { autoSend: $('autoSend').checked, sendFrom: $('sendFrom').value || null, delayMinutes: $('delayMinutes').value, expiryDays: $('expiryDays').value, callbackUrl: $('callbackUrl').value || null })
      .then(function (s) {
        $('sendFrom').value = s.sendFrom ? s.sendFrom.replace(' ', 'T') : '';
        $('sendMsg').className = 'msg ok';
        $('sendMsg').textContent = s.autoSend ? 'Saved. New bills created from ' + s.sendFrom + ' go to Pay1 ' + s.delayMinutes + ' minute(s) after they are made.' : 'Saved. Automatic sending is off.';
        loadReadiness();
      }).catch(function (e) { fail(e, $('sendMsg')); }).then(function () { $('saveSendBtn').disabled = false; });
  };
  function loadInvoices() {
    $('invMsg').textContent = '';
    call('GET', '/invoices?limit=100&status=' + encodeURIComponent($('invStatus').value)).then(function (list) {
      if (!list.length) { $('invTable').classList.add('hidden'); $('invMsg').className = 'msg'; $('invMsg').textContent = 'No bills sent to Pay1 yet.'; return; }
      $('invTable').innerHTML = '<thead><tr><th>Receipt</th><th>Patient</th><th>Cash point</th><th class="num">Amount (₦)</th><th>Pay1 status</th><th>Pay1 reference</th><th>Sent</th><th>Paid</th><th></th></tr></thead><tbody>' +
        list.map(function (i) {
          return '<tr><td>' + esc(i.receiptNumber) + '</td><td>' + esc(i.patient) + '</td><td>' + esc(i.cashPoint) + '</td><td class="num">' + money(i.amount) +
            '</td><td><span class="pill ' + esc(i.status) + '">' + esc(i.status) + '</span>' + (i.lastError ? '<div class="small" style="color:var(--bad)">' + esc(i.lastError) + '</div>' : '') +
            '</td><td>' + esc(i.reference || '–') + '</td><td class="small">' + esc(when(i.dateSent)) + '</td><td class="small">' +
            (i.datePaid ? esc(when(i.datePaid)) + '<div>' + esc([i.paymentMethod, i.paymentReference].filter(Boolean).join(' · ')) + '</div>' : (i.status === 'PENDING' ? 'waiting' + (i.dateLastChecked ? '<div>checked ' + esc(when(i.dateLastChecked)) + '</div>' : '') : '')) + '</td><td>' +
            (i.status === 'FAILED' ? '<button class="secondary resend" data-bill="' + esc(i.bill) + '">Send again</button>' : '') +
            (i.status === 'PENDING' ? '<button class="secondary checknow" data-inv="' + esc(i.uuid) + '">Check now</button>' : '') +
            (window.__pay1Test && (i.status === 'PENDING' || i.status === 'EXPIRED') ?
              '<div class="sim" style="margin-top:6px;display:flex;gap:4px;flex-wrap:wrap">' +
              '<button class="secondary simulate" data-inv="' + esc(i.uuid) + '" data-act="pay">Simulate patient payment</button>' +
              '<button class="secondary simulate" data-inv="' + esc(i.uuid) + '" data-act="reverse">Simulate reversal</button>' +
              '<button class="secondary simulate" data-inv="' + esc(i.uuid) + '" data-act="wrongAmount">Simulate wrong amount</button>' +
              '<button class="secondary simulate" data-inv="' + esc(i.uuid) + '" data-act="otherPatient">Simulate other patient</button>' +
              '<button class="secondary simulate" data-inv="' + esc(i.uuid) + '" data-act="otherBiller">Simulate other facility</button></div>' : '') + '</td></tr>';
        }).join('') + '</tbody>';
      $('invTable').classList.remove('hidden');
      document.querySelectorAll('button.simulate').forEach(function (b) {
        b.onclick = function () {
          b.disabled = true; $('invMsg').className = 'msg'; $('invMsg').textContent = 'Simulating on Pay1 (test mode)…';
          call('POST', '/simulate', { invoice: b.getAttribute('data-inv'), action: b.getAttribute('data-act') }).then(function (r) {
            $('invMsg').className = 'msg ok';
            $('invMsg').textContent = r.message + ' Refreshing in 70 seconds…';
            setTimeout(loadInvoices, 70000);
          }).catch(function (e) { fail(e, $('invMsg')); b.disabled = false; });
        };
      });
      document.querySelectorAll('button.checknow').forEach(function (b) {
        b.onclick = function () {
          b.disabled = true; $('invMsg').className = 'msg'; $('invMsg').textContent = 'Asking Pay1…';
          call('POST', '/check', { invoice: b.getAttribute('data-inv') }).then(function (i) {
            $('invMsg').className = 'msg ' + (i.lastError ? 'bad' : 'ok');
            $('invMsg').textContent = i.invoiceId + ': ' + i.status + (i.status === 'COMPLETED' ? ', paid ' + when(i.datePaid) + ' (bill now ' + i.billStatus + ')' : '') + (i.lastError ? ' - ' + i.lastError : '');
            loadInvoices();
          }).catch(function (e) { fail(e, $('invMsg')); b.disabled = false; });
        };
      });
      document.querySelectorAll('button.resend').forEach(function (b) {
        b.onclick = function () { b.disabled = true; sendBill(b.getAttribute('data-bill'), $('invMsg')).then(loadInvoices); };
      });
    }).catch(function (e) { fail(e, $('invMsg')); });
  }
  function sendBill(uuid, msgEl) {
    msgEl.className = 'msg'; msgEl.textContent = 'Sending to Pay1…';
    return call('POST', '/send', { bill: uuid }).then(function (i) {
      msgEl.className = 'msg ' + (i.status === 'FAILED' ? 'bad' : 'ok');
      msgEl.textContent = i.status === 'FAILED' ? 'Not sent: ' + (i.lastError || 'unknown reason') : 'Sent to Pay1 (' + i.invoiceId + '), status ' + i.status + ', Pay1 reference ' + (i.reference || '–');
      return i;
    }).catch(function (e) { fail(e, msgEl); });
  }
  // ---- step 5: reconciliation ----
  var reconZone = 'Africa/Lagos';
  function dayIn(offset) {
    var d = new Date(Date.now() + offset * 86400000);
    try { return new Intl.DateTimeFormat('en-CA', { timeZone: reconZone, year: 'numeric', month: '2-digit', day: '2-digit' }).format(d); }
    catch (e) { return d.toISOString().slice(0, 10); }
  }
  function reconQuery(csv) {
    return '/reconciliation?from=' + encodeURIComponent($('reconFrom').value) + '&to=' + encodeURIComponent($('reconTo').value) +
      ($('reconPhc').value ? '&location=' + encodeURIComponent($('reconPhc').value) : '') + (csv ? '&format=csv' : '');
  }
  var CHECKS = { PAID_NOT_RECORDED: 'Paid on Pay1, not on the bill', RECORDED_NOT_PAID: 'On the bill, not paid on Pay1',
    AMOUNT_DIFFERS: 'Amounts differ', BILL_CHANGED: 'Bill changed after sending', PROBLEM: 'Problem', NOT_FROM_PAY1: '"Pay1" typed in at the cashier' };
  function tile(k, v, sub, cls) { return '<div class="tile ' + (cls || '') + '"><div class="k">' + esc(k) + '</div><div class="v">' + v + '</div><div class="s">' + esc(sub || '') + '</div></div>'; }
  function reconRows(list) {
    return '<div class="scroll"><table class="list" style="cursor:default"><thead><tr><th>Bill</th><th>Patient</th><th>PHC</th><th>Pay1 status</th><th class="num">Amount</th><th class="num">On the bill</th><th>Paid on Pay1</th><th>Check</th></tr></thead><tbody>' +
      list.map(function (r) {
        var bad = r.check !== 'OK';
        return '<tr class="' + (bad ? 'flag' : '') + '" data-check="' + esc(r.check) + '"><td>' + esc(r.receiptNumber) + '<div class="small">' + esc(r.invoiceId || '') + '</div></td><td>' + esc(r.patient) +
          '<div class="small">' + esc([r.patientId, r.phone].filter(Boolean).join(' · ')) + '</div></td><td>' + esc(r.phc) + '<div class="small">' + esc(r.billerId ? 'Biller ' + r.billerId : '') + '</div></td><td><span class="pill ' + esc(r.status) + '">' + esc(r.status) + '</span></td><td class="num">' + money(r.amount) +
          '</td><td class="num">' + (r.recorded == null ? '–' : money(r.recorded)) + '</td><td>' + esc(r.datePaid || '') + '<div class="small">' + esc([r.paymentMethod, r.paymentReference].filter(Boolean).join(' · ')) + '</div></td><td>' +
          (bad ? '<b style="color:var(--bad)">' + esc(CHECKS[r.check] || r.check) + '</b><div class="small">' + esc(r.details || '') + '</div>' : '<span style="color:var(--ok)">✓ matches</span>') + '</td></tr>';
      }).join('') + '</tbody></table></div>';
  }
  function loadRecon() {
    var out = $('reconOut');
    $('reconMsg').className = 'msg'; $('reconMsg').textContent = 'Loading…';
    $('reconCsv').href = api + reconQuery(true);
    return call('GET', reconQuery(false)).then(function (r) {
      $('reconCard').classList.remove('hidden');
      $('reconMsg').textContent = '';
      reconZone = r.timeZone || reconZone;
      $('reconZone').textContent = (r.timeZone || 'Africa/Lagos').replace('Africa/', '') + ' time';
      if (r.limitedToLoginLocation) { $('reconPhcBox').innerHTML = '<label>PHC</label><div style="padding:10px 0"><b>' + esc(r.scope) + '</b> <span class="small">(the PHC you logged in at)</span></div>'; }
      var s = r.summary, diff = Number(s.difference), period = r.from === r.to ? r.from : r.from + ' to ' + r.to;
      var html = '<h3>' + esc(period) + ' · ' + esc(r.scope || 'All PHCs') + '</h3>';
      html += '<div class="card status ' + (s.problems ? 'bad' : 'ok') + '" style="margin:8px 0 0"><div class="dot"></div><div><b>' +
        (s.problems ? s.problems + ' bill' + (s.problems === 1 ? '' : 's') + ' to check' : 'Everything matches') + '</b><span>' +
        (s.problems ? 'See "Bills to check" below.' : 'Every Pay1 bill agrees with the MediHealth bill.') + '</span></div></div>';
      html += '<div class="tiles" id="reconTiles">' +
        tile('Paid on Pay1 (NGN)', money(s.paidAmount), s.paidCount + ' bill' + (s.paidCount === 1 ? '' : 's') + ' · Pay1 should settle this', 'ok') +
        tile('On MediHealth bills (NGN)', money(s.recordedAmount), s.recordedCount + ' Pay1 payment' + (s.recordedCount === 1 ? '' : 's')) +
        tile('Difference (NGN)', money(diff), diff === 0 ? 'none' : 'Pay1 minus MediHealth', diff === 0 ? 'ok' : 'bad') +
        tile('Sent to Pay1 (NGN)', money(s.sentAmount), s.sentCount + ' bill' + (s.sentCount === 1 ? '' : 's') + ' sent in the period') +
        tile('Still waiting (NGN)', money(s.pendingAmount), (s.statusCounts.PENDING || 0) + ' not paid yet') +
        '</div>';
      if (r.byPhc.length) {
        html += '<h3>Per PHC</h3><div class="scroll"><table class="list" style="cursor:default"><thead><tr><th>PHC</th><th>Biller ID</th><th class="num">Sent</th><th class="num">Paid on Pay1</th><th class="num">On MediHealth bills</th><th class="num">To check</th></tr></thead><tbody>' +
          r.byPhc.map(function (p) {
            return '<tr><td>' + esc(p.phc) + '</td><td>' + esc(p.billerId || '–') + '</td><td class="num">' + p.sentCount + ' · ' + money(p.sentAmount) + '</td><td class="num">' + p.paidCount + ' · ' + money(p.paidAmount) +
              '</td><td class="num">' + p.recordedCount + ' · ' + money(p.recordedAmount) + '</td><td class="num">' + (p.problems ? '<b style="color:var(--bad)">' + p.problems + '</b>' : '0') + '</td></tr>';
          }).join('') + '</tbody></table></div>';
      }
      if (r.byMethod.length) {
        html += '<h3>Paid with</h3><div class="scroll"><table class="list" style="cursor:default"><thead><tr><th>Method</th><th class="num">Bills</th><th class="num">NGN</th></tr></thead><tbody>' +
          r.byMethod.map(function (m) { return '<tr><td>' + esc(m.method) + '</td><td class="num">' + m.count + '</td><td class="num">' + money(m.amount) + '</td></tr>'; }).join('') + '</tbody></table></div>';
      }
      var flagged = r.rows.filter(function (x) { return x.check !== 'OK'; });
      if (flagged.length) html += '<h3 style="color:var(--bad)">Bills to check (' + flagged.length + ')</h3><div id="reconFlagged">' + reconRows(flagged) + '</div>';
      html += r.rows.length ? '<details id="reconAll"><summary>All Pay1 bills in the period (' + r.rows.length + ')</summary>' + reconRows(r.rows) + '</details>' : '<p class="small">No Pay1 bills in this period.</p>';
      if (r.truncated) html += '<p class="msg bad">Only the first 5,000 bills are shown: choose a shorter period.</p>';
      out.innerHTML = html;
      return r;
    }).catch(function (e) { fail(e, $('reconMsg')); throw e; });
  }
  $('reconFrom').value = $('reconTo').value = dayIn(0);
  $('reconBtn').onclick = function () { loadRecon().catch(function () {}); };
  $('reconToday').onclick = function () { $('reconFrom').value = $('reconTo').value = dayIn(0); loadRecon().catch(function () {}); };
  $('reconYesterday').onclick = function () { $('reconFrom').value = $('reconTo').value = dayIn(-1); loadRecon().catch(function () {}); };
  $('reconPhc').onchange = function () { loadRecon().catch(function () {}); };
  $('reconPrint').onclick = function () { window.print(); };
  ['reconFrom', 'reconTo'].forEach(function (id) { $(id).onchange = function () { $('reconCsv').href = api + reconQuery(true); }; });

  $('invBtn').onclick = loadInvoices; $('invStatus').onchange = loadInvoices;
  loadSending(); loadInvoices();

  function preview(uuid) {
    var box = $('preview');
    box.className = ''; box.innerHTML = '<p class="small">Building the preview…</p>';
    call('GET', '/preview?bill=' + encodeURIComponent(uuid)).then(function (p) {
      var r = p.pay1Request, meta = r.customerMeta || {};
      var html = '<h3>Bill ' + esc(p.receiptNumber) + '</h3>' +
        '<div class="status card ' + (p.ready ? 'ok' : 'bad') + '" style="margin:0 0 12px"><div class="dot"></div><div><b>' +
        (p.ready ? 'Ready to send to Pay1' : 'Not ready: ' + p.problems.length + ' thing' + (p.problems.length === 1 ? '' : 's') + ' to fix') +
        '</b><span>Preview only, nothing was sent.</span></div></div>';
      if (p.problems.length) html += '<ul class="issues bad">' + p.problems.map(function (x) { return '<li>' + esc(x) + '</li>'; }).join('') + '</ul>';
      if (p.warnings.length) html += '<ul class="issues warn">' + p.warnings.map(function (x) { return '<li>' + esc(x) + '</li>'; }).join('') + '</ul>';
      html += '<table>' + [
        ['Visit payment method', p.pay1Visit ? '<span class="pill COMPLETED">Pay1</span>' : esc(p.visitPaymentMethod || 'not chosen') + ' <span class="small">(not Pay1: automatic sending skips this bill)</span>'],
        ['Invoice ID', esc(r.invoiceID)], ['Customer', esc(meta.customerName) + ' · ID ' + esc(r.customerID)],
        ['Phone', esc(meta.customerPhone || '–')], ['Terminal ID', esc(r.terminalID || '–')],
        ['Biller ID', esc(r.billerID || '–')], ['Channel', esc(r.channelName)], ['Narrative', esc(r.narrative)],
        ['Total sent to Pay1', 'NGN ' + money(r.totalAmount) + (Number(r.totalAmount) === Number(p.billTotal) ? ' <span class="small">(same as the bill)</span>' : ' <b style="color:var(--bad)">bill says ' + money(p.billTotal) + '</b>')]
      ].map(function (x) { return '<tr><th>' + x[0] + '</th><td>' + x[1] + '</td></tr>'; }).join('') + '</table>';
      html += '<div class="scroll"><table class="list" style="cursor:default"><thead><tr><th>Item</th><th>Pay1 department</th><th class="num">Qty</th><th class="num">Unit price</th><th class="num">Amount</th><th>Item code</th></tr></thead><tbody>' +
        r.lines.map(function (l) {
          return '<tr><td>' + esc(l.Description) + '</td><td>' + (l.Department ? esc(l.Department) : '<b style="color:var(--bad)">not mapped</b>') +
            '</td><td class="num">' + esc(l.Quantity) + '</td><td class="num">' + money(l.UnitPrice) + '</td><td class="num">' + money(l.Amount) +
            '</td><td class="small">' + esc(l.ItemCode) + '</td></tr>';
        }).join('') + '</tbody></table></div>';
      var sent = p.pay1Invoice;
      if (sent && sent.status !== 'FAILED') {
        html += '<div class="msg ok">Already on Pay1: ' + esc(sent.invoiceId) + ', status <span class="pill ' + esc(sent.status) + '">' + esc(sent.status) + '</span>, reference ' + esc(sent.reference || '–') + ' (sent ' + esc(when(sent.dateSent)) + '). A Pay1 bill cannot be changed or sent again.</div>';
      } else if (p.ready) {
        html += (sent ? '<div class="msg bad">Last attempt failed: ' + esc(sent.lastError) + '</div>' : '') + '<div class="row"><button id="sendNowBtn">Send to Pay1 now</button></div><div id="sendNowMsg" class="msg"></div>';
      }
      html += '<details><summary>Show the exact request for Pay1</summary><pre>' + esc(JSON.stringify(r, null, 2)) + '</pre></details>';
      box.innerHTML = html;
      if ($('sendNowBtn')) $('sendNowBtn').onclick = function () {
        $('sendNowBtn').disabled = true;
        sendBill(uuid, $('sendNowMsg')).then(function (i) { loadInvoices(); if (i && i.status !== 'FAILED') setTimeout(function () { preview(uuid); }, 1500); else $('sendNowBtn').disabled = false; });
      };
      box.scrollIntoView({ behavior: 'smooth', block: 'start' });
    }).catch(function (e) { box.innerHTML = '<div class="msg bad">' + esc((e && e.message) || 'Preview failed') + '</div>'; if (e && e.login) fail(e); });
  }
})();
</script>
<%@ include file="/WEB-INF/template/footer.jsp" %>
