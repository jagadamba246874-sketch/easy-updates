package com.parihar.printport;

import android.content.*;
import android.security.keystore.*;
import android.util.Base64;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** Encrypts with an AES key that stays inside the phone's key store and never leaves it. */
final class SafeBox implements Vault.Box {
    private final SharedPreferences p;
    SafeBox(Context c) { p = c.getApplicationContext().getSharedPreferences("safe", 0); }
    private static SecretKey key(boolean make) throws Exception {
        KeyStore k = KeyStore.getInstance("AndroidKeyStore"); k.load(null);
        SecretKey s = (SecretKey) k.getKey("safe", null); if (s != null || !make) return s;
        KeyGenerator g = KeyGenerator.getInstance("AES", "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder("safe", KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
        return g.generateKey();
    }
    public byte[] load() throws Exception {
        String s = p.getString("box", null); if (s == null) return null;
        byte[] b = Base64.decode(s, Base64.NO_WRAP); Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key(false), new GCMParameterSpec(128, b, 0, 12)); return c.doFinal(b, 12, b.length - 12);
    }
    public void save(byte[] d) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key(true));
        byte[] iv = c.getIV(), e = c.doFinal(d), b = new byte[12 + e.length]; if (iv.length != 12) throw new IllegalStateException();
        System.arraycopy(iv, 0, b, 0, 12); System.arraycopy(e, 0, b, 12, e.length);
        if (!p.edit().putString("box", Base64.encodeToString(b, Base64.NO_WRAP)).commit()) throw new java.io.IOException();
    }
}
