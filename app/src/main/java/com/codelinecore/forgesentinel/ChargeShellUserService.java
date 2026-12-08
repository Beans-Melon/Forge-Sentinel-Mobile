package com.codelinecore.forgesentinel;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Shizuku UserService running under ADB shell privileges (no root) to toggle
 * system pass-through charging settings cleanly.
 */
public class ChargeShellUserService extends IChargeShellService.Stub {

    @Override
    public void destroy() {
        System.exit(0);
    }

    @Override
    public String execCommand(String command) {
        if (command == null) return "";
        // Whitelist strictly to system pass_through get/put and safe package uninstall commands
        boolean allowed = "settings put system pass_through 1".equals(command)
                || "settings put system pass_through 0".equals(command)
                || "settings get system pass_through".equals(command)
                || isSafePmUninstall(command);
        if (!allowed) {
            return "ERR:blocked";
        }
        try {
            Process p = new ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start();
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(line);
                }
            }
            p.waitFor();
            return sb.toString().trim();
        } catch (Exception e) {
            return "ERR:" + e.getMessage();
        }
    }

    private static boolean isSafePmUninstall(String cmd) {
        String pkg;
        if (cmd.startsWith("pm uninstall --user 0 ")) {
            pkg = cmd.substring("pm uninstall --user 0 ".length()).trim();
        } else if (cmd.startsWith("pm uninstall ")) {
            pkg = cmd.substring("pm uninstall ".length()).trim();
        } else {
            return false;
        }
        if (pkg.isEmpty() || "com.codelinecore.forgesentinel".equals(pkg)) return false;
        return pkg.matches("[a-zA-Z0-9._]+");
    }
}
