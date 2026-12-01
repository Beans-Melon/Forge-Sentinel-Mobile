package com.codelinecore.forgesentinel;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.ContactsContract;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.util.Base64;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Scans selected phone data categories and transfers them to a linked SAF cloud folder or WebDAV endpoint.
 */
final class BackupEngine {
    interface Listener {
        void onProgress(int processed, int total, String currentLabel, long bytesTransferred);
        void onFinished(String summary, boolean cancelled);
    }

    private static final class BackupItem {
        final BackupConfig.Category category;
        final String displayName;
        final String mimeType;
        final Uri sourceUri;
        final byte[] inlineBytes;
        final String signature;

        BackupItem(BackupConfig.Category category, String displayName, String mimeType, Uri sourceUri, byte[] inlineBytes, String signature) {
            this.category = category;
            this.displayName = displayName;
            this.mimeType = mimeType;
            this.sourceUri = sourceUri;
            this.inlineBytes = inlineBytes;
            this.signature = signature;
        }
    }

    private static final String ROOT_FOLDER = "ForgeSentinelBackup";
    private static final String[] DOC_EXTENSIONS = {
            ".pdf", ".doc", ".docx", ".xls", ".xlsx", ".ppt", ".pptx", ".txt", ".csv", ".md", ".json", ".zip"
    };

    private BackupEngine() {}

    static void runBackup(Context ctx, AtomicBoolean cancelFlag, Listener listener) {
        BackupConfig.DestinationType destType = BackupConfig.getDestinationType(ctx);
        if (destType == BackupConfig.DestinationType.NONE) {
            listener.onFinished("No cloud destination linked.", false);
            return;
        }

        List<BackupItem> items = collectItems(ctx);
        if (items.isEmpty()) {
            String msg = "No items found in selected categories.";
            BackupConfig.recordLastBackup(ctx, msg);
            listener.onFinished(msg, false);
            return;
        }

        int total = items.size();
        int uploaded = 0;
        int skipped = 0;
        int failed = 0;
        long totalBytes = 0L;

        Uri safBackupRoot = null;
        if (destType == BackupConfig.DestinationType.SAF_TREE) {
            try {
                Uri treeUri = Uri.parse(BackupConfig.getSafUri(ctx));
                safBackupRoot = ensureSafFolder(ctx, treeUri, ROOT_FOLDER);
            } catch (Exception e) {
                listener.onFinished("Linked cloud folder is no longer accessible. Please re-link it.", false);
                return;
            }
        } else if (destType == BackupConfig.DestinationType.WEBDAV) {
            ensureWebDavDir(ctx, BackupConfig.getWebDavUrl(ctx), ROOT_FOLDER);
        }

        for (int i = 0; i < total; i++) {
            if (cancelFlag.get()) {
                String msg = String.format(Locale.US, "Cancelled (%d transferred, %d skipped, %d failed)", uploaded, skipped, failed);
                BackupConfig.recordLastBackup(ctx, msg);
                listener.onFinished(msg, true);
                return;
            }

            BackupItem item = items.get(i);
            listener.onProgress(i + 1, total, item.category.label + ": " + item.displayName, totalBytes);

            if (BackupConfig.isAlreadyTransferred(ctx, item.signature)) {
                skipped++;
                continue;
            }

            try {
                long bytes;
                if (destType == BackupConfig.DestinationType.SAF_TREE) {
                    bytes = uploadToSaf(ctx, safBackupRoot, item);
                } else {
                    bytes = uploadToWebDav(ctx, item);
                }
                totalBytes += bytes;
                uploaded++;
                BackupConfig.markTransferred(ctx, item.signature);
            } catch (Exception e) {
                failed++;
            }
        }

        String summary = String.format(
                Locale.US,
                "Done: %d transferred (%s), %d skipped, %d failed",
                uploaded,
                formatBytes(totalBytes),
                skipped,
                failed
        );
        BackupConfig.recordLastBackup(ctx, summary);
        listener.onFinished(summary, false);
    }

    private static List<BackupItem> collectItems(Context ctx) {
        List<BackupItem> items = new ArrayList<>();
        if (BackupConfig.isCategoryEnabled(ctx, BackupConfig.Category.PHOTOS)) {
            queryMediaStore(ctx, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, BackupConfig.Category.PHOTOS, "image/jpeg", false, items);
        }
        if (BackupConfig.isCategoryEnabled(ctx, BackupConfig.Category.VIDEOS)) {
            queryMediaStore(ctx, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, BackupConfig.Category.VIDEOS, "video/mp4", false, items);
        }
        if (BackupConfig.isCategoryEnabled(ctx, BackupConfig.Category.AUDIO)) {
            queryMediaStore(ctx, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, BackupConfig.Category.AUDIO, "audio/mpeg", false, items);
        }
        if (BackupConfig.isCategoryEnabled(ctx, BackupConfig.Category.DOCUMENTS)) {
            queryMediaStore(ctx, MediaStore.Files.getContentUri("external"), BackupConfig.Category.DOCUMENTS, "application/octet-stream", true, items);
        }
        if (BackupConfig.isCategoryEnabled(ctx, BackupConfig.Category.CONTACTS)) {
            BackupItem vcf = buildContactsVcard(ctx);
            if (vcf != null) {
                items.add(vcf);
            }
        }
        return items;
    }

