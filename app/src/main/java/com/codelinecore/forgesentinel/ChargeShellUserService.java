package com.codelinecore.forgesentinel;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Unified Shizuku UserService running under ADB shell privileges (UID 2000, zero root).
 * Strictly whitelists safe Forge Sentinel commands:
 * - Charge Sentinel pass-through toggle
 * - FS Uninstaller silent package uninstall / freeze / unfreeze
 * - Overview Boost real force-stop & system cache trim
 * - Shell UID verification
 */
public class ChargeShellUserService extends IChargeShellService.Stub {

    private static final String SELF_PKG = "com.codelinecore.forgesentinel";

    @Override
    public void destroy() {
        System.exit(0);
    }

    @Override
    public String execCommand(String command) {
        if (command == null) return "";
        String cmd = command.trim();
        if (!isWhitelisted(cmd)) {
            return "ERR:blocked";
        }
        try {
            Process p = new ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start();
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

    private static boolean isWhitelisted(String cmd) {
        if ("settings put system pass_through 1".equals(cmd)
                || "settings put system pass_through 0".equals(cmd)
                || "settings get system pass_through".equals(cmd)
                || "id -u".equals(cmd)
                || "pm trim-caches 999999999999".equals(cmd)) {
            return true;
        }
        return isSafePkgCommand(cmd, "pm uninstall --user 0 ")
                || isSafePkgCommand(cmd, "pm uninstall ")
                || isSafePkgCommand(cmd, "pm disable-user --user 0 ")
                || isSafePkgCommand(cmd, "pm enable ")
                || isSafePkgCommand(cmd, "am force-stop ");
    }

    private static boolean isSafePkgCommand(String cmd, String prefix) {
        if (!cmd.startsWith(prefix)) return false;
        String pkg = cmd.substring(prefix.length()).trim();
        if (pkg.isEmpty() || SELF_PKG.equals(pkg)) return false;
        return pkg.matches("[a-zA-Z0-9._]+");
    }
}
