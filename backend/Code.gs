/**
 * ============================================================================
 * GOOGLE APPS SCRIPT (Code.gs) - PORTAL GURU DIGITAL MIN 4 BATANG HARI v14.9.59-DEV - WA SAFETY PATCH (based on v14.9.42)
 * Terintegrasi Permanen dengan Google Sheets & Fonnte WhatsApp Gateway
 * ============================================================================
 */

// Token disimpan di Apps Script Script Properties: FONNTE_TOKEN.
var FONNTE_TOKEN_DEFAULT = "";
var WA_WAKA_DEFAULT = ""; // No fallback recipient; explicit Script Properties only.
var WA_GROUP_MIN4_ID = "120363400806587268@g.us";
var WA_GROUP_MIN4_NAME = "MIN 4 Batang Hari-ASN";

var SHEET_STATE = "DB_PORTAL_STATE";
var SHEET_GURU = "TB_GURU";
var SHEET_TENDIK = "TB_TENDIK";
var SHEET_SISWA = "TB_SISWA";
var SHEET_JADWAL = "TB_JADWAL";
var SHEET_ABSEN_GURU = "TB_PRESENSI_GURU";
var SHEET_ABSEN_SISWA = "TB_PRESENSI_SISWA";
var SHEET_NILAI_RDM = "TB_NILAI_RDM";
var SHEET_JURNAL_KBC = "TB_JURNAL_KBC";
var SHEET_LOG_WA = "TB_LOG_WA";
var SHEET_WA_LEDGER = "TB_WA_DELIVERY_LEDGER";
var WA_TEST_MODE_DEFAULT = true;

function getTargetSpreadsheet_() {
  var ss = SpreadsheetApp.getActiveSpreadsheet();
  if (ss) return ss;
  var props = PropertiesService.getScriptProperties();
  var savedId = String(props.getProperty("PORTAL_SPREADSHEET_ID") || "").trim();
  if (savedId) {
    try { return SpreadsheetApp.openById(savedId); } catch (e) {}
  }
  throw new Error("Spreadsheet aktif tidak ditemukan. Buka skrip ini dari Extensions > Apps Script di file Google Sheets.");
}

function doGet(e) {
  var params = (e && e.parameter) ? e.parameter : {};
  if (String(params.page || "") === "auth_ui") {
    return HtmlService.createHtmlOutputFromFile("Auth")
      .setTitle("Login Portal Guru MIN 4 Batang Hari")
      .setXFrameOptionsMode(HtmlService.XFrameOptionsMode.ALLOWALL);
  }
  var action = String(params.action || "pull_state").trim();

  try {
    if (action === "guru_menu_result") {
      var menuKey=String(params.key||"");
      if(!/^[A-Za-z0-9_-]{24,100}$/.test(menuKey)) return jsonpResponse_({ok:false,pending:false,error:"Kunci permintaan menu tidak valid."},params.callback);
      var menuCache=CacheService.getScriptCache(), menuCached=menuCache.get("PORTAL_GURU_MENU_RESULT_"+menuKey);
      if(!menuCached) return jsonpResponse_({ok:false,pending:true},params.callback);
      menuCache.remove("PORTAL_GURU_MENU_RESULT_"+menuKey);
      var menuResult; try{menuResult=JSON.parse(menuCached);}catch(menuParseErr){menuResult={ok:false,error:"Respons menu tidak dapat dibaca."};}
      return jsonpResponse_({ok:true,pending:false,result:menuResult},params.callback);
    }
    if (action === "auth_password_result") {
      var pwdKey=String(params.key||"");
      if(!/^pwd_[0-9a-f]{48}$/.test(pwdKey))return jsonpResponse_({ok:false,pending:false,error:"Kunci tidak valid."},params.callback);
      var pwdCache=CacheService.getScriptCache(), cachedPwd=pwdCache.get("PORTAL_PASSWORD_RESULT_"+pwdKey);
      if(!cachedPwd)return jsonpResponse_({ok:false,pending:true},params.callback);
      pwdCache.remove("PORTAL_PASSWORD_RESULT_"+pwdKey);
      var pwdResult;try{pwdResult=JSON.parse(cachedPwd);}catch(ignore){pwdResult={ok:false,error:"Respons tidak dapat dibaca."};}
      return jsonpResponse_({ok:true,pending:false,result:pwdResult},params.callback);
    }
    if (action === "auth_admin_result") {
      var resultKey = String(params.key || "");
      if (!/^[A-Za-z0-9_-]{24,80}$/.test(resultKey)) {
        return jsonpResponse_({ ok:false, pending:false, error:"Kunci permintaan tidak valid." }, params.callback);
      }
      var cache = CacheService.getScriptCache();
      var cached = cache.get("PORTAL_AUTH_ADMIN_RESULT_" + resultKey);
      if (!cached) return jsonpResponse_({ ok:false, pending:true }, params.callback);
      cache.remove("PORTAL_AUTH_ADMIN_RESULT_" + resultKey);
      var cachedResult;
      try { cachedResult = JSON.parse(cached); }
      catch (cacheErr) { cachedResult = { ok:false, error:"Hasil permintaan tidak dapat dibaca." }; }
      return jsonpResponse_({ ok:true, pending:false, result:cachedResult }, params.callback);
    }
    if (action === "event_pull") {
      return jsonResponse_(readPortalEvents_(params));
    }
    if (action === "pull_state") {
      var fullState = readFullPortalState_();
      var pullResult = {
        ok: true,
        action: "pull_state",
        timestamp: new Date().toISOString(),
        fullState: fullState,
        data: fullState
      };
      // Dukung pembacaan lintas perangkat melalui JSONP untuk klien yang
      // memakai elemen <script> dan tidak dapat membaca respons CORS.
      return jsonpResponse_(pullResult, params.callback);
    }

    if (action === "update_guru" || action === "update_tendik") {
      var updated = applySinglePtkUpdate_(action, params);
      return jsonResponse_({ ok: true, action: action, updated: updated });
    }

    if (action === "presensi_guru") {
      appendLogAbsenGuru_(params);
      var msgAbsen = buildPresensiWaMessage_(params);
      var targets = collectTargets_([params.waGuru, params.noWa, params.waKepala, params.waWaka]);
      var waRes = sendFonnteBatch_(targets, msgAbsen, params.fonnteToken, "ABSEN_" + (params.tanggal || "") + "_" + (params.nama || "") + "_" + (params.kelas || "") + "_" + (params.jamKe || ""));
      return jsonResponse_({ ok: true, action: action, wa: waRes });
    }

    if (action === "pengumuman_wa_guru" || action === "dispatch_wa") return jsonResponse_({ ok:false, blocked:true, error:"Pengiriman pengumuman melalui GET dinonaktifkan." });
    if (action === "tes_wa" || action === "alert_belum_absen") {
      var textMsg = String(params.message || "Tes Koneksi Notifikasi WA Portal Guru MIN 4 Batang Hari berhasil.").trim();
      var rawGetTargets = [];
      if (params.waGuruList) rawGetTargets.push(params.waGuruList);
      if (params.waGuru) rawGetTargets.push(params.waGuru);
      if (params.noWa) rawGetTargets.push(params.noWa);
      if (action !== "pengumuman_wa_guru" && action !== "dispatch_wa") {
        if (params.waKepala) rawGetTargets.push(params.waKepala);
        if (params.waWaka) rawGetTargets.push(params.waWaka);
      }
      var targetList = collectTargets_(rawGetTargets);
      var dedupKey = String(params.judul || action) + "_" + textMsg.slice(0, 24);
      var sentRes = sendFonnteBatch_(targetList, textMsg, params.fonnteToken, dedupKey);
      return jsonResponse_({ ok:true, action:action, wa:sentRes, waGroup:{sent:0,total:0,blocked:true} });
    }

    if (action === "push_state" || action === "update_pin") {
      var pinParam = String(params.restrictedSwitchPin || "").trim();
      var tsParam = Number(params.settingsUpdatedAt || params.lastMasterUpdatedAt || Date.now());
      if (pinParam) {
        var lockGet = LockService.getScriptLock();
        lockGet.waitLock(20000);
        try {
          var stGet = readFullPortalState_() || {};
          if (!stGet.settings || typeof stGet.settings !== "object") stGet.settings = {};
          stGet.settings.restrictedSwitchPin = pinParam;
          stGet.restrictedSwitchPin = pinParam;
          stGet.settingsUpdatedAt = tsParam;
          stGet.lastMasterUpdatedAt = Math.max(Number(stGet.lastMasterUpdatedAt || 0), tsParam);
          writeFullPortalState_(stGet, { force: true, lockAlreadyHeld: true });
        } finally {
          lockGet.releaseLock();
        }
      }
      return jsonResponse_({ ok: true, action: action, restrictedSwitchPin: pinParam || null });
    }

    return jsonResponse_({ ok: true, action: action, info: "Endpoint aktif v14.9.42 - WA GROUP" });
  } catch (err) {
    return jsonResponse_({ ok: false, error: String(err && err.message ? err.message : err) });
  }
}

function doPost(e) {
  try {
    // Kiriman browser memakai form-urlencoded dengan field payload.
    // Prioritaskan e.parameter.payload agar state lengkap laptop tersimpan utuh;
    // tetap dukung klien lama yang mengirim JSON mentah.
    var formPayload = (e && e.parameter && e.parameter.payload) ? String(e.parameter.payload) : "";
    var rawBody = formPayload || ((e && e.postData && e.postData.contents) ? e.postData.contents : "{}");
    var payload;
    try {
      payload = JSON.parse(rawBody);
    } catch (parseErr) {
      // Fallback jika runtime menyajikan body form-urlencoded pada postData.contents.
      var matchPayload = String(rawBody).match(/(?:^|&)payload=([^&]*)/);
      if (!matchPayload) throw parseErr;
      payload = JSON.parse(decodeURIComponent(matchPayload[1].replace(/\+/g, " ")));
    }
    var action = String(payload.action || "push_state").trim();

    // Perubahan sandi mandiri: token dan sandi hanya di badan POST, cache hanya hasil.
    if(action==="auth_change_password"&&payload.bridgeRequestId){
      var pwdBridgeId=String(payload.bridgeRequestId);
      if(!/^pwd_[0-9a-f]{48}$/.test(pwdBridgeId))return jsonResponse_({ok:false,error:"ID permintaan tidak valid."});
      var pwdBridgeResult;
      try{pwdBridgeResult=handlePortalAuthAction_(action,payload);}
      catch(ignore){pwdBridgeResult={ok:false,error:"Perubahan sandi tidak dapat diproses. Periksa hasil sebelum mengulang."};}
      var safePwdResult=pwdBridgeResult&&pwdBridgeResult.ok
        ?{ok:true,message:String(pwdBridgeResult.message||"Kata sandi berhasil diperbarui.")}
        :{ok:false,error:String(pwdBridgeResult&&pwdBridgeResult.error||"Perubahan gagal.")};
      CacheService.getScriptCache().put("PORTAL_PASSWORD_RESULT_"+pwdBridgeId,JSON.stringify(safePwdResult),120);
      return jsonResponse_({ok:true,queued:true});
    }
    // PORTAL_AUTH_ADMIN_BRIDGE — jembatan POST + JSONP untuk UI lintas-origin.
    // Kunci hasil acak hanya dipakai sekali; token dan payload tetap di badan POST.
    if ((/^auth_admin_(list|login_history|create|reset|toggle|unlock)$/.test(action) || /^auth_special_bell_(register|unregister|status|send|history|delete_history)$/.test(action)) && payload.bridgeRequestId) {
      var bridgeId = String(payload.bridgeRequestId);
      if (!/^[A-Za-z0-9_-]{24,80}$/.test(bridgeId)) {
        return jsonResponse_({ ok:false, error:"ID permintaan admin tidak valid." });
      }
      var bridgeResult;
      try { bridgeResult = handlePortalAuthAction_(action, payload); }
      catch (bridgeErr) { bridgeResult = { ok:false, error:String(bridgeErr && bridgeErr.message || bridgeErr) }; }
      CacheService.getScriptCache().put(
        "PORTAL_AUTH_ADMIN_RESULT_" + bridgeId,
        JSON.stringify(bridgeResult || { ok:false, error:"Respons server kosong." }),
        120
      );
      return jsonResponse_({ ok:true, queued:true });
    }

    // PORTAL_AUTH_V1 — jalur autentikasi lama dipertahankan untuk klien yang sudah berjalan.
    if (action.indexOf("auth_") === 0) {
      return jsonResponse_(handlePortalAuthAction_(action, payload));
    }

    if (action === "special_bell_ack") return jsonResponse_(specialBellAck_(payload));
    if (action === "event_append") {
      return jsonResponse_(appendPortalEvent_(payload));
    }

    // Sinkronisasi terbatas dari akun guru: tidak pernah menerima fullState/master.
    if (action === "teacher_data_sync") {
      return jsonResponse_(saveTeacherDataPatch_(payload));
    }

    if (action === "guru_menu" && payload.bridgeRequestId) {
      // Bridge POST + JSONP: samakan pola respons dengan panel admin agar
      // browser GitHub Pages dapat menerima hasil operasi menu lintas-origin.
      var menuBridgeId = String(payload.bridgeRequestId);
      if (/^(ambil|simpan)JurnalBK$/.test(String(payload.operation||"")) && !/^gmenu_bk_[0-9a-f]{48}$/.test(menuBridgeId)) return jsonResponse_({ok:false,error:"Kunci permintaan BK tidak valid."});
      if (!/^[A-Za-z0-9_-]{24,100}$/.test(menuBridgeId)) {
        return jsonResponse_({ ok:false, error:"ID permintaan menu tidak valid." });
      }
      var menuBridgeResult;
      try {
        menuBridgeResult = handleGuruMenuRequest_(payload);
      } catch (menuBridgeErr) {
        menuBridgeResult = { ok:false, error:String(menuBridgeErr && menuBridgeErr.message || menuBridgeErr) };
      }
      CacheService.getScriptCache().put(
        "PORTAL_GURU_MENU_RESULT_" + menuBridgeId,
        JSON.stringify(menuBridgeResult || { ok:false, error:"Respons menu kosong." }),
        120
      );
      return jsonResponse_({ ok:true, queued:true });
    }
    if (action === "guru_menu") {
      return jsonResponse_(handleGuruMenuRequest_(payload));
    }

    if (action === "delete_announcement") {
      return jsonResponse_(deleteAnnouncementsServer_(payload.ids || []));
    }

    if (action === "presensi_guru" && payload.detail) {
      var det = Object.assign({}, payload.detail, {
        waGuru: payload.waGuru,
        waKepala: payload.waKepala,
        waWaka: payload.waWaka,
        fonnteToken: payload.fonnteToken
      });
      appendLogAbsenGuru_(det);
      var msgDet = String(payload.message || det.message || buildPresensiWaMessage_(det)).trim();
      var tDet = collectTargets_([det.waGuru, det.noWa, det.waKepala, det.waWaka]);
      sendFonnteBatch_(tDet, msgDet, det.fonnteToken, "ABSEN_" + (det.tanggal || "") + "_" + (det.nama || "") + "_" + (det.kelas || "") + "_" + (det.jamKe || ""));
    }

    if (action === "push_state" || action === "sync_full_state" || action === "presensi_guru") {
      var incomingState = payload.fullState || payload.state || (payload.settings || payload.guruList || payload.jadwalList ? payload : null);
      if (incomingState && typeof incomingState === "object") {
        if (payload.restrictedSwitchPin) {
          if (!incomingState.settings || typeof incomingState.settings !== "object") incomingState.settings = {};
          incomingState.settings.restrictedSwitchPin = String(payload.restrictedSwitchPin).trim();
          incomingState.restrictedSwitchPin = String(payload.restrictedSwitchPin).trim();
        }
        if (payload.settingsUpdatedAt) {
          incomingState.settingsUpdatedAt = Number(payload.settingsUpdatedAt);
        }
        var savedMeta = writeFullPortalState_(incomingState, { force: Boolean(payload.force) });
        return jsonResponse_({
          ok: true,
          action: action,
          savedAt: savedMeta.savedAt,
          lastMasterUpdatedAt: savedMeta.lastMasterUpdatedAt,
          restrictedSwitchPin: savedMeta.restrictedSwitchPin
        });
      }
    }

    if (action === "wa_test_wakur") {
      var testMessage=String(payload.message||"").trim();
      if(!testMessage) return jsonResponse_({ok:false,blocked:true,error:"Pesan uji kosong."});
      var propsTest=PropertiesService.getScriptProperties();
      var testToken=String(propsTest.getProperty("FONNTE_TOKEN")||"").trim();
      if(!testToken) return jsonResponse_({ok:false,blocked:true,error:"Fonnte belum diaktifkan pada Script Properties."});
      var testArmed=String(propsTest.getProperty("WA_TEST_ARMED")||"").toLowerCase()==="true";
      if(!testArmed) return jsonResponse_({ok:false,blocked:true,error:"Uji Wakur belum diaktifkan secara eksplisit pada Script Properties."});
      var wakur=normalizeWa_(propsTest.getProperty("WA_TEST_WAKUR")||"");
      if(!wakur || wakur!=="6282177188070") return jsonResponse_({ok:false,blocked:true,error:"Nomor uji tidak cocok dengan nomor Wakur yang telah dikonfirmasi."});
      var testLock=LockService.getScriptLock();
      testLock.waitLock(20000);
      try {
        if(String(propsTest.getProperty("WA_TEST_ARMED")||"").toLowerCase()!=="true") return jsonResponse_({ok:false,blocked:true,error:"Otorisasi uji sudah digunakan atau dicabut."});
        var testLedger=getOrCreateSheet_(getTargetSpreadsheet_(),SHEET_WA_LEDGER);
        if(testLedger.getLastRow()===0) testLedger.appendRow(["KEY","ANNOUNCEMENT_ID","RECIPIENT","STATUS","UPDATED_AT","DETAIL"]);
        var testKey="TEST_WAKUR_ONESHOT|6282177188070";
        var testRows=testLedger.getLastRow()>1?testLedger.getRange(2,1,testLedger.getLastRow()-1,6).getValues():[];
        for(var ti=0;ti<testRows.length;ti++) if(String(testRows[ti][0])===testKey) return jsonResponse_({ok:false,blocked:true,error:"Uji satu kali untuk Wakur sudah pernah diproses."});
        testLedger.appendRow([testKey,"TEST_WAKUR_ONESHOT","6282177188070","CLAIMED",new Date(),"One-shot authorization consumed before provider call"]);
        propsTest.setProperty("WA_TEST_ARMED","false");
        var testResult=sendFonnteBatch_([wakur],testMessage,testToken,"TEST_WAKUR_ONESHOT");
        var testStatus=Number(testResult.sent||0)===1?"SENT":"UNKNOWN";
        testLedger.getRange(testLedger.getLastRow(),4,1,3).setValues([[testStatus,new Date(),JSON.stringify(testResult).slice(0,1000)]]);
        return jsonResponse_({ok:testStatus==="SENT",action:action,recipientScope:"WAKUR_ONLY",wa:testResult});
      } finally { testLock.releaseLock(); }
    }
    if (
      action === "dispatch_wa" ||
      action === "pengumuman_wa_guru" ||
      action === "tes_wa" ||
      action === "alert_belum_absen"
    ) {
      var msg = String(
        (payload.announcement && payload.announcement.pesan) ||
        payload.message ||
        ""
      ).trim();

      var recips = Array.isArray(payload.waGuruList) ? payload.waGuruList.slice() : [];
      if (Array.isArray(payload.recipients)) {
        payload.recipients.forEach(function (r) {
          if (r && (r.noWa || r.wa)) recips.push(r.noWa || r.wa);
        });
      }
      if (payload.waGuru) recips.push(payload.waGuru);
      if (payload.noWa) recips.push(payload.noWa);
      if (action !== "pengumuman_wa_guru" && action !== "dispatch_wa") {
        if (payload.waKepala) recips.push(payload.waKepala);
        if (payload.waWaka) recips.push(payload.waWaka);
      }

      if(action==="dispatch_wa"||action==="pengumuman_wa_guru") return jsonResponse_(dispatchValidatedAnnouncement_(payload,msg));
      var targets=collectTargets_(recips);
      var dedupId=String(payload.judul||action)+"_"+msg.slice(0,24);
      var waResult=sendFonnteBatch_(targets,msg,payload.fonnteToken,dedupId);
      return jsonResponse_({ok:true,action:action,wa:waResult,waGroup:{sent:0,total:0,blocked:true}});
    }

    if (payload.fullState || payload.state) {
      writeFullPortalState_(payload.fullState || payload.state, { force: Boolean(payload.force) });
    }

    return jsonResponse_({ ok: true, action: action });
  } catch (err) {
    return jsonResponse_({ ok: false, error: String(err && err.message ? err.message : err) });
  }
}

