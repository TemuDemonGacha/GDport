package com.gdport;

import in.dragonbra.javasteam.depotdownloader.DepotDownloader;
import in.dragonbra.javasteam.depotdownloader.IDownloadListener;
import in.dragonbra.javasteam.depotdownloader.data.*;
import in.dragonbra.javasteam.enums.EResult;
import in.dragonbra.javasteam.steam.authentication.*;
import in.dragonbra.javasteam.steam.handlers.steamapps.License;
import in.dragonbra.javasteam.steam.handlers.steamapps.callback.LicenseListCallback;
import in.dragonbra.javasteam.steam.handlers.steamuser.LogOnDetails;
import in.dragonbra.javasteam.steam.handlers.steamuser.SteamUser;
import in.dragonbra.javasteam.steam.handlers.steamuser.callback.LoggedOnCallback;
import in.dragonbra.javasteam.steam.steamclient.SteamClient;
import in.dragonbra.javasteam.steam.steamclient.callbackmgr.CallbackManager;
import in.dragonbra.javasteam.steam.steamclient.callbacks.ConnectedCallback;
import in.dragonbra.javasteam.steam.steamclient.callbacks.DisconnectedCallback;
import java.io.File;
import java.util.List;
import java.util.concurrent.CompletableFuture;

// La contrasena y el token solo viven en memoria: no se guardan.
// Con user == null se inicia sesion por codigo QR.
class SteamDownload implements Runnable, IDownloadListener, IAuthenticator {
    private static final int GD_APP_ID = 322170;
    private final MainActivity ui;
    private final String user;
    private String pass;
    private final File dir;
    private final File done;
    private volatile boolean running = true;
    private volatile boolean failed;
    private volatile List<License> licenses;
    private volatile CompletableFuture<AuthPollResult> poll;
    private SteamClient client;

    SteamDownload(MainActivity ui, String user, String pass, File dir) {
        this.ui = ui;
        this.user = user;
        this.pass = pass;
        this.dir = dir;
        this.done = new File(dir, ".completo");
    }

    void stop() {
        running = false;
        CompletableFuture<AuthPollResult> p = poll;
        if (p != null) p.cancel(true);
    }

    File binary() { return find(dir); }

    @Override public void run() {
        try {
            client = new SteamClient();
            CallbackManager manager = new CallbackManager(client);
            SteamUser steamUser = client.getHandler(SteamUser.class);
            manager.subscribe(ConnectedCallback.class, cb -> logOn(steamUser));
            manager.subscribe(DisconnectedCallback.class, cb -> {
                if (running) ui.log("Desconectado de Steam");
                running = false;
            });
            manager.subscribe(LoggedOnCallback.class, cb -> {
                if (cb.getResult() != EResult.OK) {
                    ui.log("Steam rechazo el inicio: " + cb.getResult());
                    running = false;
                }
            });
            manager.subscribe(LicenseListCallback.class, cb -> {
                if (cb.getResult() != EResult.OK) {
                    ui.log("No se pudieron leer las licencias");
                    running = false;
                    return;
                }
                boolean first = licenses == null;
                licenses = cb.getLicenseList();
                if (first) {
                    boolean installed = done.exists() && binary() != null;
                    ui.runOnUiThread(() -> ui.showLibrary(installed));
                }
            });
            ui.log("Conectando a Steam...");
            client.connect();
            while (running) manager.runWaitCallbacks(1000L);
        } catch (Throwable e) {
            ui.log("Error: " + e);
        } finally {
            if (client != null) client.disconnect();
            ui.sessionEnded(this);
        }
    }

    private void logOn(SteamUser steamUser) {
        try {
            if (!running) return;
            AuthSessionDetails auth = new AuthSessionDetails();
            auth.deviceFriendlyName = "GD Port";
            auth.persistentSession = false;
            if (user == null) {
                QrAuthSession qr = client.getAuthentication().beginAuthSessionViaQR(auth).get();
                qr.setChallengeUrlChanged(s -> ui.showQrCode(s.getChallengeUrl()));
                ui.showQrCode(qr.getChallengeUrl());
                poll = qr.pollingWaitForResult();
            } else {
                auth.username = user;
                auth.password = pass;
                auth.authenticator = this;
                poll = client.getAuthentication().beginAuthSessionViaCredentials(auth).get()
                    .pollingWaitForResult();
            }
            if (!running) return;
            AuthPollResult result = poll.get();
            pass = null;
            LogOnDetails details = new LogOnDetails();
            details.setUsername(result.getAccountName());
            details.setAccessToken(result.getRefreshToken());
            details.setLoginID(149);
            steamUser.logOn(details);
        } catch (Exception e) {
            if (running) ui.log("Fallo el login: " + e.getMessage());
            running = false;
        }
    }

    // En su propio hilo, para que el bucle de callbacks siga atendiendo a Steam
    void download() {
        failed = false;
        new Thread(() -> {
            dir.mkdirs();
            done.delete();
            try (DepotDownloader d = new DepotDownloader(client, licenses, false)) {
                d.addListener(this);
                d.add(new AppItem(GD_APP_ID, false, dir.getAbsolutePath(), "public", "",
                    false, "macos", false, "64", false, "english", false,
                    List.of(), List.of(), false, false));
                d.finishAdding();
                d.awaitCompletion();
                d.removeListener(this);
                if (failed || binary() == null || !done.createNewFile()) {
                    ui.log("La descarga no se completo");
                    ui.retry();
                } else {
                    ui.runOnUiThread(() -> ui.showLibrary(true));
                }
            } catch (Throwable e) {
                ui.log("Error de descarga: " + e);
                ui.retry();
            }
        }).start();
    }

    private static File find(File f) {
        if (f.isFile()) return f.getPath().endsWith("Contents/MacOS/Geometry Dash") ? f : null;
        File[] children = f.listFiles();
        if (children != null) {
            for (File child : children) {
                File r = find(child);
                if (r != null) return r;
            }
        }
        return null;
    }

    @Override public CompletableFuture<String> getDeviceCode(boolean wrong) {
        return ui.askCode(wrong ? "C\u00f3digo incorrecto, otro" : "C\u00f3digo de Steam Guard");
    }
    @Override public CompletableFuture<String> getEmailCode(String email, boolean wrong) {
        return ui.askCode(wrong ? "C\u00f3digo incorrecto, otro" : "C\u00f3digo enviado a " + email);
    }
    @Override public CompletableFuture<Boolean> acceptDeviceConfirmation() {
        return ui.askConfirm();
    }

    @Override public void onItemAdded(DownloadItem item) {}
    @Override public void onDownloadStarted(DownloadItem item) { ui.log("Descargando..."); }
    @Override public void onDownloadCompleted(DownloadItem item) { ui.log("Descarga terminada"); }
    @Override public void onDownloadFailed(DownloadItem item, Throwable error) {
        failed = true;
        ui.log("Fallo: " + error.getMessage());
    }
    @Override public void onStatusUpdate(String message) { ui.log(message); }
    @Override public void onFileCompleted(int depot, String file, float percent) {
        ui.progress(Math.round(percent * 100));
        ui.log(Math.round(percent * 100) + "%");
    }
    @Override public void onDepotCompleted(int depot, long compressed, long uncompressed) {}
}
