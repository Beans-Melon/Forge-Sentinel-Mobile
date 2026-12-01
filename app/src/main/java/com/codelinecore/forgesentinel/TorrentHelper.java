package com.codelinecore.forgesentinel;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-Java .torrent bencode parser and magnet URI builder for inspecting torrent files
 * and handing off .torrent / magnet: links to an installed torrent client.
 */
final class TorrentHelper {
    static final class TorrentInfo {
        final String name;
        final String infoHashHex;
        final long totalBytes;
        final int fileCount;
        final String magnetUri;

        TorrentInfo(String name, String infoHashHex, long totalBytes, int fileCount, String magnetUri) {
            this.name = name;
            this.infoHashHex = infoHashHex;
            this.totalBytes = totalBytes;
            this.fileCount = fileCount;
            this.magnetUri = magnetUri;
        }
    }

    private TorrentHelper() {}

    static TorrentInfo parseTorrent(Context ctx, Uri uri) throws Exception {
        byte[] raw;
        try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IllegalStateException("Cannot open .torrent file");
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int r;
            while ((r = in.read(buf)) != -1) {
                bos.write(buf, 0, r);
            }
            raw = bos.toByteArray();
        }
        return parseBytes(raw);
    }

    static TorrentInfo parseBytes(byte[] raw) throws Exception {
        BDecoder dec = new BDecoder(raw);
        Object rootObj = dec.decode();
        if (!(rootObj instanceof Map)) {
            throw new IllegalArgumentException("Invalid .torrent bencode structure");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> root = (Map<String, Object>) rootObj;

        if (dec.infoStart < 0 || dec.infoEnd <= dec.infoStart) {
            throw new IllegalArgumentException("Missing 'info' dictionary in .torrent");
        }
        MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
        sha1.update(raw, dec.infoStart, dec.infoEnd - dec.infoStart);
        String infoHash = toHex(sha1.digest());

        @SuppressWarnings("unchecked")
        Map<String, Object> info = (Map<String, Object>) root.get("info");
        String name = info != null && info.get("name") instanceof byte[]
                ? new String((byte[]) info.get("name"), StandardCharsets.UTF_8)
                : "Torrent";

        long totalBytes = 0L;
        int fileCount = 1;
        if (info != null) {
            if (info.get("length") instanceof Long) {
                totalBytes = (Long) info.get("length");
            } else if (info.get("files") instanceof List) {
                @SuppressWarnings("unchecked")
                List<Object> files = (List<Object>) info.get("files");
                fileCount = files.size();
                for (Object fo : files) {
                    if (fo instanceof Map) {
                        Object len = ((Map<?, ?>) fo).get("length");
                        if (len instanceof Long) totalBytes += (Long) len;
                    }
                }
            }
        }

        String magnet = "magnet:?xt=urn:btih:" + infoHash + "&dn=" + URLEncoder.encode(name, "UTF-8");
        if (root.get("announce") instanceof byte[]) {
            String tr = new String((byte[]) root.get("announce"), StandardCharsets.UTF_8);
            magnet += "&tr=" + URLEncoder.encode(tr, "UTF-8");
        }
        return new TorrentInfo(name, infoHash, totalBytes, fileCount, magnet);
    }

    static boolean openMagnetInClient(Context ctx, String magnetUri) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(magnetUri));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format(Locale.US, "%02x", b));
        }
        return sb.toString();
    }

    private static final class BDecoder {
        final byte[] data;
        int pos = 0;
        int infoStart = -1;
        int infoEnd = -1;

        BDecoder(byte[] data) {
            this.data = data;
        }

        Object decode() {
            if (pos >= data.length) throw new IllegalArgumentException("Unexpected EOF");
            byte b = data[pos];
            if (b == 'i') {
                pos++;
                int end = indexOf((byte) 'e', pos);
                long v = Long.parseLong(new String(data, pos, end - pos, StandardCharsets.US_ASCII));
                pos = end + 1;
                return v;
            }
            if (b == 'l') {
                pos++;
                List<Object> list = new ArrayList<>();
                while (pos < data.length && data[pos] != 'e') {
                    list.add(decode());
                }
                pos++;
                return list;
            }
            if (b == 'd') {
                pos++;
                Map<String, Object> map = new LinkedHashMap<>();
                while (pos < data.length && data[pos] != 'e') {
                    byte[] keyBytes = (byte[]) decode();
                    String key = new String(keyBytes, StandardCharsets.UTF_8);
                    int valStart = pos;
                    Object val = decode();
                    if ("info".equals(key) && infoStart < 0) {
                        infoStart = valStart;
                        infoEnd = pos;
                    }
                    map.put(key, val);
                }
                pos++;
                return map;
            }
            if (b >= '0' && b <= '9') {
                int colon = indexOf((byte) ':', pos);
                int len = Integer.parseInt(new String(data, pos, colon - pos, StandardCharsets.US_ASCII));
                pos = colon + 1;
                byte[] out = new byte[len];
                System.arraycopy(data, pos, out, 0, len);
                pos += len;
                return out;
            }
            throw new IllegalArgumentException("Invalid bencode token at " + pos);
        }

        private int indexOf(byte target, int start) {
            for (int i = start; i < data.length; i++) {
                if (data[i] == target) return i;
            }
            throw new IllegalArgumentException("Missing delimiter");
        }
    }
}
