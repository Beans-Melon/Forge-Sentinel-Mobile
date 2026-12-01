package com.codelinecore.forgesentinel;

import android.util.Base64;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Dependency-free SMTP over SSL/TLS (port 465) client for dispatching intruder evidence
 * (text report + front/rear photos + 5s video) directly to the user's configured email.
 */
final class EmailSender {
    private EmailSender() {}

    static void sendWithAttachments(
            String smtpHost,
            int smtpPort,
            String username,
            String appPassword,
            String toEmail,
            String subject,
            String bodyText,
            List<File> attachments
    ) throws Exception {
        if (smtpHost == null || smtpHost.trim().isEmpty()
                || username == null || username.trim().isEmpty()
                || appPassword == null || appPassword.isEmpty()
                || toEmail == null || toEmail.trim().isEmpty()) {
            throw new IllegalStateException("SMTP configuration incomplete.");
        }

        SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        try (SSLSocket socket = (SSLSocket) factory.createSocket(smtpHost.trim(), smtpPort)) {
            socket.setSoTimeout(25000);
            BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            OutputStream out = socket.getOutputStream();

            expectCode(reader, 220);
            sendCmd(out, "EHLO forgesentinel.local");
            readMultiline(reader, 250);

            sendCmd(out, "AUTH LOGIN");
            expectCode(reader, 334);
            sendCmd(out, Base64.encodeToString(username.trim().getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
            expectCode(reader, 334);
            sendCmd(out, Base64.encodeToString(appPassword.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
            expectCode(reader, 235);

            sendCmd(out, "MAIL FROM:<" + username.trim() + ">");
            expectCode(reader, 250);
            sendCmd(out, "RCPT TO:<" + toEmail.trim() + ">");
            expectCode(reader, 250);
            sendCmd(out, "DATA");
            expectCode(reader, 354);

            String boundary = "----=_ForgeSentinel_" + System.currentTimeMillis();
            StringBuilder headers = new StringBuilder();
            headers.append("From: Forge Sentinel <").append(username.trim()).append(">\r\n");
            headers.append("To: <").append(toEmail.trim()).append(">\r\n");
            headers.append("Subject: ").append(subject).append("\r\n");
            headers.append("MIME-Version: 1.0\r\n");
            headers.append("Content-Type: multipart/mixed; boundary=\"").append(boundary).append("\"\r\n\r\n");

            headers.append("--").append(boundary).append("\r\n");
            headers.append("Content-Type: text/plain; charset=UTF-8\r\n");
            headers.append("Content-Transfer-Encoding: 8bit\r\n\r\n");
            headers.append(bodyText).append("\r\n\r\n");
            out.write(headers.toString().getBytes(StandardCharsets.UTF_8));

            if (attachments != null) {
                for (File f : attachments) {
                    if (f == null || !f.exists() || f.length() == 0) continue;
                    String mime = guessMime(f.getName());
                    String partHeader = "--" + boundary + "\r\n"
                            + "Content-Type: " + mime + "; name=\"" + f.getName() + "\"\r\n"
                            + "Content-Disposition: attachment; filename=\"" + f.getName() + "\"\r\n"
                            + "Content-Transfer-Encoding: base64\r\n\r\n";
                    out.write(partHeader.getBytes(StandardCharsets.UTF_8));

                    byte[] fileBytes = readBytes(f);
                    String b64 = Base64.encodeToString(fileBytes, Base64.CRLF);
                    out.write(b64.getBytes(StandardCharsets.US_ASCII));
                    out.write("\r\n".getBytes(StandardCharsets.US_ASCII));
                }
            }

            out.write(("--" + boundary + "--\r\n.\r\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
            expectCode(reader, 250);

            sendCmd(out, "QUIT");
        }
    }

    private static String guessMime(String name) {
        String lower = name.toLowerCase();
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".mp4")) return "video/mp4";
        if (lower.endsWith(".txt")) return "text/plain";
        return "application/octet-stream";
    }

    private static byte[] readBytes(File f) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        try (FileInputStream fis = new FileInputStream(f)) {
            int r;
            while ((r = fis.read(buf)) != -1) {
                bos.write(buf, 0, r);
            }
        }
        return bos.toByteArray();
    }

    private static void sendCmd(OutputStream out, String cmd) throws Exception {
        out.write((cmd + "\r\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private static void expectCode(BufferedReader reader, int expected) throws Exception {
        String line = reader.readLine();
        if (line == null || !line.startsWith(String.valueOf(expected))) {
            throw new IllegalStateException("SMTP error (expected " + expected + "): " + line);
        }
    }

    private static void readMultiline(BufferedReader reader, int expected) throws Exception {
        String line;
        while ((line = reader.readLine()) != null) {
            if (!line.startsWith(String.valueOf(expected))) {
                throw new IllegalStateException("SMTP error: " + line);
            }
            if (line.length() >= 4 && line.charAt(3) == ' ') {
                break;
            }
        }
    }
}
