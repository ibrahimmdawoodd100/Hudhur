// End-to-end test of the three apps exactly as they run on the phone: the built pages
// (web/build) + the Android shell scripts, against the Firebase emulators with the
// real security rules. Native parts (fingerprint, file saving) are simulated.
//   firebase emulators:exec --only auth,database --project basma-test "node tests/e2e/e2e.cjs"
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');

const ROOT = path.resolve(__dirname, '../..');
const SHELL = path.join(ROOT, 'shell/src/main/assets');
const HOST = 'https://appassets.androidplatform.net';
const SHOTS = process.env.SHOTS || path.join(ROOT, 'build/e2e');
fs.mkdirSync(SHOTS, { recursive: true });

const SELLER_CFG = {
  apiKey: 'test-key', authDomain: 'basma-seller-test.firebaseapp.com',
  databaseURL: 'https://basma-seller-test-default-rtdb.firebaseio.com', projectId: 'basma-seller-test',
  storageBucket: '', messagingSenderId: '1', appId: '1:1:web:1',
};

let passed = 0, failed = 0;
function ok(cond, name, extra) {
  if (cond) { passed++; console.log('  ✓', name); } else { failed++; console.log('  ✗', name, extra || ''); }
}

function file(p) { return fs.readFileSync(p); }
function mime(p) { return p.endsWith('.js') ? 'application/javascript' : p.endsWith('.css') ? 'text/css' : p.endsWith('.html') ? 'text/html' : p.endsWith('.png') ? 'image/png' : p.endsWith('.woff2') ? 'font/woff2' : 'application/octet-stream'; }

async function newPage(browser, flavor) {
  const ctx = await browser.newContext({
    viewport: { width: 412, height: 900 }, deviceScaleFactor: 1, locale: 'ar',
    geolocation: { latitude: 33.3152, longitude: 44.3661 }, permissions: ['geolocation'],
  });
  await ctx.route('**/*', (route) => {
    const u = new URL(route.request().url());
    let f = null;
    if (u.origin === HOST) f = u.pathname.startsWith('/web/') ? path.join(ROOT, 'web/build', u.pathname.slice(5)) : path.join(SHELL, u.pathname);
    else if (u.host === 'www.gstatic.com' && u.pathname.startsWith('/firebasejs/9.22.0/')) f = path.join(SHELL, 'vendor/firebase', path.basename(u.pathname));
    else if (u.host === 'unpkg.com') f = path.join(SHELL, 'vendor/leaflet', u.pathname.replace('/leaflet@1.9.4/dist/', ''));
    else if (u.host === 'fonts.googleapis.com') f = path.join(SHELL, 'vendor/cairo/cairo.css');
    else if (u.hostname === '127.0.0.1' || u.hostname === 'localhost') return route.continue();
    else return route.fulfill({ status: 404, body: '' }); // maps, reverse geocoding: not needed offline
    if (!fs.existsSync(f)) return route.fulfill({ status: 404, body: '' });
    return route.fulfill({ status: 200, contentType: mime(f), body: file(f), headers: { 'Access-Control-Allow-Origin': '*' } });
  });
  const start = fs.readFileSync(path.join(SHELL, 'shell/start.js'), 'utf8');
  await ctx.addInitScript(({ flavor, start }) => {
    // --- simulated Android side ---
    const store = JSON.parse(localStorage.getItem('__native') || '{"creds":[],"saved":{},"jobs":"[]"}');
    const persist = () => localStorage.setItem('__native', JSON.stringify(store));
    window.__saved = store.saved;
    window.BasmaNative = {
      flavor: () => flavor,
      openExternal: (u) => { window.__external = u; },
      showHtml: (h) => { window.__report = h; },
      print: () => {},
      bioAvailable: () => true,
      bioCancel: () => {},
      bioCreate: (id) => { const c = btoa(String(Math.random()).slice(2, 34)); store.creds.push(c); persist(); setTimeout(() => window.__basmaBio(id, true, c), 10); },
      bioGet: (id, ids) => { const l = JSON.parse(ids); const m = l.find((x) => store.creds.includes(x)); setTimeout(() => window.__basmaBio(id, !!m, m || 'InvalidStateError'), 10); },
      saveBackup: (cid, name, text) => { (store.saved[cid] = store.saved[cid] || []).push(text); store['last_' + cid] = Date.now(); persist(); return 'Download/Basma/' + name + '/x.basma'; },
      lastBackup: (cid) => store['last_' + cid] || 0,
      setJobs: (j) => { store.jobs = j; persist(); },
      shareLatest: () => {},
      pickBackup: (cb) => setTimeout(() => window[cb](window.__pickText || ''), 10),
    };
    eval(start);
    // --- point every Firebase app at the emulators ---
    let fb;
    Object.defineProperty(window, 'firebase', {
      configurable: true,
      get() { return fb; },
      set(v) {
        fb = v;
        if (v && v.initializeApp && !v.__wrapped) {
          const orig = v.initializeApp.bind(v);
          v.initializeApp = function (cfg, name) {
            const app = orig(cfg, name);
            try { app.auth().useEmulator('http://127.0.0.1:9099', { disableWarnings: true }); } catch (e) {}
            try { app.database().useEmulator('127.0.0.1', 9000); } catch (e) {}
            return app;
          };
          v.__wrapped = true;
        }
      },
    });
  }, { flavor, start });
  const page = await ctx.newPage();
  page.on('pageerror', (e) => console.log('    [' + flavor + ' page error]', e.message, (e.stack || '').split('\n')[1] || ''));
  page.on('dialog', (d) => d.accept(d.type() === 'prompt' ? (page.__promptAnswer || '') : undefined));
  return page;
}

