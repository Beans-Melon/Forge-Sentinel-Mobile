package com.codelinecore.forgesentinel;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * AES-256-GCM encrypted password vault (UltraPass-inspired) with PBKDF2-HMAC-SHA256
 * key derivation, RFC-6238 Base32 TOTP 2FA codes, password generator, and security audit.
 */
final class PasswordVault {

    static final String[] CATEGORIES = {"Logins", "Cards", "Wi-Fi", "Notes", "Keys"};
    private static final byte[] MAGIC = "FSVLT1".getBytes(StandardCharsets.US_ASCII);
    private static final String FILE_NAME = "fs_vault.enc";

    private static final String[] PASSPHRASE_WORDS = {
            "amber", "anchor", "atlas", "aurora", "beacon", "cipher", "cobalt", "comet",
            "crimson", "delta", "ember", "falcon", "forge", "granite", "harbor", "horizon",
            "iron", "jade", "krypton", "lantern", "lynx", "matrix", "nebula", "nova",
            "obsidian", "onyx", "orbit", "phoenix", "prism", "pulse", "quartz", "raven",
            "sentinel", "shield", "silver", "solar", "spark", "summit", "titan", "vector",
            "vertex", "vortex", "zenith", "zephyr"
    };

    static final class Entry {
        String id;
        String title;
        String category;
        String username;
        String password;
        String url;
        String totpSecret;
        String notes;
        boolean favorite;
        long updatedMs;

        Entry() {
            this.id = UUID.randomUUID().toString();
            this.category = "Logins";
            this.updatedMs = System.currentTimeMillis();
        }

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("title", title != null ? title : "");
            o.put("category", category != null ? category : "Logins");
            o.put("username", username != null ? username : "");
            o.put("password", password != null ? password : "");
            o.put("url", url != null ? url : "");
            o.put("totp", totpSecret != null ? totpSecret : "");
            o.put("notes", notes != null ? notes : "");
            o.put("favorite", favorite);
            o.put("updatedMs", updatedMs);
            return o;
        }

