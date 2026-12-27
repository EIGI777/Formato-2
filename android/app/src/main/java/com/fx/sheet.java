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

    private static final ExecutorService EX = Executors.newCachedThreadPool(); //Hace una lista de peticion Get y Post sin congelar la app.

    private static final Handler MH = new Handler(Looper.getMainLooper()); //Supervisa y registra cada pasó exitoso y fallido

    private final String sUrl; //Traduce mensaje en idioma Appscript

    private final String token; //Aplica la seguridad mediante Token

    public interface Callback<T> {
        void onSuccess(T r);
        void onError(String e);
    }

    public sheet(String sUrl, String token) {
        this.sUrl = sUrl;
        this.token = token;
    }

    /**
     * 1. Buscar (hoja): Verifica si existe una hoja. Devuelve true si existe, false si no.
     */
    public void buscarHoja(String l, String nh, Callback<Boolean> cb) {
        ejecutarAsync(() -> {
            JSONObject j = new JSONObject(peticionGet(sUrl + query("sheet_exists", l, nh, null, null)));
            validarOk(j);
            return j.optBoolean("exists", false);
        }, cb);
    }

    /**
     * 2. Crear: Crea una hoja solo si buscarHoja resulta en false.
     */
    public void crearHoja(String l, String nh, Callback<Boolean> cb) {
        buscarHoja(l, nh, new Callback<Boolean>() {
            @Override
            public void onSuccess(Boolean ex) {
                if (Boolean.TRUE.equals(ex)) {
                    cb.onSuccess(true);
                    return;
                }
                ejecutarAsync(() -> {
                    JSONObject b = payloadBase("create_sheet", l, nh);
                    JSONObject j = new JSONObject(peticionPost(sUrl, b.toString()));
                    validarOk(j);
                    return true;
                }, cb);
            }

            @Override
            public void onError(String e) {
                cb.onError(e);
            }
        });
    }

    /**
     * 3. Leer: Lee una celda. Si la hoja no existe, la crea.
     */
    public void leer(String l, String nh, String c, String f, Callback<String> cb) {
        asegurarHojaYEjecutar(l, nh, cb, () -> {
            JSONObject j = new JSONObject(peticionGet(sUrl + query("read", l, nh, c, f)));
            validarOk(j);
            return j.optString("value", "");
        });
    }

    /**
     * 4. LeerSheet: Devuelve una matriz [filas][columnas] con todos los datos ocupados.
     */
    public void leerSheet(String l, String nh, Callback<String[][]> cb) {
        asegurarHojaYEjecutar(l, nh, cb, () -> {
            JSONObject j = new JSONObject(peticionGet(sUrl + query("read_sheet", l, nh, null, null)));
            validarOk(j);
            return jsonToMatrix(j.optJSONArray("data"));
        });
    }

    /**
     * 5. Escribir: Escribe o sobrescribe una celda. Si la hoja no existe, la crea.
     */
    public void escribir(String l, String nh, String c, String f, String v, Callback<String> cb) {
        asegurarHojaYEjecutar(l, nh, cb, () -> {
            JSONObject b = payloadBase("write", l, nh);
            b.put("col", c.trim().toUpperCase());
            b.put("row", Integer.parseInt(f.trim()));
            b.put("value", v == null ? "" : v);
            JSONObject j = new JSONObject(peticionPost(sUrl, b.toString()));
            validarOk(j);
            return j.optString("value", v);
        });
    }

    /**
     * 6. EscribirSheet: Escribe una matriz [filas][columnas]. Si la hoja no existe, la crea.
     */
    public void escribirSheet(String l, String nh, String[][] d, Callback<Boolean> cb) {
        asegurarHojaYEjecutar(l, nh, cb, () -> {
            JSONObject b = payloadBase("write_sheet", l, nh);
            b.put("data", matrixToJson(d));
            JSONObject j = new JSONObject(peticionPost(sUrl, b.toString()));
            validarOk(j);
            return true;
        });
    }

    /**
     * 7. Len: Retorna los nombres de todas las hojas en un arreglo.
     */
    public void len(String l, Callback<String[]> cb) {
        ejecutarAsync(() -> {
            JSONObject j = new JSONObject(peticionGet(sUrl + query("list_sheets", l, null, null, null)));
            validarOk(j);
            JSONArray a = j.optJSONArray("sheets");
            if (a == null) return new String[0];
            String[] ns = new String[a.length()];
            for (int i = 0; i < a.length(); i++) ns[i] = a.optString(i, "");
            return ns;
        }, cb);
    }

    /**
     * 8. Buscar (celdas): Busca en toda la hoja o en una columna/fila específica.
     * Devuelve String[][] donde [i][0] es direccion (ej. "B96") y [i][1] es el contenido.
     */
    public void buscar(String l, String nh, String tx, String fc, Callback<String[][]> cb) {
        ejecutarAsync(() -> {
            String fl = fc == null ? "" : fc.trim().toUpperCase();
            String u = sUrl + query("find", l, nh, null, null)
                    + "&query=" + enc(tx)
                    + "&filter=" + enc(fl);
            JSONObject j = new JSONObject(peticionGet(u));
            validarOk(j);
            return jsonToMatrix(j.optJSONArray("matches"));
        }, cb);
    }

    private interface Tarea<T> {
        T run() throws Exception;
    }

    private <T> void asegurarHojaYEjecutar(String l, String nh, Callback<T> cb, Tarea<T> t) {
        crearHoja(l, nh, new Callback<Boolean>() {
            @Override
            public void onSuccess(Boolean ok) { ejecutarAsync(t, cb); }
            @Override
            public void onError(String e) { cb.onError(e); }
        });
    }

    private <T> void ejecutarAsync(Tarea<T> t, Callback<T> cb) {
        EX.execute(() -> {
            try {
                T r = t.run();
                MH.post(() -> cb.onSuccess(r));
            } catch (Exception e) {
                String m = e.getMessage() != null ? e.getMessage() : e.toString();
                MH.post(() -> cb.onError(m));
            }
        });
    }

    private JSONObject payloadBase(String ac, String l, String h) throws Exception {
        JSONObject b = new JSONObject();
        b.put("action", ac);
        b.put("token", token);
        b.put("id", l);
        b.put("sheet", h);
        return b;
    }

    private String query(String ac, String l, String h, String c, String f) {
        StringBuilder sb = new StringBuilder("?action=").append(enc(ac))
                .append("&token=").append(enc(token))
                .append("&id=").append(enc(l));
        if (h != null) sb.append("&sheet=").append(enc(h));
        if (c != null) sb.append("&col=").append(enc(c.toUpperCase()));
        if (f != null) sb.append("&row=").append(enc(f));
        return sb.toString();
    }

    private void validarOk(JSONObject j) throws Exception {
        if (!j.optBoolean("ok", false)) {
            throw new Exception(j.optString("error", "Error en Apps Script"));
        }
    }

    private JSONArray matrixToJson(String[][] d) throws Exception {
        JSONArray rs = new JSONArray();
        if (d == null) return rs;
        for (String[] fl : d) {
            JSONArray r = new JSONArray();
            if (fl != null) for (String cl : fl) r.put(cl == null ? "" : cl);
            rs.put(r);
        }
        return rs;
    }

    private String[][] jsonToMatrix(JSONArray rs) {
        if (rs == null || rs.length() == 0) return new String[0][0];
        String[][] m = new String[rs.length()][];
        for (int i = 0; i < rs.length(); i++) {
            JSONArray r = rs.optJSONArray(i);
            if (r == null) { m[i] = new String[0]; continue; }
            m[i] = new String[r.length()];
            for (int j = 0; j < r.length(); j++) m[i][j] = r.optString(j, "");
        }
        return m;
    }

    private String enc(String s) {
        try { return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8.name()); }
        catch (Exception e) { return ""; }
    }

    private String peticionGet(String u) throws Exception {
        HttpURLConnection cn = (HttpURLConnection) new URL(u).openConnection();
        cn.setRequestMethod("GET");
        cn.setInstanceFollowRedirects(true);
        cn.setConnectTimeout(15000);
        cn.setReadTimeout(15000);
        return leerRespuesta(cn);
    }

    private String peticionPost(String u, String jb) throws Exception {
        HttpURLConnection cn = (HttpURLConnection) new URL(u).openConnection();
        cn.setRequestMethod("POST");
        cn.setInstanceFollowRedirects(true);
        cn.setConnectTimeout(15000);
        cn.setReadTimeout(15000);
        cn.setDoOutput(true);
        cn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        try (OutputStream os = cn.getOutputStream()) {
            os.write(jb.getBytes(StandardCharsets.UTF_8));
        }
        return leerRespuesta(cn);
    }

    private String leerRespuesta(HttpURLConnection cn) throws Exception {
        InputStream st = cn.getResponseCode() >= 400 ? cn.getErrorStream() : cn.getInputStream();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(st, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String ln;
            while ((ln = br.readLine()) != null) sb.append(ln);
            return sb.toString();
        } finally {
            cn.disconnect();
        }
    }
}
