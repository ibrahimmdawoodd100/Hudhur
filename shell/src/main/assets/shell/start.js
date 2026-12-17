// Runs before the page's own scripts. Gives the old web pages what a browser gave
// them, on top of native Android: fingerprint (WebAuthn), popups/printing, links.
(function () {
  if (window.__basmaShell) return;
  window.__basmaShell = true;
  var N = window.BasmaNative;
  if (!N) return;

  // ---------- Firebase helpers used by the patched pages ----------
  function authReady(app) {
    return new Promise(function (res) {
      var off = app.auth().onAuthStateChanged(function () { off(); res(app); });
    });
  }
  // Shared-hosting companies are stored in the directory project itself: use the
  // directory app, which is signed in as this manager/employee. A company on its own
  // Firebase project ("dedicated") is opened exactly as before.
  window.basmaTenantApp = function (cfg, dir) {
    if (cfg && dir && cfg.projectId === dir.projectId) {
      var app = firebase.apps.find(function (a) { return a.name === 'directoryApp'; }) ||
        firebase.initializeApp(dir, 'directoryApp');
      return authReady(app);
    }
    return Promise.resolve(firebase.apps.find(function (a) { return a.name === 'tenantApp'; }) ||
      firebase.initializeApp(cfg, 'tenantApp'));
  };
  window.basmaInvite = function (dir, cid, username) {
    var app = firebase.apps.find(function (a) { return a.name === 'directoryApp'; }) || firebase.initializeApp(dir, 'directoryApp');
    return authReady(app).then(function () {
      if (!app.auth().currentUser) throw new Error('سجّل الخروج ثم الدخول مجدداً بحساب المدير');
      return app.database().ref('companies/' + cid + '/dirInvites/' + username).set(true);
    });
  };
  window.basmaSellerAuth = function () {
    try {
      var a = firebase.auth();
      return authReady(firebase.app()).then(function () {
        if (a.currentUser) return;
        return a.signInAnonymously().catch(function () {});
      }).catch(function () {});
    } catch (e) { return Promise.resolve(); }
  };
  window.basmaSellerTenantApp = function (c, name, dir, domain) {
    var app = firebase.initializeApp(c.info.tenantConfig, name);
    if (c.info.hosting === 'shared' && c.info.managerUsername && c.info.managerPassword) {
      return app.auth().signInWithEmailAndPassword(c.info.managerUsername + '@' + domain, c.info.managerPassword)
        .then(function () { return app; }, function () { return app; });
    }
    return Promise.resolve(app);
  };

  // ---------- Fingerprint: WebAuthn on top of Android BiometricPrompt ----------
  var seq = 0, pending = {};
  window.__basmaBio = function (id, ok, payload) {
    var p = pending[id]; if (!p) return; delete pending[id];
    if (ok) p.res(payload); else { var e = new Error(payload || 'NotAllowed'); e.name = payload || 'NotAllowedError'; p.rej(e); }
  };
  function call(fn, arg) {
    return new Promise(function (res, rej) { var id = ++seq; pending[id] = { res: res, rej: rej }; N[fn](id, arg || ''); });
  }
  function b64(buf) { var s = '', a = new Uint8Array(buf); for (var i = 0; i < a.length; i++) s += String.fromCharCode(a[i]); return btoa(s); }
  function unb64(s) { var b = atob(s), a = new Uint8Array(b.length); for (var i = 0; i < b.length; i++) a[i] = b.charCodeAt(i); return a.buffer; }
  function toBuf(x) { return x instanceof ArrayBuffer ? x : x.buffer.slice(x.byteOffset, x.byteOffset + x.byteLength); }
  function credential(idB64) {
    var raw = unb64(idB64);
    return { id: idB64.replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, ''), rawId: raw, type: 'public-key',
      response: {}, authenticatorAttachment: 'platform', getClientExtensionResults: function () { return {}; } };
  }
  function PublicKeyCredential() {}
  PublicKeyCredential.isUserVerifyingPlatformAuthenticatorAvailable = function () { return Promise.resolve(N.bioAvailable()); };
  PublicKeyCredential.isConditionalMediationAvailable = function () { return Promise.resolve(false); };
  window.PublicKeyCredential = PublicKeyCredential;
  var creds = {
    create: function (o) {
      if (!o || !o.publicKey) return Promise.reject(new DOMException('', 'NotSupportedError'));
      return call('bioCreate').then(credential);
    },
    get: function (o) {
      if (!o || !o.publicKey) return Promise.reject(new DOMException('', 'NotSupportedError'));
      var ids = (o.publicKey.allowCredentials || []).map(function (c) { return b64(toBuf(c.id)); });
      var p = call('bioGet', JSON.stringify(ids)).then(credential);
      if (o.signal) o.signal.addEventListener('abort', function () { N.bioCancel(); });
      return p;
    },
    store: function () { return Promise.resolve(); },
    preventSilentAccess: function () { return Promise.resolve(); }
  };
  try { Object.defineProperty(navigator, 'credentials', { value: creds, configurable: true }); } catch (e) {}

  // ---------- Popups (reports), printing and outside links ----------
  var ownHost = location.host;
  window.open = function (url) {
    url = url ? String(url) : '';
    if (url && url !== 'about:blank') {
      var u; try { u = new URL(url, location.href); } catch (e) { return null; }
      if (u.host !== ownHost) { N.openExternal(u.href); return null; }
      location.href = u.href; return window;
    }
    var html = '';
    var fake = {
      closed: false,
      document: {
        open: function () { html = ''; },
        write: function (s) { html += s; },
        writeln: function (s) { html += s + '\n'; },
        close: function () { N.showHtml(html); }
      },
      print: function () { N.showHtml(html); },
      focus: function () {}, close: function () { fake.closed = true; }
    };
    return fake;
  };
  window.print = function () { N.print(); };
  document.addEventListener('click', function (e) {
    var a = e.target && e.target.closest ? e.target.closest('a[href]') : null;
    if (!a) return;
    var href = a.getAttribute('href') || '';
    if (/^(https?:|tel:|mailto:|whatsapp:|intent:)/i.test(href)) {
      var u; try { u = new URL(href, location.href); } catch (x) { return; }
      if (u.host !== ownHost) { e.preventDefault(); N.openExternal(u.href); }
    }
  }, true);
})();