/* ============================================================================
 * PENYIMPANAN & PEMBACAAN STATE PERMANEN (CHUNK-SAFE > 50.000 KARAKTER PER SEL)
 * ============================================================================ */

var SHEET_WA_ANNOUNCEMENT_TOMBSTONES = "TB_WA_ANNOUNCEMENT_TOMBSTONES";

function readAnnouncementTombstones_() {
  var sh = getTargetSpreadsheet_().getSheetByName(SHEET_WA_ANNOUNCEMENT_TOMBSTONES);
  var out = {};
  if (!sh || sh.getLastRow() < 2) return out;
  var rows = sh.getRange(2, 1, sh.getLastRow() - 1, 3).getValues();
  rows.forEach(function (r) { var id = String(r[0] || "").trim(); if (id) out[id] = true; });
  return out;
}

function deleteAnnouncementsServer_(rawIds) {
  var ids = Array.isArray(rawIds) ? rawIds.map(function (v) { return String(v || "").trim(); }).filter(Boolean) : [];
  ids = ids.filter(function (id, i) { return ids.indexOf(id) === i; });
  if (!ids.length) return { ok: false, error: "ID pengumuman yang akan dihapus wajib dikirim." };
  if (ids.length > 500) return { ok: false, error: "Maksimal 500 ID per permintaan." };
  var lock = LockService.getScriptLock(); lock.waitLock(20000);
  try {
    var ss = getTargetSpreadsheet_(), sh = getOrCreateSheet_(ss, SHEET_WA_ANNOUNCEMENT_TOMBSTONES);
    if (sh.getLastRow() === 0) sh.appendRow(["ANNOUNCEMENT_ID", "DELETED_AT", "SOURCE"]);
    var known = readAnnouncementTombstones_(), now = new Date();
    ids.forEach(function (id) {
      if (!known[id]) sh.appendRow([id, now, "EXPLICIT_DELETE_ACTION"]);
    });
    var state = readFullPortalState_() || {};
    if (!Array.isArray(state.pengumumanList)) state.pengumumanList = [];
    state.pengumumanList = state.pengumumanList.filter(function (item) { return ids.indexOf(String(item && item.id || "").trim()) === -1; });
    state.lastMasterUpdatedAt = Date.now();
    var saved = writeFullPortalState_(state, { force: true, lockAlreadyHeld: true });
    return { ok: true, deletedCount: ids.length, savedAt: saved.savedAt, tombstonesStored: true };
  } finally { lock.releaseLock(); }
}

function writeFullPortalState_(stateObj, opts) {
  var options = opts || {};
  if (!stateObj || typeof stateObj !== "object") {
    throw new Error("Payload state kosong.");
  }
  // Hindari meminta ScriptLock dua kali dari fungsi pemanggil yang sudah memegang lock.
  var ownsLock = !options.lockAlreadyHeld;
  var lock = ownsLock ? LockService.getScriptLock() : null;
  if (ownsLock) lock.waitLock(20000);
  try {
    var ss = getTargetSpreadsheet_();
    var sh = getOrCreateSheet_(ss, SHEET_STATE);

    var existingState = readFullPortalState_();

    // Tombstone server-side prevents deleted announcements from returning via stale client sync.
    if (Array.isArray(stateObj.pengumumanList)) {
      var deletedAnnouncementIds = readAnnouncementTombstones_();
      stateObj.pengumumanList = stateObj.pengumumanList.filter(function (item) {
        return !deletedAnnouncementIds[String(item && item.id || "").trim()];
      });
    }
    if (!stateObj.settings || typeof stateObj.settings !== "object") {
      stateObj.settings = (existingState && existingState.settings && typeof existingState.settings === "object")
        ? Object.assign({}, existingState.settings)
        : {};
    }
    var incomingPin = String(
      (stateObj.settings && stateObj.settings.restrictedSwitchPin) ||
      stateObj.restrictedSwitchPin ||
      ""
    ).trim();
    var existingPin = String(
      (existingState && existingState.settings && existingState.settings.restrictedSwitchPin) ||
      (existingState && existingState.restrictedSwitchPin) ||
      ""
    ).trim();
    var incomingSetTs = Number(stateObj.settingsUpdatedAt || stateObj.lastMasterUpdatedAt || 0);
    var existingSetTs = Number((existingState && (existingState.settingsUpdatedAt || existingState.lastMasterUpdatedAt)) || 0);
    var resolvedPin = incomingPin || existingPin || "4040";
    if (existingPin && existingPin !== "4040" && (!incomingPin || incomingPin === "4040") && existingSetTs > incomingSetTs) {
      resolvedPin = existingPin;
    }
    stateObj.settings.restrictedSwitchPin = resolvedPin;
    stateObj.restrictedSwitchPin = resolvedPin;
    stateObj.settingsUpdatedAt = Math.max(incomingSetTs, existingSetTs, Date.now());

    var oldTs = Number((existingState && existingState.lastMasterUpdatedAt) || 0);
    var newTs = Number(stateObj.lastMasterUpdatedAt || Date.now());
    if (!options.force && existingState && oldTs > 0 && newTs > 0 && newTs < oldTs) {
      if (resolvedPin !== existingPin) {
        existingState.settings = Object.assign({}, existingState.settings || {}, { restrictedSwitchPin: resolvedPin });
        existingState.restrictedSwitchPin = resolvedPin;
        existingState.settingsUpdatedAt = stateObj.settingsUpdatedAt;
        writeChunksToSheet_(sh, JSON.stringify(existingState));
      }
      return { savedAt: new Date().toISOString(), lastMasterUpdatedAt: oldTs, skippedOlder: true, restrictedSwitchPin: resolvedPin };
    }
    stateObj.lastMasterUpdatedAt = Math.max(newTs, Date.now());

    writeChunksToSheet_(sh, JSON.stringify(stateObj));
    syncStructuredTables_(ss, stateObj);

    return {
      savedAt: Utilities.formatDate(new Date(), "Asia/Jakarta", "yyyy-MM-dd HH:mm:ss"),
      lastMasterUpdatedAt: stateObj.lastMasterUpdatedAt,
      restrictedSwitchPin: resolvedPin
    };
  } finally {
    if (ownsLock && lock) lock.releaseLock();
  }
}

/*
 * EVENT LEDGER v1 — tahap persiapan.
 * Catatan: actorId/actorName pada payload masih klaim dari klien, BUKAN autentikasi.
 * Jangan gunakan endpoint ini untuk otorisasi atau data sensitif sebelum identitas
 * diverifikasi melalui mekanisme login server-side.
 */
var SHEET_EVENTS = "TB_SYNC_EVENTS";
var EVENT_ENTITY_TYPES = ["guru", "tendik", "siswa", "jadwal", "absensi_guru", "absensi_siswa", "nilai", "jurnal", "settings"];
var EVENT_OPERATIONS = ["create", "update", "delete", "upsert"];

function appendPortalEvent_(payload) {
  var eventId = String(payload.eventId || "").trim();
  var entityType = String(payload.entityType || "").trim().toLowerCase();
  var entityId = String(payload.entityId || "").trim();
  var operation = String(payload.operation || "").trim().toLowerCase();
  var actorId = String(payload.actorId || "").trim();
  var actorName = String(payload.actorName || "").trim();
  var baseVersion = Number(payload.baseVersion || 0);
  var eventData = payload.data;
  if (!eventId || eventId.length > 120) throw new Error("eventId wajib diisi (maksimal 120 karakter).");
  if (EVENT_ENTITY_TYPES.indexOf(entityType) === -1) throw new Error("entityType tidak diizinkan.");
  if (!entityId || entityId.length > 180) throw new Error("entityId wajib diisi (maksimal 180 karakter).");
  if (EVENT_OPERATIONS.indexOf(operation) === -1) throw new Error("operation tidak diizinkan.");
  if (!actorId || actorId.length > 120 || !actorName || actorName.length > 160) throw new Error("Identitas pencatat wajib diisi.");
  if (!eventData || typeof eventData !== "object") throw new Error("data perubahan wajib berupa objek.");
  var dataJson = JSON.stringify(eventData);
  if (dataJson.length > 30000) throw new Error("Data perubahan melebihi batas 30.000 karakter.");
  if (!isFinite(baseVersion) || baseVersion < 0 || Math.floor(baseVersion) !== baseVersion) throw new Error("baseVersion tidak valid.");

  var lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    var sh = getOrCreateSheet_(getTargetSpreadsheet_(), SHEET_EVENTS);
    var headers = ["EVENT_ID","SERVER_TIME","ACTOR_ID_CLAIMED","ACTOR_NAME_CLAIMED","ENTITY_TYPE","ENTITY_ID","OPERATION","BASE_VERSION","ENTITY_VERSION","DATA_JSON","STATUS"];
    if (sh.getLastRow() === 0) sh.appendRow(headers);
    var lastRow = sh.getLastRow();
    if (lastRow >= 2) {
      var rows = sh.getRange(2, 1, lastRow - 1, headers.length).getValues();
      for (var i = 0; i < rows.length; i++) {
        if (String(rows[i][0]) === eventId) {
          return { ok: true, duplicate: true, eventId: eventId, entityVersion: Number(rows[i][8]), status: String(rows[i][10]), warning: "Actor masih merupakan klaim klien." };
        }
      }
      var currentVersion = 0;
      for (var j = 0; j < rows.length; j++) {
        if (String(rows[j][4]) === entityType && String(rows[j][5]) === entityId) {
          currentVersion = Math.max(currentVersion, Number(rows[j][8]) || 0);
        }
      }
      if (currentVersion !== baseVersion) {
        return { ok: false, conflict: true, eventId: eventId, currentVersion: currentVersion, expectedBaseVersion: baseVersion };
      }
      var nextVersion = currentVersion + 1;
    } else {
      if (baseVersion !== 0) return { ok: false, conflict: true, eventId: eventId, currentVersion: 0, expectedBaseVersion: baseVersion };
      var nextVersion = 1;
    }
    var now = new Date();
    sh.appendRow([eventId, now, actorId, actorName, entityType, entityId, operation, baseVersion, nextVersion, dataJson, "ACCEPTED_UNAUTHENTICATED"]);
    return { ok: true, duplicate: false, eventId: eventId, serverTime: now.toISOString(), entityVersion: nextVersion, status: "ACCEPTED_UNAUTHENTICATED", warning: "Identitas belum diverifikasi server; event hanya untuk pengujian." };
  } finally {
    lock.releaseLock();
  }
}

function readPortalEvents_(params) {
  var after = String(params.after || "").trim();
  var limit = Math.min(500, Math.max(1, Number(params.limit || 100)));
  var sh = getTargetSpreadsheet_().getSheetByName(SHEET_EVENTS);
  if (!sh || sh.getLastRow() < 2) return { ok: true, events: [], count: 0 };
  var rows = sh.getRange(2, 1, sh.getLastRow() - 1, 11).getValues();
  var out = [];
  for (var i = 0; i < rows.length; i++) {
    var time = rows[i][1] instanceof Date ? rows[i][1].toISOString() : String(rows[i][1]);
    if (after && time <= after) continue;
    out.push({ eventId: String(rows[i][0]), serverTime: time, actorIdClaimed: String(rows[i][2]), actorNameClaimed: String(rows[i][3]), entityType: String(rows[i][4]), entityId: String(rows[i][5]), operation: String(rows[i][6]), baseVersion: Number(rows[i][7]), entityVersion: Number(rows[i][8]), data: JSON.parse(String(rows[i][9] || "{}")), status: String(rows[i][10]) });
  }
  if (out.length > limit) out = out.slice(out.length - limit);
  return { ok: true, events: out, count: out.length, warning: "Actor pada event belum diverifikasi server; endpoint ini masih tahap pengujian." };
}


/**
 * Menyimpan perubahan operasional guru secara parsial.
 * Identitas pemilik selalu diambil dari sesi server, bukan dari payload klien.
 * Tidak memanggil syncStructuredTables_ dan tidak menerima data master/jadwal.
 */
