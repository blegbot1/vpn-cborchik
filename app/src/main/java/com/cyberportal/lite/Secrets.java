package com.cyberportal.lite;

import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Токен и chat_id Telegram лежат в BuildConfig.TG_SEALED в зашифрованном виде
 * (AES-256-CBC + HMAC-SHA256). Ключ собирается из четырёх частей, которые
 * генерирует app/build.gradle при сборке; в исходниках и репозитории токена нет.
 */
final class Secrets {
    private static final int MAGIC_LEN = 4;
    private static final int IV_LEN = 16;
    private static final int TAG_LEN = 16;
    private static final int MIN_LEN = MAGIC_LEN + IV_LEN + TAG_LEN + 16;

    private static boolean loaded;
    private static boolean available;
    private static String token = "";
    private static String chat = "";

    private Secrets() {
    }

    static synchronized boolean available() {
        ensureLoaded();
        return available;
    }

    static synchronized String token() {
        ensureLoaded();
        return token;
    }

    static synchronized String chat() {
        ensureLoaded();
        return chat;
    }

    private static void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        try {
            load();
        } catch (Throwable ignored) {
            token = "";
            chat = "";
            available = false;
        }
    }

    private static void load() throws Exception {
        String sealed = BuildConfig.TG_SEALED;
        if (sealed == null || sealed.isEmpty()) return;
        byte[] blob = Base64.decode(sealed, Base64.DEFAULT);
        if (blob == null || blob.length < MIN_LEN) return;
        if (blob[0] != 'C' || blob[1] != 'B' || blob[2] != 'G' || blob[3] != '1') return;
        int bodyLen = blob.length - TAG_LEN;
        int cipherLen = bodyLen - MAGIC_LEN - IV_LEN;
        if (cipherLen <= 0 || (cipherLen & 15) != 0) return;

        byte[] master = combineKey();
        if (master == null || master.length != 32) return;
        byte[] encKey = derive(master, (byte) 1);
        byte[] macKey = derive(master, (byte) 2);

        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(macKey, "HmacSHA256"));
        mac.update(blob, 0, bodyLen);
        byte[] tag = mac.doFinal();
        int diff = 0;
        for (int i = 0; i < TAG_LEN; i++) diff |= tag[i] ^ blob[bodyLen + i];
        if (diff != 0) return;

        byte[] iv = new byte[IV_LEN];
        System.arraycopy(blob, MAGIC_LEN, iv, 0, IV_LEN);
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.DECRYPT_MODE,
                new SecretKeySpec(encKey, "AES"), new IvParameterSpec(iv));
        byte[] plain = cipher.doFinal(blob, MAGIC_LEN + IV_LEN, cipherLen);
        String text = new String(plain, StandardCharsets.UTF_8);
        int nl = text.indexOf('\n');
        if (nl <= 0 || nl >= text.length() - 1) return;
        String t = text.substring(0, nl).trim();
        String c = text.substring(nl + 1).trim();
        if (t.isEmpty() || c.isEmpty()) return;
        token = t;
        chat = c;
        available = true;
    }

    private static byte[] combineKey() {
        byte[] a = hex(BuildConfig.TG_K1);
        byte[] b = hex(BuildConfig.TG_K2);
        byte[] c = hex(BuildConfig.TG_K3);
        byte[] d = hex(BuildConfig.TG_K4);
        if (a == null || b == null || c == null || d == null) return null;
        if (a.length != 32 || b.length != 32 || c.length != 32 || d.length != 32) return null;
        byte[] key = new byte[32];
        for (int i = 0; i < 32; i++) {
            key[i] = (byte) (a[i] ^ b[i] ^ c[i] ^ d[i]);
        }
        return key;
    }

    private static byte[] hex(String s) {
        if (s == null || (s.length() & 1) != 0) return null;
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int hi = Character.digit(s.charAt(i * 2), 16);
            int lo = Character.digit(s.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) return null;
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    private static byte[] derive(byte[] master, byte label) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update(master);
        md.update(label);
        return md.digest();
    }
}