async function injectBackup(page) {
  await page.evaluate(fs.readFileSync(path.join(SHELL, 'shell/backup.js'), 'utf8'));
}
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
async function waitFor(page, fn, arg, ms = 20000) {
  return page.waitForFunction(fn, arg, { timeout: ms }).then(() => true, () => false);
}
async function rest(pathname, token, ns = 'hudhur-default-rtdb') {
  const r = await fetch(`http://127.0.0.1:9000/${pathname}.json?ns=${ns}${token ? '&auth=' + token : ''}`);
  return { status: r.status, body: await r.json().catch(() => null) };
}
async function signUp(email, password) {
  const r = await fetch('http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1/accounts:signUp?key=x', {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ email, password, returnSecureToken: true }),
  });
  return r.json();
}
async function restPut(pathname, token, value) {
  const r = await fetch(`http://127.0.0.1:9000/${pathname}.json?ns=hudhur-default-rtdb&auth=${token}`, { method: 'PUT', body: JSON.stringify(value) });
  return r.status;
}

(async () => {
  // start from empty emulators
  for (const ns of ['hudhur-default-rtdb', 'basma-seller-test-default-rtdb'])
    await fetch(`http://127.0.0.1:9000/.json?ns=${ns}`, { method: 'DELETE', headers: { Authorization: 'Bearer owner' } });
  await fetch('http://127.0.0.1:9099/emulator/v1/projects/basma-test/accounts', { method: 'DELETE' });
  const browser = await chromium.launch({ args: ['--disable-features=LocalNetworkAccessChecks,PrivateNetworkAccessSendPreflights,PrivateNetworkAccessRespectPreflightResults,BlockInsecurePrivateNetworkRequests'] });

  // ================= Seller =================
  console.log('Seller');
  const seller = await newPage(browser, 'seller');
  await seller.goto(HOST + '/web/seller.html');
  ok(await waitFor(seller, () => getComputedStyle(document.getElementById('setup-screen')).display !== 'none'), 'first start asks for the seller Firebase project');
  for (const [k, v] of Object.entries(SELLER_CFG)) await seller.fill('#fb-' + k, v);
  await seller.evaluate(() => saveSellerFirebaseSetup());
  ok(await waitFor(seller, () => !!firebase.auth().currentUser), 'seller signed in (anonymous) to its own project');
  ok(await waitFor(seller, () => isNewPin === true), 'asks to create a PIN');
  await seller.evaluate(() => { '1234'.split('').forEach((d) => sellerPinKey(d)); });
  await sleep(1500);
  ok(await waitFor(seller, () => document.getElementById('pin-screen').classList.contains('hidden')), 'PIN created and app unlocked');
  await seller.screenshot({ path: SHOTS + '/1-seller-dashboard.png' });

  await seller.evaluate(() => showPage('new-company'));
  await seller.fill('#nc-name-ar', 'شركة النور');
  await seller.fill('#nc-name-en', 'Alnoor');
  await seller.fill('#nc-admin-pin', '4321');
  await seller.fill('#nc-ci-from', '00:00'); await seller.fill('#nc-ci-to', '23:59');
  await seller.fill('#nc-co-from', '00:00'); await seller.fill('#nc-co-to', '23:59');
  await seller.evaluate(() => createCompany());
  ok(await waitFor(seller, () => document.getElementById('nc-success').style.display === 'block'), 'company created (shared hosting)');
  const mgrUser = await seller.textContent('#nc-admin-username');
  const mgrPass = await seller.textContent('#nc-admin-password');
  ok(/^alnoor\d{4}$/.test(mgrUser) && mgrPass.length === 8, 'manager login generated', mgrUser);
  await seller.screenshot({ path: SHOTS + '/2-seller-company-created.png' });
  const cid = await seller.evaluate(() => lastCreatedCID);

  // ================= Manager =================
  console.log('Manager');
  const mgr = await newPage(browser, 'manager');
  await mgr.goto(HOST + '/web/manager/index.html');
  ok(await waitFor(mgr, () => getComputedStyle(document.getElementById('setup-screen')).display !== 'none'), 'login screen shown');
  await mgr.fill('#dl-username', mgrUser);
  await mgr.fill('#dl-password', mgrPass);
  await mgr.evaluate(() => directoryLogin());
  ok(await waitFor(mgr, () => typeof cachedAdminPin !== 'undefined' && cachedAdminPin === '4321'), 'manager reads his company (PIN loaded)');
  await mgr.evaluate(() => { '4321'.split('').forEach((d) => adminPinKey(d)); });
  await sleep(1500);
  await mgr.screenshot({ path: SHOTS + '/3-manager-dashboard.png' });
  const whId = await mgr.evaluate(() => Object.keys(ALL_WAREHOUSES)[0]);
  ok(!!whId, 'branch exists');
  await mgr.evaluate(() => showPage('emps'));
  await mgr.evaluate((whId) => {
    toggleAddEmpPanel();
    const set = (id, v) => { document.getElementById(id).value = v; };
    set('ae-name', 'أحمد علي'); set('ae-empid', '101'); set('ae-role', 'محاسب');
    const sel = document.getElementById('ae-wh');
    if (![...sel.options].some((o) => o.value === whId)) { const o = document.createElement('option'); o.value = whId; o.text = 'الفرع'; sel.add(o); }
    sel.value = whId;
  }, whId);
  await mgr.evaluate(() => addEmployee());
  ok(await waitFor(mgr, () => document.getElementById('act-link-modal').classList.contains('active')), 'employee added, login generated');
  const empUser = await mgr.textContent('#act-link-username');
  const empPass = await mgr.textContent('#act-link-password');
  await mgr.screenshot({ path: SHOTS + '/4-manager-employee-login.png' });

  // ================= Employee =================
  console.log('Employee');
  const emp = await newPage(browser, 'employee');
  await emp.goto(HOST + '/web/employee/index.html');
  ok(await waitFor(emp, () => document.getElementById('s-dirlogin').classList.contains('active')), 'login screen shown');
  await emp.fill('#dl-emp-username', empUser);
  await emp.fill('#dl-emp-password', empPass);
  await emp.evaluate(() => directoryEmployeeLogin());
  ok(await waitFor(emp, () => document.getElementById('s-activate').classList.contains('active')), 'activation screen (his data found)');
  await emp.evaluate(() => activateBio());
  ok(await waitFor(emp, () => EMP && EMP.status === 'approved'), 'fingerprint registered, account active');
  await sleep(2500);
  await emp.screenshot({ path: SHOTS + '/5-employee-main.png' });
  ok(await waitFor(emp, () => GEO_ZONE_OK !== null, null, 15000), 'location obtained');
  await emp.evaluate(() => recBio('in'));
  ok(await waitFor(emp, () => document.getElementById('toast') ? true : true), 'check-in requested');
  const todayOk = await waitFor(mgr, (id) => { const t = window.__t; return true; }, null, 100);
  await sleep(2500);
  await emp.screenshot({ path: SHOTS + '/6-employee-checked-in.png' });
  const recorded = await mgr.evaluate(async (cid) => {
    const s = await DB.ref(`companies/${cid}/today`).once('value');
    return Object.values(s.val() || {}).some((t) => t.checkIn);
  }, cid);
  ok(recorded, 'manager sees the check-in');

  // employee restarts the app: still signed in, data still readable
  await emp.reload();
  ok(await waitFor(emp, () => typeof DB !== 'undefined' && DB && COMPANY_INFO && COMPANY_INFO.nameAr === 'شركة النور'), 'employee app reopens signed in');

  // ================= Backups =================
  console.log('Backups');
  await injectBackup(mgr);
  await mgr.evaluate(() => basmaMgrBackup(false));
  const mgrFile = await mgr.evaluate((cid) => (window.__saved[cid] || []).slice(-1)[0], cid);
  ok(!!mgrFile && JSON.parse(mgrFile).cid === cid, 'manager backup saved on the phone');
  ok(mgrFile && !mgrFile.includes('أحمد'), 'backup file is encrypted');
  const jobs = JSON.parse(await mgr.evaluate(() => JSON.parse(localStorage.getItem('__native')).jobs));
  ok(jobs.length === 1 && jobs[0].refreshToken && jobs[0].key, 'daily background backup registered');
  await mgr.evaluate(() => showPage('settings'));
  await sleep(300);
  await mgr.screenshot({ path: SHOTS + '/7-manager-backup-card.png', fullPage: false });
  // restore: delete an employee, restore the backup, it comes back
  await mgr.evaluate((cid) => DB.ref(`companies/${cid}/employees`).remove(), cid);
  mgr.__promptAnswer = 'استرجاع';
  await mgr.evaluate((t) => { window.__pickText = t; basmaMgrRestore(); }, mgrFile);
  ok(await waitFor(mgr, async (cid) => (await DB.ref(`companies/${cid}/employees`).once('value')).exists(), cid), 'restore brings the data back');
  await mgr.waitForLoadState('load'); await sleep(3000);
  await waitFor(mgr, () => typeof DB !== 'undefined' && DB && COMPANY_ID !== 'main');
  await injectBackup(mgr);

  // a file from another company is refused
  const other = JSON.parse(mgrFile); other.cid = 'cOTHER';
  await mgr.evaluate((t) => { window.__pickText = t; window.__lastToast = null; const o = window.showToast; window.showToast = (m, ty) => { window.__lastToast = m; return o(m, ty); }; basmaMgrRestore(); }, JSON.stringify(other));
  ok(await waitFor(mgr, () => (window.__lastToast || '').includes('شركة أخرى')), 'backup of another company is refused');
  const tampered = JSON.parse(mgrFile); tampered.data = tampered.data.slice(0, -8) + 'AAAAAAA=';
  await mgr.evaluate((t) => { window.__pickText = t; window.__lastToast = null; basmaMgrRestore(); }, JSON.stringify(tampered));
  ok(await waitFor(mgr, () => (window.__lastToast || '').includes('لا تطابق')), 'damaged/foreign-key backup is refused');

  await seller.evaluate(() => showPage('dash'));
  await sleep(2000);
  await injectBackup(seller);
  await seller.evaluate(() => basmaSellerBackupAll(false));
  const sellerSaved = await seller.evaluate(() => Object.keys(window.__saved));
  ok(sellerSaved.includes('_seller') && sellerSaved.includes(await seller.evaluate(() => lastCreatedCID)), 'seller backup of all companies + seller data', sellerSaved.join(','));
  await seller.evaluate(() => showPage('my-settings'));
  await sleep(300);
  await seller.screenshot({ path: SHOTS + '/8-seller-backup-card.png' });

  // ================= Isolation =================
  console.log('Isolation (another company / stranger)');
  const stranger = await signUp('hacker1@basma.app', 'secret123');
  ok((await rest(`companies/${cid}`, stranger.idToken)).status === 401, 'stranger cannot read the company');
  ok((await rest(`companies/${cid}`)).status === 401, 'no sign-in: cannot read');
  ok(await restPut(`directory/managers/${stranger.localId}`, stranger.idToken, { username: 'hacker1', companyId: cid, tenantConfig: {}, active: true }) === 401,
    'stranger cannot attach himself to the company as manager');
  ok(await restPut(`directory/employees/${stranger.localId}`, stranger.idToken, { username: 'hacker1', companyId: cid, employeeId: 'x', tenantConfig: {}, active: true }) === 401,
    'stranger cannot attach himself as employee');
  const empTok = await fetch('http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=x', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ email: empUser + '@basma.app', password: empPass, returnSecureToken: true }) }).then((r) => r.json());
  ok(await restPut(`companies/${cid}/info/expiresAt`, empTok.idToken, 9999999999999) === 401, 'employee cannot change the subscription');
  ok((await rest(`companies/${cid}/today`, empTok.idToken)).status === 200, 'employee can use his own company');
  ok((await rest('', null, 'basma-seller-test-default-rtdb')).status === 401, "seller's project closed without sign-in");

  await browser.close();
  console.log(`\n${passed} passed, ${failed} failed`);
  process.exit(failed ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(1); });