function saveTeacherDataPatch_(payload) {
  var session = requirePortalSession_(payload && payload.token);
  if (!session) return { ok:false, error:"Sesi tidak valid/kedaluwarsa. Silakan login kembali." };
  var account = session.account || {};
  if (String(account.role || "") !== "guru") {
    return { ok:false, error:"Sinkronisasi data operasional ini hanya untuk akun guru." };
  }
  var ptkId = String(account.ptkId || "").trim();
  var patch = payload && payload.data;
  if (!ptkId || !patch || typeof patch !== "object" || Array.isArray(patch)) {
    return { ok:false, error:"Identitas atau data perubahan tidak valid." };
  }
  var raw = JSON.stringify(patch);
  if (raw.length > 60000) return { ok:false, error:"Data perubahan terlalu besar (maksimal 60 KB)." };
  var allowed = ["absensiGuruPertemuan","absensiSiswaSesi","absensiSiswa","jurnalKbc","nilaiRdm","rdmMateri","rdmKatrol"];
  Object.keys(patch).forEach(function(k) {
    if (allowed.indexOf(k) === -1) throw new Error("Bagian data tidak diizinkan: " + k);
  });

  var lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    var st = readFullPortalState_() || {};
    var guru = (Array.isArray(st.guruList) ? st.guruList : []).filter(function(g) {
      return g && String(g.id || "").trim() === ptkId;
    })[0];
    if (!guru) return { ok:false, error:"Data guru pemilik sesi tidak ditemukan." };
    var schedules = Array.isArray(st.jadwalList) ? st.jadwalList : [];
    function assigned(kelas, mapel) {
      kelas = String(kelas || "").trim();
      mapel = String(mapel || "").trim().toLowerCase();
      if (guru.waliKelas && String(guru.waliKelas).trim() === kelas) return true;
      return schedules.some(function(j) {
        return j && String(j.pengampuId || "") === ptkId &&
          String(j.kelas || "").trim() === kelas &&
          (!mapel || String(j.mapel || "").trim().toLowerCase() === mapel);
      });
    }
    function studentInClass(studentId, kelas) {
      return (Array.isArray(st.siswaList) ? st.siswaList : []).some(function(s) {
        return s && String(s.id || "") === String(studentId) && String(s.kelas || "").trim() === String(kelas || "").trim();
      });
    }
    var saved = {};
    if (patch.absensiGuruPertemuan && typeof patch.absensiGuruPertemuan === "object") {
      if (!st.absensiGuruPertemuan || typeof st.absensiGuruPertemuan !== "object") st.absensiGuruPertemuan = {};
      Object.keys(patch.absensiGuruPertemuan).forEach(function(key) {
        var rec = patch.absensiGuruPertemuan[key];
        if (!rec || String(rec.pengampuId || "") !== ptkId ||
            !assigned(rec.kelas, rec.mapel) ||
            !schedules.some(function(j){return j && String(j.id)===String(rec.jadwalId) && String(j.kelas)===String(rec.kelas) && String(j.mapel)===String(rec.mapel);})) {
          throw new Error("Presensi guru ditolak: jadwal atau pemilik tidak cocok.");
        }
        st.absensiGuruPertemuan[key] = rec;
      });
      saved.absensiGuruPertemuan = Object.keys(patch.absensiGuruPertemuan).length;
    }
    if (patch.absensiSiswaSesi && typeof patch.absensiSiswaSesi === "object") {
      if (!st.absensiSiswaSesi || typeof st.absensiSiswaSesi !== "object") st.absensiSiswaSesi = {};
      Object.keys(patch.absensiSiswaSesi).forEach(function(key) {
        var rec = patch.absensiSiswaSesi[key], records = rec && rec.records;
        if (!rec || String(rec.guruId || "") !== ptkId || !assigned(rec.kelas, rec.mapel) ||
            !records || typeof records !== "object" || Array.isArray(records)) {
          throw new Error("Presensi siswa sesi ditolak: pemilik/kelas tidak cocok.");
        }
        Object.keys(records).forEach(function(sid) {
          if (!studentInClass(sid, rec.kelas) || ["H","S","I","A","T"].indexOf(String(records[sid])) === -1) {
            throw new Error("Presensi siswa ditolak: siswa/status tidak valid.");
          }
        });
        st.absensiSiswaSesi[key] = rec;
      });
      saved.absensiSiswaSesi = Object.keys(patch.absensiSiswaSesi).length;
    }
    if (patch.absensiSiswa && typeof patch.absensiSiswa === "object") {
      if (!st.absensiSiswa || typeof st.absensiSiswa !== "object") st.absensiSiswa = {};
      Object.keys(patch.absensiSiswa).forEach(function(tanggal) {
        var dayPatch = patch.absensiSiswa[tanggal];
        if (!/^\d{4}-\d{2}-\d{2}$/.test(tanggal) || !dayPatch || typeof dayPatch !== "object" || Array.isArray(dayPatch)) {
          throw new Error("Tanggal/rekaman presensi siswa tidak valid.");
        }
        if (!st.absensiSiswa[tanggal]) st.absensiSiswa[tanggal] = {};
        Object.keys(dayPatch).forEach(function(sid) {
          var student = (st.siswaList || []).filter(function(s){return s && String(s.id)===String(sid);})[0];
          if (!student || !assigned(student.kelas, "") || ["H","S","I","A","T"].indexOf(String(dayPatch[sid])) === -1) {
            throw new Error("Presensi siswa ditolak: siswa di luar kelas binaan atau status tidak valid.");
          }
          st.absensiSiswa[tanggal][sid] = dayPatch[sid];
        });
      });
      saved.absensiSiswa = Object.keys(patch.absensiSiswa).length;
    }
    if (patch.jurnalKbc !== undefined) {
      if (!Array.isArray(st.jurnalKbc)) st.jurnalKbc = [];
      if (!Array.isArray(patch.jurnalKbc)) throw new Error("Format jurnal KBC tidak valid.");
      patch.jurnalKbc.forEach(function(rec) {
        if (!rec || String(rec.guruId || "") !== ptkId || !assigned(rec.kelas, rec.mapel) || !rec.id) {
          throw new Error("Jurnal KBC ditolak: pemilik/kelas/mapel tidak cocok.");
        }
        var ix = st.jurnalKbc.findIndex(function(old){return old && String(old.id)===String(rec.id);});
        if (ix >= 0) {
          if (String(st.jurnalKbc[ix].guruId || "") !== ptkId) throw new Error("Jurnal milik pengguna lain tidak boleh diubah.");
          st.jurnalKbc[ix] = rec;
        } else st.jurnalKbc.push(rec);
      });
      saved.jurnalKbc = patch.jurnalKbc.length;
    }
    // Nilai RDM disimpan per siswa/mapel; hanya kolom nilai numerik 0-100 yang diterima.
    if (patch.nilaiRdm && typeof patch.nilaiRdm === "object") {
      if (!st.nilaiRdm || typeof st.nilaiRdm !== "object") st.nilaiRdm = {};
      Object.keys(patch.nilaiRdm).forEach(function(key) {
        var rec = patch.nilaiRdm[key];
        if (!rec || typeof rec !== "object" || Array.isArray(rec)) throw new Error("Format nilai RDM tidak valid.");
        var student = (st.siswaList || []).filter(function(s){return s && key.endsWith("_" + String(s.id));})[0];
        if (!student) throw new Error("Siswa untuk nilai RDM tidak ditemukan.");
        var prefix = key.slice(0, key.length - String(student.id).length - 1);
        var cut = prefix.indexOf("_");
        var kelas = cut > 0 ? prefix.slice(0, cut) : "";
        var mapel = cut > 0 ? prefix.slice(cut + 1) : "";
        if (String(student.kelas) !== kelas || !assigned(kelas, mapel)) throw new Error("Nilai RDM ditolak: kelas/mapel bukan penugasan akun ini.");
        var clean = {};
        Object.keys(rec).forEach(function(field) {
          if (!/^(sum\d{1,2}|sas|sat|formatif\d*|rapor)$/i.test(field)) return;
          var val = rec[field];
          if (val === "" || val === null || val === undefined) clean[field] = "";
          else if (isFinite(Number(val)) && Number(val) >= 0 && Number(val) <= 100) clean[field] = Number(val);
          else throw new Error("Nilai RDM harus berada pada rentang 0-100.");
        });
        st.nilaiRdm[key] = Object.assign({}, st.nilaiRdm[key] || {}, clean);
      });
      saved.nilaiRdm = Object.keys(patch.nilaiRdm).length;
    }
    if (patch.rdmMateri && typeof patch.rdmMateri === "object") {
      if (!st.rdmMateri || typeof st.rdmMateri !== "object") st.rdmMateri = {};
      Object.keys(patch.rdmMateri).forEach(function(key) {
        var rec = patch.rdmMateri[key];
        if (!rec || typeof rec !== "object" || Array.isArray(rec)) throw new Error("Format lingkup materi RDM tidak valid.");
        var parts = key.split("_");
        var kelas = parts.shift() || "";
        var mapel = parts.slice(0, -1).join("_");
        var tab = parts[parts.length - 1] || "";
        if (!kelas || !mapel || !/^sum\d{1,2}$|^sas$/i.test(tab) || !assigned(kelas, mapel)) {
          throw new Error("Lingkup materi RDM ditolak: kelas/mapel bukan penugasan akun ini.");
        }
        var clean = {};
        if (rec.materi !== undefined) clean.materi = String(rec.materi).slice(0, 2000);
        if (rec.kktp !== undefined) {
          var kktp = Number(rec.kktp);
          if (!isFinite(kktp) || kktp < 50 || kktp > 100) throw new Error("KKTP harus berada pada rentang 50-100.");
          clean.kktp = kktp;
        }
        st.rdmMateri[key] = Object.assign({}, st.rdmMateri[key] || {}, clean);
      });
      saved.rdmMateri = Object.keys(patch.rdmMateri).length;
    }
    if (patch.rdmKatrol && typeof patch.rdmKatrol === "object") {
      if (!st.rdmKatrol || typeof st.rdmKatrol !== "object") st.rdmKatrol = {};
      Object.keys(patch.rdmKatrol).forEach(function(key) {
        var rec = patch.rdmKatrol[key], parts = key.split("_");
        var kelas = parts.shift() || "", mapel = parts.join("_");
        if (!rec || typeof rec !== "object" || !kelas || !mapel || !assigned(kelas, mapel)) {
          throw new Error("Pengaturan katrol ditolak: kelas/mapel bukan penugasan akun ini.");
        }
        var clean = {};
        ["minIn","maxIn","minOut","maxOut"].forEach(function(field) {
          var val = Number(rec[field]);
          if (!isFinite(val) || val < 0 || val > 100) throw new Error("Rentang katrol harus 0-100.");
          clean[field] = val;
        });
        if (clean.maxIn <= clean.minIn || clean.maxOut < clean.minOut) throw new Error("Rentang asal/target katrol tidak valid.");
        clean.scope = rec.scope === "ACTIVE" ? "ACTIVE" : "ALL";
        st.rdmKatrol[key] = clean;
      });
      saved.rdmKatrol = Object.keys(patch.rdmKatrol).length;
    }
    st.teacherDataUpdatedAt = Date.now();
    // Simpan JSON utama saja. Jangan menulis ulang TB_GURU/TB_SISWA/TB_JADWAL.
    writeChunksToSheet_(getOrCreateSheet_(getTargetSpreadsheet_(), SHEET_STATE), JSON.stringify(st));
    return { ok:true, action:"teacher_data_sync", saved:saved, savedAt:new Date().toISOString(), owner:ptkId };
  } finally {
    lock.releaseLock();
  }
}

function writeChunksToSheet_(sh, jsonStr) {
  var chunkSize = 45000;
  var chunks = [];
  for (var i = 0; i < jsonStr.length; i += chunkSize) {
    chunks.push([chunks.length + 1, jsonStr.substring(i, i + chunkSize)]);
  }
  sh.clearContents();
  sh.getRange(1, 1, 1, 3).setValues([["CHUNK_INDEX", "JSON_DATA", "UPDATED_AT_WIB"]]);
  if (chunks.length > 0) {
    sh.getRange(2, 1, chunks.length, 2).setValues(chunks);
    sh.getRange(2, 3).setValue(Utilities.formatDate(new Date(), "Asia/Jakarta", "yyyy-MM-dd HH:mm:ss"));
  }
}

function readFullPortalState_() {
  var ss = getTargetSpreadsheet_();
  var sh = ss.getSheetByName(SHEET_STATE);
  if (sh && sh.getLastRow() >= 2) {
    var rows = sh.getRange(2, 1, sh.getLastRow() - 1, 2).getValues();
    rows.sort(function (a, b) { return Number(a[0]) - Number(b[0]); });
    var combined = rows.map(function (r) { return String(r[1] || ""); }).join("");
    if (combined) {
      try {
        var parsed = JSON.parse(combined);
        if (parsed && typeof parsed === "object") {
          if (!parsed.settings || typeof parsed.settings !== "object") parsed.settings = {};
          var pPin = String((parsed.settings && parsed.settings.restrictedSwitchPin) || parsed.restrictedSwitchPin || "4040").trim() || "4040";
          parsed.settings.restrictedSwitchPin = pPin;
          parsed.restrictedSwitchPin = pPin;
          return parsed;
        }
      } catch (e) {}
    }
  }
  return buildStateFromStructuredTables_(ss);
}

function applySinglePtkUpdate_(action, params) {
  var lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    var stateObj = readFullPortalState_() || {};
    var isTendik = (action === "update_tendik");
    var listKey = isTendik ? "tendikList" : "guruList";
    if (!Array.isArray(stateObj[listKey])) stateObj[listKey] = [];

    var targetId = String(params.id || "").trim();
    var targetNama = String(params.nama || "").trim();
    if (!targetId && !targetNama) return false;

    var idx = stateObj[listKey].findIndex(function (item) {
      return (targetId && String(item.id).trim() === targetId) ||
             (targetNama && String(item.nama).trim().toLowerCase() === targetNama.toLowerCase());
    });

    var mapelArr = (params.mapel !== undefined)
      ? String(params.mapel).split(",").map(function (s) { return s.trim(); }).filter(Boolean)
      : null;
    var tugasArr = (params.tugasTambahan !== undefined)
      ? String(params.tugasTambahan).split(",").map(function (s) { return s.trim(); }).filter(Boolean)
      : null;

    var patch = {
      _editedAt: Date.now(),
      _mapelEdited: true
    };
    if (targetId) patch.id = targetId;
    if (targetNama) patch.nama = targetNama;
    if (params.nip !== undefined) patch.nip = String(params.nip).trim() || "-";
    if (params.statusPegawai !== undefined) patch.statusPegawai = String(params.statusPegawai).trim();
    if (params.pangkat !== undefined) patch.pangkat = String(params.pangkat).trim();
    if (params.jabatan !== undefined) patch.jabatan = String(params.jabatan).trim();
    if (params.jenisGuru !== undefined) patch.jenisGuru = String(params.jenisGuru).trim();
    if (params.waliKelas !== undefined) patch.waliKelas = String(params.waliKelas).trim();
    if (params.noWa !== undefined) patch.noWa = normalizeWa_(params.noWa);
    if (mapelArr !== null) patch.mapel = mapelArr;
    if (tugasArr !== null) patch.tugasTambahan = tugasArr;

    if (idx !== -1) {
      stateObj[listKey][idx] = Object.assign({}, stateObj[listKey][idx], patch);
    } else {
      stateObj[listKey].push(patch);
    }
    stateObj.lastMasterUpdatedAt = Date.now();
    writeFullPortalState_(stateObj, { force: true, lockAlreadyHeld: true });
    return true;
  } finally {
    lock.releaseLock();
  }
}

function syncStructuredTables_(ss, st) {
  if (Array.isArray(st.guruList)) {
    var shG = getOrCreateSheet_(ss, SHEET_GURU);
    var rowsG = [["ID", "NAMA", "NIP", "STATUS", "PANGKAT", "JENIS_GURU", "WALI_KELAS", "MAPEL_DIAMPU", "TUGAS_TAMBAHAN", "NO_WA", "EDITED_AT"]];
    st.guruList.forEach(function (g) {
      if (!g || g.id === "GR-27") return;
      rowsG.push([
        g.id || "",
        g.nama || "",
        g.nip || "-",
        g.statusPegawai || "PNS",
        g.pangkat || "-",
        g.jenisGuru || "Guru Mapel",
        g.waliKelas || "",
        Array.isArray(g.mapel) ? g.mapel.join(", ") : "",
        Array.isArray(g.tugasTambahan) ? g.tugasTambahan.join(", ") : "",
        g.noWa || "",
        g._editedAt || ""
      ]);
    });
    shG.clearContents();
    shG.getRange(1, 1, rowsG.length, rowsG[0].length).setValues(rowsG);
  }

  if (Array.isArray(st.tendikList)) {
    var shT = getOrCreateSheet_(ss, SHEET_TENDIK);
    var rowsT = [["ID", "NAMA", "NIP", "STATUS", "JABATAN", "RANGKAP_MENGAJAR", "MAPEL_DIAMPU", "TUGAS_TAMBAHAN", "NO_WA", "EDITED_AT"]];
    st.tendikList.forEach(function (t) {
      if (!t) return;
      rowsT.push([
        t.id || "",
        t.nama || "",
        t.nip || "-",
        t.statusPegawai || "PPPK",
        t.jabatan || "",
        t.rangkapMengajar ? "YA" : "TIDAK",
        Array.isArray(t.mapel) ? t.mapel.join(", ") : "",
        Array.isArray(t.tugasTambahan) ? t.tugasTambahan.join(", ") : "",
        t.noWa || "",
        t._editedAt || ""
      ]);
    });
    shT.clearContents();
    shT.getRange(1, 1, rowsT.length, rowsT[0].length).setValues(rowsT);
  }

  if (Array.isArray(st.jadwalList)) {
    var shJ = getOrCreateSheet_(ss, SHEET_JADWAL);
    var rowsJ = [["ID", "HARI", "JAM_KE_MULAI", "JTM", "WAKTU", "KELAS", "MAPEL", "PENGAMPU_TYPE", "PENGAMPU_ID", "KOKU_JTM"]];
    st.jadwalList.forEach(function (j) {
      if (!j) return;
      rowsJ.push([
        j.id || "",
        j.hari || "",
        j.jamKeMulai || 1,
        j.jtm || 1,
        j.jamStr || "",
        j.kelas || "",
        j.mapel || "",
        j.pengampuType || "guru",
        j.pengampuId || "",
        j.kokuJtm || 0
      ]);
    });
    shJ.clearContents();
    shJ.getRange(1, 1, rowsJ.length, rowsJ[0].length).setValues(rowsJ);
  }

  if (Array.isArray(st.siswaList)) {
    var shS = getOrCreateSheet_(ss, SHEET_SISWA);
    var rowsS = [["ID", "NISN", "NAMA_SISWA", "KELAS", "JK"]];
    st.siswaList.forEach(function (s) {
      if (!s) return;
      rowsS.push([s.id || "", s.nisn || "-", s.nama || "", s.kelas || "", s.jk || "L"]);
    });
    shS.clearContents();
    shS.getRange(1, 1, rowsS.length, rowsS[0].length).setValues(rowsS);
  }

  if (Array.isArray(st.jurnalKbc) && st.jurnalKbc.length > 0) {
    var shK = getOrCreateSheet_(ss, SHEET_JURNAL_KBC);
    var rowsK = [["ID", "TANGGAL", "KELAS", "MAPEL", "JAM_KE", "PERTEMUAN", "GURU_ID", "GURU_NAMA", "TP", "MATERI", "PANCA_CINTA"]];
    st.jurnalKbc.forEach(function (k) {
      if (!k) return;
      rowsK.push([
        k.id || "",
        k.tanggal || "",
        k.kelas || "",
        k.mapel || "",
        k.jamKe || "",
        k.pertemuan || 1,
        k.guruId || "",
        k.guru || "",
        k.tp || "",
        k.materi || "",
        Array.isArray(k.pilar) ? k.pilar.join(", ") : ""
      ]);
    });
    shK.clearContents();
    shK.getRange(1, 1, rowsK.length, rowsK[0].length).setValues(rowsK);
  }
}

function buildStateFromStructuredTables_(ss) {
  var out = {};
  var shG = ss.getSheetByName(SHEET_GURU);
  if (shG && shG.getLastRow() >= 2) {
    var valsG = shG.getRange(2, 1, shG.getLastRow() - 1, 11).getValues();
    out.guruList = valsG.filter(function (r) { return r[1]; }).map(function (r) {
      return {
        id: String(r[0]).trim(),
        nama: String(r[1]).trim(),
        nip: String(r[2] || "-").trim(),
        statusPegawai: String(r[3] || "PNS").trim(),
        pangkat: String(r[4] || "-").trim(),
        jenisGuru: String(r[5] || "Guru Mapel").trim(),
        waliKelas: String(r[6] || "").trim(),
        mapel: String(r[7] || "").split(",").map(function (s) { return s.trim(); }).filter(Boolean),
        tugasTambahan: String(r[8] || "").split(",").map(function (s) { return s.trim(); }).filter(Boolean),
        noWa: normalizeWa_(r[9]),
        _editedAt: Number(r[10] || 0)
      };
    });
  }
  var shT = ss.getSheetByName(SHEET_TENDIK);
  if (shT && shT.getLastRow() >= 2) {
    var valsT = shT.getRange(2, 1, shT.getLastRow() - 1, 10).getValues();
    out.tendikList = valsT.filter(function (r) { return r[1]; }).map(function (r) {
      return {
        id: String(r[0]).trim(),
        nama: String(r[1]).trim(),
        nip: String(r[2] || "-").trim(),
        statusPegawai: String(r[3] || "PPPK").trim(),
        jabatan: String(r[4] || "").trim(),
        rangkapMengajar: String(r[5] || "").toUpperCase() === "YA",
        mapel: String(r[6] || "").split(",").map(function (s) { return s.trim(); }).filter(Boolean),
        tugasTambahan: String(r[7] || "").split(",").map(function (s) { return s.trim(); }).filter(Boolean),
        noWa: normalizeWa_(r[8]),
        _editedAt: Number(r[9] || 0)
      };
    });
  }
  var shS = ss.getSheetByName(SHEET_SISWA);
  if (shS && shS.getLastRow() >= 2) {
    var valsS = shS.getRange(2, 1, shS.getLastRow() - 1, 5).getValues();
    out.siswaList = valsS.filter(function (r) { return r[2]; }).map(function (r) {
      return {
        id: String(r[0]).trim(),
        nisn: String(r[1] || "-").trim(),
        nama: String(r[2]).trim(),
        kelas: String(r[3] || "").trim(),
        jk: String(r[4] || "L").trim()
      };
    });
  }
  var shJ = ss.getSheetByName(SHEET_JADWAL);
  if (shJ && shJ.getLastRow() >= 2) {
    var valsJ = shJ.getRange(2, 1, shJ.getLastRow() - 1, 10).getValues();
    out.jadwalList = valsJ.filter(function (r) { return r[1] && r[5]; }).map(function (r) {
      return {
        id: String(r[0]).trim(),
        hari: String(r[1]).trim(),
        jamKeMulai: Number(r[2] || 1),
        jtm: Number(r[3] || 1),
        jamStr: String(r[4] || "").trim(),
        kelas: String(r[5]).trim(),
        mapel: String(r[6] || "").trim(),
        pengampuType: String(r[7] || "guru").trim(),
        pengampuId: String(r[8] || "").trim(),
        kokuJtm: Number(r[9] || 0)
      };
    });
  }
  return out;
}

