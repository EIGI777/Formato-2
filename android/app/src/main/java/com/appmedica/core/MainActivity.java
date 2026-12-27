package com.appmedica.core;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import com.fx.sheet;

public class MainActivity extends Activity {

    private static final String SCRIPT_URL = "https://script.google.com/macros/s/AKfycby3as0xm04bSK_29xq0kN-U92RLXVpolKFVMCPIKgGwBXauexNWKYON6ocXfRdbOtN5/exec";
    private static final String SCRIPT_TOKEN = "PIWGil100%";

    private EditText etSheetUrl, etSheetName, etCol, etRow;
    private Button btnRead, btnWrite;
    private TextView tvResult;
    private sheet apiSheet;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        apiSheet = new sheet(SCRIPT_URL, SCRIPT_TOKEN);

        etSheetUrl = findViewById(R.id.etSheetUrl);
        etSheetName = findViewById(R.id.etSheetName);
        etCol = findViewById(R.id.etCol);
        etRow = findViewById(R.id.etRow);
        btnRead = findViewById(R.id.btnRead);
        btnWrite = findViewById(R.id.btnWrite);
        tvResult = findViewById(R.id.tvResult);

        btnRead.setOnClickListener(v -> leerCelda());
        btnWrite.setOnClickListener(v -> abrirDialogoEscritura(
                "Sin datos aún".equals(tvResult.getText().toString()) ? "" : tvResult.getText().toString()
        ));
    }

    private void leerCelda() {
        if (!camposValidos()) return;
        setLoading(true);
        apiSheet.leer(url(), hoja(), col(), fila(), new sheet.Callback<String>() {
            @Override
            public void onSuccess(String valor) {
                setLoading(false);
                tvResult.setText(valor);
                abrirDialogoEscritura(valor);
            }

            @Override
            public void onError(String error) {
                setLoading(false);
                toast("Error al leer: " + error);
            }
        });
    }

    private void abrirDialogoEscritura(String valorActual) {
        EditText input = new EditText(this);
        input.setText(valorActual);
        new AlertDialog.Builder(this)
                .setTitle("Celda " + col() + fila())
                .setView(input)
                .setNegativeButton("Cerrar", null)
                .setPositiveButton("Escribir", (d, w) -> escribirCelda(input.getText().toString()))
                .show();
    }

    private void escribirCelda(String nuevoValor) {
        if (!camposValidos()) return;
        setLoading(true);
        apiSheet.escribir(url(), hoja(), col(), fila(), nuevoValor, new sheet.Callback<String>() {
            @Override
            public void onSuccess(String guardado) {
                setLoading(false);
                tvResult.setText(guardado);
                toast("Texto guardado.");
            }

            @Override
            public void onError(String error) {
                setLoading(false);
                toast("Error al escribir: " + error);
            }
        });
    }

    private boolean camposValidos() {
        if (url().isEmpty() || hoja().isEmpty() || col().isEmpty() || fila().isEmpty()) {
            toast("Completa URL/ID, hoja, columna y fila.");
            return false;
        }
        return true;
    }

    private String url() { return etSheetUrl.getText().toString().trim(); }
    private String hoja() { return etSheetName.getText().toString().trim(); }
    private String col() { return etCol.getText().toString().trim().toUpperCase(); }
    private String fila() { return etRow.getText().toString().trim(); }

    private void setLoading(boolean loading) {
        btnRead.setEnabled(!loading);
        btnWrite.setEnabled(!loading);
        btnRead.setText(loading ? "Cargando..." : "Leer");
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }
}
