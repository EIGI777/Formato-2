const SECRET_TOKEN = "PIWGil100%";

function REMOTE_HANDLER(method, e, payload) {
  const params = Object.assign({}, (e && e.parameter) || {}, payload || {});
  const action = params.action || (method === "GET" ? "read" : "write");

  try {
    if (params.token !== SECRET_TOKEN) {
      return jsonOut({ ok: false, error: "Token inválido." });
    }

    if (action === "ping") {
      return jsonOut({ ok: true, source: "github", time: new Date().toISOString() });
    }

    const spreadsheetId = extractSpreadsheetId(params.id || "");
    if (!spreadsheetId) {
      return jsonOut({ ok: false, error: "URL o ID de Google Sheet inválido." });
    }

    const ss = SpreadsheetApp.openById(spreadsheetId);
    const sheetName = String(params.sheet || "").trim();

    if (action === "list_sheets") {
      return jsonOut({ ok: true, sheets: ss.getSheets().map(s => s.getName()) });
    }

    if (!sheetName) {
      return jsonOut({ ok: false, error: "El nombre de la hoja está vacío." });
    }

    if (action === "sheet_exists") {
      return jsonOut({ ok: true, exists: Boolean(ss.getSheetByName(sheetName)) });
    }

    if (action === "create_sheet") {
      return withLock(() => {
        if (!ss.getSheetByName(sheetName)) ss.insertSheet(sheetName);
        return jsonOut({ ok: true });
      });
    }

    if (action === "read") {
      const sh = ss.getSheetByName(sheetName);
      if (!sh) return jsonOut({ ok: true, exists: false, value: "" });
      const cell = normalizeCell(params.col, params.row);
      return jsonOut({ ok: true, exists: true, value: sh.getRange(cell).getDisplayValue() });
    }

    if (action === "read_sheet") {
      const sh = ss.getSheetByName(sheetName);
      return jsonOut({ ok: true, data: sh ? sh.getDataRange().getDisplayValues() : [] });
    }

    if (action === "write") {
      return withLock(() => {
        const sh = ss.getSheetByName(sheetName) || ss.insertSheet(sheetName);
        const cell = normalizeCell(params.col, params.row);
        const val = params.value === undefined || params.value === null ? "" : String(params.value);
        sh.getRange(cell).setValue(val);
        return jsonOut({ ok: true, value: val });
      });
    }

    if (action === "write_sheet") {
      return withLock(() => {
        const sh = ss.getSheetByName(sheetName) || ss.insertSheet(sheetName);
        const data = Array.isArray(params.data) ? params.data : [];
        if (data.length > 0) {
          const cols = Math.max.apply(null, data.map(r => (Array.isArray(r) ? r.length : 0)));
          const norm = data.map(r => Array.from({ length: cols }, (_, i) => (r && r[i] != null ? String(r[i]) : "")));
          sh.getRange(1, 1, norm.length, cols).setValues(norm);
        }
        return jsonOut({ ok: true });
      });
    }

    if (action === "find") {
      const sh = ss.getSheetByName(sheetName);
      if (!sh) return jsonOut({ ok: true, matches: [] });
      const q = String(params.query || "").toLowerCase();
      const filter = String(params.filter || "").trim().toUpperCase();
      const values = sh.getDataRange().getDisplayValues();
      const matches = [];
      for (let r = 0; r < values.length; r++) {
        for (let c = 0; c < values[r].length; c++) {
          const cellVal = String(values[r][c]);
          const colLetter = columnToLetter(c + 1);
          const addr = colLetter + (r + 1);
          const okFilter = !filter || colLetter === filter || String(r + 1) === filter;
          if (okFilter && cellVal.toLowerCase().includes(q)) {
            matches.push([addr, cellVal]);
          }
        }
      }
      return jsonOut({ ok: true, matches: matches });
    }

    return jsonOut({ ok: false, error: "Acción no soportada: " + action });
  } catch (err) {
    return jsonOut({ ok: false, error: err.message || String(err) });
  }
}

function withLock(fn) {
  const lock = LockService.getScriptLock();
  lock.waitLock(10000);
  try {
    return fn();
  } finally {
    lock.releaseLock();
  }
}

function normalizeCell(col, row) {
  const c = String(col || "").trim().toUpperCase();
  const r = parseInt(row, 10);
  if (!/^[A-Z]+$/.test(c) || isNaN(r) || r < 1) {
    throw new Error("Columna o fila inválida.");
  }
  return c + r;
}

function columnToLetter(col) {
  let temp = "", letter = "";
  while (col > 0) {
    temp = (col - 1) % 26;
    letter = String.fromCharCode(temp + 65) + letter;
    col = (col - temp - 1) / 26;
  }
  return letter;
}

function extractSpreadsheetId(input) {
  const s = String(input).trim();
  const m = s.match(/\/d\/([a-zA-Z0-9-_]+)/);
  if (m && m[1]) return m[1];
  if (/^[a-zA-Z0-9-_]{20,}$/.test(s)) return s;
  return "";
}

function jsonOut(obj) {
  return ContentService
    .createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}