function appendLogAbsenGuru_(params) {
  var ss = getTargetSpreadsheet_();
  var sh = getOrCreateSheet_(ss, SHEET_ABSEN_GURU);
  if (sh.getLastRow() === 0) {
    sh.appendRow(["WAKTU_SERVER", "TANGGAL", "NAMA_GURU", "NIP", "MAPEL", "KELAS", "JAM_KE", "STATUS", "WAKTU_ABSEN", "MATERI"]);
  }
  sh.appendRow([
    Utilities.formatDate(new Date(), "Asia/Jakarta", "yyyy-MM-dd HH:mm:ss"),
    params.tanggal || "",
    params.nama || "",
    params.nip || "-",
    params.mapel || "",
    params.kelas || "",
    params.jamKe || "",
    params.status || "",
    params.waktu || "",
    params.materi || "-"
  ]);
}

function buildPresensiWaMessage_(d) {
  return "*LAPORAN PRESENSI MENGAJAR - MIN 4 BATANG HARI*\n" +
    "Tanggal: " + (d.tanggal || "-") + "\n" +
    "Nama: *" + (d.nama || "-") + "*\n" +
    "Kelas / Mapel: " + (d.kelas || "-") + " • " + (d.mapel || "-") + "\n" +
    "Jam Ke-: " + (d.jamKe || "-") + " (" + (d.waktu || "-") + " WIB)\n" +
    "Status: *" + (d.status || "-") + "*\n" +
    "Materi/Catatan: " + (d.materi || "-");
}

function dispatchValidatedAnnouncement_(payload,message) {
 var props=PropertiesService.getScriptProperties();
 if(String(props.getProperty("WA_TEST_MODE")||"true").toLowerCase()!=="false") return {ok:false,blocked:true,error:"Mode uji aktif: siaran diblokir; hanya uji Wakur diizinkan."};
 var ann=payload.announcement||{}, annId=String(ann.id||"").trim();
 if(!annId) return {ok:false,blocked:true,error:"ID pengumuman wajib ada."};
 var lock=LockService.getScriptLock(); lock.waitLock(20000);
 try {
  var state=readFullPortalState_()||{}, list=Array.isArray(state.pengumumanList)?state.pengumumanList:[], canonical=null;
  for(var i=0;i<list.length;i++) if(String(list[i]&&list[i].id||"")===annId){canonical=list[i];break;}
  if(!canonical) return {ok:false,blocked:true,error:"Pengumuman tidak ditemukan di server atau sudah dihapus."};
  var status=String(canonical.status||"").toUpperCase();
  if(canonical.deletedAt||canonical.cancelledAt||canonical.dibatalkan||["DIHAPUS","DIBATALKAN","KEDALUWARSA"].indexOf(status)!==-1) return {ok:false,blocked:true,error:"Pengumuman dihapus, dibatalkan, atau kedaluwarsa."};
  var date=String(canonical.tanggalTarget||"").trim(), time=String(canonical.jamKirim||"07:30").trim();
  var now=new Date(), today=Utilities.formatDate(now,"Asia/Jakarta","yyyy-MM-dd"), hm=Utilities.formatDate(now,"Asia/Jakarta","HH:mm");
  if(!date||date!==today||hm<time) return {ok:false,blocked:true,error:date&&date<today?"Pengumuman kedaluwarsa; pengiriman susulan ditolak.":"Belum memasuki jadwal pengiriman."};
  if(String(canonical.pesan||"").trim()!==message) return {ok:false,blocked:true,error:"Isi pesan tidak cocok dengan data server."};
  // Penerima selalu dihitung dari data server dan targetKelompok kanonis; daftar klien diabaikan.
  var requested=resolveAnnouncementRecipients_(state,canonical);
  if(!requested.ok) return {ok:false,blocked:true,error:requested.error};
  requested=requested.targets;
  if(!requested.length) return {ok:false,blocked:true,error:"Tidak ada nomor WhatsApp valid pada kelompok sasaran server."};
  var results=[]; requested.forEach(function(n){
   var claim=claimAnnouncementRecipient_(annId,n);
   if(!claim.claimed){results.push({recipient:n,skipped:true,reason:claim.status});return;}
   var send=sendFonnteBatch_([n],message,"","ANN_"+annId+"_"+n), ok=Number(send.sent||0)===1;
   finishAnnouncementRecipient_(annId,n,ok?"SENT":"UNKNOWN",JSON.stringify(send));
   results.push({recipient:n,status:ok?"SENT":"UNKNOWN",result:send});
  });
  return {ok:true,action:"dispatch_wa",announcementId:annId,results:results,groupsBlocked:true};
 } finally {lock.releaseLock();}
}
function resolveAnnouncementRecipients_(state,announcement) {
  var group=String(announcement.targetKelompok||"GURU_MAPEL").trim().toUpperCase();
  var source=[];
  if(group==="GURU_KELAS") {
    source=(state.guruList||[]).filter(function(g){return g && g.nama && (String(g.jenisGuru||"").toLowerCase()==="guru kelas" || Boolean(String(g.waliKelas||"").trim()));});
  } else if(group==="GURU_MAPEL") {
    source=(state.guruList||[]).filter(function(g){return g && g.nama && !(String(g.jenisGuru||"").toLowerCase()==="guru kelas" || Boolean(String(g.waliKelas||"").trim()));});
  } else if(group==="SEMUA_GURU") {
    source=(state.guruList||[]).filter(function(g){return g && g.nama;});
  } else if(group==="TENDIK") {
    source=(state.tendikList||[]).filter(function(t){return t && t.nama;});
  } else if(group==="GROUP_MIN4") {
    return {ok:false,error:"Pengiriman ke grup WhatsApp belum diizinkan pada jalur pengumuman."};
  } else if(group==="SISWA_WALI_MURID") {
    return {ok:false,error:"Kelompok siswa/wali murid belum diizinkan pada jalur pengumuman."};
  } else {
    return {ok:false,error:"Kelompok sasaran tidak dikenal oleh server."};
  }
  var seen={}, targets=[];
  source.forEach(function(person){
    var number=normalizeWa_(person.noWa||person.wa||"");
    if(number && !seen[number]) { seen[number]=true; targets.push(number); }
  });
  return {ok:true,targets:targets,group:group};
}

function claimAnnouncementRecipient_(id,number){
 var sh=getOrCreateSheet_(getTargetSpreadsheet_(),SHEET_WA_LEDGER);
 if(sh.getLastRow()===0) sh.appendRow(["KEY","ANNOUNCEMENT_ID","RECIPIENT","STATUS","UPDATED_AT","DETAIL"]);
 var key=id+"|"+number, rows=sh.getLastRow()>1?sh.getRange(2,1,sh.getLastRow()-1,6).getValues():[];
 for(var i=0;i<rows.length;i++) if(String(rows[i][0])===key) return {claimed:false,status:String(rows[i][3]||"EXISTS")};
 sh.appendRow([key,id,number,"CLAIMED",new Date(),"Claimed before provider call"]); return {claimed:true,status:"CLAIMED"};
}
function finishAnnouncementRecipient_(id,number,status,detail){
 var sh=getOrCreateSheet_(getTargetSpreadsheet_(),SHEET_WA_LEDGER), key=id+"|"+number;
 var rows=sh.getLastRow()>1?sh.getRange(2,1,sh.getLastRow()-1,6).getValues():[];
 for(var i=0;i<rows.length;i++) if(String(rows[i][0])===key){sh.getRange(i+2,4,1,3).setValues([[status,new Date(),String(detail||"").slice(0,1000)]]);return;}
}
function sendFonnteBatch_(targets, message, customToken, dedupPrefix) {
  var token = String(PropertiesService.getScriptProperties().getProperty("FONNTE_TOKEN") || "").trim();
  if (!token || !message || !targets.length) return { sent: 0, targets: targets };

  var sentCount = 0;
  var skippedDup = 0;
  var cache = CacheService.getScriptCache();
  var ss = getTargetSpreadsheet_();
  var shLog = getOrCreateSheet_(ss, SHEET_LOG_WA);
  if (shLog.getLastRow() === 0) {
    shLog.appendRow(["WAKTU", "TUJUAN", "STATUS_HTTP", "RESPONS"]);
  }

  targets.forEach(function (targetWa, idx) {
    var cacheKey = "WA_" + targetWa + "_" + String(dedupPrefix || message.slice(0, 40)).replace(/[^a-zA-Z0-9]/g, "").slice(0, 40);
    if (cache.get(cacheKey)) {
      skippedDup++;
      return;
    }
    cache.put(cacheKey, "1", 30);

    try {
      if (idx > 0) Utilities.sleep(350);
      var res = UrlFetchApp.fetch("https://api.fonnte.com/send", {
        method: "post",
        headers: { "Authorization": token },
        payload: {
          target: targetWa,
          message: message,
          countryCode: "62"
        },
        muteHttpExceptions: true
      });
      var code = res.getResponseCode();
      var body = res.getContentText();
      shLog.appendRow([Utilities.formatDate(new Date(), "Asia/Jakarta", "yyyy-MM-dd HH:mm:ss"), targetWa, code, body.slice(0, 200)]);
      if (code >= 200 && code < 300) sentCount++;
    } catch (e) {
      shLog.appendRow([Utilities.formatDate(new Date(), "Asia/Jakarta", "yyyy-MM-dd HH:mm:ss"), targetWa, "ERR", String(e)]);
    }
  });

  return { sent: sentCount, skippedDup: skippedDup, total: targets.length };
}

/**
 * Mem-parsing ID grup Fonnte tanpa mengubah akhiran @g.us.
 * Hanya ID grup yang valid dan tidak duplikat yang diteruskan.
 */
function parseGroupIds_(raw) {
  var values = Array.isArray(raw) ? raw : [raw];
  var seen = {};
  var out = [];
  values.forEach(function (value) {
    String(value || "").split(/[;,\n]/).forEach(function (part) {
      var id = String(part || "").trim();
      if (/^[0-9]+-[0-9]+@g\.us$/i.test(id) || /^[0-9]+@g\.us$/i.test(id)) {
        id = id.toLowerCase();
        if (!seen[id]) { seen[id] = true; out.push(id); }
      }
    });
  });
  return out;
}

/**
 * Mengirim pesan ke grup melalui endpoint Fonnte yang sama.
 * Berbeda dari nomor pribadi, ID grup dipertahankan utuh (termasuk @g.us).
 */
function sendFonnteGroupBatch_(groupIds, message, customToken, dedupPrefix) {
  var token = String(PropertiesService.getScriptProperties().getProperty("FONNTE_TOKEN") || "").trim();
  var ids = parseGroupIds_(groupIds || []);
  if (!token) return { sent: 0, total: ids.length, error: "FONNTE_TOKEN belum diatur di Script Properties." , results: [] };
  if (!String(message || "").trim()) return { sent: 0, total: ids.length, error: "Pesan kosong.", results: [] };
  if (!ids.length) return { sent: 0, total: 0, results: [] };

  var ss = getTargetSpreadsheet_();
  var shLog = getOrCreateSheet_(ss, SHEET_LOG_WA);
  if (shLog.getLastRow() === 0) shLog.appendRow(["WAKTU", "TUJUAN", "STATUS_HTTP", "RESPONS"]);
  var cache = CacheService.getScriptCache();
  var sent = 0;
  var skippedDup = 0;
  var results = [];

  ids.forEach(function (groupId, index) {
    var cacheKey = "WAG_" + groupId + "_" + String(dedupPrefix || message.slice(0, 40)).replace(/[^a-zA-Z0-9]/g, "").slice(0, 40);
    if (cache.get(cacheKey)) {
      skippedDup++;
      results.push({ target: groupId, status: "SKIPPED_DUPLICATE" });
      return;
    }
    cache.put(cacheKey, "1", 30);
    try {
      if (index > 0) Utilities.sleep(350);
      var response = UrlFetchApp.fetch("https://api.fonnte.com/send", {
        method: "post",
        headers: { "Authorization": token },
        payload: { target: groupId, message: String(message), countryCode: "62" },
        muteHttpExceptions: true
      });
      var code = response.getResponseCode();
      var body = response.getContentText();
      var ok = code >= 200 && code < 300;
      // Fonnte juga dapat mengembalikan status gagal dalam body meskipun HTTP 200.
      try {
        var parsed = JSON.parse(body);
        if (parsed && parsed.status === false) ok = false;
      } catch (ignoreJson) {}
      shLog.appendRow([Utilities.formatDate(new Date(), "Asia/Jakarta", "yyyy-MM-dd HH:mm:ss"), "GROUP:" + groupId, code, body.slice(0, 500)]);
      if (ok) sent++;
      results.push({ target: groupId, status: ok ? "HTTP_ACCEPTED" : "FAILED", http: code, response: body.slice(0, 300) });
    } catch (error) {
      shLog.appendRow([Utilities.formatDate(new Date(), "Asia/Jakarta", "yyyy-MM-dd HH:mm:ss"), "GROUP:" + groupId, "ERR", String(error).slice(0, 500)]);
      results.push({ target: groupId, status: "ERROR", error: String(error) });
    }
  });
  return { sent: sent, total: ids.length, skippedDup: skippedDup, results: results };
}

function collectTargets_(rawArr) {
  var seen = {};
  var out = [];
  (rawArr || []).forEach(function (item) {
    String(item || "").split(",").forEach(function (part) {
      var norm = normalizeWa_(part);
      if (norm && norm.length >= 10 && !seen[norm]) {
        seen[norm] = true;
        out.push(norm);
      }
    });
  });
  return out;
}

function normalizeWa_(raw) {
  var digits = String(raw || "").replace(/[^0-9]/g, "");
  if (!digits) return "";
  if (digits.indexOf("0") === 0) digits = "62" + digits.slice(1);
  if (digits.indexOf("8") === 0) digits = "62" + digits;
  return digits;
}


/* ============================================================================
 * PORTAL_AUTH_V1 — AKUN DAN SESI SERVER
 * Password disimpan sebagai PBKDF2-HMAC-SHA256, bukan teks asli.
 * Sesi menyimpan hash token; token mentah hanya dikirim ke klien saat login.
 * ========================================================================= */
var PORTAL_AUTH_V1 = true;
var SHEET_AUTH_ACCOUNTS = "TB_AKUN";
var SHEET_AUTH_SESSIONS = "TB_SESI";
var AUTH_PASSWORD_ITERATIONS = 12000;
var AUTH_SESSION_HOURS = 12;
// Explicit opt-in on personal devices; a first-login password change stays short-lived.
var AUTH_REMEMBER_HOURS = 7 * 24;
var AUTH_MAX_FAILURES = 5;
var AUTH_LOCK_MINUTES = 15;

/**
 * Jembatan autentikasi khusus halaman Auth.html.
 * Hanya aksi autentikasi yang diizinkan; endpoint sinkronisasi lama tidak diekspos melalui bridge ini.
 */
function portalAuthBridge(action, payload) {
  var startedAt = Date.now();
  var allowed = ["auth_bootstrap", "auth_login_choices", "auth_login", "auth_me", "auth_logout", "auth_change_password", "auth_admin_list", "auth_admin_login_history", "auth_admin_create", "auth_admin_reset", "auth_admin_toggle", "auth_admin_unlock"];
  action = String(action || "").trim();
  if (allowed.indexOf(action) === -1) return { ok:false, error:"Aksi autentikasi tidak diizinkan." };
  payload = payload && typeof payload === "object" ? payload : {};
  try {
    var result = handlePortalAuthAction_(action, payload);
    Logger.log("PORTAL_AUTH_TRACE action=" + action + " durationMs=" + (Date.now() - startedAt) + " ok=" + Boolean(result && result.ok));
    return result;
  } catch (err) {
    Logger.log("PORTAL_AUTH_TRACE action=" + action + " durationMs=" + (Date.now() - startedAt) + " error=" + String(err && err.message || err));
    throw err;
  }
}

function handlePortalAuthAction_(action, p) {
  if (action === "auth_bootstrap") return bootstrapPortalAccounts_(p);
  if (action === "auth_login_choices") return portalLoginChoices_();
  if (action === "auth_login") return loginPortalAccount_(p);
  var session = requirePortalSession_(p.token);
  if (!session) return { ok:false, errorCode:"SESSION_INVALID", error:"Sesi tidak valid atau sudah kedaluwarsa. Silakan login kembali." };
  if (action === "auth_me") return { ok:true, account:publicPortalAccount_(session.account), expiresAt:session.expiresAt, rememberDevice:session.rememberDevice };
  if (action === "auth_logout") return revokePortalSession_(session.tokenHash);
  if (action === "auth_change_password") return changePortalPassword_(session, p);
  if (/^auth_special_bell_(register|unregister|status|send|history|delete_history)$/.test(action)) return handleSpecialBell_(action, session, p);
  if (action === "auth_admin_list") return listPortalAccounts_(session);
  if (action === "auth_admin_login_history") return getPortalLoginHistory_(session, p);
  if (action === "auth_admin_create") return createPortalAccount_(session, p);
  if (action === "auth_admin_reset") return resetPortalAccountPassword_(session, p);
  if (action === "auth_admin_toggle") return togglePortalAccount_(session, p);
  if (action === "auth_admin_unlock") return unlockPortalAccount_(session, p);
  return { ok:false, error:"Aksi autentikasi tidak dikenal." };
}

