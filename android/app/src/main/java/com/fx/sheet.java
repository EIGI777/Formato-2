package com.fx;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Cliente reutilizable para Google Sheets via Google Apps Script (cargado desde GitHub).
 */
public class sheet {

    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    private final String scriptUrl;
    private final String token;

    public interface Callback<T> {
        void onSuccess(T result);
        void onError(String error);
    }

    public sheet(String scriptUrl, String token) {
        this.scriptUrl = scriptUrl;
        this.token = token;
    }

    /**
     * 1. Buscar (hoja): Verifica si existe una hoja. Devuelve true si existe, false si no.
     */
    public void buscarHoja(String link, String nombreHoja, Callback<Boolean> cb) {
        ejecutarAsync(() -> {
            JSONObject json = new JSONObject(peticionGet(scriptUrl + query("sheet_exists", link, nombreHoja, null, null)));
            validarOk(json);
            return json.optBoolean("exists", false);
        }, cb);
    }

    /**
     * 2. Crear: Crea una hoja solo si buscarHoja resulta en false.
     */
    public void crearHoja(String link, String nombreHoja, Callback<Boolean> cb) {
        buscarHoja(link, nombreHoja, new Callback<Boolean>() {
            @Override
            public void onSuccess(Boolean existe) {
                if (Boolean.TRUE.equals(existe)) {
                    cb.onSuccess(true);
                    return;
                }
                ejecutarAsync(() -> {
                    JSONObject body = payloadBase("create_sheet", link, nombreHoja);
                    JSONObject json = new JSONObject(peticionPost(scriptUrl, body.toString()));
                    validarOk(json);
                    return true;
                }, cb);
            }

            @Override
            public void onError(String error) {
                cb.onError(error);
            }
        });
    }

    /**
     * 3. Leer: Lee una celda. Si la hoja no existe, la crea.
     */
    public void leer(String link, String nombreHoja, String columna, String fila, Callback<String> cb) {
        asegurarHojaYEjecutar(link, nombreHoja, cb, () -> {
            JSONObject json = new JSONObject(peticionGet(scriptUrl + query("read", link, nombreHoja, columna, fila)));
            validarOk(json);
            return json.optString("value", "");
        });
    }

    /**
     * 4. LeerSheet: Devuelve una matriz [filas][columnas] con todos los datos ocupados.
     */
    public void leerSheet(String link, String nombreHoja, Callback<String[][]> cb) {
        asegurarHojaYEjecutar(link, nombreHoja, cb, () -> {
            JSONObject json = new JSONObject(peticionGet(scriptUrl + query("read_sheet", link, nombreHoja, null, null)));
            validarOk(json);
            return jsonToMatrix(json.optJSONArray("data"));
        });
    }

    /**
     * 5. Escribir: Escribe o sobrescribe una celda. Si la hoja no existe, la crea.
     */
    public void escribir(String link, String nombreHoja, String columna, String fila, String valor, Callback<String> cb) {
        asegurarHojaYEjecutar(link, nombreHoja, cb, () -> {
            JSONObject body = payloadBase("write", link, nombreHoja);
            body.put("col", columna.trim().toUpperCase());
            body.put("row", Integer.parseInt(fila.trim()));
            body.put("value", valor == null ? "" : valor);
            JSONObject json = new JSONObject(peticionPost(scriptUrl, body.toString()));
            validarOk(json);
            return json.optString("value", valor);
        });
    }

    /**
     * 6. EscribirSheet: Escribe una matriz [filas][columnas]. Si la hoja no existe, la crea.
     */
    public void escribirSheet(String link, String nombreHoja, String[][] datos, Callback<Boolean> cb) {
        asegurarHojaYEjecutar(link, nombreHoja, cb, () -> {
            JSONObject body = payloadBase("write_sheet", link, nombreHoja);
            body.put("data", matrixToJson(datos));
            JSONObject json = new JSONObject(peticionPost(scriptUrl, body.toString()));
            validarOk(json);
            return true;
        });
    }

    /**
     * 7. Len: Retorna los nombres de todas las hojas en un arreglo.
     */
    public void len(String link, Callback<String[]> cb) {
        ejecutarAsync(() -> {
            JSONObject json = new JSONObject(peticionGet(scriptUrl + query("list_sheets", link, null, null, null)));
            validarOk(json);
            JSONArray arr = json.optJSONArray("sheets");
            if (arr == null) return new String[0];
            String[] names = new String[arr.length()];
            for (int i = 0; i < arr.length(); i++) names[i] = arr.optString(i, "");
            return names;
        }, cb);
    }

