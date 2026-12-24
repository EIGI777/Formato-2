package com.appmedica.core;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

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

public class MainActivity extends Activity {

    private static final String SCRIPT_URL = "https://script.google.com/macros/s/AKfycbwMcNEkBuEUNX5TwNH_V4utYeBRvGrqxYdIlSs9s1DhZrKGCAmCKtIbpw5WFftKXEw-/exec";
    private static final String SCRIPT_TOKEN = "PIWGil100%";

    private EditText etSheetUrl, etSheetName, etCol, etRow;
    private Button btnRead, btnWrite;
    private TextView tvResult;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        etSheetUrl = findViewById(R.id.etSheetUrl);
        etSheetName = findViewById(R.id.etSheetName);
        etCol = findViewById(R.id.etCol);
        etRow = findViewById(R.id.etRow);
        btnRead = findViewById(R.id.btnRead);
        btnWrite = findViewById(R.id.btnWrite);
        tvResult = findViewById(R.id.tvResult);

        btnRead.setOnClickListener(v -> leerCelda());
        btnWrite.setOnClickListener(v -> abrirDialogoEscritura(tvResult.getText().toString().equals("Sin datos aún") ? "" : tvResult.getText().toString()));
    }

    private void leerCelda() {
        String id = etSheetUrl.getText().toString().trim();
        String sheet = etSheetName.getText().toString().trim();
        String col = etCol.getText().toString().trim().toUpperCase();
        String row = etRow.getText().toString().trim();

        if (id.isEmpty() || sheet.isEmpty() || col.isEmpty() || row.isEmpty()) {
            toast("Completa URL/ID, hoja, columna y fila.");
            return;
        }

        setLoading(true);
        executor.execute(() -> {
            try {
                String query = "?action=read"
                        + "&token=" + URLEncoder.encode(SCRIPT_TOKEN, "UTF-8")
                        + "&id=" + URLEncoder.encode(id, "UTF-8")
                        + "&sheet=" + URLEncoder.encode(sheet, "UTF-8")
                        + "&col=" + URLEncoder.encode(col, "UTF-8")
                        + "&row=" + URLEncoder.encode(row, "UTF-8");

                String responseStr = httpGet(SCRIPT_URL + query);
                JSONObject json = new JSONObject(responseStr);

                runOnUiThread(() -> {
                    setLoading(false);
                    if (!json.optBoolean("ok", false)) {
                        toast("Error: " + json.optString("error", "desconocido"));
                        return;
                    }
                    boolean exists = json.optBoolean("exists", false);
                    String value = json.optString("value", "");
                    tvResult.setText(exists ? value : "(La hoja aún no existe)");
                    abrirDialogoEscritura(value);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    setLoading(false);
                    toast("Error de red: " + e.getMessage());
                });
            }
        });
    }

    private void abrirDialogoEscritura(String valorActual) {
        EditText input = new EditText(this);
        input.setText(valorActual);
        input.setHint("Nuevo contenido para la celda");

        new AlertDialog.Builder(this)
                .setTitle("Celda " + etCol.getText().toString().trim().toUpperCase() + etRow.getText().toString().trim())
                .setMessage("Edita el texto y presiona Escribir (si la hoja no existe, se creará).")
                .setView(input)
                .setNegativeButton("Cerrar", null)
                .setPositiveButton("Escribir", (dialog, which) -> escribirCelda(input.getText().toString()))
                .show();
    }

    private void escribirCelda(String nuevoValor) {
        String id = etSheetUrl.getText().toString().trim();
        String sheet = etSheetName.getText().toString().trim();
        String col = etCol.getText().toString().trim().toUpperCase();
        String row = etRow.getText().toString().trim();

        if (id.isEmpty() || sheet.isEmpty() || col.isEmpty() || row.isEmpty()) {
            toast("Completa URL/ID, hoja, columna y fila.");
            return;
        }

        setLoading(true);
        executor.execute(() -> {
            try {
                JSONObject body = new JSONObject();
                body.put("action", "write");
                body.put("token", SCRIPT_TOKEN);
                body.put("id", id);
                body.put("sheet", sheet);
                body.put("col", col);
                body.put("row", Integer.parseInt(row));
                body.put("value", nuevoValor);

                String responseStr = httpPostJson(SCRIPT_URL, body.toString());
                JSONObject json = new JSONObject(responseStr);

                runOnUiThread(() -> {
                    setLoading(false);
                    if (!json.optBoolean("ok", false)) {
                        toast("Error: " + json.optString("error", "desconocido"));
                        return;
                    }
                    String saved = json.optString("value", nuevoValor);
                    boolean created = json.optBoolean("createdSheet", false);
                    tvResult.setText(saved);
                    toast(created ? "Hoja creada y texto guardado." : "Texto guardado.");
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    setLoading(false);
                    toast("Error al escribir: " + e.getMessage());
                });
            }
        });
    }

    private String httpGet(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("GET");
        conn.setInstanceFollowRedirects(true);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(15000);
        return readStream(conn);
    }

    private String httpPostJson(String urlStr, String jsonBody) throws Exception {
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
        return readStream(conn);
    }

    private String readStream(HttpURLConnection conn) throws Exception {
        InputStream stream = conn.getResponseCode() >= 400 ? conn.getErrorStream() : conn.getInputStream();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line);
            }
            return sb.toString();
        } finally {
            conn.disconnect();
        }
    }

    private void setLoading(boolean loading) {
        btnRead.setEnabled(!loading);
        btnWrite.setEnabled(!loading);
        btnRead.setText(loading ? "Cargando..." : "Leer");
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdown();
    }
}