// Daftar pilih akun menggunakan data GTK, bukan TB_AKUN.
// Hanya nama, ID PTK dan peran institusional; tidak mengungkap status akun,
// username khusus, NIP, email, hash, sandi, histori login, atau data siswa.
function buildPortalLoginChoices_(st) {
  st=st||{};
  var seen=Object.create(null), duplicate=Object.create(null), rows=[];
  function add(items,role){
    (Array.isArray(items)?items:[]).forEach(function(p){
      if(!p)return;
      var id=String(p.id||"").trim(), name=String(p.nama||"").trim();
      if(!/^(?:GR|TK|KM)-[A-Za-z0-9_-]{1,20}$/i.test(id)||!name)return;
      var key=id.toLowerCase();
      if(seen[key]){duplicate[key]=true;return;}
      seen[key]=true;
      var actualRole=key==="km-01"?"kepala":key==="gr-08"?"wakakur":role;
      rows.push({ptkId:id,name:name.slice(0,160),role:actualRole});
    });
  }
  add(st.guruList,"guru");add(st.tendikList,"tendik");
  var order={kepala:0,wakakur:1,guru:2,tendik:3};
  return rows.filter(function(r){return !duplicate[r.ptkId.toLowerCase()];}).sort(function(a,b){
    return order[a.role]-order[b.role]||a.name.localeCompare(b.name,"id")||a.ptkId.localeCompare(b.ptkId);
  });
}
function portalLoginChoices_() {
  try{
    var cache=null, key="PORTAL_LOGIN_CHOICES_PUBLIC_V1";
    try{
      cache=CacheService.getScriptCache();
      var cached=cache.get(key);
      if(cached){
        var decoded=JSON.parse(cached);
        if(Array.isArray(decoded)&&decoded.length)return {ok:true,choices:decoded};
      }
    }catch(ignore){}
    var choices=buildPortalLoginChoices_(readFullPortalState_());
    // Daftar publik saja, maksimal 30 detik; tidak untuk otorisasi/login.
    try{if(cache&&choices.length)cache.put(key,JSON.stringify(choices),30);}catch(ignore){}
    return {ok:true,choices:choices};
  }catch(err){
    // Form login manual tetap tersedia bila data GTK atau cloud belum tersedia.
    return {ok:false,error:"Daftar GTK belum tersedia. Masukkan ID PTK/username secara manual."};
  }
}

function authAccountSheet_() {
  var sh = getOrCreateSheet_(getTargetSpreadsheet_(), SHEET_AUTH_ACCOUNTS);
  var headers = ["PTK_ID","USERNAME","ROLE","PASSWORD_SALT","PASSWORD_HASH","ACTIVE","MUST_CHANGE_PASSWORD","CREATED_AT","UPDATED_AT","FAILED_ATTEMPTS","LOCK_UNTIL"];
  if (sh.getLastRow() === 0) sh.appendRow(headers);
  return sh;
}
function authSessionSheet_() {
  var sh = getOrCreateSheet_(getTargetSpreadsheet_(), SHEET_AUTH_SESSIONS);
  var headers = ["TOKEN_HASH","PTK_ID","ROLE","CREATED_AT","EXPIRES_AT","REVOKED_AT","LAST_SEEN"];
  if (sh.getLastRow() === 0) sh.appendRow(headers);
  return sh;
}
function authRows_() {
  var sh=authAccountSheet_(), n=sh.getLastRow();
  return n<2?[]:sh.getRange(2,1,n-1,11).getValues().map(function(r,i){return {row:i+2,ptkId:String(r[0]||""),username:String(r[1]||""),role:String(r[2]||""),salt:String(r[3]||""),hash:String(r[4]||""),active:String(r[5]).toUpperCase()==="TRUE",mustChange:String(r[6]).toUpperCase()==="TRUE",createdAt:r[7],updatedAt:r[8],failures:Number(r[9]||0),lockUntil:Number(r[10]||0)};});
}
function authFindPtk_(ptkId) {
  var st=readFullPortalState_()||{}, all=[];
  (Array.isArray(st.guruList)?st.guruList:[]).forEach(function(x){all.push({id:String(x.id||"").trim(),name:String(x.nama||"").trim(),type:"guru"});});
  (Array.isArray(st.tendikList)?st.tendikList:[]).forEach(function(x){all.push({id:String(x.id||"").trim(),name:String(x.nama||"").trim(),type:"tendik"});});
  var found=all.filter(function(x){return x.id===String(ptkId||"").trim();});
  return found.length===1?found[0]:null;
}
function authRoleForPtk_(ptkId) {
  if (ptkId==="GR-08") return "wakakur";
  if (ptkId==="KM-01") return "kepala";
  var person=authFindPtk_(ptkId);
  return person?person.type:"";
}
function authPasswordValid_(password) {
  return typeof password==="string" && password.length>=6 && password.length<=128;
}
function authRandomSalt_() {
  return Utilities.getUuid().replace(/-/g,"")+Utilities.getUuid().replace(/-/g,"");
}
function authPbkdf2_(password, salt) {
  // PBKDF2 RFC 2898, satu blok 256-bit, HMAC-SHA256.
  // Apps Script overload byte[] mensyaratkan value dan key sama-sama byte[].
  var saltBytes=Utilities.newBlob(String(salt)).getBytes().concat([0,0,0,1]);
  var passwordBytes=Utilities.newBlob(String(password)).getBytes();
  var u=Utilities.computeHmacSha256Signature(saltBytes,passwordBytes);
  var t=u.slice();
  for(var i=1;i<AUTH_PASSWORD_ITERATIONS;i++){
    u=Utilities.computeHmacSha256Signature(u,passwordBytes);
    for(var j=0;j<t.length;j++) t[j]=(t[j]^u[j]);
  }
  return Utilities.base64Encode(t);
}
function authTokenHash_(token) {
  return Utilities.base64Encode(Utilities.computeDigest(Utilities.DigestAlgorithm.SHA_256,String(token),Utilities.Charset.UTF_8));
}
function authNewToken_() {
  return Utilities.getUuid().replace(/-/g,"")+Utilities.getUuid().replace(/-/g,"")+Utilities.getUuid().replace(/-/g,"");
}
function authSetPassword_(row, password, mustChange) {
  // row adalah Range satu baris (11 kolom), bukan objek Sheet.
  var salt=authRandomSalt_(), hash=authPbkdf2_(password,salt), now=new Date();
  row.offset(0,3,1,2).setValues([[salt,hash]]);
  row.offset(0,6,1,1).setValue(Boolean(mustChange));
  row.offset(0,8,1,3).setValues([[now,0,0]]);
}
function authFindPerson_(ptkId) {
  return authFindPtk_(ptkId);
}
function authFindAccount_(login) {
  var key=String(login||"").trim().toLowerCase();
  if(!key) return null;
  var rows=authRows_(), matches=rows.filter(function(a){return a.ptkId.toLowerCase()===key||a.username.toLowerCase()===key;});
  return matches.length===1?matches[0]:null;
}
function publicPortalAccount_(a) {
  // Jangan membaca seluruh state guru/tendik pada setiap login/auth_me.
  // Identitas PTK sudah tervalidasi saat bootstrap/pembuatan akun.
  return {ptkId:a.ptkId,username:a.username,role:a.role,name:a.ptkId,active:a.active,mustChangePassword:a.mustChange};
}
function bootstrapPortalAccounts_(p) {
  var props=PropertiesService.getScriptProperties();
  var expected=String(props.getProperty("PORTAL_AUTH_BOOTSTRAP_KEY")||"");
  if(!expected || String(props.getProperty("PORTAL_AUTH_BOOTSTRAP_USED")||"")==="true") return {ok:false,error:"Bootstrap tidak aktif atau sudah digunakan."};
  if(!p.bootstrapKey || String(p.bootstrapKey)!==expected) return {ok:false,error:"Kunci bootstrap tidak cocok."};
  var accounts=Array.isArray(p.accounts)?p.accounts:[];
  if(accounts.length!==2) return {ok:false,error:"Bootstrap awal harus memuat tepat dua akun: Wakakur dan Kepala Madrasah."};
  var required={"GR-08":"wakakur","KM-01":"kepala"}, seen={};
  var bootstrapNames=[];
  accounts.forEach(function(a){var id=String(a.ptkId||"").trim();if(!required[id]||seen[id])throw new Error("Akun awal hanya boleh GR-08 dan KM-01.");seen[id]=true;if(!authPasswordValid_(String(a.password||"")))throw new Error("Kata sandi awal minimal 6 karakter.");var uname=String(a.username||id).trim().toLowerCase();if(!uname||uname.length>80||bootstrapNames.indexOf(uname)!==-1)throw new Error("Username awal kosong, terlalu panjang, atau duplikat.");bootstrapNames.push(uname);});
  if(!seen["GR-08"]||!seen["KM-01"]) return {ok:false,error:"Akun GR-08 dan KM-01 wajib dibuat bersama."};
  var bootState=readFullPortalState_()||{}, bootIds=[];
  (Array.isArray(bootState.guruList)?bootState.guruList:[]).concat(Array.isArray(bootState.tendikList)?bootState.tendikList:[]).forEach(function(x){if(x&&x.id)bootIds.push(String(x.id).trim().toLowerCase());});
  for(var bi=0;bi<accounts.length;bi++){var bid=String(accounts[bi].ptkId).trim().toLowerCase(),bn=String(accounts[bi].username||accounts[bi].ptkId).trim().toLowerCase();if(bn!==bid&&bootIds.indexOf(bn)!==-1)throw new Error("Username awal tidak boleh memakai ID PTK milik orang lain.");}
  var lock=LockService.getScriptLock();lock.waitLock(20000);
  try {
    if(authRows_().length) return {ok:false,error:"TB_AKUN sudah berisi akun; bootstrap dibatalkan."};
    var sh=authAccountSheet_(), now=new Date(), created=[];
    accounts.forEach(function(a){
      var id=String(a.ptkId).trim(), person=authFindPerson_(id);
      if(!person) throw new Error("ID PTK "+id+" tidak ditemukan pada data guru/tendik.");
      var username=String(a.username||id).trim();
      if(!username || username.length>80) throw new Error("Username tidak valid.");
      var salt=authRandomSalt_(), hash=authPbkdf2_(String(a.password),salt);
      sh.appendRow([id,username,required[id],salt,hash,true,true,now,now,0,0]);
      created.push(id);
    });
    props.setProperty("PORTAL_AUTH_BOOTSTRAP_USED","true");
    props.deleteProperty("PORTAL_AUTH_BOOTSTRAP_KEY");
    return {ok:true,created:created,message:"Akun awal berhasil dibuat. Kunci bootstrap telah dinonaktifkan; pengguna wajib mengganti kata sandi saat pertama masuk."};
  } finally {lock.releaseLock();}
}
function loginPortalAccount_(p) {
  var login=String(p.login||"").trim(), password=String(p.password||"");
  if(!login||!password) return {ok:false,error:"ID PTK/username dan kata sandi wajib diisi."};
  var lock=LockService.getScriptLock();lock.waitLock(20000);
  try {
    var a=authFindAccount_(login);
    if(!a || !a.active) return {ok:false,error:"Akun tidak ditemukan atau tidak aktif."};
    var now=Date.now();
    if(a.lockUntil>now) return {ok:false,error:"Akun dikunci sementara karena terlalu banyak percobaan. Coba lagi nanti."};
    var candidate=authPbkdf2_(password,a.salt);
    if(candidate!==a.hash){
      var sh=authAccountSheet_(), failures=(a.lockUntil>0&&a.lockUntil<=now?0:a.failures)+1, until=failures>=AUTH_MAX_FAILURES?now+AUTH_LOCK_MINUTES*60000:0;
      sh.getRange(a.row,10,1,2).setValues([[failures,until]]);
      return {ok:false,error:until?"Terlalu banyak percobaan. Akun dikunci 15 menit.":"Kata sandi salah."};
    }
    if(a.failures!==0||a.lockUntil!==0)authAccountSheet_().getRange(a.row,10,1,2).setValues([[0,0]]);
    var rememberDevice=p.rememberDevice===true&&!a.mustChange;
    var token=authNewToken_(), hash=authTokenHash_(token), created=new Date(now), expires=new Date(now+(rememberDevice?AUTH_REMEMBER_HOURS:AUTH_SESSION_HOURS)*3600000);
    authSessionSheet_().appendRow([hash,a.ptkId,a.role,created,expires,"",created]);
    // Catat login berhasil saja; tidak menyimpan sandi atau token.
    appendPortalLoginHistory_(a, created);
    return {ok:true,token:token,expiresAt:expires.toISOString(),rememberDevice:rememberDevice,account:publicPortalAccount_(a)};
  } finally {lock.releaseLock();}
}
function requirePortalSession_(token) {
  token=String(token||"").trim();if(!token)return null;
  var hash=authTokenHash_(token), sh=authSessionSheet_(), n=sh.getLastRow();if(n<2)return null;
  var matches=[];
  try{
    var hits=sh.getRange(2,1,n-1,1).createTextFinder(hash).matchEntireCell(true).matchCase(true).useRegularExpression(false).findAll();
    var rowNumbers=hits.map(function(hit){return hit.getRow();}).sort(function(a,b){return b-a;});
    for(var j=0;j<rowNumbers.length;j++){
      var rn=rowNumbers[j];
      matches.push({row:rn,values:sh.getRange(rn,1,1,7).getValues()[0]});
    }
  }catch(err){
    // Fallback kompatibilitas, tetap baca data otorisasi terbaru.
    matches=[];
    var rows=sh.getRange(2,1,n-1,7).getValues();
    for(var i=rows.length-1;i>=0;i--)if(String(rows[i][0])===hash)matches.push({row:i+2,values:rows[i]});
  }
  var now=Date.now();
  for(var k=0;k<matches.length;k++){
    var r=matches[k].values, expiry=new Date(r[4]).getTime();
    if(String(r[0])===hash && !r[5] && expiry>now){
      var a=authRows_().filter(function(x){return x.ptkId===String(r[1]);})[0];
      if(!a||!a.active||a.role!==String(r[2]))return null;
      sh.getRange(matches[k].row,7).setValue(new Date());
      return {tokenHash:hash,account:a,expiresAt:new Date(expiry).toISOString(),rememberDevice:!a.mustChange&&expiry-new Date(r[3]).getTime()>AUTH_SESSION_HOURS*3600000};
    }
  }
  return null;
}
function revokePortalSession_(hash) {
  var sh=authSessionSheet_(),n=sh.getLastRow();if(n<2)return {ok:true};
  var rows=sh.getRange(2,1,n-1,7).getValues();
  for(var i=0;i<rows.length;i++)if(String(rows[i][0])===hash&&!rows[i][5]){sh.getRange(i+2,6).setValue(new Date());break;}
  return {ok:true};
}
function changePortalPassword_(session,p) {
  var old=String(p.oldPassword||""), next=String(p.newPassword||"");
  if(!authPasswordValid_(old)||!authPasswordValid_(next))return {ok:false,error:"Kata sandi harus 6–128 karakter."};
  if(old===next)return {ok:false,error:"Kata sandi baru harus berbeda dari kata sandi lama."};
  var lock=LockService.getScriptLock();
  lock.waitLock(20000);
  try{
    // Periksa ulang sesi di dalam lock, sehingga sandi lama yang baru diubah tidak bisa dipakai lagi.
    var live=requirePortalSession_(p.token);
    if(!live||!session||live.account.ptkId!==session.account.ptkId)return {ok:false,error:"Sesi tidak valid. Silakan login kembali."};
    var a=live.account, now=Date.now(), sh=authAccountSheet_();
    if(a.lockUntil>now)return {ok:false,error:"Akun terkunci sementara. Coba kembali setelah 15 menit."};
    if(authPbkdf2_(old,a.salt)!==a.hash){
      var failures=(a.lockUntil>0&&a.lockUntil<=now?0:a.failures)+1, until=failures>=AUTH_MAX_FAILURES?now+AUTH_LOCK_MINUTES*60000:0;
      sh.getRange(a.row,10,1,2).setValues([[failures,until]]);
      return {ok:false,error:until?"Terlalu banyak percobaan. Akun dikunci 15 menit.":"Kata sandi lama tidak cocok."};
    }
    authSetPassword_(sh.getRange(a.row,1,1,11),next,false);
    // Pertahankan sesi ini (termasuk alur wajib ganti sandi), akhiri sesi lain.
    try{
      var ss=authSessionSheet_(), n=ss.getLastRow();
      if(n>=2){
        var rows=ss.getRange(2,1,n-1,7).getValues();
        for(var i=0;i<rows.length;i++)if(String(rows[i][1])===a.ptkId&&String(rows[i][0])!==live.tokenHash&&!rows[i][5])ss.getRange(i+2,6).setValue(new Date(now));
      }
    }catch(ignore){return {ok:true,message:"Kata sandi berhasil diperbarui; sesi perangkat lain belum dapat diakhiri."};}
    return {ok:true,message:"Kata sandi berhasil diperbarui."};
  }finally{lock.releaseLock();}
}

var SHEET_LOGIN_HISTORY = "TB_LOGIN_HISTORY";
function portalLoginHistorySheet_() {
  var sh = getOrCreateSheet_(getTargetSpreadsheet_(), SHEET_LOGIN_HISTORY);
  if (sh.getLastRow() === 0) sh.appendRow(["PTK_ID","USERNAME","ROLE","LOGIN_AT"]);
  return sh;
}
function appendPortalLoginHistory_(account, at) {
  portalLoginHistorySheet_().appendRow([String(account.ptkId || ""), String(account.username || ""), String(account.role || ""), at || new Date()]);
}
function getPortalLoginHistory_(session, p) {
  if (!session || session.account.role !== "wakakur") return {ok:false,error:"Riwayat login hanya dapat dilihat oleh Wakakur."};
  var sh = portalLoginHistorySheet_(), n = sh.getLastRow();
  var rows = n < 2 ? [] : sh.getRange(2,1,n-1,4).getValues();
  var filterId = String(p.ptkId || "").trim();
  var since = p.from ? new Date(String(p.from) + "T00:00:00").getTime() : 0;
  var until = p.to ? new Date(String(p.to) + "T23:59:59").getTime() : Date.now() + 86400000;
  var people = {}, st = readFullPortalState_() || {};
  (Array.isArray(st.guruList) ? st.guruList : []).concat(Array.isArray(st.tendikList) ? st.tendikList : []).forEach(function(x) {
    if (x && x.id) people[String(x.id)] = String(x.nama || x.id);
  });
  if (p.from && !isFinite(since)) return {ok:false,error:"Tanggal awal monitoring tidak valid."};
  if (p.to && !isFinite(until)) return {ok:false,error:"Tanggal akhir monitoring tidak valid."};
  var history = rows.map(function(r) {
    var date = (r[3] instanceof Date) ? r[3] : new Date(r[3]);
    return {row:r, date:date, time:date.getTime()};
  }).filter(function(x) {
    return isFinite(x.time) && (!filterId || String(x.row[0]) === filterId) && x.time >= since && x.time <= until;
  }).map(function(x) {
    var r=x.row;
    return {ptkId:String(r[0]), username:String(r[1]), role:String(r[2]), loginAt:x.date.toISOString(), name:people[String(r[0])] || String(r[0])};
  }).sort(function(a,b) { return b.loginAt.localeCompare(a.loginAt); });
  var counts = {};
  history.forEach(function(x) { counts[x.ptkId] = (counts[x.ptkId] || 0) + 1; });
  return {ok:true, history:history, counts:counts, total:history.length};
}

