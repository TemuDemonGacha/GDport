package com.gdport;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.text.InputType;
import android.view.WindowManager;
import android.widget.*;
import java.io.File;
import java.security.Security;
import java.util.concurrent.CompletableFuture;
import org.bouncycastle.jce.provider.BouncyCastleProvider;

public class MainActivity extends Activity {
    static { System.loadLibrary("gdloader"); }
    static native String analyze(String path);
    private TextView out;
    private Button login;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        // Android trae un BouncyCastle recortado: se sustituye por el completo
        Security.removeProvider("BC");
        Security.addProvider(new BouncyCastleProvider());
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setPadding(32, 32, 32, 32);
        EditText user = new EditText(this);
        user.setHint("Usuario de Steam");
        user.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        EditText pass = new EditText(this);
        pass.setHint("Contrase\u00f1a");
        pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        login = new Button(this);
        login.setText("Entrar y descargar Geometry Dash");
        out = new TextView(this);
        out.setTextIsSelectable(true);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(out);
        root.addView(user);
        root.addView(pass);
        root.addView(login);
        root.addView(scroll);
        setContentView(root);
        login.setOnClickListener(v -> {
            String u = user.getText().toString().trim();
            String p = pass.getText().toString();
            if (u.isEmpty() || p.isEmpty()) return;
            pass.setText("");
            login.setEnabled(false);
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            File dir = new File(getExternalFilesDir(null), "gd");
            new Thread(new SteamDownload(this, u, p, dir)).start();
        });
    }

    void log(String s) {
        runOnUiThread(() -> out.setText(s + "\n" + out.getText()));
    }

    void finished() {
        runOnUiThread(() -> {
            login.setEnabled(true);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        });
    }

    CompletableFuture<String> askCode(String title) {
        CompletableFuture<String> f = new CompletableFuture<>();
        runOnUiThread(() -> {
            EditText code = new EditText(this);
            new AlertDialog.Builder(this).setTitle(title).setView(code).setCancelable(false)
                .setPositiveButton("Enviar", (d, w) -> f.complete(code.getText().toString().trim()))
                .setNegativeButton("Cancelar", (d, w) -> f.cancel(false))
                .show();
        });
        return f;
    }

    CompletableFuture<Boolean> askConfirm() {
        CompletableFuture<Boolean> f = new CompletableFuture<>();
        runOnUiThread(() -> new AlertDialog.Builder(this).setTitle("Steam Guard").setCancelable(false)
            .setMessage("\u00bfAprobar el inicio en la app de Steam?")
            .setPositiveButton("Aprobar en Steam", (d, w) -> f.complete(true))
            .setNegativeButton("Escribir c\u00f3digo", (d, w) -> f.complete(false))
            .show());
        return f;
    }
}
