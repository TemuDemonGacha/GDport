package com.gdport;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.common.BitMatrix;
import java.io.File;
import java.io.InputStream;
import java.net.URL;
import java.security.Security;
import java.util.concurrent.CompletableFuture;
import org.bouncycastle.jce.provider.BouncyCastleProvider;

public class MainActivity extends Activity {
    static { System.loadLibrary("gdloader"); }
    static native String analyze(String path);
    private static final String CDN = "https://cdn.cloudflare.steamstatic.com/steam/apps/322170/";
    private static final int BG = 0xff1b2838, PANEL = 0xff171d25, FIELD = 0xff32353c, BLUE = 0xff1a9fff, GREEN = 0xff5ba32b;
    private TextView status;
    private Button action;
    private ProgressBar bar;
    private ImageView qrView;
    private SteamDownload steam;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        // Android trae un BouncyCastle recortado: se sustituye por el completo
        Security.removeProvider("BC");
        Security.addProvider(new BouncyCastleProvider());
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams p = getWindow().getAttributes();
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(p);
        }
        showLogin();
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override protected void onDestroy() {
        if (steam != null) steam.stop();
        super.onDestroy();
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView text(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }

    private GradientDrawable box(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(4));
        return g;
    }

    private Button button(String s, int color) {
        Button x = new Button(this);
        x.setText(s);
        x.setTextColor(Color.WHITE);
        x.setTextSize(16);
        x.setBackground(box(color));
        return x;
    }

    private EditText field(int type) {
        EditText e = new EditText(this);
        e.setInputType(type);
        e.setSingleLine();
        e.setTextColor(Color.WHITE);
        e.setBackground(box(FIELD));
        e.setPadding(dp(10), dp(8), dp(10), dp(8));
        e.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        return e;
    }

    private LinearLayout panel(int width) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(24), dp(16), dp(24), dp(16));
        l.setBackground(box(PANEL));
        ScrollView s = new ScrollView(this);
        s.setFillViewport(true);
        s.setBackgroundColor(BG);
        FrameLayout center = new FrameLayout(this);
        center.addView(l, new FrameLayout.LayoutParams(dp(width), -2, Gravity.CENTER));
        s.addView(center);
        setContentView(s);
        return l;
    }

    private void startSteam(String user, String pass) {
        steam = new SteamDownload(this, user, pass, new File(getExternalFilesDir(null), "gd"));
        new Thread(steam).start();
    }

    void showLogin() {
        LinearLayout l = panel(420);
        l.addView(text("INICIAR SESI\u00d3N", 24, Color.WHITE));
        l.addView(text("Nombre de cuenta de Steam", 12, BLUE));
        EditText user = field(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        l.addView(user);
        l.addView(text("Contrase\u00f1a", 12, 0xffafafaf));
        EditText pass = field(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        l.addView(pass);
        action = button("Iniciar sesi\u00f3n", BLUE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(12);
        l.addView(action, lp);
        Button qr = button("Entrar con c\u00f3digo QR", FIELD);
        l.addView(qr, lp);
        status = text("", 13, 0xffafafaf);
        l.addView(status);
        action.setOnClickListener(v -> {
            String u = user.getText().toString().trim();
            String p = pass.getText().toString();
            if (u.isEmpty() || p.isEmpty()) return;
            pass.setText("");
            action.setEnabled(false);
            qr.setEnabled(false);
            startSteam(u, p);
        });
        qr.setOnClickListener(v -> {
            showQrScreen();
            startSteam(null, null);
        });
    }

    private void showQrScreen() {
        LinearLayout l = panel(420);
        l.addView(text("Escanea con la app m\u00f3vil de Steam", 16, Color.WHITE));
        qrView = new ImageView(this);
        l.addView(qrView, new LinearLayout.LayoutParams(-1, dp(220)));
        status = text("", 13, 0xffafafaf);
        l.addView(status);
        Button back = button("Volver", FIELD);
        l.addView(back);
        back.setOnClickListener(v -> {
            steam.stop();
            steam = null;
            showLogin();
        });
    }

    void showQrCode(String url) {
        try {
            BitMatrix m = new MultiFormatWriter().encode(url, BarcodeFormat.QR_CODE, 400, 400);
            Bitmap bmp = Bitmap.createBitmap(400, 400, Bitmap.Config.RGB_565);
            for (int x = 0; x < 400; x++)
                for (int y = 0; y < 400; y++) bmp.setPixel(x, y, m.get(x, y) ? Color.BLACK : Color.WHITE);
            runOnUiThread(() -> {
                qrView.setImageBitmap(bmp);
                status.setText("Esperando confirmaci\u00f3n...");
            });
        } catch (Exception e) {
            log("No se pudo crear el QR: " + e);
        }
    }

    void showLibrary(boolean installed) {
        LinearLayout l = panel(520);
        ImageView logo = new ImageView(this);
        logo.setAdjustViewBounds(true);
        logo.setImageResource(R.drawable.ic_logo);
        l.addView(logo, new LinearLayout.LayoutParams(-1, dp(140)));
        loadLogo(logo);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setVisibility(View.GONE);
        l.addView(bar);
        action = button(installed ? "\u25b6  JUGAR" : "DESCARGAR", installed ? GREEN : BLUE);
        l.addView(action);
        status = text("", 13, 0xffafafaf);
        l.addView(status);
        action.setOnClickListener(v -> {
            if (installed) { showGame(); return; }
            action.setEnabled(false);
            bar.setVisibility(View.VISIBLE);
            steam.download();
        });
    }

    private void loadLogo(ImageView view) {
        new Thread(() -> {
            for (String name : new String[] {"logo.png", "header.jpg"}) {
                try (InputStream in = new URL(CDN + name).openStream()) {
                    Bitmap bmp = BitmapFactory.decodeStream(in);
                    if (bmp == null) continue;
                    runOnUiThread(() -> view.setImageBitmap(bmp));
                    return;
                } catch (Exception ignored) {
                    // se prueba la siguiente imagen
                }
            }
        }).start();
    }

    private void showGame() {
        TextView t = text("Cargando el binario...", 12, Color.WHITE);
        t.setGravity(Gravity.START);
        Button copy = button("Copiar informe", BLUE);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.addView(copy);
        l.addView(t);
        ScrollView s = new ScrollView(this);
        s.setBackgroundColor(Color.BLACK);
        s.addView(l);
        setContentView(s);
        copy.setOnClickListener(v -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("informe", t.getText()));
            copy.setText("Copiado");
        });
        File bin = steam.binary();
        new Thread(() -> {
            String r = bin == null ? "No se encuentra el binario" : analyze(bin.getAbsolutePath());
            runOnUiThread(() -> t.setText("El juego a\u00fan no puede arrancar: el port est\u00e1 en desarrollo.\n\n" + r));
        }).start();
    }

    void log(String s) {
        runOnUiThread(() -> status.setText(s));
    }

    void progress(int percent) {
        runOnUiThread(() -> bar.setProgress(percent));
    }

    void retry() {
        runOnUiThread(() -> {
            action.setEnabled(true);
            bar.setVisibility(View.GONE);
        });
    }

    // Sesion terminada: vuelve al login conservando el mensaje de error
    void sessionEnded(SteamDownload ended) {
        runOnUiThread(() -> {
            if (isDestroyed() || ended != steam) return;
            CharSequence last = status.getText();
            showLogin();
            status.setText(last);
        });
    }

    CompletableFuture<String> askCode(String title) {
        CompletableFuture<String> f = new CompletableFuture<>();
        runOnUiThread(() -> {
            EditText code = field(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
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
