package com.douyin.extractor;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Stores the GitHub token encrypted with an Android Keystore key.
 *
 * The plaintext token is never written to disk, logs or the repository: only
 * the AES/GCM ciphertext and its IV land in SharedPreferences, and the key
 * itself stays inside the Keystore.
 */
final class TokenStore {

    static final String PREFS = "douyin_extractor_secrets";

    private static final String KEY_ALIAS = "douyin_extractor_github_token";
    private static final String KEY_TOKEN = "github_token";
    private static final String KEY_IV = "github_token_iv";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final String PROVIDER = "AndroidKeyStore";
    private static final int GCM_TAG_BITS = 128;

    private TokenStore() {
    }

    /** @throws IllegalStateException when the token cannot be encrypted. */
    static void save(Context context, String token) {
        if (token == null || token.trim().isEmpty()) {
            clear(context);
            return;
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey());
            byte[] iv = cipher.getIV();
            byte[] encrypted = cipher.doFinal(token.trim().getBytes(StandardCharsets.UTF_8));
            // commit() so the caller can rely on the value being on disk.
            prefs(context).edit()
                    .putString(KEY_TOKEN, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                    .putString(KEY_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
                    .commit();
        } catch (Exception e) {
            throw new IllegalStateException("令牌加密保存失败: " + reason(e), e);
        }
    }

    /** @return the decrypted token, or null when none is stored or it cannot be read. */
    static String load(Context context) {
        SharedPreferences prefs = prefs(context);
        String encrypted = prefs.getString(KEY_TOKEN, null);
        String iv = prefs.getString(KEY_IV, null);
        if (encrypted == null || iv == null) {
            return null;
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, secretKey(),
                    new GCMParameterSpec(GCM_TAG_BITS, Base64.decode(iv, Base64.NO_WRAP)));
            byte[] plain = cipher.doFinal(Base64.decode(encrypted, Base64.NO_WRAP));
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    static boolean has(Context context) {
        return load(context) != null;
    }

    static void clear(Context context) {
        prefs(context).edit().remove(KEY_TOKEN).remove(KEY_IV).commit();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static SecretKey secretKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance(PROVIDER);
        keyStore.load(null);
        KeyStore.Entry entry = keyStore.getEntry(KEY_ALIAS, null);
        if (entry instanceof KeyStore.SecretKeyEntry) {
            return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER);
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return generator.generateKey();
    }

    private static String reason(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }
}