        static Entry fromJson(JSONObject o) {
            Entry e = new Entry();
            e.id = o.optString("id", UUID.randomUUID().toString());
            e.title = o.optString("title", "");
            e.category = o.optString("category", "Logins");
            e.username = o.optString("username", "");
            e.password = o.optString("password", "");
            e.url = o.optString("url", "");
            e.totpSecret = o.optString("totp", "");
            e.notes = o.optString("notes", "");
            e.favorite = o.optBoolean("favorite", false);
            e.updatedMs = o.optLong("updatedMs", System.currentTimeMillis());
            return e;
        }
    }

    static final class AuditReport {
        int total;
        int weakCount;
        int reusedCount;
        int oldCount;
        final List<String> findings = new ArrayList<>();
    }

    private PasswordVault() {}

    static File vaultFile(Context ctx) {
        return new File(ctx.getFilesDir(), FILE_NAME);
    }

    static boolean exists(Context ctx) {
        return vaultFile(ctx).exists();
    }

    static List<Entry> unlock(Context ctx, char[] masterPassword) throws Exception {
        File f = vaultFile(ctx);
        if (!f.exists()) {
            throw new IllegalStateException("Vault does not exist yet.");
        }
        byte[] all = readBytes(f);
        int hdrLen = MAGIC.length + 16 + 12;
        if (all.length <= hdrLen) throw new IllegalArgumentException("Corrupt vault file.");
        for (int i = 0; i < MAGIC.length; i++) {
            if (all[i] != MAGIC[i]) throw new IllegalArgumentException("Invalid vault format.");
        }
        byte[] salt = Arrays.copyOfRange(all, MAGIC.length, MAGIC.length + 16);
        byte[] iv = Arrays.copyOfRange(all, MAGIC.length + 16, hdrLen);

        SecretKeySpec key = deriveKey(masterPassword, salt);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
        byte[] plain = cipher.doFinal(all, hdrLen, all.length - hdrLen);

        JSONArray arr = new JSONArray(new String(plain, StandardCharsets.UTF_8));
        List<Entry> list = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            list.add(Entry.fromJson(arr.getJSONObject(i)));
        }
        return list;
    }

    static void save(Context ctx, char[] masterPassword, List<Entry> entries) throws Exception {
        saveToFile(vaultFile(ctx), masterPassword, entries);
    }

    static void saveToFile(File dest, char[] masterPassword, List<Entry> entries) throws Exception {
        JSONArray arr = new JSONArray();
        for (Entry e : entries) arr.put(e.toJson());
        byte[] plain = arr.toString().getBytes(StandardCharsets.UTF_8);

        SecureRandom rng = new SecureRandom();
        byte[] salt = new byte[16];
        byte[] iv = new byte[12];
        rng.nextBytes(salt);
        rng.nextBytes(iv);

        SecretKeySpec key = deriveKey(masterPassword, salt);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
        byte[] enc = cipher.doFinal(plain);

        File parent = dest.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();

        try (FileOutputStream fos = new FileOutputStream(dest, false)) {
            fos.write(MAGIC);
            fos.write(salt);
            fos.write(iv);
            fos.write(enc);
        }
    }

    static List<Entry> importFromFile(File src, char[] masterPassword) throws Exception {
        byte[] all = readBytes(src);
        int hdrLen = MAGIC.length + 16 + 12;
        if (all.length <= hdrLen) throw new IllegalArgumentException("Invalid backup file.");
        for (int i = 0; i < MAGIC.length; i++) {
            if (all[i] != MAGIC[i]) throw new IllegalArgumentException("Invalid backup header.");
        }
        byte[] salt = Arrays.copyOfRange(all, MAGIC.length, MAGIC.length + 16);
        byte[] iv = Arrays.copyOfRange(all, MAGIC.length + 16, hdrLen);

        SecretKeySpec key = deriveKey(masterPassword, salt);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
        byte[] plain = cipher.doFinal(all, hdrLen, all.length - hdrLen);

        JSONArray arr = new JSONArray(new String(plain, StandardCharsets.UTF_8));
        List<Entry> list = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            list.add(Entry.fromJson(arr.getJSONObject(i)));
        }
        return list;
    }

    static String generatePassword(int length, boolean upper, boolean lower, boolean digits, boolean symbols) {
        StringBuilder pool = new StringBuilder();
        if (upper) pool.append("ABCDEFGHJKLMNPQRSTUVWXYZ");
        if (lower) pool.append("abcdefghijkmnopqrstuvwxyz");
        if (digits) pool.append("23456789");
        if (symbols) pool.append("!@#$%^&*()-_=+[]{}?");
        if (pool.length() == 0) pool.append("abcdefghijkmnopqrstuvwxyz23456789");

        SecureRandom rng = new SecureRandom();
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(pool.charAt(rng.nextInt(pool.length())));
        }
        return sb.toString();
    }

    static String generatePassphrase(int wordCount) {
        SecureRandom rng = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < wordCount; i++) {
            if (i > 0) sb.append('-');
            sb.append(PASSPHRASE_WORDS[rng.nextInt(PASSPHRASE_WORDS.length)]);
        }
        sb.append(10 + rng.nextInt(89));
        return sb.toString();
    }

    static int scorePassword(String pw) {
        if (pw == null || pw.isEmpty()) return 0;
        int score = 0;
        if (pw.length() >= 8) score += 20;
        if (pw.length() >= 12) score += 20;
        if (pw.length() >= 16) score += 15;
        if (pw.matches(".*[A-Z].*")) score += 15;
        if (pw.matches(".*[a-z].*")) score += 10;
        if (pw.matches(".*[0-9].*")) score += 10;
        if (pw.matches(".*[^A-Za-z0-9].*")) score += 10;
        return Math.min(100, score);
    }

    static AuditReport auditVault(List<Entry> entries) {
        AuditReport r = new AuditReport();
        r.total = entries.size();
        Map<String, Integer> freq = new HashMap<>();
        for (Entry e : entries) {
            if (e.password != null && !e.password.isEmpty()) {
                freq.put(e.password, freq.getOrDefault(e.password, 0) + 1);
            }
        }
        long sixMonthsMs = 180L * 24L * 3600L * 1000L;
        long now = System.currentTimeMillis();
        for (Entry e : entries) {
            if (e.password == null || e.password.isEmpty()) continue;
            if (scorePassword(e.password) < 60) {
                r.weakCount++;
                r.findings.add("Weak: " + e.title);
            }
            if (freq.getOrDefault(e.password, 0) > 1) {
                r.reusedCount++;
                r.findings.add("Reused: " + e.title);
            }
            if (now - e.updatedMs > sixMonthsMs) {
                r.oldCount++;
                r.findings.add("Old (>180d): " + e.title);
            }
        }
        return r;
    }

    /** Computes standard 6-digit RFC-6238 TOTP code from a Base32 secret. */
    static String computeTotp(String base32Secret) {
        try {
            byte[] key = decodeBase32(base32Secret);
            if (key.length == 0) return null;
            long step = (System.currentTimeMillis() / 1000L) / 30L;
            byte[] data = ByteBuffer.allocate(8).putLong(step).array();
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            byte[] hash = mac.doFinal(data);
            int offset = hash[hash.length - 1] & 0xF;
            int bin = ((hash[offset] & 0x7F) << 24)
                    | ((hash[offset + 1] & 0xFF) << 16)
                    | ((hash[offset + 2] & 0xFF) << 8)
                    | (hash[offset + 3] & 0xFF);
            return String.format(Locale.US, "%06d", bin % 1_000_000);
        } catch (Exception e) {
            return null;
        }
    }

    static int totpSecondsRemaining() {
        return 30 - (int) ((System.currentTimeMillis() / 1000L) % 30L);
    }

    private static byte[] decodeBase32(String s) {
        if (s == null) return new byte[0];
        String clean = s.toUpperCase(Locale.US).replaceAll("[^A-Z2-7]", "");
        byte[] out = new byte[(clean.length() * 5) / 8];
        int buffer = 0, bitsLeft = 0, idx = 0;
        for (int i = 0; i < clean.length(); i++) {
            char c = clean.charAt(i);
            int val = (c >= 'A' && c <= 'Z') ? (c - 'A') : (26 + (c - '2'));
            buffer = (buffer << 5) | val;
            bitsLeft += 5;
            if (bitsLeft >= 8) {
                out[idx++] = (byte) ((buffer >> (bitsLeft - 8)) & 0xFF);
                bitsLeft -= 8;
            }
        }
        return idx == out.length ? out : Arrays.copyOf(out, idx);
    }

    private static SecretKeySpec deriveKey(char[] password, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password, salt, 30000, 256);
        SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        return new SecretKeySpec(skf.generateSecret(spec).getEncoded(), "AES");
    }

    private static byte[] readBytes(File f) throws Exception {
        byte[] out = new byte[(int) f.length()];
        try (FileInputStream fis = new FileInputStream(f)) {
            int off = 0;
            while (off < out.length) {
                int r = fis.read(out, off, out.length - off);
                if (r == -1) break;
                off += r;
            }
        }
        return out;
    }
}
