package com.gdport;

import in.dragonbra.javasteam.depotdownloader.DepotDownloader;
import in.dragonbra.javasteam.depotdownloader.IDownloadListener;
import in.dragonbra.javasteam.depotdownloader.data.*;
import in.dragonbra.javasteam.enums.EResult;
import in.dragonbra.javasteam.steam.authentication.*;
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
class SteamDownload implements Runnable, IDownloadListener, IAuthenticator {
    private static final int GD_APP_ID = 322170;
    private final MainActivity ui;
    private final String user;
    private String pass;
    private final File dir;
    private volatile boolean running = true;
    private boolean failed;

    SteamDownload(MainActivity ui, String user, String pass, File dir) {
        this.ui = ui;
        this.user = user;
        this.pass = pass;
        this.dir = dir;
    }

    @Override public void run() {
        SteamClient client = null;
        try {
            client = new SteamClient();
            SteamClient c = client;
            CallbackManager manager = new CallbackManager(c);
            SteamUser steamUser = c.getHandler(SteamUser.class);
            manager.subscribe(ConnectedCallback.class, cb -> logOn(c, steamUser));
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
                } else {
                    try (DepotDownloader d = new DepotDownloader(c, cb.getLicenseList(), false)) {
                        download(d);
                    } catch (Throwable e) {
                        ui.log("Error de descarga: " + e);
                    }
                }
                running = false;
            });
            ui.log("Conectando a Steam...");
            c.connect();
            while (running) manager.runWaitCallbacks(1000L);
        } catch (Throwable e) {
            ui.log("Error: " + e);
        } finally {
            if (client != null) client.disconnect();
            ui.finished();
        }
    }

    private void logOn(SteamClient client, SteamUser steamUser) {
        try {
            AuthSessionDetails auth = new AuthSessionDetails();
            auth.username = user;
            auth.password = pass;
            auth.deviceFriendlyName = "GD Port";
            auth.persistentSession = false;
            auth.authenticator = this;
            AuthPollResult result = client.getAuthentication()
                .beginAuthSessionViaCredentials(auth).get()
                .pollingWaitForResult().get();
            pass = null;
            LogOnDetails details = new LogOnDetails();
            details.setUsername(result.getAccountName());
            details.setAccessToken(result.getRefreshToken());
            details.setLoginID(149);
            steamUser.logOn(details);
        } catch (Exception e) {
            ui.log("Fallo el login: " + e.getMessage());
            running = false;
        }
    }

    private void download(DepotDownloader d) throws Exception {
        dir.mkdirs();
        d.addListener(this);
        d.add(new AppItem(GD_APP_ID, false, dir.getAbsolutePath(), "public", "",
            false, "macos", false, "64", false, "english", false,
            List.of(), List.of(), false, false));
        d.finishAdding();
        d.awaitCompletion();
        d.removeListener(this);
        File bin = find(dir);
        if (failed || bin == null) {
            ui.log("La descarga no se completo");
        } else {
            ui.log(MainActivity.analyze(bin.getAbsolutePath()));
            ui.log("Descargado en " + dir);
        }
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
        ui.log(Math.round(percent * 100) + "% " + file);
    }
    @Override public void onDepotCompleted(int depot, long compressed, long uncompressed) {}
}
