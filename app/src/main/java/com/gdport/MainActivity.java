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
import android.text.method.PasswordTransformationMethod;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.common.BitMatrix;
import java.io.File;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Security;
import java.util.concurrent.CompletableFuture;
import org.bouncycastle.jce.provider.BouncyCastleProvider;

public class MainActivity extends Activity {
    static { System.loadLibrary("gdloader"); }
    static native String analyze(String path);
    static native String launch(String path);
    private static final String CDN = "https://cdn.cloudflare.steamstatic.com/steam/apps/322170/";
    private static final int BG = 0xff1b2838, PANEL = 0xff171d25, FIELD = 0xff32353c, BLUE = 0xff1a9fff, GREEN = 0xff5ba32b;
    private TextView status;
    private TextView qrStatus;
    private Button action;
    private Button qrAction;
    private ProgressBar bar;
    private ImageView qrView;
    private CheckBox rememberSession;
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
        try {
            SteamSessionStore.Session saved = SteamSessionStore.load(this);
            if (saved != null) {
                rememberSession.setChecked(true);
                status.setText("Restaurando la sesión segura...");
                action.setEnabled(false);
                qrAction.setEnabled(false);
                steam = SteamDownload.savedSession(this, saved.account, saved.refreshToken,
                    new File(getExternalFilesDir(null), "gd"));
                new Thread(steam).start();
            }
        } catch (Exception e) {
            status.setText("No se pudo recuperar la sesión guardada: " + e.getMessage()
                + ". Inicia sesión de nuevo.");
        }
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
        int availableWidth = getResources().getDisplayMetrics().widthPixels - dp(24);
        center.addView(l, new FrameLayout.LayoutParams(Math.min(dp(width), availableWidth), -2, Gravity.CENTER));
        s.addView(center);
        setContentView(s);
        return l;
    }

    private void startSteam(String user, String pass, boolean remember) {
        steam = SteamDownload.credentials(this, user, pass, remember,
            new File(getExternalFilesDir(null), "gd"));
        new Thread(steam).start();
    }

    void showLogin() {
        LinearLayout l = panel(880);
        l.addView(text("GD PORT", 25, Color.WHITE));
        l.addView(text("Acceso a tu biblioteca de Steam", 15, 0xffc7d5e0));
        LinearLayout columns = new LinearLayout(this);
        columns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout credentials = new LinearLayout(this);
        credentials.setOrientation(LinearLayout.VERTICAL);
        LinearLayout qr = new LinearLayout(this);
        qr.setOrientation(LinearLayout.VERTICAL);
        boolean sideBySide = getResources().getDisplayMetrics().widthPixels
            / getResources().getDisplayMetrics().density >= 720;
        columns.setOrientation(sideBySide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        LinearLayout.LayoutParams column = sideBySide
            ? new LinearLayout.LayoutParams(0, -2, 1)
            : new LinearLayout.LayoutParams(-1, -2);
        column.setMargins(dp(8), dp(12), dp(8), 0);
        l.addView(columns);
        columns.addView(credentials, column);
        columns.addView(qr, column);

        credentials.addView(text("INICIAR SESI\u00d3N", 20, Color.WHITE));
        credentials.addView(text("Nombre de cuenta de Steam", 12, BLUE));
        EditText user = field(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        credentials.addView(user);
        credentials.addView(text("Contrase\u00f1a", 12, 0xffafafaf));
        EditText pass = field(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pass.setTransformationMethod(PasswordTransformationMethod.getInstance());
        credentials.addView(pass);
        rememberSession = new CheckBox(this);
        rememberSession.setText("Mantener sesi\u00f3n iniciada en este dispositivo");
        rememberSession.setTextColor(0xffc7d5e0);
        rememberSession.setButtonTintList(android.content.res.ColorStateList.valueOf(BLUE));
        rememberSession.setChecked(getPreferences(MODE_PRIVATE).getBoolean("remember_session", false));
        credentials.addView(rememberSession);
        action = button("Iniciar sesi\u00f3n", BLUE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        credentials.addView(action, lp);

        qr.addView(text("O INICIA CON QR", 20, Color.WHITE));
        qr.addView(text("Escanea el c\u00f3digo con la app m\u00f3vil de Steam.", 13, 0xffafafaf));
        qrView = new ImageView(this);
        qrView.setBackgroundColor(Color.WHITE);
        qrView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams qrParams = new LinearLayout.LayoutParams(-1, dp(190));
        qrParams.topMargin = dp(8);
        qr.addView(qrView, qrParams);
        qrAction = button("Generar c\u00f3digo QR", FIELD);
        qr.addView(qrAction, lp);
        qrStatus = text("", 12, 0xffafafaf);
        qr.addView(qrStatus);

        status = text("", 13, 0xffafafaf);
        l.addView(status);
        l.addView(text("Necesitas tener Geometry Dash comprado en Steam. GD Port es un proyecto fan-made no oficial y no est\u00e1 afiliado ni respaldado por Steam/Valve o RobTop Games. Geometry Dash pertenece a RobTop Games.", 11, 0xffafafaf));
        Button crashLog = button("Copiar log de crash", FIELD);
        l.addView(crashLog);
        crashLog.setOnClickListener(v -> copyCrashLog());

        action.setOnClickListener(v -> {
            String u = user.getText().toString().trim();
            String p = pass.getText().toString();
            if (u.isEmpty() || p.isEmpty()) return;
            pass.setText("");
            action.setEnabled(false);
            qrAction.setEnabled(false);
            rememberSession.setEnabled(false);
            boolean remember = rememberSession.isChecked();
            getPreferences(MODE_PRIVATE).edit().putBoolean("remember_session", remember).apply();
            startSteam(u, p, remember);
        });
        qrAction.setOnClickListener(v -> {
            action.setEnabled(false);
            qrAction.setEnabled(false);
            rememberSession.setEnabled(false);
            boolean remember = rememberSession.isChecked();
            getPreferences(MODE_PRIVATE).edit().putBoolean("remember_session", remember).apply();
            steam = SteamDownload.qrSession(this, remember, new File(getExternalFilesDir(null), "gd"));
            qrStatus.setText("Conectando con Steam...");
            new Thread(steam).start();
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
                qrStatus.setText("Esperando confirmaci\u00f3n en Steam...");
            });
        } catch (Exception e) {
            log("No se pudo crear el QR: " + e);
        }
    }

    void showLibrary(boolean installed) {
        LinearLayout l = panel(1000);
        boolean runtimeReady = RuntimeComponents.install();
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView brand = text("GAMEHUB  /  GD PORT", 14, BLUE);
        brand.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        top.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        TextView platform = text("ANDROID  \u2022  ARM64", 11, 0xff8595a5);
        platform.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        top.addView(platform);
        l.addView(top);
        TextView section = text("BIBLIOTECA  /  JUEGOS", 12, 0xff8595a5);
        section.setGravity(Gravity.START);
        l.addView(section);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(box(0xff202a36));
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
        cardParams.topMargin = dp(8);
        l.addView(card, cardParams);

        LinearLayout artwork = new LinearLayout(this);
        artwork.setGravity(Gravity.CENTER);
        artwork.setBackground(box(0xff111820));
        ImageView logo = new ImageView(this);
        logo.setAdjustViewBounds(true);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setImageResource(R.drawable.ic_logo);
        artwork.addView(logo, new LinearLayout.LayoutParams(-1, dp(210)));
        LinearLayout.LayoutParams artworkParams = new LinearLayout.LayoutParams(0, dp(240), 1);
        artworkParams.setMargins(0, 0, dp(18), 0);
        card.addView(artwork, artworkParams);
        loadLogo(logo);

        LinearLayout details = new LinearLayout(this);
        details.setGravity(Gravity.CENTER_VERTICAL);
        details.setOrientation(LinearLayout.VERTICAL);
        card.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
        TextView availability = text(installed ? "ARCHIVOS LISTOS" : "DISPONIBLE EN STEAM", 11,
            installed ? 0xff8bc34a : BLUE);
        availability.setGravity(Gravity.START);
        details.addView(availability);
        TextView gameTitle = text("GEOMETRY DASH", 27, Color.WHITE);
        gameTitle.setGravity(Gravity.START);
        details.addView(gameTitle);
        TextView publisher = text("RobTop Games  \u2022  Steam", 14, 0xffc7d5e0);
        publisher.setGravity(Gravity.START);
        details.addView(publisher);
        TextView detailsText = text(installed
            ? "libobjc2: " + RuntimeComponents.status() + ". Foundation, AppKit y el cargador Mach-O siguen pendientes."
            : "Descarga los archivos de tu copia con licencia de Steam.", 12, 0xffaab7c4);
        detailsText.setGravity(Gravity.START);
        details.addView(detailsText);

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setVisibility(View.GONE);
        LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(-1, -2);
        barParams.topMargin = dp(14);
        details.addView(bar, barParams);
        action = button(installed ? "INTENTAR INICIO  \u203a"
            : runtimeReady ? "DESCARGAR JUEGO" : "RUNTIME NO DISPONIBLE", installed ? GREEN : BLUE);
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(-1, -2);
        actionParams.topMargin = dp(8);
        details.addView(action, actionParams);
        status = text("", 13, 0xffafafaf);
        status.setGravity(Gravity.START);
        if (runtimeReady) status.setText("Runtime Objective-C preinstalado: GNUstep libobjc2 2.3.");
        details.addView(status);
        if (!runtimeReady) {
            status.setText("No se descargar\u00e1 el juego hasta cargar el componente Objective-C: "
                + RuntimeComponents.status());
            action.setEnabled(false);
        }
        l.addView(text("Requiere Geometry Dash comprado en Steam. Proyecto fan-made no oficial; Geometry Dash pertenece a RobTop Games.", 11, 0xff8595a5));
        action.setOnClickListener(v -> {
            if (!RuntimeComponents.install()) {
                status.setText("No se puede continuar: " + RuntimeComponents.status());
                action.setEnabled(false);
                return;
            }
            if (installed) { showLaunchScreen(); return; }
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

    private void showLaunchScreen() {
        LinearLayout l = panel(720);
        TextView eyebrow = text("GD PORT  /  INICIO EXPERIMENTAL", 12, BLUE);
        eyebrow.setGravity(Gravity.CENTER);
        l.addView(eyebrow);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_logo);
        logo.setAdjustViewBounds(true);
        l.addView(logo, new LinearLayout.LayoutParams(-1, dp(170)));
        TextView title = text("GEOMETRY DASH", 28, Color.WHITE);
        l.addView(title);
        TextView message = text("Preparando el intento de inicio...", 14, 0xffc7d5e0);
        l.addView(message);
        status = message;
        ProgressBar loading = new ProgressBar(this);
        loading.setIndeterminate(true);
        l.addView(loading, new LinearLayout.LayoutParams(-1, dp(32)));
        TextView report = text("", 12, 0xffc7d5e0);
        report.setGravity(Gravity.START);
        report.setTextIsSelectable(true);
        l.addView(report);
        Button copy = button("COPIAR DIAGN\u00d3STICO", BLUE);
        Button copyCrash = button("COPIAR LOG DE CRASH", FIELD);
        Button back = button("VOLVER A LA BIBLIOTECA", FIELD);
        l.addView(copy);
        l.addView(copyCrash);
        l.addView(back);
        copy.setEnabled(false);
        copy.setOnClickListener(v -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(
                ClipData.newPlainText("diagnostico", report.getText()));
            copy.setText("COPIADO");
        });
        copyCrash.setOnClickListener(v -> copyCrashLog());
        back.setOnClickListener(v -> showLibrary(true));

        File bin = steam.binary();
        new Thread(() -> {
            String r = bin == null ? "No se encuentra el binario" : launch(bin.getAbsolutePath());
            String failure = "El juego no se pudo iniciar. ID de referencia (SHA-256): "
                + referenceId(r);
            runOnUiThread(() -> {
                loading.setVisibility(View.GONE);
                message.setText(failure);
                report.setText(failure + "\n\n" + r);
                copy.setEnabled(true);
            });
        }).start();
    }

    private String referenceId(String diagnostic) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest((getPackageName() + ":launch:" + diagnostic).getBytes(StandardCharsets.UTF_8));
            StringBuilder id = new StringBuilder(digest.length * 2);
            for (byte item : digest) {
                int value = item & 0xff;
                if (value < 16) id.append('0');
                id.append(Integer.toHexString(value));
            }
            return id.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no est\u00e1 disponible", e);
        }
    }

    private void copyCrashLog() {
        try {
            String content = CrashLog.read(this);
            if (content.isEmpty()) {
                status.setText("No hay crashes Java guardados. Los cierres nativos se registran en logcat/tombstone de Android.");
                return;
            }
            getSystemService(ClipboardManager.class).setPrimaryClip(
                ClipData.newPlainText("crash.log", content));
            status.setText("Log de crash copiado.");
        } catch (Exception e) {
            status.setText("No se pudo leer el log de crash: " + e.getMessage());
        }
    }

    void log(String s) {
        runOnUiThread(() -> {
            if (status != null) status.setText(s);
            if (qrStatus != null) qrStatus.setText(s);
        });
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
