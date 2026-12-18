/**
 * Google Apps Script Backend - DATA PARCEL & SERAH TERIMA PARCEL
 * Terhubung ke Spreadsheet:
 * https://docs.google.com/spreadsheets/d/18W0CdSGQM4DI40NzHPZH6Y6WzLznDb-cN7J5MJRG1dc/edit
 *
 * Cara Deploy:
 * 1. Buka Spreadsheet di atas -> menu Ekstensi -> Apps Script
 * 2. Hapus semua kode lama, tempel (paste) seluruh isi file Code.gs ini
 * 3. Klik Simpan (Ctrl+S / Cmd+S)
 * 4. Klik Terapkan (Deploy) -> Deployment baru (New deployment)
 * 5. Pilih jenis: Aplikasi Web (Web app)
 *    - Jalankan sebagai: Saya (Me)
 *    - Yang memiliki akses: Siapa saja (Anyone)
 * 6. Klik Terapkan -> Izinkan akses -> Salin URL Web App (.../exec)
 * 7. Tempel URL Web App tersebut ke menu SETTING di aplikasi Android Data Parcel.
 */

const SPREADSHEET_ID = '18W0CdSGQM4DI40NzHPZH6Y6WzLznDb-cN7J5MJRG1dc';

const SHEET_PARCEL = 'DATA_PARCEL';
const SHEET_ST = 'SERAH_TERIMA';
const SHEET_ST_DETAIL = 'SERAH_TERIMA_DETAIL';
const SHEET_SETTINGS = 'SETTINGS';

const DEFAULT_SETTINGS = {
  jenisData: ['Data Masuk (Inbound)', 'Paket Return / Hold'],
  ketAtas: ['Reguler', 'COD', 'Fragile', 'Salah Sortir', 'Alamat Kurang Lengkap', 'Lainnya'],
  ketBawah: ['Diterima Rider', 'Serah Terima Staging', 'Pending Kirim', 'Hold Cabang', 'Return ke Hub', 'Lainnya']
};

function getSpreadsheet() {
  return SpreadsheetApp.openById(SPREADSHEET_ID);
}

function ensureSheets() {
  const ss = getSpreadsheet();

  const configs = [
    {
      name: SHEET_PARCEL,
      headers: ['ID', 'Waktu Input', 'Jenis Data', 'No AWB', 'Keterangan', 'Keterangan Manual', 'Sumber']
    },
    {
      name: SHEET_ST,
      headers: ['No Form', 'Waktu Buat', 'Total Parcel', 'Daftar AWB & KET', 'PIC Staging', 'TTD PIC (Base64)', 'Rider', 'TTD Rider (Base64)', 'Items JSON']
    },
    {
      name: SHEET_ST_DETAIL,
      headers: ['No Form', 'Waktu Buat', 'No AWB', 'Keterangan', 'PIC Staging', 'Rider']
    },
    {
      name: SHEET_SETTINGS,
      headers: ['Key', 'Value JSON', 'Updated At']
    }
  ];

  configs.forEach(cfg => {
    let sh = ss.getSheetByName(cfg.name);
    if (!sh) {
      sh = ss.insertSheet(cfg.name);
    }
    if (sh.getLastRow() === 0) {
      sh.appendRow(cfg.headers);
      const headerRange = sh.getRange(1, 1, 1, cfg.headers.length);
      headerRange.setBackground('#CFE2F3');
      headerRange.setFontWeight('bold');
      headerRange.setBorder(true, true, true, true, true, true, '#9CA3AF', SpreadsheetApp.BorderStyle.SOLID);
      sh.setFrozenRows(1);
    }
  });

  // Inisialisasi default settings jika belum ada
  const setSheet = ss.getSheetByName(SHEET_SETTINGS);
  if (setSheet.getLastRow() <= 1) {
    const now = formatWib();
    setSheet.appendRow(['jenisData', JSON.stringify(DEFAULT_SETTINGS.jenisData), now]);
    setSheet.appendRow(['ketAtas', JSON.stringify(DEFAULT_SETTINGS.ketAtas), now]);
    setSheet.appendRow(['ketBawah', JSON.stringify(DEFAULT_SETTINGS.ketBawah), now]);
  }

  return ss;
}