function listPortalAccounts_(session) {
  if(session.account.role!=="wakakur"&&session.account.role!=="kepala")return {ok:false,error:"Tidak memiliki hak melihat daftar akun."};
  var now=Date.now();
  return {ok:true,accounts:authRows_().map(function(a){
    var out=publicPortalAccount_(a);
    out.locked=a.active&&a.lockUntil>now;
    out.lockRemainingMinutes=out.locked?Math.ceil((a.lockUntil-now)/60000):0;
    out.failedAttempts=a.lockUntil>0&&a.lockUntil<=now?0:a.failures;
    return out;
  })};
}
function unlockPortalAccount_(session,p) {
  if(!session||!session.account||session.account.role!=="wakakur")return {ok:false,error:"Hanya Wakakur yang dapat membuka kunci akun."};
  if(!p||p.confirm!==true)return {ok:false,error:"Konfirmasi buka kunci diperlukan."};
  var id=String(p.ptkId||"").trim();
  if(!id||id==="GR-08"||id==="KM-01")return {ok:false,error:"Akun pengelola utama tidak dapat dibuka melalui menu ini."};
  var lock=LockService.getScriptLock();lock.waitLock(20000);
  try{
    var live=requirePortalSession_(p.token);
    if(!live||live.account.role!=="wakakur"||live.account.ptkId!==session.account.ptkId||live.account.mustChange)return {ok:false,error:"Sesi Wakakur tidak valid. Silakan login kembali."};
    var matches=authRows_().filter(function(x){return x.ptkId===id;});
    if(matches.length!==1||!matches[0].active||["guru","tendik"].indexOf(matches[0].role)===-1)return {ok:false,error:"Akun aktif guru/tendik tidak ditemukan."};
    var a=matches[0];
    if(a.lockUntil<=Date.now())return {ok:true,ptkId:id,changed:false,message:"Akun sudah tidak terkunci."};
    // Hanya FAILED_ATTEMPTS dan LOCK_UNTIL. Jangan menyentuh sandi, status, atau sesi target.
    authAccountSheet_().getRange(a.row,10,1,2).setValues([[0,0]]);
    Logger.log("PORTAL_ACCOUNT_UNLOCK actor="+live.account.ptkId+" target="+id+" at="+new Date().toISOString());
    return {ok:true,ptkId:id,changed:true,message:"Kunci akun dibuka. Kata sandi tetap sama."};
  }finally{lock.releaseLock();}
}
function createPortalAccount_(session,p) {
  if(session.account.role!=="wakakur")return {ok:false,error:"Hanya Wakakur yang dapat membuat akun."};
  var lock=LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    var id=String(p.ptkId||"").trim(), person=authFindPerson_(id), role=authRoleForPtk_(id);
    if(!person||!role||role==="wakakur"||role==="kepala")return {ok:false,error:"ID PTK tidak valid atau memiliki hak khusus."};
    var username=String(p.username||id).trim(), password=String(p.temporaryPassword||"");
    if(!username||username.length>80||!authPasswordValid_(password))return {ok:false,error:"Username wajib diisi dan kata sandi sementara minimal 6 karakter."};
    var rows=authRows_(), st=readFullPortalState_()||{}, allIds=[];
    (Array.isArray(st.guruList)?st.guruList:[]).concat(Array.isArray(st.tendikList)?st.tendikList:[]).forEach(function(x){if(x&&x.id)allIds.push(String(x.id).trim().toLowerCase());});
    if(rows.some(function(a){return a.ptkId.toLowerCase()===id.toLowerCase()||a.username.toLowerCase()===username.toLowerCase()||a.ptkId.toLowerCase()===username.toLowerCase()||a.username.toLowerCase()===id.toLowerCase();}) || (username.toLowerCase()!==id.toLowerCase()&&allIds.indexOf(username.toLowerCase())!==-1))return {ok:false,error:"ID PTK atau username sudah digunakan."};
    var sh=authAccountSheet_(),now=new Date(),salt=authRandomSalt_(),hash=authPbkdf2_(password,salt);
    sh.appendRow([id,username,role,salt,hash,true,true,now,now,0,0]);
    return {ok:true,account:{ptkId:id,username:username,role:role,name:person.name,active:true,mustChangePassword:true}};
  } finally {
    lock.releaseLock();
  }
}
function resetPortalAccountPassword_(session,p) {
  if(!session||!session.account||session.account.role!=="wakakur")return {ok:false,error:"Hanya Wakakur yang dapat mereset kata sandi."};
  var id=String(p.ptkId||"").trim(), password=String(p.temporaryPassword||"");
  if(!id||id==="GR-08"||id==="KM-01")return {ok:false,error:"Akun pengelola utama tidak dapat direset melalui menu ini."};
  if(!authPasswordValid_(password))return {ok:false,error:"Kata sandi sementara minimal 6 karakter dan maksimal 128 karakter."};
  var lock=LockService.getScriptLock();lock.waitLock(20000);
  try{
    var live=requirePortalSession_(p.token);
    if(!live||live.account.role!=="wakakur"||live.account.ptkId!==session.account.ptkId||live.account.mustChange)return {ok:false,error:"Sesi Wakakur tidak valid. Silakan login kembali."};
    var matches=authRows_().filter(function(x){return x.ptkId===id;});
    if(matches.length!==1||["guru","tendik"].indexOf(matches[0].role)===-1||!matches[0].active)return {ok:false,error:"Akun aktif guru/tendik tidak ditemukan."};
    var a=matches[0], sh=authAccountSheet_();
    var salt=authRandomSalt_(), hash=authPbkdf2_(password,salt);
    var saved=sh.getRange(a.row,1,1,11).getValues()[0];
    if(String(saved[0])!==id||String(saved[3])!==a.salt||String(saved[4])!==a.hash)return {ok:false,error:"Data akun berubah. Muat ulang sebelum mencoba."};
    var check=function(){
      var r=sh.getRange(a.row,1,1,11).getValues()[0];
      return String(r[0])===id&&String(r[3])===salt&&String(r[4])===hash&&String(r[6]).toUpperCase()==="TRUE"&&Number(r[9])===0&&Number(r[10])===0;
    };
    try{
      sh.getRange(a.row,4,1,2).setValues([[salt,hash]]);
      sh.getRange(a.row,7).setValue(true);
      sh.getRange(a.row,9,1,3).setValues([[new Date(),0,0]]);
      SpreadsheetApp.flush();
      if(!check())throw new Error("RESET_READBACK_MISMATCH");
    }catch(err){
      try{
        sh.getRange(a.row,4,1,2).setValues([[saved[3],saved[4]]]);
        sh.getRange(a.row,7).setValue(saved[6]);
        sh.getRange(a.row,9,1,3).setValues([[saved[8],saved[9],saved[10]]]);
        SpreadsheetApp.flush();
        var restored=sh.getRange(a.row,1,1,11).getValues()[0];
        if(String(restored[0])!==id||[3,4,6,8,9,10].some(function(i){return String(restored[i])!==String(saved[i]);}))throw new Error("RESET_ROLLBACK_MISMATCH");
        return {ok:false,error:"Reset tidak terverifikasi. Nilai sebelumnya telah dipulihkan. Jangan gunakan sandi baru."};
      }catch(rollbackErr){
        return {ok:false,error:"Hasil reset belum pasti. Jangan ulangi reset; hubungi pengelola portal."};
      }
    }
    var warning=false;
    try{revokeAllPortalSessions_(id);SpreadsheetApp.flush();}catch(revokeErr){warning=true;}
    return {ok:true,verified:true,ptkId:id,sessionRevocationWarning:warning,message:"Kata sandi sementara tersimpan dan terverifikasi. Pengguna wajib menggantinya saat login."};
  }finally{lock.releaseLock();}
}
function togglePortalAccount_(session,p) {
  if(session.account.role!=="wakakur")return {ok:false,error:"Hanya Wakakur yang dapat mengubah status akun."};
  var id=String(p.ptkId||"").trim(), a=authRows_().filter(function(x){return x.ptkId===id;})[0];
  if(!a||id==="GR-08"||id==="KM-01")return {ok:false,error:"Akun tidak ditemukan atau merupakan akun pengelola utama."};
  var active=(p.active===true || String(p.active).toLowerCase()==="true");
  authAccountSheet_().getRange(a.row,6).setValue(active);
  if(!active)revokeAllPortalSessions_(id);
  return {ok:true,ptkId:id,active:active};
}
function revokeAllPortalSessions_(ptkId) {
  var sh=authSessionSheet_(),n=sh.getLastRow();if(n<2)return;
  var rows=sh.getRange(2,1,n-1,7).getValues(),now=new Date();
  for(var i=0;i<rows.length;i++)if(String(rows[i][1])===String(ptkId)&&!rows[i][5])sh.getRange(i+2,6).setValue(now);
}

function getOrCreateSheet_(ss, name) {
  var sh = ss.getSheetByName(name);
  if (!sh) sh = ss.insertSheet(name);
  return sh;
}

function jsonResponse_(obj) {
  return ContentService
    .createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}

// JSONP hanya diaktifkan bila nama callback valid.
// Tanpa callback, endpoint tetap mengembalikan JSON biasa.
function jsonpResponse_(obj, callback) {
  var cb = String(callback || "").trim();
  if (!cb) return jsonResponse_(obj);
  if (!/^[A-Za-z_$][0-9A-Za-z_$]*$/.test(cb)) {
    return jsonResponse_({ ok: false, error: "Nama callback JSONP tidak valid." });
  }
  return ContentService
    .createTextOutput(cb + "(" + JSON.stringify(obj) + ");")
    .setMimeType(ContentService.MimeType.JAVASCRIPT);
}

// ============================================================
// RESET TERKENDALI AKUN GURU & TENDIK — Portal Guru MIN4
// Jalankan previewPortalAccountReset() terlebih dahulu.
// Eksekusi reset hanya melalui Apps Script editor dengan frasa
// konfirmasi yang tepat. Akun GR-08 dan KM-01 dipertahankan.
// ============================================================
function previewPortalAccountReset() {
  var st = readFullPortalState_() || {};
  var guru = Array.isArray(st.guruList) ? st.guruList : [];
  var tendik = Array.isArray(st.tendikList) ? st.tendikList : [];
  var people = guru.map(function(x){return {id:String(x.id||"").trim(),name:String(x.nama||"").trim(),type:"guru"};})
    .concat(tendik.map(function(x){return {id:String(x.id||"").trim(),name:String(x.nama||"").trim(),type:"tendik"};}));
  var seen = {}, duplicates = [], invalid = [];
  people.forEach(function(p){
    if (!p.id) { invalid.push("(ID kosong)"); return; }
    var k = p.id.toLowerCase();
    if (seen[k]) duplicates.push(p.id); else seen[k] = p;
  });
  var rows = authRows_();
  var special = {};
  rows.forEach(function(a){ if(a.ptkId==="GR-08" || a.ptkId==="KM-01") special[a.ptkId]=(special[a.ptkId]||0)+1; });
  var ids = Object.keys(seen);
  return {
    ok: duplicates.length===0 && invalid.length===0 && special["GR-08"]===1 && special["KM-01"]===1,
    guruCount: guru.length,
    tendikCount: tendik.length,
    uniqueRosterCount: ids.length,
    duplicateRosterIds: duplicates,
    invalidRosterRows: invalid,
    existingAccountRows: rows.length,
    existingUniquePtkIds: Object.keys(rows.reduce(function(o,a){o[a.ptkId]=true;return o;},{})).length,
    wakakurRows: special["GR-08"]||0,
    kepalaRows: special["KM-01"]||0,
    expectedNewTeacherTendikAccounts: ids.filter(function(id){return id!=="gr-08"&&id!=="km-01";}).length,
    message: "Periksa jumlah dan duplikasi daftar induk sebelum menjalankan reset."
  };
}

function resetPortalTeacherTendikAccounts(confirmText) {
  if (String(confirmText||"") !== "RESET GURU TENDIK MIN4") {
    throw new Error('Reset dibatalkan. Isi parameter persis: RESET GURU TENDIK MIN4');
  }
  var lock = LockService.getScriptLock();
  lock.waitLock(30000);
  try {
    var preview = previewPortalAccountReset();
    if (!preview.ok) throw new Error("Validasi gagal. Tidak ada perubahan. Periksa previewPortalAccountReset(): " + JSON.stringify(preview));
    var ss = getTargetSpreadsheet_();
    var sh = authAccountSheet_();
    var current = sh.getDataRange().getValues();
    var now = new Date();
    var stamp = Utilities.formatDate(now, Session.getScriptTimeZone(), "yyyyMMdd_HHmmss");
    var backupName = ("BACKUP_AKUN_" + stamp).substring(0,99);
    if (ss.getSheetByName(backupName)) throw new Error("Nama sheet cadangan sudah ada. Reset dibatalkan.");
    var backup = sh.copyTo(ss);
    backup.setName(backupName);

    var st = readFullPortalState_() || {};
    var guru = Array.isArray(st.guruList) ? st.guruList : [];
    var tendik = Array.isArray(st.tendikList) ? st.tendikList : [];
    var people = guru.map(function(x){return {id:String(x.id||"").trim(),name:String(x.nama||"").trim(),type:"guru"};})
      .concat(tendik.map(function(x){return {id:String(x.id||"").trim(),name:String(x.nama||"").trim(),type:"tendik"};}));
    var byId = {};
    people.forEach(function(p){ if(p.id!=="GR-08" && p.id!=="KM-01") byId[p.id]=p; });

    var oldRows = authRows_();
    var keep = {};
    oldRows.forEach(function(a){
      if(a.ptkId==="GR-08" || a.ptkId==="KM-01") {
        if(keep[a.ptkId]) throw new Error("Akun khusus duplikat: "+a.ptkId+". Backup sudah dibuat; reset akun dibatalkan.");
        keep[a.ptkId] = current[a.row-1];
      }
    });
    if(!keep["GR-08"] || !keep["KM-01"]) throw new Error("Akun Wakakur/Kepala tidak lengkap. Backup dibuat; reset dibatalkan.");

    var headers = current.length ? current[0] : ["PTK_ID","USERNAME","ROLE","PASSWORD_SALT","PASSWORD_HASH","ACTIVE","MUST_CHANGE_PASSWORD","CREATED_AT","UPDATED_AT","FAILED_ATTEMPTS","LOCK_UNTIL"];
    var output = [headers, keep["GR-08"], keep["KM-01"]];
    var credentials = [["PTK_ID","NAMA","JENIS","USERNAME","SANDI_SEMENTARA — BAGIKAN SECARA AMAN"]];
    Object.keys(byId).sort().forEach(function(id){
      var p = byId[id];
      var role = authRoleForPtk_(id);
      if (!role || (role!=="guru" && role!=="tendik")) throw new Error("Peran/ID PTK tidak valid: "+id+". Backup dibuat; reset dibatalkan.");
      var temp = "123456";
      var salt = authRandomSalt_();
      var hash = authPbkdf2_(temp, salt);
      output.push([id,id,role,salt,hash,true,true,now,now,0,0]);
      credentials.push([id,p.name,p.type,id,temp]);
    });

    var credentialName = ("TEMP_AKUN_" + stamp).substring(0,99);
    if (ss.getSheetByName(credentialName)) throw new Error("Nama sheet kredensial sudah ada. Backup dibuat; reset dibatalkan.");
    var cred = ss.insertSheet(credentialName);
    cred.getRange(1,1,credentials.length,credentials[0].length).setValues(credentials);
    cred.setFrozenRows(1);
    cred.getRange(1,1,1,credentials[0].length).setFontWeight("bold");
    cred.autoResizeColumns(1,credentials[0].length);

    if (sh.getLastRow()>1) sh.getRange(2,1,sh.getLastRow()-1,Math.max(sh.getLastColumn(),11)).clearContent();
    sh.getRange(1,1,output.length,11).setValues(output);
    sh.setFrozenRows(1);

    var sessionSh = authSessionSheet_();
    if (sessionSh.getLastRow()>1) {
      var sessionRows = sessionSh.getRange(2,1,sessionSh.getLastRow()-1,7).getValues();
      for (var i=0;i<sessionRows.length;i++) {
        if (!sessionRows[i][5]) sessionSh.getRange(i+2,6).setValue(now);
      }
    }
    return {
      ok:true,
      backupSheet:backupName,
      temporaryCredentialsSheet:credentialName,
      preservedSpecialAccounts:2,
      recreatedTeacherTendikAccounts:credentials.length-1,
      activeAccountRows:output.length-1,
      revokedOldSessions:true,
      warning:"Sheet kredensial berisi sandi sementara dalam teks biasa. Bagikan secara pribadi, lalu hapus sheet tersebut setelah distribusi dan verifikasi."
    };
  } finally {
    lock.releaseLock();
  }
}


/* ============================================================================
 * MENU GURU — PERANGKAT AJAR, REMEDIAL/KKTP, BUKU KASUS, SKP BUKTI
 * Identitas pemilik selalu berasal dari sesi Portal Auth yang tervalidasi.
 * Penyimpanan menggunakan spreadsheet Portal Guru yang sama dengan TB_AKUN.
 * ============================================================================ */
var GURU_MENU_SHEETS_ = {
  perangkat: { name:"Perangkat_Ajar", headers:["Timestamp","NIP","Nama_Guru","Mapel","Kelas","Jenis_Dokumen","Judul","Link_Drive","Status"] },
  remedial: { name:"Remedial_KKTP", headers:["Timestamp","NIP","Nama_Guru","Mapel","Kelas","KKTP","Nama_Siswa","Nilai_Asli","Tindak_Lanjut","Nilai_Akhir"] },
  kasus: { name:"Buku_Kasus", headers:["Timestamp","NIP_Wali","Nama_Wali","Kelas","Tanggal","Nama_Siswa","Kategori","Catatan","Tindak_Lanjut"] },
  skp: { name:"SKP_Bukti", headers:["Timestamp","NIP","Nama_Guru","Triwulan","Tahun","RHK_Kegiatan","Link_Bukti","Keterangan"] }
};

