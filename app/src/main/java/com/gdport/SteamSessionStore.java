package com.gdport;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class SteamSessionStore {
    private static final String ALIAS = "gdport_steam_session";
    private static final String PREFS = "steam_session";
    private static final String ACCOUNT = "account";
    private static final String TOKEN = "token";
    private static final String IV = "iv";

    static final class Session {
        final String account;
        final String refreshToken;

        Session(String account, String refreshToken) {
            this.account = account;
            this.refreshToken = refreshToken;
        }
    }

    private SteamSessionStore() {}

    static Session load(Context context) throws GeneralSecurityException, IOException {
        SharedPreferences prefs = preferences(context);
        String account = prefs.getString(ACCOUNT, null);
        String encrypted = prefs.getString(TOKEN, null);
        String iv = prefs.getString(IV, null);
        if (account == null && encrypted == null && iv == null) return null;
        if (account == null || encrypted == null || iv == null) {
            throw new GeneralSecurityException("Los datos guardados est\u00e1n incompletos");
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)));
            return new Session(account, new String(cipher.doFinal(Base64.decode(encrypted, Base64.NO_WRAP)),
                java.nio.charset.StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            throw new GeneralSecurityException("No se pudieron leer los datos cifrados", e);
        }
    }

    static void save(Context context, String account, String refreshToken)
        throws GeneralSecurityException, IOException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key());
        String encrypted = Base64.encodeToString(cipher.doFinal(
            refreshToken.getBytes(java.nio.charset.StandardCharsets.UTF_8)), Base64.NO_WRAP);
        String iv = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP);
        if (!preferences(context).edit().putString(ACCOUNT, account).putString(TOKEN, encrypted)
                .putString(IV, iv).commit()) {
            throw new IOException("No se pudieron guardar los datos de sesi\u00f3n");
        }
    }

    static void clear(Context context) throws IOException {
        if (!preferences(context).edit().remove(ACCOUNT).remove(TOKEN).remove(IV).commit()) {
            throw new IOException("No se pudo borrar la sesi\u00f3n guardada");
        }
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static SecretKey key() throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(ALIAS)) return (SecretKey) store.getKey(ALIAS, null);
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
            KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build());
        return generator.generateKey();
    }
}
