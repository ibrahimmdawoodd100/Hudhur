// Backups for the manager and seller apps (added on top of the old pages).
// A backup is the company's whole data (companies/<id>), encrypted with AES-256-GCM
// using that company's own key (companies/<id>/info/backupKey) and bound to its id,
// so a file can only be opened and restored by the same company.
(function () {
  if (window.__basmaBackup) return;
  window.__basmaBackup = true;
  var N = window.BasmaNative, FLAVOR = N.flavor();
  var enc = new TextEncoder(), dec = new TextDecoder();

  function b64(buf) { var s = '', a = new Uint8Array(buf); for (var i = 0; i < a.length; i += 0x8000) s += String.fromCharCode.apply(null, a.subarray(i, i + 0x8000)); return btoa(s); }
  function unb64(s) { var b = atob(s), a = new Uint8Array(b.length); for (var i = 0; i < b.length; i++) a[i] = b.charCodeAt(i); return a; }
  function aesKey(k) { return crypto.subtle.importKey('raw', unb64(k), 'AES-GCM', false, ['encrypt', 'decrypt']); }
  function encrypt(cid, name, keyB64, data) {
    var iv = crypto.getRandomValues(new Uint8Array(12));
    return aesKey(keyB64).then(function (k) {
      return crypto.subtle.encrypt({ name: 'AES-GCM', iv: iv, additionalData: enc.encode(cid) }, k, enc.encode(JSON.stringify(data)));
    }).then(function (ct) {
      return JSON.stringify({ format: 'basma-backup', v: 1, cid: cid, name: name, createdAt: Date.now(), iv: b64(iv), data: b64(ct) });
    });
  }
  function decrypt(file, keyB64) {
    return aesKey(keyB64).then(function (k) {
      return crypto.subtle.decrypt({ name: 'AES-GCM', iv: unb64(file.iv), additionalData: enc.encode(file.cid) }, k, unb64(file.data));
    }).then(function (pt) { return JSON.parse(dec.decode(pt)); });
  }
  function parse(text) {
    var f; try { f = JSON.parse(text); } catch (e) { f = null; }
    if (!f || f.format !== 'basma-backup' || !f.cid || !f.iv || !f.data) throw new Error('هذا الملف ليس نسخة احتياطية من بصمة');
    return f;
  }
  function newKey() { return b64(crypto.getRandomValues(new Uint8Array(32))); }
  function keyOf(db, cid) {
    var ref = db.ref('companies/' + cid + '/info/backupKey');
    return ref.once('value').then(function (s) {
      if (s.val()) return s.val();
      var k = newKey(); return ref.set(k).then(function () { return k; });
    });
  }
  function toast(m, t) { try { showToast(m, t || 'info'); } catch (e) { alert(m); } }
  function fmt(ms) { return ms ? new Date(ms).toLocaleString('ar-IQ') : 'لم تُؤخذ نسخة بعد'; }
  var picks = 0;
  function pickFile() {
    return new Promise(function (res) { var cb = '__basmaPick' + (++picks); window[cb] = function (t) { delete window[cb]; res(t); }; N.pickBackup(cb); });
  }
  function askRestore(what) {
    var t = prompt('سيتم استبدال بيانات ' + what + ' الحالية بالكامل بمحتوى هذه النسخة.\nستُحفظ نسخة من البيانات الحالية قبل ذلك.\n\nللتأكيد اكتب: استرجاع');
    return (t || '').trim() === 'استرجاع';
  }
  function card(html) {
    var d = document.createElement('div');
    d.className = 'section-card'; d.id = 'basma-backup-card';
    d.style.border = '1px solid var(--green)';
    d.innerHTML = html; return d;
  }
  function btn(label, fn, style) {
    return '<button class="action-btn-full" style="' + (style || '') + '" onclick="' + fn + '">' + label + '</button>';
  }
  var NOTE = '<div style="font-size:12px;color:var(--text2);line-height:1.8;margin-bottom:6px">' +
    'تُحفظ نسخة مشفّرة من بيانات الشركة يومياً على هذا الموبايل تلقائياً، في مجلد <b>Download/Basma</b>. ' +
    'عند تغيير الموبايل انقل الملف (أو شاركه لنفسك عبر واتساب/Drive) ثم استورده هنا. ' +
    'الملف لا يُفتح إلا لنفس الشركة.</div>';

  // =============================== Manager ===============================
  function mgrReady() { try { return !!(DB && COMPANY_ID && COMPANY_ID !== 'main'); } catch (e) { return false; } }
  function mgrJob(key) {
    var cfg = {}; try { cfg = JSON.parse(localStorage.getItem('tenant_cfg') || '{}'); } catch (e) {}
    var token = null;
    try { var u = DB.app.auth().currentUser; if (u) token = u.refreshToken; } catch (e) {}
    return { cid: COMPANY_ID, name: (COMPANY_INFO && COMPANY_INFO.nameAr) || COMPANY_ID, dbUrl: cfg.databaseURL || DB.app.options.databaseURL,
      apiKey: cfg.apiKey || DB.app.options.apiKey, path: 'companies/' + COMPANY_ID, key: key, refreshToken: token };
  }
  window.basmaMgrBackup = function (silent) {
    if (!mgrReady()) { if (!silent) toast('انتظر حتى تُحمَّل بيانات الشركة', 'error'); return Promise.resolve(); }
    var cid = COMPANY_ID, name = (COMPANY_INFO && COMPANY_INFO.nameAr) || cid;
    return keyOf(DB, cid).then(function (key) {
      N.setJobs(JSON.stringify([mgrJob(key)]));
      return DB.ref('companies/' + cid).once('value').then(function (s) { return encrypt(cid, name, key, s.val()); });
    }).then(function (text) {
      var r = N.saveBackup(cid, name, text);
      if (!silent) toast(r ? '✅ تم حفظ النسخة: ' + r : 'تعذّر حفظ النسخة', r ? 'success' : 'error');
      mgrCard();
    }).catch(function (e) { if (!silent) toast('خطأ: ' + e.message, 'error'); });
  };
  window.basmaMgrRestore = function () {
    if (!mgrReady()) return toast('انتظر حتى تُحمَّل بيانات الشركة', 'error');
    pickFile().then(function (text) {
      if (!text) return;
      var f = parse(text);
      if (f.cid !== COMPANY_ID) throw new Error('هذه النسخة تخص شركة أخرى ولا يمكن استيرادها هنا');
      return keyOf(DB, COMPANY_ID).then(function (key) { return decrypt(f, key); }).then(function (data) {
        if (!data || !data.info) throw new Error('النسخة فارغة');
        if (!askRestore('الشركة')) return;
        return window.basmaMgrBackup(true).then(function () {
          return DB.ref('companies/' + COMPANY_ID).set(data);
        }).then(function () { toast('✅ تم استرجاع البيانات — سيُعاد التحميل', 'success'); setTimeout(function () { location.reload(); }, 1500); });
      }, function (e) { if (e && e.name === 'OperationError') throw new Error('النسخة لا تطابق مفتاح هذه الشركة'); throw e; });
    }).catch(function (e) { toast(e.message, 'error'); });
  };
  function mgrCard() {
    var page = document.getElementById('page-settings'); if (!page) return;
    var old = document.getElementById('basma-backup-card');
    var cid = mgrReady() ? COMPANY_ID : '';
    var c = card('<div class="section-title" style="color:var(--green)">💾 النسخ الاحتياطي</div>' + NOTE +
      '<div style="font-size:13px;margin-bottom:6px">آخر نسخة: <b>' + fmt(cid ? N.lastBackup(cid) : 0) + '</b></div>' +
      btn('💾 نسخ احتياطي الآن', 'basmaMgrBackup(false)') +
      btn('📤 مشاركة آخر نسخة', "BasmaNative.shareLatest('" + cid + "')", 'background:var(--surface);color:var(--text);border:1px solid var(--border)') +
      btn('📂 استيراد نسخة احتياطية', 'basmaMgrRestore()', 'background:transparent;color:var(--red);border:1px solid var(--red)'));
    if (old) old.replaceWith(c); else page.insertBefore(c, page.children[1] || null);
  }

  // =============================== Seller ===============================
  function sellerReady() { try { return !!DB; } catch (e) { return false; } }
  function sellerKey() {
    var ref = DB.ref('seller/backupKey');
    return ref.once('value').then(function (s) { if (s.val()) return s.val(); var k = newKey(); return ref.set(k).then(function () { return k; }); });
  }
  function companiesList() { try { return Object.values(allCompanies || {}); } catch (e) { return []; } }
  function backupCompany(c) {
    var name = 'bk_' + c.id + '_' + Date.now();
    return basmaSellerTenantApp(c, name, DIRECTORY_CONFIG, DIRECTORY_EMAIL_DOMAIN).then(function (app) {
      var db = app.database();
      return keyOf(db, c.id).then(function (key) {
        return db.ref('companies/' + c.id).once('value').then(function (s) {
          if (!s.val()) throw new Error('empty');
          return encrypt(c.id, c.info.nameAr || c.id, key, s.val());
        }).then(function (text) {
          N.saveBackup(c.id, c.info.nameAr || c.id, text);
          var cfg = c.info.tenantConfig, shared = c.info.hosting === 'shared';
          return { cid: c.id, name: c.info.nameAr || c.id, dbUrl: cfg.databaseURL, apiKey: cfg.apiKey, path: 'companies/' + c.id, key: key,
            email: shared ? c.info.managerUsername + '@' + DIRECTORY_EMAIL_DOMAIN : null, password: shared ? c.info.managerPassword : null };
        });
      }).finally(function () { app.delete(); });
    });
  }
  window.basmaSellerBackupAll = function (silent) {
    if (!sellerReady()) return Promise.resolve();
    var jobs = [], ok = 0, fail = 0;
    var list = companiesList().filter(function (c) { return c.info && c.info.tenantConfig; });
    var chain = sellerKey().then(function (key) {
      return DB.ref('/').once('value').then(function (s) { return encrypt('_seller', 'المورّد', key, s.val()); }).then(function (text) {
        N.saveBackup('_seller', 'المورّد', text);
        var o = DB.app.options, u = DB.app.auth().currentUser;
        jobs.push({ cid: '_seller', name: 'المورّد', dbUrl: o.databaseURL, apiKey: o.apiKey, path: '', key: key, refreshToken: u ? u.refreshToken : null });
      });
    });
    list.forEach(function (c) {
      chain = chain.then(function () { return backupCompany(c).then(function (j) { jobs.push(j); ok++; }, function () { fail++; }); });
    });
    return chain.then(function () {
      N.setJobs(JSON.stringify(jobs));
      if (!silent) toast('✅ تم نسخ ' + ok + ' شركة' + (fail ? ' — تعذّر ' + fail : '') + ' + بيانات المورّد', fail ? 'info' : 'success');
      sellerCard();
    }).catch(function (e) { if (!silent) toast('خطأ: ' + e.message, 'error'); });
  };
  window.basmaSellerRestore = function () {
    if (!sellerReady()) return;
    pickFile().then(function (text) {
      if (!text) return;
      var f = parse(text);
      if (f.cid === '_seller') {
        return sellerKey().then(function (k) { return decrypt(f, k); }).then(function (data) {
          if (!askRestore('المورّد')) return;
          return window.basmaSellerBackupAll(true).then(function () { return DB.ref('/').set(data); })
            .then(function () { toast('✅ تم الاسترجاع — سيُعاد التحميل', 'success'); setTimeout(function () { location.reload(); }, 1500); });
        });
      }
      var c = companiesList().find(function (x) { return x.id === f.cid; });
      if (!c) throw new Error('هذه النسخة لشركة غير موجودة في حسابك');
      return basmaSellerTenantApp(c, 'rs_' + Date.now(), DIRECTORY_CONFIG, DIRECTORY_EMAIL_DOMAIN).then(function (app) {
        var db = app.database();
        return keyOf(db, c.id).then(function (k) { return decrypt(f, k); }).then(function (data) {
          if (!data || !data.info) throw new Error('النسخة فارغة');
          if (!askRestore('شركة «' + (c.info.nameAr || c.id) + '»')) return;
          return backupCompany(c).catch(function () {}).then(function () { return db.ref('companies/' + c.id).set(data); })
            .then(function () { toast('✅ تم استرجاع بيانات الشركة', 'success'); });
        }).finally(function () { app.delete(); });
      });
    }).catch(function (e) { toast(e && e.name === 'OperationError' ? 'النسخة لا تطابق مفتاح هذه الشركة' : e.message, 'error'); });
  };
  function sellerCard() {
    var page = document.getElementById('page-my-settings'); if (!page) return;
    var old = document.getElementById('basma-backup-card');
    var c = card('<div class="section-title" style="color:var(--green)">💾 النسخ الاحتياطي لكل الشركات</div>' +
      NOTE.replace('بيانات الشركة', 'بيانات كل شركة وبيانات المورّد') +
      '<div style="font-size:13px;margin-bottom:6px">آخر نسخة: <b>' + fmt(N.lastBackup('_seller')) + '</b></div>' +
      btn('💾 نسخ كل الشركات الآن', 'basmaSellerBackupAll(false)') +
      btn('📤 مشاركة نسخة المورّد', "BasmaNative.shareLatest('_seller')", 'background:var(--surface);color:var(--text);border:1px solid var(--border)') +
      btn('📂 استيراد نسخة احتياطية', 'basmaSellerRestore()', 'background:transparent;color:var(--red);border:1px solid var(--red)'));
    if (old) old.replaceWith(c); else page.insertBefore(c, page.firstChild);
  }

  // ======================= automatic daily backup =======================
  var DAY = 20 * 3600 * 1000;
  function tick() {
    if (FLAVOR === 'manager') {
      mgrCard();
      if (mgrReady() && Date.now() - N.lastBackup(COMPANY_ID) > DAY) window.basmaMgrBackup(true);
    } else if (FLAVOR === 'seller') {
      sellerCard();
      if (sellerReady() && companiesList().length && Date.now() - N.lastBackup('_seller') > DAY) window.basmaSellerBackupAll(true);
    }
  }
  setTimeout(tick, 8000);
  setInterval(tick, 30 * 60 * 1000);
  document.addEventListener('click', function (e) {
    var t = e.target && e.target.closest ? e.target.closest('[onclick*="settings"]') : null;
    if (t) setTimeout(FLAVOR === 'manager' ? mgrCard : sellerCard, 50);
  }, true);
})();
