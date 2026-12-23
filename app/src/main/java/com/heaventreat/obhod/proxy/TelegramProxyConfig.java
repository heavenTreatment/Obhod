/* Честно говоря, это будет первый ру коммент, но эта хуета
настолько была сложная в реализации и в прикрутке к раст части, что
я был уже натурально готов бросить часть обхода тг.

Если кто то будет это трогать еще - пожалуйста, сделайте это чуть проще */


package com.heaventreat.obhod.proxy;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

// local mtproxy config
public final class TelegramProxyConfig {
    public static final String HOST = "127.0.0.1";
    public static final int PORT = 1444;

    private static final String PREFS = "telegram_mtproxy";
    private static final String SECRET_KEY = "secret";
    private static final String ENCRYPTED_SECRET_KEY = "secret_encrypted";
    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String KEY_ALIAS = "obhod_mtproxy_secret_v1";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;

    private TelegramProxyConfig() {}

    // returns exist session
    public static synchronized String getOrCreateSecret(Context context) {
        SharedPreferences preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String encrypted = preferences.getString(ENCRYPTED_SECRET_KEY, null);
        if (encrypted != null) {
            String decrypted = tryDecrypt(encrypted);
            if (decrypted != null) return decrypted;
        }
        String legacy = preferences.getString(SECRET_KEY, null);
        String secret = isValidSecret(legacy) ? legacy.toLowerCase(Locale.ROOT) : generateSecret();
        storeSecret(preferences, secret);
        return secret;
    }

    public static String getTelegramLink(Context context) {
        return "tg://proxy?server=" + HOST + "&port=" + PORT +
               "&secret=dd" + getOrCreateSecret(context);
    }

    private static boolean isValidSecret(String value) {
        return value != null && value.matches("[0-9a-fA-F]{32}");
    }

    private static String generateSecret() {
        byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        StringBuilder secret = new StringBuilder(32);
        for (byte value : bytes) {
            secret.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        }
        return secret.toString();
    }

    private static void storeSecret(SharedPreferences preferences, String secret) {
        String encrypted = encrypt(secret);
        preferences.edit()
            .remove(SECRET_KEY)
            .putString(ENCRYPTED_SECRET_KEY, encrypted)
            .apply();
    }

    // creates or pulls out aes-256 key at AndroidKeyStore
    private static SecretKey getOrCreateKey() throws GeneralSecurityException {
        KeyStore keyStore = KeyStore.getInstance(KEYSTORE);
        try {
            keyStore.load(null);
        } catch (java.io.IOException error) {
            throw new GeneralSecurityException("Could not load Android keystore", error);
        }
        if (keyStore.containsAlias(KEY_ALIAS)) {
            java.security.Key key = keyStore.getKey(KEY_ALIAS, null);
            if (key instanceof SecretKey) return (SecretKey) key;
        }
        KeyGenerator generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            KEYSTORE
        );
        generator.init(
            new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        );
        return generator.generateKey();
    }


    private static String encrypt(String secret) {
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
            byte[] iv = cipher.getIV();
            if (iv == null || iv.length != GCM_IV_BYTES) {
                throw new GeneralSecurityException("Unexpected GCM IV length");
            }
            byte[] ciphertext = cipher.doFinal(secret.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[1 + iv.length + ciphertext.length];
            combined[0] = (byte) iv.length;
            System.arraycopy(iv, 0, combined, 1, iv.length);
            System.arraycopy(ciphertext, 0, combined, 1 + iv.length, ciphertext.length);
            return Base64.encodeToString(combined, Base64.NO_WRAP);
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("Could not encrypt MTProxy secret", error);
        }
    }

    private static String tryDecrypt(String encoded) {
        try {
            byte[] combined = Base64.decode(encoded, Base64.NO_WRAP);
            if (combined.length <= 1 + GCM_IV_BYTES) return null;
            int ivLength = combined[0] & 0xff;
            if (ivLength != GCM_IV_BYTES || combined.length <= 1 + ivLength) return null;
            byte[] iv = new byte[ivLength];
            int ciphertextLength = combined.length - 1 - ivLength;
            byte[] ciphertext = new byte[ciphertextLength];
            System.arraycopy(combined, 1, iv, 0, ivLength);
            System.arraycopy(combined, 1 + ivLength, ciphertext, 0, ciphertextLength);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(
                Cipher.DECRYPT_MODE,
                getOrCreateKey(),
                new GCMParameterSpec(GCM_TAG_BITS, iv)
            );
            String secret = new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
            return isValidSecret(secret) ? secret.toLowerCase(Locale.ROOT) : null;
        } catch (GeneralSecurityException | IllegalArgumentException error) {
            return null;
        }
    }
}