    private static void queryMediaStore(
            Context ctx,
            Uri collection,
            BackupConfig.Category category,
            String fallbackMime,
            boolean filterDocuments,
            List<BackupItem> out
    ) {
        String[] projection = {
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_MODIFIED
        };
        try (Cursor c = ctx.getContentResolver().query(collection, projection, null, null,
                MediaStore.MediaColumns.DATE_MODIFIED + " DESC")) {
            if (c == null) return;
            int idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID);
            int nameCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME);
            int mimeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE);
            int sizeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE);
            int modCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED);

            while (c.moveToNext()) {
                String name = c.getString(nameCol);
                if (name == null || name.trim().isEmpty()) continue;
                if (filterDocuments && !isDocumentFile(name)) continue;

                long id = c.getLong(idCol);
                String mime = c.getString(mimeCol);
                if (mime == null || mime.trim().isEmpty()) mime = fallbackMime;
                long size = c.getLong(sizeCol);
                long mod = c.getLong(modCol);
                Uri uri = ContentUris.withAppendedId(collection, id);
                String sig = category.name() + ":" + name + ":" + size + ":" + mod;
                out.add(new BackupItem(category, name, mime, uri, null, sig));
            }
        } catch (SecurityException ignored) {
            // Permission not granted for this category; skip safely.
        }
    }

    private static boolean isDocumentFile(String name) {
        String lower = name.toLowerCase(Locale.US);
        for (String ext : DOC_EXTENSIONS) {
            if (lower.endsWith(ext)) return true;
        }
        return false;
    }

    private static BackupItem buildContactsVcard(Context ctx) {
        StringBuilder vcf = new StringBuilder();
        int count = 0;
        ContentResolver cr = ctx.getContentResolver();
        try (Cursor c = cr.query(
                ContactsContract.Contacts.CONTENT_URI,
                new String[]{ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY},
                null, null, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY + " ASC"
        )) {
            if (c == null) return null;
            int idCol = c.getColumnIndexOrThrow(ContactsContract.Contacts._ID);
            int nameCol = c.getColumnIndexOrThrow(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY);

            while (c.moveToNext()) {
                String id = c.getString(idCol);
                String name = c.getString(nameCol);
                if (name == null) name = "Unnamed";
                vcf.append("BEGIN:VCARD\r\nVERSION:3.0\r\nFN:").append(name).append("\r\n");

                try (Cursor phones = cr.query(
                        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                        new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER},
                        ContactsContract.CommonDataKinds.Phone.CONTACT_ID + " = ?",
                        new String[]{id}, null
                )) {
                    if (phones != null) {
                        int numCol = phones.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER);
                        while (phones.moveToNext()) {
                            String num = phones.getString(numCol);
                            if (num != null && !num.trim().isEmpty()) {
                                vcf.append("TEL:").append(num.trim()).append("\r\n");
                            }
                        }
                    }
                }

                try (Cursor emails = cr.query(
                        ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                        new String[]{ContactsContract.CommonDataKinds.Email.ADDRESS},
                        ContactsContract.CommonDataKinds.Email.CONTACT_ID + " = ?",
                        new String[]{id}, null
                )) {
                    if (emails != null) {
                        int mailCol = emails.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Email.ADDRESS);
                        while (emails.moveToNext()) {
                            String mail = emails.getString(mailCol);
                            if (mail != null && !mail.trim().isEmpty()) {
                                vcf.append("EMAIL:").append(mail.trim()).append("\r\n");
                            }
                        }
                    }
                }

                vcf.append("END:VCARD\r\n");
                count++;
            }
        } catch (SecurityException ignored) {
            return null;
        }

        if (count == 0) return null;
        byte[] bytes = vcf.toString().getBytes(StandardCharsets.UTF_8);
        String sig = "CONTACTS:contacts_backup.vcf:" + bytes.length + ":" + count;
        return new BackupItem(BackupConfig.Category.CONTACTS, "contacts_backup.vcf", "text/vcard", null, bytes, sig);
    }

    private static Uri ensureSafFolder(Context ctx, Uri parentDocOrTreeUri, String folderName) throws Exception {
        ContentResolver cr = ctx.getContentResolver();
        Uri parentDocUri;
        if (DocumentsContract.isDocumentUri(ctx, parentDocOrTreeUri)) {
            parentDocUri = parentDocOrTreeUri;
        } else {
            String treeDocId = DocumentsContract.getTreeDocumentId(parentDocOrTreeUri);
            parentDocUri = DocumentsContract.buildDocumentUriUsingTree(parentDocOrTreeUri, treeDocId);
        }

        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                parentDocOrTreeUri,
                DocumentsContract.getDocumentId(parentDocUri)
        );
        try (Cursor c = cr.query(childrenUri,
                new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE},
                null, null, null)) {
            if (c != null) {
                while (c.moveToNext()) {
                    String name = c.getString(1);
                    String mime = c.getString(2);
                    if (folderName.equals(name) && DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                        return DocumentsContract.buildDocumentUriUsingTree(parentDocOrTreeUri, c.getString(0));
                    }
                }
            }
        }
        return DocumentsContract.createDocument(cr, parentDocUri, DocumentsContract.Document.MIME_TYPE_DIR, folderName);
    }

    private static long uploadToSaf(Context ctx, Uri safBackupRoot, BackupItem item) throws Exception {
        ContentResolver cr = ctx.getContentResolver();
        Uri treeUri = Uri.parse(BackupConfig.getSafUri(ctx));
        Uri catDir = ensureSafFolderFromTree(cr, treeUri, safBackupRoot, item.category.label);
        Uri targetFile = DocumentsContract.createDocument(cr, catDir, item.mimeType, item.displayName);
        if (targetFile == null) {
            throw new IllegalStateException("Failed to create document: " + item.displayName);
        }

        try (InputStream in = openItemStream(cr, item);
             OutputStream out = cr.openOutputStream(targetFile)) {
            if (in == null || out == null) {
                throw new IllegalStateException("Stream unavailable for " + item.displayName);
            }
            return copyStream(in, out);
        }
    }

    private static Uri ensureSafFolderFromTree(ContentResolver cr, Uri treeUri, Uri parentDocUri, String folderName) throws Exception {
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri,
                DocumentsContract.getDocumentId(parentDocUri)
        );
        try (Cursor c = cr.query(childrenUri,
                new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE},
                null, null, null)) {
            if (c != null) {
                while (c.moveToNext()) {
                    String name = c.getString(1);
                    String mime = c.getString(2);
                    if (folderName.equals(name) && DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                        return DocumentsContract.buildDocumentUriUsingTree(treeUri, c.getString(0));
                    }
                }
            }
        }
        return DocumentsContract.createDocument(cr, parentDocUri, DocumentsContract.Document.MIME_TYPE_DIR, folderName);
    }

    private static void ensureWebDavDir(Context ctx, String baseUrl, String path) {
        if (baseUrl == null || baseUrl.trim().isEmpty()) return;
        try {
            String normalized = baseUrl.endsWith("/") ? baseUrl : baseUrl + "/";
            URL url = new URL(normalized + path);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("MKCOL");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            applyWebDavAuth(ctx, conn);
            conn.getResponseCode();
            conn.disconnect();
        } catch (Exception ignored) {
            // Directory may already exist; PUT will surface real errors.
        }
    }

    private static void applyWebDavAuth(Context ctx, HttpURLConnection conn) {
        String user = BackupConfig.getWebDavUser(ctx);
        String token = BackupConfig.getWebDavToken(ctx);
        if (!user.isEmpty() || !token.isEmpty()) {
            String creds = user + ":" + token;
            String auth = Base64.encodeToString(creds.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
            conn.setRequestProperty("Authorization", "Basic " + auth);
        }
    }

    private static long uploadToWebDav(Context ctx, BackupItem item) throws Exception {
        String baseUrl = BackupConfig.getWebDavUrl(ctx);
        String normalized = baseUrl.endsWith("/") ? baseUrl : baseUrl + "/";
        ensureWebDavDir(ctx, baseUrl, ROOT_FOLDER + "/" + item.category.label);

        String encodedName = URLEncoder.encode(item.displayName, "UTF-8").replace("+", "%20");
        URL url = new URL(normalized + ROOT_FOLDER + "/" + item.category.label + "/" + encodedName);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("PUT");
        conn.setDoOutput(true);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("Content-Type", item.mimeType);
        applyWebDavAuth(ctx, conn);

        long bytes;
        try (InputStream in = openItemStream(ctx.getContentResolver(), item);
             OutputStream out = conn.getOutputStream()) {
            if (in == null) {
                throw new IllegalStateException("Stream unavailable for " + item.displayName);
            }
            bytes = copyStream(in, out);
        }
        int code = conn.getResponseCode();
        conn.disconnect();
        if (code < 200 || code >= 300) {
            throw new IllegalStateException("WebDAV HTTP " + code);
        }
        return bytes;
    }

    private static InputStream openItemStream(ContentResolver cr, BackupItem item) throws Exception {
        if (item.inlineBytes != null) {
            return new ByteArrayInputStream(item.inlineBytes);
        }
        return cr.openInputStream(item.sourceUri);
    }

    private static long copyStream(InputStream in, OutputStream out) throws Exception {
        byte[] buf = new byte[16384];
        long total = 0L;
        int read;
        while ((read = in.read(buf)) != -1) {
            out.write(buf, 0, read);
            total += read;
        }
        out.flush();
        return total;
    }

    private static String formatBytes(long bytes) {
        if (bytes >= 1073741824L) {
            return String.format(Locale.US, "%.2f GiB", bytes / 1073741824.0);
        }
        if (bytes >= 1048576L) {
            return String.format(Locale.US, "%.1f MiB", bytes / 1048576.0);
        }
        if (bytes >= 1024L) {
            return String.format(Locale.US, "%.1f KiB", bytes / 1024.0);
        }
        return bytes + " B";
    }
}