function formatWib(dateObj) {
  const d = dateObj || new Date();
  return Utilities.formatDate(d, 'Asia/Jakarta', 'yyyy-MM-dd HH:mm:ss');
}

function jsonOut(obj) {
  return ContentService
    .createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}

function readSettings(ss) {
  const sh = ss.getSheetByName(SHEET_SETTINGS);
  const res = {
    jenisData: DEFAULT_SETTINGS.jenisData.slice(),
    ketAtas: DEFAULT_SETTINGS.ketAtas.slice(),
    ketBawah: DEFAULT_SETTINGS.ketBawah.slice()
  };
  if (!sh || sh.getLastRow() < 2) return res;
  const rows = sh.getRange(2, 1, sh.getLastRow() - 1, 2).getValues();
  rows.forEach(r => {
    const key = String(r[0] || '').trim();
    if (key && r[1]) {
      try {
        const parsed = JSON.parse(r[1]);
        if (Array.isArray(parsed) && parsed.length > 0) res[key] = parsed;
      } catch (e) {}
    }
  });
  return res;
}

function readParcels(ss, limit) {
  const sh = ss.getSheetByName(SHEET_PARCEL);
  if (!sh || sh.getLastRow() < 2) return [];
  const total = sh.getLastRow() - 1;
  const count = Math.min(total, limit || 300);
  const startRow = Math.max(2, sh.getLastRow() - count + 1);
  const rows = sh.getRange(startRow, 1, count, 7).getValues();
  return rows.reverse().map(r => ({
    id: String(r[0] || ''),
    timestamp: (r[1] instanceof Date) ? formatWib(r[1]) : String(r[1] || ''),
    jenisData: String(r[2] || ''),
    awb: String(r[3] || ''),
    ket: String(r[4] || ''),
    ketManual: String(r[5] || ''),
    source: String(r[6] || 'Spreadsheet')
  }));
}

function readSerahTerima(ss, limit) {
  const sh = ss.getSheetByName(SHEET_ST);
  if (!sh || sh.getLastRow() < 2) return [];
  const total = sh.getLastRow() - 1;
  const count = Math.min(total, limit || 100);
  const startRow = Math.max(2, sh.getLastRow() - count + 1);
  const rows = sh.getRange(startRow, 1, count, 9).getValues();
  return rows.reverse().map(r => {
    let items = [];
    try {
      items = r[8] ? JSON.parse(r[8]) : [];
    } catch (e) {
      items = [];
    }
    return {
      formNo: String(r[0] || ''),
      timestamp: (r[1] instanceof Date) ? formatWib(r[1]) : String(r[1] || ''),
      total: Number(r[2] || items.length || 0),
      summary: String(r[3] || ''),
      picName: String(r[4] || ''),
      picSig: String(r[5] || ''),
      riderName: String(r[6] || ''),
      riderSig: String(r[7] || ''),
      items: items
    };
  });
}

function doGet(e) {
  try {
    const action = (e && e.parameter && e.parameter.action) ? e.parameter.action : 'ping';
    const ss = ensureSheets();

    if (action === 'ping') {
      const pCount = Math.max(0, ss.getSheetByName(SHEET_PARCEL).getLastRow() - 1);
      const sCount = Math.max(0, ss.getSheetByName(SHEET_ST).getLastRow() - 1);
      return jsonOut({
        ok: true,
        spreadsheetName: ss.getName(),
        spreadsheetId: SPREADSHEET_ID,
        parcelCount: pCount,
        serahTerimaCount: sCount,
        serverTime: formatWib()
      });
    }

    if (action === 'getAll') {
      return jsonOut({
        ok: true,
        spreadsheetName: ss.getName(),
        settings: readSettings(ss),
        parcels: readParcels(ss, 300),
        serahTerima: readSerahTerima(ss, 80),
        serverTime: formatWib()
      });
    }

    return jsonOut({ ok: false, error: 'Action GET tidak dikenal: ' + action });
  } catch (err) {
    return jsonOut({ ok: false, error: String(err) });
  }
}