function guruMenuSheet_(key) {
  var cfg=GURU_MENU_SHEETS_[key];
  if(!cfg) throw new Error("Jenis data menu guru tidak dikenal.");
  var sh=getTargetSpreadsheet_().getSheetByName(cfg.name);
  if(!sh) sh=getTargetSpreadsheet_().insertSheet(cfg.name);
  if(sh.getLastRow()===0) sh.appendRow(cfg.headers);
  var actual=sh.getRange(1,1,1,cfg.headers.length).getDisplayValues()[0];
  for(var i=0;i<cfg.headers.length;i++){
    if(String(actual[i]||"").trim()!==cfg.headers[i]) throw new Error("Struktur kolom sheet "+cfg.name+" tidak sesuai. Periksa header sebelum digunakan.");
  }
  return sh;
}

function guruMenuContext_(token) {
  var session=requirePortalSession_(token);
  if(!session) throw new Error("Sesi tidak valid/kedaluwarsa. Silakan login kembali.");
  var account=session.account||{}, role=String(account.role||"");
  if(["guru","wakakur","kepala","tendik"].indexOf(role)===-1) throw new Error("Menu ini tidak tersedia untuk peran akun tersebut.");
  var id=String(account.ptkId||"").trim(), st=readFullPortalState_()||{};
  var people=(Array.isArray(st.guruList)?st.guruList:[]).concat(Array.isArray(st.tendikList)?st.tendikList:[]);
  var matches=people.filter(function(x){return x&&String(x.id||"").trim()===id;});
  if(!id||matches.length!==1) throw new Error("Identitas PTK pada sesi tidak cocok dengan data Portal Guru.");
  var p=matches[0];
  var nip=String(p.nip||"").trim();
  if(!nip || nip==="-" || !String(p.nama||"").trim()) throw new Error("NIP/nama PTK belum lengkap pada data master. Perbarui data guru terlebih dahulu.");
  return {account:account,ptkId:id,nip:nip,name:String(p.nama||"").trim(),person:p,state:st,role:role};
}

function guruMenuClean_(value,max,label) {
  var s=String(value===undefined||value===null?"":value).trim();
  if(!s) throw new Error(label+" wajib diisi.");
  if(s.length>max) throw new Error(label+" terlalu panjang (maksimal "+max+" karakter).");
  return s;
}
function guruMenuNumber_(value,label,min,max) {
  if(value===""||value===null||value===undefined) throw new Error(label+" wajib diisi.");
  var n=Number(value);
  if(!isFinite(n)||n<min||n>max) throw new Error(label+" harus berupa angka "+min+"–"+max+".");
  return n;
}
function guruMenuClassAllowed_(ctx,kelas) {
  var wali=String(ctx.person.waliKelas||"").trim();
  if(wali && wali===kelas) return true;
  return (Array.isArray(ctx.state.jadwalList)?ctx.state.jadwalList:[]).some(function(j){
    return j&&String(j.pengampuId||"").trim()===ctx.ptkId&&String(j.kelas||"").trim()===kelas;
  });
}
function guruMenuRequireWali_(ctx,kelas) {
  if(ctx.role==="wakakur" || ctx.role==="kepala") {
    var knownClass=(Array.isArray(ctx.state.siswaList)?ctx.state.siswaList:[]).some(function(st){return st&&String(st.kelas||"").trim()===kelas;});
    if(!knownClass) throw new Error("Kelas tidak ditemukan pada data siswa Portal Guru.");
    return;
  }
  if(ctx.role!=="guru" || !String(ctx.person.waliKelas||"").trim() || String(ctx.person.waliKelas).trim()!==kelas) {
    throw new Error("Buku Kasus hanya dapat diakses wali kelas yang terdaftar untuk kelas tersebut.");
  }
}
function guruMenuAppend_(key,row) {
  var sh=guruMenuSheet_(key);
  sh.appendRow(row);
  return {ok:true,saved:true,recordNumber:sh.getLastRow()};
}
function guruMenuReadOwn_(key,ctx) {
  var sh=guruMenuSheet_(key), n=sh.getLastRow();
  if(n<2) return {ok:true,records:[]};
  var rows=sh.getRange(2,1,n-1,sh.getLastColumn()).getValues();
  var idCol=key==="kasus"?1:1;
  var out=rows.filter(function(r){return String(r[idCol]||"").trim()===ctx.nip;}).map(function(r){
    return r.map(function(v){return v instanceof Date?v.toISOString():v;});
  });
  return {ok:true,records:out};
}

