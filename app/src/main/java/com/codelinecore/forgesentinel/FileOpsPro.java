package com.codelinecore.forgesentinel;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Pro file operations for FS File Manager (Solid Explorer-inspired):
 * ZIP archiving & safe extraction, AES-256-GCM file encryption/decryption,
 * recursive copy/delete, folder size analysis, and recursive deep search.
 */
final class FileOpsPro {

    private static final byte[] MAGIC = "FSENC1".getBytes(StandardCharsets.US_ASCII);

    private FileOpsPro() {}

    static void zipFiles(List<File> sources, File destZip) throws Exception {
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(destZip))) {
            for (File src : sources) {
                if (src.exists()) {
                    zipEntry(src, src.getName(), zos);
                }
            }
        }
    }

    private static void zipEntry(File file, String entryName, ZipOutputStream zos) throws Exception {
        if (file.isDirectory()) {
            String dirName = entryName.endsWith("/") ? entryName : (entryName + "/");
            zos.putNextEntry(new ZipEntry(dirName));
            zos.closeEntry();
            File[] children = file.listFiles();
            if (children != null) {
                for (File c : children) {
                    zipEntry(c, dirName + c.getName(), zos);
                }
            }
            return;
        }
        zos.putNextEntry(new ZipEntry(entryName));
        try (FileInputStream fis = new FileInputStream(file)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = fis.read(buf)) != -1) {
                zos.write(buf, 0, n);
            }
        }
        zos.closeEntry();
    }

    static List<String> listZipEntries(File zipFile) throws Exception {
        List<String> out = new ArrayList<>();
        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zipFile))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null && out.size() < 200) {
                out.add(e.getName() + (e.isDirectory() ? "" : " (" + MobileTools.formatSize(Math.max(0L, e.getSize())) + ")"));
                zis.closeEntry();
            }
        }
        return out;
    }

    static int unzip(File zipFile, File destDir) throws Exception {
        if (!destDir.exists()) destDir.mkdirs();
        String destRoot = destDir.getCanonicalPath() + File.separator;
        int count = 0;
        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zipFile))) {
            ZipEntry entry;
            byte[] buf = new byte[16384];
            while ((entry = zis.getNextEntry()) != null) {
                File outFile = new File(destDir, entry.getName());
                if (!outFile.getCanonicalPath().startsWith(destRoot)) {
                    throw new SecurityException("Blocked Zip-Slip path: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    outFile.mkdirs();
                } else {
                    File parent = outFile.getParentFile();
                    if (parent != null && !parent.exists()) parent.mkdirs();
                    try (FileOutputStream fos = new FileOutputStream(outFile)) {
                        int n;
                        while ((n = zis.read(buf)) != -1) {
                            fos.write(buf, 0, n);
                        }
                    }
                    count++;
                }
                zis.closeEntry();
            }
        }
        return count;
    }

    static void encryptAesGcm(File src, File dest, char[] password) throws Exception {
        SecureRandom rng = new SecureRandom();
        byte[] salt = new byte[16];
        byte[] iv = new byte[12];
        rng.nextBytes(salt);
        rng.nextBytes(iv);

        SecretKeySpec key = deriveKey(password, salt);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));

        byte[] plain = readAll(src);
        byte[] enc = cipher.doFinal(plain);

        try (FileOutputStream fos = new FileOutputStream(dest)) {
            fos.write(MAGIC);
            fos.write(salt);
            fos.write(iv);
            fos.write(enc);
        }
    }

    static void decryptAesGcm(File src, File dest, char[] password) throws Exception {
        byte[] all = readAll(src);
        int headerLen = MAGIC.length + 16 + 12;
        if (all.length <= headerLen) {
            throw new IllegalArgumentException("Not a valid .fsenc encrypted file.");
        }
        for (int i = 0; i < MAGIC.length; i++) {
            if (all[i] != MAGIC[i]) {
                throw new IllegalArgumentException("Invalid .fsenc file header.");
            }
        }
        byte[] salt = new byte[16];
        byte[] iv = new byte[12];
        System.arraycopy(all, MAGIC.length, salt, 0, 16);
        System.arraycopy(all, MAGIC.length + 16, iv, 0, 12);

        SecretKeySpec key = deriveKey(password, salt);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));

        byte[] dec = cipher.doFinal(all, headerLen, all.length - headerLen);
        try (FileOutputStream fos = new FileOutputStream(dest)) {
            fos.write(dec);
        }
    }

    private static SecretKeySpec deriveKey(char[] password, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password, salt, 20000, 256);
        SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        byte[] keyBytes = skf.generateSecret(spec).getEncoded();
        return new SecretKeySpec(keyBytes, "AES");
    }

    private static byte[] readAll(File f) throws Exception {
        if (f.length() > 64L * 1024L * 1024L) {
            throw new IllegalArgumentException("File exceeds 64 MiB in-memory AES limit.");
        }
        byte[] out = new byte[(int) f.length()];
        try (InputStream is = new FileInputStream(f)) {
            int off = 0;
            while (off < out.length) {
                int r = is.read(out, off, out.length - off);
                if (r == -1) break;
                off += r;
            }
        }
        return out;
    }

    static void copyRecursive(File src, File destDir) throws Exception {
        if (!destDir.exists()) destDir.mkdirs();
        File target = new File(destDir, src.getName());
        if (target.equals(src)) {
            target = new File(destDir, "copy_" + src.getName());
        }
        if (src.isDirectory()) {
            if (!target.exists()) target.mkdirs();
            File[] children = src.listFiles();
            if (children != null) {
                for (File c : children) {
                    copyRecursive(c, target);
                }
            }
        } else {
            try (FileInputStream in = new FileInputStream(src);
                 FileOutputStream out = new FileOutputStream(target)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                }
            }
        }
    }

    static void deleteRecursive(File target) {
        if (target == null || !target.exists()) return;
        File[] children = target.listFiles();
        if (children != null) {
            for (File c : children) deleteRecursive(c);
        }
        target.delete();
    }

    static long computeDirSize(File dir, int depth) {
        if (dir == null || !dir.exists() || depth > 10) return 0L;
        if (!dir.isDirectory()) return dir.length();
        long sum = 0L;
        File[] children = dir.listFiles();
        if (children != null) {
            for (File c : children) {
                sum += c.isDirectory() ? computeDirSize(c, depth + 1) : c.length();
            }
        }
        return sum;
    }

    static void deepSearch(File dir, String queryLower, List<File> results, int maxResults, int depth) {
        if (results.size() >= maxResults || depth > 8 || dir == null || !dir.isDirectory()) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File c : children) {
            if (results.size() >= maxResults) return;
            if (c.getName().toLowerCase(Locale.US).contains(queryLower)) {
                results.add(c);
            }
            if (c.isDirectory()) {
                deepSearch(c, queryLower, results, maxResults, depth + 1);
            }
        }
    }
}