function doPost(e) {
  const lock = LockService.getScriptLock();
  try {
    lock.waitLock(15000);
    const raw = (e && e.postData && e.postData.contents) ? e.postData.contents : '{}';
    const payload = JSON.parse(raw);
    const action = payload.action || '';
    const ss = ensureSheets();
    const now = formatWib();

    if (action === 'saveParcel') {
      const items = Array.isArray(payload.items) ? payload.items : [];
      if (items.length === 0) return jsonOut({ ok: false, error: 'Tidak ada data AWB untuk disimpan.' });

      const sh = ss.getSheetByName(SHEET_PARCEL);
      const rows = items.map((it, idx) => [
        it.id || ('PRC-' + Date.now() + '-' + idx),
        "'" + (it.timestamp || now),
        it.jenisData || '',
        "'" + String(it.awb || ''),
        it.ket || '',
        it.ketManual || '',
        it.source || 'Android App'
      ]);
      const startRow = sh.getLastRow() + 1;
      const range = sh.getRange(startRow, 1, rows.length, 7);
      range.setValues(rows);
      range.setBorder(true, true, true, true, true, true, '#D1D5DB', SpreadsheetApp.BorderStyle.SOLID);

      return jsonOut({ ok: true, savedCount: rows.length, serverTime: now });
    }

    if (action === 'saveSerahTerima') {
      const rec = payload.record || {};
      const items = Array.isArray(rec.items) ? rec.items : [];
      const formNo = rec.formNo || ('ST-' + Utilities.formatDate(new Date(), 'Asia/Jakarta', 'yyyyMMdd-HHmmss'));
      const ts = rec.timestamp || now;

      const summaryText = items.map((it, i) => (i + 1) + '. ' + it.awb + ' (' + (it.ket || '-') + ')').join('\n');

      // Lindungi batas 50.000 karakter per sel Google Sheets
      const safePicSig = String(rec.picSig || '').length <= 45000 ? String(rec.picSig || '') : '';
      const safeRiderSig = String(rec.riderSig || '').length <= 45000 ? String(rec.riderSig || '') : '';
      const safeItemsJson = JSON.stringify(items);

      const sh = ss.getSheetByName(SHEET_ST);
      const stRow = [
        formNo,
        "'" + ts,
        items.length,
        summaryText,
        rec.picName || '',
        safePicSig,
        rec.riderName || '',
        safeRiderSig,
        safeItemsJson.length <= 45000 ? safeItemsJson : '[]'
      ];
      sh.appendRow(stRow);
      sh.getRange(sh.getLastRow(), 1, 1, stRow.length)
        .setBorder(true, true, true, true, true, true, '#D1D5DB', SpreadsheetApp.BorderStyle.SOLID);

      if (items.length > 0) {
        const shDet = ss.getSheetByName(SHEET_ST_DETAIL);
        const detRows = items.map(it => [
          formNo,
          "'" + ts,
          "'" + String(it.awb || ''),
          it.ket || '',
          rec.picName || '',
          rec.riderName || ''
        ]);
        const dStart = shDet.getLastRow() + 1;
        const dRange = shDet.getRange(dStart, 1, detRows.length, 6);
        dRange.setValues(detRows);
        dRange.setBorder(true, true, true, true, true, true, '#D1D5DB', SpreadsheetApp.BorderStyle.SOLID);
      }

      return jsonOut({ ok: true, formNo: formNo, savedItems: items.length, serverTime: now });
    }

    if (action === 'saveSettings') {
      const sh = ss.getSheetByName(SHEET_SETTINGS);
      const data = payload.settings || {};
      const keys = ['jenisData', 'ketAtas', 'ketBawah'];
      if (sh.getLastRow() > 1) {
        sh.getRange(2, 1, sh.getLastRow() - 1, 3).clearContent();
      }
      const rows = keys.map(k => [
        k,
        JSON.stringify(Array.isArray(data[k]) ? data[k] : DEFAULT_SETTINGS[k]),
        now
      ]);
      sh.getRange(2, 1, rows.length, 3).setValues(rows);
      return jsonOut({ ok: true, serverTime: now });
    }

    return jsonOut({ ok: false, error: 'Action POST tidak dikenal: ' + action });
  } catch (err) {
    return jsonOut({ ok: false, error: String(err) });
  } finally {
    try { lock.releaseLock(); } catch (e) {}
  }
}