    /**
     * 8. Buscar (celdas): Busca en toda la hoja o en una columna/fila específica.
     * Devuelve String[][] donde [i][0] es direccion (ej. "B96") y [i][1] es el contenido.
     */
    public void buscar(String link, String nombreHoja, String textoBuscar, String filtroColumnaOFila, Callback<String[][]> cb) {
        ejecutarAsync(() -> {
            String filtro = filtroColumnaOFila == null ? "" : filtroColumnaOFila.trim().toUpperCase();
            String url = scriptUrl + query("find", link, nombreHoja, null, null)
                    + "&query=" + enc(textoBuscar)
                    + "&filter=" + enc(filtro);
            JSONObject json = new JSONObject(peticionGet(url));
            validarOk(json);
            return jsonToMatrix(json.optJSONArray("matches"));
        }, cb);
    }

    private interface Tarea<T> {
        T run() throws Exception;
    }

    private <T> void asegurarHojaYEjecutar(String link, String nombreHoja, Callback<T> cb, Tarea<T> tarea) {
        crearHoja(link, nombreHoja, new Callback<Boolean>() {
            @Override
            public void onSuccess(Boolean ok) { ejecutarAsync(tarea, cb); }
            @Override
            public void onError(String error) { cb.onError(error); }
        });
    }

    private <T> void ejecutarAsync(Tarea<T> tarea, Callback<T> cb) {
        EXECUTOR.execute(() -> {
            try {
                T res = tarea.run();
                MAIN_HANDLER.post(() -> cb.onSuccess(res));
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : e.toString();
                MAIN_HANDLER.post(() -> cb.onError(msg));
            }
        });
    }

    private JSONObject payloadBase(String action, String link, String hoja) throws Exception {
        JSONObject body = new JSONObject();
        body.put("action", action);
        body.put("token", token);
        body.put("id", link);
        body.put("sheet", hoja);
        return body;
    }

    private String query(String action, String link, String hoja, String col, String row) {
        StringBuilder sb = new StringBuilder("?action=").append(enc(action))
                .append("&token=").append(enc(token))
                .append("&id=").append(enc(link));
        if (hoja != null) sb.append("&sheet=").append(enc(hoja));
        if (col != null) sb.append("&col=").append(enc(col.toUpperCase()));
        if (row != null) sb.append("&row=").append(enc(row));
        return sb.toString();
    }

    private void validarOk(JSONObject json) throws Exception {
        if (!json.optBoolean("ok", false)) {
            throw new Exception(json.optString("error", "Error en Apps Script"));
        }
    }

    private JSONArray matrixToJson(String[][] datos) throws Exception {
        JSONArray rows = new JSONArray();
        if (datos == null) return rows;
        for (String[] fila : datos) {
            JSONArray r = new JSONArray();
            if (fila != null) for (String celda : fila) r.put(celda == null ? "" : celda);
            rows.put(r);
        }
        return rows;
    }

    private String[][] jsonToMatrix(JSONArray rows) {
        if (rows == null || rows.length() == 0) return new String[0][0];
        String[][] matrix = new String[rows.length()][];
        for (int i = 0; i < rows.length(); i++) {
            JSONArray r = rows.optJSONArray(i);
            if (r == null) { matrix[i] = new String[0]; continue; }
            matrix[i] = new String[r.length()];
            for (int j = 0; j < r.length(); j++) matrix[i][j] = r.optString(j, "");
        }
        return matrix;
    }

    private String enc(String s) {
        try { return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8.name()); }
        catch (Exception e) { return ""; }
    }

    private String peticionGet(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("GET");
        conn.setInstanceFollowRedirects(true);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(15000);
        return leerRespuesta(conn);
    }

    private String peticionPost(String urlStr, String jsonBody) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("POST");
        conn.setInstanceFollowRedirects(true);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(15000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        try (OutputStream os = conn.getOutputStream()) {
            os.write(jsonBody.getBytes(StandardCharsets.UTF_8));
        }
        return leerRespuesta(conn);
    }

    private String leerRespuesta(HttpURLConnection conn) throws Exception {
        InputStream stream = conn.getResponseCode() >= 400 ? conn.getErrorStream() : conn.getInputStream();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            return sb.toString();
        } finally {
            conn.disconnect();
        }
    }
}