function simpanPerangkatAjar(p) {
  var c=guruMenuContext_(p&&p.token);
  var mapel=guruMenuClean_(p.mapel,100,"Mata pelajaran"), kelas=guruMenuClean_(p.kelas,30,"Kelas");
  if(!guruMenuClassAllowed_(c,kelas)) throw new Error("Kelas tidak termasuk kelas yang diampu.");
  var jenis=guruMenuClean_(p.jenisDokumen||p.jenis_dokumen,80,"Jenis dokumen");
  var judul=guruMenuClean_(p.judul,200,"Judul");
  var link=String(p.linkDrive||p.link_drive||"").trim();
  if(link && (!/^https:\/\/(drive\.google\.com|docs\.google\.com)\//i.test(link)||link.length>1000)) throw new Error("Tautan harus berupa tautan Google Drive/Docs yang valid.");
  var status=String(p.status||"Draft").trim().slice(0,40);
  return guruMenuAppend_("perangkat",[new Date(),c.nip,c.name,mapel,kelas,jenis,judul,link,status]);
}
function ambilPerangkatAjar(token) { return guruMenuReadOwn_("perangkat",guruMenuContext_(token&&token.token?token.token:token)); }

function simpanRemedial(p) {
  var c=guruMenuContext_(p&&p.token), kelas=guruMenuClean_(p.kelas,30,"Kelas");
  if(!guruMenuClassAllowed_(c,kelas)) throw new Error("Kelas tidak termasuk kelas yang diampu.");
  var student=guruMenuClean_(p.namaSiswa||p.nama_siswa,120,"Nama siswa");
  var studentExists=(Array.isArray(c.state.siswaList)?c.state.siswaList:[]).some(function(s){
    return s&&String(s.nama||"").trim().toLowerCase()===student.toLowerCase()&&String(s.kelas||"").trim()===kelas;
  });
  if(!studentExists) throw new Error("Nama siswa tidak ditemukan pada kelas tersebut.");
  var mapel=guruMenuClean_(p.mapel,100,"Mata pelajaran");
  var kktp=guruMenuNumber_(p.kktp,"KKTP",0,100);
  var asli=guruMenuNumber_(p.nilaiAsli||p.nilai_asli,"Nilai asli",0,100);
  var akhir=guruMenuNumber_(p.nilaiAkhir||p.nilai_akhir,"Nilai akhir",0,100);
  var tindak=guruMenuClean_(p.tindakLanjut||p.tindak_lanjut,500,"Tindak lanjut");
  return guruMenuAppend_("remedial",[new Date(),c.nip,c.name,mapel,kelas,kktp,student,asli,tindak,akhir]);
}
function ambilRemedial(token) { return guruMenuReadOwn_("remedial",guruMenuContext_(token&&token.token?token.token:token)); }

function simpanBukuKasus(p) {
  var c=guruMenuContext_(p&&p.token), kelas=guruMenuClean_(p.kelas,30,"Kelas");
  guruMenuRequireWali_(c,kelas);
  var tanggal=guruMenuClean_(p.tanggal,10,"Tanggal");
  if(!/^\d{4}-\d{2}-\d{2}$/.test(tanggal)) throw new Error("Format tanggal harus YYYY-MM-DD.");
  var siswa=guruMenuClean_(p.namaSiswa||p.nama_siswa,120,"Nama siswa");
  var exists=(Array.isArray(c.state.siswaList)?c.state.siswaList:[]).some(function(s){
    return s&&String(s.nama||"").trim().toLowerCase()===siswa.toLowerCase()&&String(s.kelas||"").trim()===kelas;
  });
  if(!exists) throw new Error("Nama siswa tidak ditemukan pada kelas wali.");
  var kategori=guruMenuClean_(p.kategori,80,"Kategori"), catatan=guruMenuClean_(p.catatan,3000,"Catatan");
  var tindak=String(p.tindakLanjut||p.tindak_lanjut||"").trim().slice(0,2000);
  return guruMenuAppend_("kasus",[new Date(),c.nip,c.name,kelas,tanggal,siswa,kategori,catatan,tindak]);
}
function ambilBukuKasus(p) {
  var c=guruMenuContext_(p&&p.token?p.token:p), kelas=guruMenuClean_(p&&p.kelas,30,"Kelas");
  guruMenuRequireWali_(c,kelas);
  var sh=guruMenuSheet_("kasus"),n=sh.getLastRow();
  if(n<2) return {ok:true,records:[]};
  var rows=sh.getRange(2,1,n-1,sh.getLastColumn()).getValues();
  return {ok:true,records:rows.filter(function(r){return String(r[1]||"").trim()===c.nip&&String(r[3]||"").trim()===kelas;}).map(function(r){return r.map(function(v){return v instanceof Date?v.toISOString():v;});})};
}

function simpanSkpBukti(p) {
  var c=guruMenuContext_(p&&p.token);
  var tw=guruMenuClean_(p.triwulan,10,"Triwulan").toUpperCase();
  if(["TW1","TW2","TW3","TW4","TAHUNAN"].indexOf(tw)===-1) throw new Error("Triwulan tidak valid.");
  var tahun=Number(p.tahun);
  if(!Number.isInteger(tahun)||tahun<2020||tahun>2100) throw new Error("Tahun tidak valid.");
  var rhk=guruMenuClean_(p.rhkKegiatan||p.rhk_kegiatan,1000,"RHK/Kegiatan");
  var link=String(p.linkBukti||p.link_bukti||"").trim();
  if(link && (!/^https:\/\/(drive\.google\.com|docs\.google\.com)\//i.test(link)||link.length>1000)) throw new Error("Tautan bukti harus berupa tautan Google Drive/Docs yang valid.");
  var ket=String(p.keterangan||"").trim().slice(0,1000);
  return guruMenuAppend_("skp",[new Date(),c.nip,c.name,tw,tahun,rhk,link,ket]);
}
function ambilSkpBukti(token) { return guruMenuReadOwn_("skp",guruMenuContext_(token&&token.token?token.token:token)); }


/* EMAIL PROFIL GURU — data terpisah dari TB_AKUN, master dan sinkronisasi umum. */
var SHEET_PROFILE_EMAIL_ = "TB_EMAIL_GURU";
var PROFILE_EMAIL_HEADERS_ = ["PTK_ID","EMAIL","UPDATED_AT"];

function profileEmailSheet_(create) {
  var ss=getTargetSpreadsheet_(), sh=ss.getSheetByName(SHEET_PROFILE_EMAIL_);
  if(!sh && create) sh=ss.insertSheet(SHEET_PROFILE_EMAIL_);
  if(!sh) return null;
  if(sh.getLastRow()===0 && create) sh.appendRow(PROFILE_EMAIL_HEADERS_);
  if(sh.getLastRow()===0) return null;
  var headers=sh.getRange(1,1,1,3).getDisplayValues()[0];
  if(PROFILE_EMAIL_HEADERS_.some(function(h,i){return String(headers[i]||"")!==h;}))
    throw new Error("Header TB_EMAIL_GURU tidak sesuai. Data tidak diubah.");
  return sh;
}

function profileEmailRows_(sh) {
  if(!sh || sh.getLastRow()<2) return [];
  return sh.getRange(2,1,sh.getLastRow()-1,3).getDisplayValues().map(function(r,i){
    return {row:i+2,ptkId:String(r[0]||"").trim(),email:String(r[1]||"").trim()};
  }).filter(function(r){return !!r.ptkId;});
}

function validateProfileEmail_(raw) {
  if(typeof raw!=="string") throw new Error("Email wajib diisi.");
  var email=raw.trim(), parts=email.split("@");
  if(email.length>254 || parts.length!==2 || parts[0].length>64 ||
      !/^[A-Za-z0-9][A-Za-z0-9._%+-]*$/.test(parts[0]) ||
      parts[0].indexOf("..")!==-1 || parts[0].slice(-1)==="." ||
      !/^(?:[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?\.)+[A-Za-z]{2,63}$/.test(parts[1]))
    throw new Error("Masukkan alamat email yang valid, misalnya nama@gmail.com.");
  return email;
}

function handleProfileEmail_(op,p) {
  // Pemilik berasal dari sesi server, bukan ID yang dikirim oleh klien.
  var session=requirePortalSession_(p.token), a=session&&session.account;
  if(!a || !a.active || a.mustChange || ["guru","wakakur","kepala"].indexOf(a.role)===-1)
    throw new Error("Login dengan akun guru yang aktif terlebih dahulu.");
  var id=String(a.ptkId||"").trim();
  if(!/^[A-Za-z0-9][A-Za-z0-9_-]{0,79}$/.test(id)) throw new Error("Identitas akun tidak valid.");
  if(op==="daftarEmailGuru" && a.role!=="wakakur") throw new Error("Daftar email hanya dapat dilihat Wakakur.");
  var email=op==="simpanEmailGuru"?validateProfileEmail_(p.email):"";
  var lock=LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    var sh=profileEmailSheet_(op==="simpanEmailGuru"), rows=profileEmailRows_(sh);
    var own=rows.filter(function(r){return r.ptkId===id;});
    if(own.length>1) throw new Error("Data email ganda. Mohon hubungi administrator.");
    if(op==="ambilEmailGuru") return {ok:true,ptkId:id,email:own.length?own[0].email:""};
    if(op==="simpanEmailGuru"){
      var row=own.length?own[0].row:sh.getLastRow()+1;
      // Format teks agar alamat email tidak dieksekusi sebagai formula.
      sh.getRange(row,1,1,2).setNumberFormat("@").setValues([[id,email]]);
      sh.getRange(row,3).setValue(new Date());
      return {ok:true,ptkId:id,email:email,saved:true};
    }
    if(op==="daftarEmailGuru"){
      var st=readFullPortalState_()||{}, byId=Object.create(null);
      rows.forEach(function(r){if(Object.prototype.hasOwnProperty.call(byId,r.ptkId)) throw new Error("Data email ganda. Periksa TB_EMAIL_GURU.");byId[r.ptkId]=r.email;});
      var people=(Array.isArray(st.guruList)?st.guruList:[]).filter(function(g){return g&&g.id;});
      return {ok:true,records:people.map(function(g){var key=String(g.id).trim();return {ptkId:key,nama:String(g.nama||key),email:byId[key]||""};})};
    }
    throw new Error("Operasi email tidak dikenal.");
  } finally {lock.releaseLock();}
}

function handleGuruMenuRequest_(payload) {
  payload=payload&&typeof payload==="object"?payload:{};
  var op=String(payload.operation||"").trim(), p=payload.data&&typeof payload.data==="object"?payload.data:{};
  p.token=payload.token;
  try {
    if(["ambilEmailGuru","simpanEmailGuru","daftarEmailGuru"].indexOf(op)!==-1) return handleProfileEmail_(op,p);
    if(op==="ambilJurnalBK"||op==="simpanJurnalBK") return handleBkJournal_(op,p);
    var result;
    var ctxRole=String((requirePortalSession_(payload.token)||{}).account?.role||"");
    if(ctxRole==="tendik" && ["simpanSkpBukti","ambilSkpBukti"].indexOf(op)===-1) throw new Error("Akun Tendik hanya dapat menggunakan menu Bukti Dukung SKP.");
    if(op==="simpanPerangkatAjar") result=simpanPerangkatAjar(p);
    else if(op==="ambilPerangkatAjar") result=ambilPerangkatAjar(p);
    else if(op==="simpanRemedial") result=simpanRemedial(p);
    else if(op==="ambilRemedial") result=ambilRemedial(p);
    else if(op==="simpanBukuKasus") result=simpanBukuKasus(p);
    else if(op==="ambilBukuKasus") result=ambilBukuKasus(p);
    else if(op==="simpanSkpBukti") result=simpanSkpBukti(p);
    else if(op==="ambilSkpBukti") result=ambilSkpBukti(p);
    else return {ok:false,error:"Operasi menu guru tidak dikenal."};
    return result;
  } catch(err) { return {ok:false,error:String(err&&err.message||err)}; }
}

function setupMenuBaruSheets() {
  var ss=getTargetSpreadsheet_(), created=[], existing=[];
  Object.keys(GURU_MENU_SHEETS_).forEach(function(key){
    var cfg=GURU_MENU_SHEETS_[key], sh=ss.getSheetByName(cfg.name);
    if(!sh){sh=ss.insertSheet(cfg.name);created.push(cfg.name);}
    else existing.push(cfg.name);
    if(sh.getLastRow()===0) sh.appendRow(cfg.headers);
    var actual=sh.getRange(1,1,1,cfg.headers.length).getDisplayValues()[0];
    for(var i=0;i<cfg.headers.length;i++){
      if(String(actual[i]||"").trim()!==cfg.headers[i]) throw new Error("Header sheet "+cfg.name+" tidak cocok pada kolom "+(i+1)+". Tidak ada data yang diubah.");
    }
  });
  return {ok:true,created:created,existing:existing,message:"Pemeriksaan dan penyiapan empat sheet menu guru selesai."};
}


// === BEL KHUSUS DEV: FCM HTTP v1, hanya sesi Wakakur GR-08 dapat mengirim. ===
// Aktifkan setelah konfigurasi Android dan scope firebase.messaging pada Apps Script teruji.
// Script Properties PORTAL_BEL_FCM_ENABLED harus "true". Tidak ada service-account key di kode.
var SPECIAL_BELL_PROJECT_ = "portal-guru-min4-dev";
var SPECIAL_BELL_DEVICE_PREFIX_ = "MIN4_BELL_DEVICE_";
var SPECIAL_BELL_EVENT_PREFIX_ = "MIN4_BELL_EVENT_";
function specialBellProps_(){return PropertiesService.getScriptProperties();}
function specialBellReady_(){return specialBellProps_().getProperty("PORTAL_BEL_FCM_ENABLED")==="true";}
// Delivery to other accounts is locked separately during DEV device testing.
function specialBellBroadcastReady_(){return specialBellReady_()&&specialBellProps_().getProperty("PORTAL_BEL_FCM_BROADCAST_ENABLED")==="true";}
function specialBellId_(v){return typeof v==="string"&&/^[a-f0-9]{32}$/.test(v);}
function specialBellProof_(v){return typeof v==="string"&&/^[a-f0-9]{64}$/.test(v);}
function specialBellJson_(v){try{return JSON.parse(v||"null");}catch(ignore){return null;}}
function specialBellAdmin_(session){return !!session&&session.account.ptkId==="GR-08"&&session.account.role==="wakakur"&&!session.account.mustChange;}
function specialBellDeviceList_(){
  var props=specialBellProps_().getProperties();
  return Object.keys(props).filter(function(k){return k.indexOf(SPECIAL_BELL_DEVICE_PREFIX_)===0;})
    .map(function(k){return specialBellJson_(props[k]);}).filter(Boolean);
}
function specialBellValidDevices_(){
  var now=Date.now(), accounts=authRows_(), live={};
  var ss=authSessionSheet_(), n=ss.getLastRow();
  if(n>1)ss.getRange(2,1,n-1,7).getValues().forEach(function(r){
    if(!r[5]&&new Date(r[4]).getTime()>now)live[String(r[0])]=String(r[1]);
  });
  return specialBellDeviceList_().filter(function(d){
    return d&&d.expiresAt>now&&live[d.sessionHash]===d.ptkId&&accounts.some(function(a){return a.active&&a.ptkId===d.ptkId&&a.role===d.role;});
  });
}
function specialBellRegister_(a,session,p){
  var deviceId=String(p.deviceId||""), proof=String(p.proof||""), fcm=String(p.fcmToken||"");
  if(!specialBellId_(deviceId)||!specialBellProof_(proof)||!/^[-_:A-Za-z0-9]{40,4096}$/.test(fcm))return {ok:false,error:"Data perangkat tidak valid."};
  var lock=LockService.getScriptLock();lock.waitLock(15000);
  try{
    var props=specialBellProps_(), key=SPECIAL_BELL_DEVICE_PREFIX_+deviceId, old=specialBellJson_(props.getProperty(key));
    // ID instalasi tidak dapat direbut menggunakan sesi akun lain.
    if(old&&old.proofHash!==authTokenHash_(proof))return {ok:false,error:"Identitas perangkat tidak cocok."};
    var now=Date.now();
    specialBellDeviceList_().forEach(function(d){
      if(d.deviceId!==deviceId&&(d.fcmToken===fcm&&d.proofHash===authTokenHash_(proof)||d.expiresAt<now-86400000*7))
        props.deleteProperty(SPECIAL_BELL_DEVICE_PREFIX_+d.deviceId);
    });
    if(!old&&specialBellDeviceList_().length>=120)return {ok:false,error:"Batas perangkat DEV tercapai."};
    props.setProperty(key,JSON.stringify({deviceId:deviceId,proofHash:authTokenHash_(proof),ptkId:a.ptkId,role:a.role,sessionHash:session.tokenHash,expiresAt:new Date(session.expiresAt).getTime(),fcmToken:fcm,registeredAt:now}));
    return {ok:true,enabled:specialBellReady_(),ptkId:a.ptkId,expiresAt:new Date(session.expiresAt).getTime()};
  }finally{lock.releaseLock();}
}
function handleSpecialBell_(action,session,p){
  var a=session.account, props=specialBellProps_();
  if(a.mustChange)return {ok:false,error:"Ganti kata sandi terlebih dahulu."};
  if(action==="auth_special_bell_register")return specialBellRegister_(a,session,p);
  if(action==="auth_special_bell_unregister"){
    var d=specialBellJson_(props.getProperty(SPECIAL_BELL_DEVICE_PREFIX_+String(p.deviceId||"")));
    if(d&&d.ptkId===a.ptkId&&d.proofHash===authTokenHash_(String(p.proof||"")))props.deleteProperty(SPECIAL_BELL_DEVICE_PREFIX_+d.deviceId);
    return {ok:true};
  }
  if(!specialBellAdmin_(session))return {ok:false,error:"Hanya Wakakur yang berwenang."};
  if(action==="auth_special_bell_status"){
    var ds=specialBellValidDevices_();return {ok:true,enabled:specialBellReady_(),broadcastEnabled:specialBellBroadcastReady_(),registered:ds.length,self:ds.filter(function(d){return d.ptkId===a.ptkId;}).length};
  }
  if(action==="auth_special_bell_history"){
    var all=props.getProperties(), rows=Object.keys(all).filter(function(k){return k.indexOf(SPECIAL_BELL_EVENT_PREFIX_)===0;})
      .map(function(k){return specialBellJson_(all[k]);}).filter(function(e){return e&&!e.hiddenAt;}).sort(function(x,y){return y.at-x.at;}).slice(0,20);
    return {ok:true,events:rows.map(function(e){return {id:e.id,at:e.at,title:e.title,message:e.message||"",tone:e.tone||"",audience:e.audience,status:e.status,total:e.total,accepted:e.accepted,received:Object.keys(e.received||{}).length,failed:e.failed};})};
  }
  if(action==="auth_special_bell_delete_history")return specialBellDeleteHistory_(p);
  if(action==="auth_special_bell_send")return specialBellSend_(session,p);
  return {ok:false,error:"Aksi tidak dikenal."};
}
function specialBellDeleteHistory_(p){
  var scope=String(p.scope||""), id=String(p.eventId||"");
  if(p.confirm!==true||["one","self","all"].indexOf(scope)===-1||(scope==="one"&&!specialBellId_(id)))return {ok:false,error:"Pilih riwayat dan konfirmasi penghapusan."};
  var props=specialBellProps_(),lock=LockService.getScriptLock();lock.waitLock(15000);
  var removed=0,skipped=0;
  try{
    var all=props.getProperties();
    Object.keys(all).filter(function(k){return k.indexOf(SPECIAL_BELL_EVENT_PREFIX_)===0;}).forEach(function(k){
      var e=specialBellJson_(all[k]);
      if(!e||e.hiddenAt||(scope==="one"&&k!==SPECIAL_BELL_EVENT_PREFIX_+id)||(scope==="self"&&e.audience!=="self"))return;
      if(e.status==="PROCESSING"){skipped++;return;}
      // Keep the idempotency and receipt metadata until normal event retention expires.
      e.hiddenAt=Date.now();delete e.title;delete e.message;delete e.tone;
      props.setProperty(k,JSON.stringify(e));removed++;
    });
  }finally{lock.releaseLock();}
  return {ok:true,removed:removed,skipped:skipped};
}
function specialBellSend_(session,p){
  if(!specialBellAdmin_(session))return {ok:false,error:"Akses ditolak."};
  if(!specialBellReady_())return {ok:false,error:"FCM belum diaktifkan oleh administrator server."};
  var key=String(p.eventId||""), title=String(p.title||"").trim(), message=String(p.message||"").trim(), audience=String(p.audience||""), tone=String(p.tone||"");
  if(!specialBellId_(key)||!title||title.length>80||!message||message.length>3000||
     ["self","all","guru","tendik"].indexOf(audience)===-1||["PULANG","RAPAT","PENTING","KHUSUS","UMUM"].indexOf(tone)===-1||p.confirm!==true)return {ok:false,error:"Periksa judul, narasi, tujuan, nada dan konfirmasi."};
  if(audience!=="self"&&!specialBellBroadcastReady_())return {ok:false,error:"Mode DEV: hanya tes ke akun Wakakur. Pengiriman ke guru dan tendik masih dikunci."};
  // Keep the full data JSON below FCM's 4096-byte limit, including UTF-8 text and metadata.
  var sizeJson=JSON.stringify({kind:"MIN4_SPECIAL_BELL",eventId:key,title:title,message:message,tone:tone,recipientPtk:"XXXXXXXXXXXXXXXXXXXXXXX",expiresAt:"0000000000000"});
  if(encodeURIComponent(sizeJson).replace(/%[0-9A-F]{2}/gi,"x").length>3800)return {ok:false,error:"Ukuran narasi melebihi batas Firebase. Kurangi emoji atau teks; pesan tidak dipotong."};
  var props=specialBellProps_(), lock=LockService.getScriptLock();lock.waitLock(15000);
  var event,targets,now=Date.now(),prop=SPECIAL_BELL_EVENT_PREFIX_+key;
  try{
    var prior=specialBellJson_(props.getProperty(prop)); 
    if(prior)return {ok:true,id:prior.id,status:prior.status,total:prior.total,accepted:prior.accepted,failed:prior.failed,duplicate:true};
    var last=Number(props.getProperty("MIN4_BELL_LAST_SEND")||0);
    if(now-last<30000)return {ok:false,error:"Tunggu 30 detik sebelum pengiriman berikutnya."};
    targets=specialBellValidDevices_().filter(function(d){
      return audience==="self"?d.ptkId===session.account.ptkId:audience==="guru"?["guru","wakakur","kepala"].indexOf(d.role)!==-1:audience==="tendik"?d.role==="tendik":true;
    });
    if(!targets.length)return {ok:false,error:"Belum ada perangkat aktif di tujuan ini. Buka APK dan login terlebih dahulu."};
    if(targets.length>120)return {ok:false,error:"Jumlah perangkat melebihi batas DEV."};
    event={id:key,at:now,title:title,message:message,tone:tone,audience:audience,status:"PROCESSING",total:targets.length,accepted:0,failed:0,received:{},targets:targets.map(function(d){return d.deviceId;})};
    props.setProperty(prop,JSON.stringify(event));props.setProperty("MIN4_BELL_LAST_SEND",String(now));
    var all=props.getProperties();
    Object.keys(all).filter(function(k){return k.indexOf(SPECIAL_BELL_EVENT_PREFIX_)===0&&k!==prop;}).sort(function(x,y){return (specialBellJson_(all[y])||{}).at-(specialBellJson_(all[x])||{}).at;}).slice(29).forEach(function(k){props.deleteProperty(k);});
  }finally{lock.releaseLock();}
  var accepted=0,failed=0,status="COMPLETE";
  try{
    var access=ScriptApp.getOAuthToken(), endpoint="https://fcm.googleapis.com/v1/projects/"+SPECIAL_BELL_PROJECT_+"/messages:send";
    var expiry=String(now+5*60000);
    var calls=targets.map(function(d){return {url:endpoint,method:"post",headers:{Authorization:"Bearer "+access},contentType:"application/json",muteHttpExceptions:true,payload:JSON.stringify({message:{token:d.fcmToken,android:{priority:"HIGH",ttl:"300s"},data:{kind:"MIN4_SPECIAL_BELL",eventId:key,title:title,message:message,tone:tone,recipientPtk:d.ptkId,expiresAt:expiry}}})};});
    var responses=UrlFetchApp.fetchAll(calls);
    responses.forEach(function(r){if(r.getResponseCode()>=200&&r.getResponseCode()<300)accepted++;else failed++;});
    if(!accepted)status="FAILED";else if(failed)status="PARTIAL";
  }catch(ignore){status="UNKNOWN";failed=targets.length;}
  lock=LockService.getScriptLock();lock.waitLock(15000);
  try{
    var latest=specialBellJson_(props.getProperty(prop))||event;
    latest.status=status;latest.accepted=accepted;latest.failed=failed;props.setProperty(prop,JSON.stringify(latest));
  }finally{lock.releaseLock();}
  return {ok:accepted>0,id:key,status:status,total:targets.length,accepted:accepted,failed:failed,error:accepted?undefined:"FCM belum menerima pengiriman. Periksa API/scope server dan jangan mengulang saat status UNKNOWN."};
}
function specialBellAck_(p){
  var id=String(p.eventId||""),device=String(p.deviceId||""),proof=String(p.proof||"");
  if(!specialBellId_(id)||!specialBellId_(device)||!specialBellProof_(proof))return {ok:false};
  var props=specialBellProps_(), lock=LockService.getScriptLock();lock.waitLock(10000);
  try{
    var d=specialBellJson_(props.getProperty(SPECIAL_BELL_DEVICE_PREFIX_+device)),key=SPECIAL_BELL_EVENT_PREFIX_+id,e=specialBellJson_(props.getProperty(key));
    if(!d||d.proofHash!==authTokenHash_(proof)||!e||Date.now()-e.at>10*60000||e.targets.indexOf(device)===-1)return {ok:false};
    e.received=e.received||{};e.received[device]=Date.now();props.setProperty(key,JSON.stringify(e));return {ok:true};
  }finally{lock.releaseLock();}
}

// BK GENAP 2026/2027: aggregate operational journal only. Never store student identifiers,
// case narratives, or records in the link-shared spreadsheet / full portal sync.
var BK_TYPES_ = ["Bimbingan pribadi","Bimbingan sosial","Bimbingan belajar","Konseling individual","Konsultasi","Administrasi BK"];
var BK_PREFIX_ = "MIN4_BK_GENAP_2027_GR10_";
function bkAccess_(account) {
  if (!account || account.mustChange) return "";
  if (account.ptkId === "GR-10" && account.role === "guru") return "write";
  if ((account.ptkId === "GR-08" && account.role === "wakakur") ||
      (account.ptkId === "KM-01" && account.role === "kepala")) return "read";
  return "";
}
function bkSemesterActive_(st) {
  var s=(st||{}).settings||{};
  return String(s.tahunPelajaran||'').replace(/\s/g,'').replace('-','/')==='2026/2027' && String(s.semester||'').trim().toLowerCase()==='genap';
}
function bkAssignment_(st) {
  var s=(st||{}).settings||{}, pt=(st.guruList||[]).find(function(x){return x&&x.id==="GR-10";});
  var year=String(s.tahunPelajaran||"").replace(/\s/g,"").replace("-","/");
  var from=String(s.kaldikGenapMulai||""),to=String(s.kaldikGenapSelesai||"");
  var valid=bkSemesterActive_(st)&&/^2027-\d{2}-\d{2}$/.test(from)&&/^2027-\d{2}-\d{2}$/.test(to)&&from<=to&&!!pt&&pt.waliKelas==="2C"&&
    (Array.isArray(pt.tugasTambahan)?pt.tugasTambahan:[]).some(function(x){return /bimbingan dan konseling.*senin/i.test(String(x));});
  var clash=(st.jadwalList||[]).some(function(j){return j&&j.pengampuId==="GR-10"&&j.hari==="Senin";});
  return {valid:valid&&!clash,from:from,to:to,clash:clash};
}
function bkDateAllowed_(date, st, assignment, today) {
  if(!assignment.valid||!/^2027-\d{2}-\d{2}$/.test(date)||date<assignment.from||date>assignment.to||date>today)return false;
  var d=new Date(date+"T00:00:00Z");
  if(!isFinite(d.getTime())||d.toISOString().slice(0,10)!==date||d.getUTCDay()!==1)return false;
  var s=st.settings||{};
  // Same published holiday exclusions already used by the Genap rotation.
  if(["2027-03-08","2027-03-15","2027-05-17"].indexOf(date)!==-1)return false;
  return ![[s.kaldikLiburMulai,s.kaldikLiburSelesai],[s.kaldikLiburGanjilMulai,s.kaldikLiburGanjilSelesai],
    [s.kaldikLiburGenapMulai,s.kaldikLiburGenapSelesai],[s.kaldikSatGenapMulai,s.kaldikSatGenapSelesai]]
    .some(function(r){return r[0]&&r[1]&&date>=r[0]&&date<=r[1];});
}
function bkInt_(v,min,max) {
  if(v===""||v===null||v===undefined)return null;
  var n=Number(v);return Number.isInteger(n)&&n>=min&&n<=max?n:null;
}
function handleBkJournal_(op,p) {
  var session=requirePortalSession_(p.token), access=bkAccess_(session&&session.account);
  if(!access)return {ok:false,error:"Akses BK ditolak. Gunakan akun yang berwenang."};
  if(op!=="ambilJurnalBK"&&op!=="simpanJurnalBK")return {ok:false,error:"Operasi BK tidak dikenal."};
  var st=readFullPortalState_()||{};
  if(!bkSemesterActive_(st))return {ok:false,error:"Layanan BK hanya tersedia pada Semester Genap TP 2026/2027."};
  var assignment=bkAssignment_(st);
  var today=Utilities.formatDate(new Date(),"Asia/Jakarta","yyyy-MM-dd");
  var props=PropertiesService.getScriptProperties();
  if(op==="simpanJurnalBK") {
    if(access!=="write")return {ok:false,error:"Hanya Ibu Ilmi dapat mencatat realisasi."};
    if(Object.keys(p).some(function(k){return ["token","date","type","sessions","minutes","followup"].indexOf(k)===-1;}))
      return {ok:false,error:"Jurnal BK tidak menerima data pribadi atau narasi kasus."};
    var date=String(p.date||""),type=String(p.type||""),kind=BK_TYPES_.indexOf(type),
      sessions=bkInt_(p.sessions,1,50),minutes=bkInt_(p.minutes,1,480),followup=bkInt_(p.followup,0,50);
    if(!bkDateAllowed_(date,st,assignment,today))return {ok:false,error:"Tanggal bukan Senin efektif Genap yang sudah berlangsung, atau tugas cloud belum sesuai."};
    if(kind<0||sessions===null||minutes===null||followup===null||followup>sessions)return {ok:false,error:"Periksa jenis, jumlah layanan, durasi dan tindak lanjut."};
    var key=BK_PREFIX_+date+"_"+kind,lock=LockService.getScriptLock();lock.waitLock(20000);
    try {
      // One aggregate row per date/type; resubmission updates rather than duplicates.
      props.setProperty(key,JSON.stringify({date:date,type:type,sessions:sessions,minutes:minutes,followup:followup}));
    }finally{lock.releaseLock();}
  }
  var all=props.getProperties(), rows=Object.keys(all).filter(function(k){return k.indexOf(BK_PREFIX_)===0;}).map(function(k){
    try{return JSON.parse(all[k]);}catch(ignore){return null;}
  }).filter(function(r){return r&&BK_TYPES_.indexOf(r.type)!==-1&&/^2027-\d{2}-\d{2}$/.test(r.date)&&
    bkInt_(r.sessions,1,50)!==null&&bkInt_(r.minutes,1,480)!==null&&bkInt_(r.followup,0,r.sessions)!==null;})
    .map(function(r){return {date:r.date,type:r.type,sessions:Number(r.sessions),minutes:Number(r.minutes),followup:Number(r.followup)};})
    .sort(function(a,b){return a.date.localeCompare(b.date)||a.type.localeCompare(b.type);});
  // Only counters and fixed categories; no student identifiers, class, or case notes.
  var totals={sessions:0,minutes:0,followup:0};rows.forEach(function(r){totals.sessions+=r.sessions;totals.minutes+=r.minutes;totals.followup+=r.followup;});
  var dates=[];
  if(assignment.valid)for(var d=new Date(assignment.from+"T00:00:00Z");isFinite(d.getTime())&&d.toISOString().slice(0,10)<=assignment.to;d.setUTCDate(d.getUTCDate()+1)){var iso=d.toISOString().slice(0,10);if(bkDateAllowed_(iso,st,assignment,today))dates.push(iso);}
  return {ok:true,version:"BK-1",access:access,assignment:assignment,today:today,dates:dates,rows:rows,totals:totals};
}
