package com.codelinecore.forgesentinel;

import android.app.AppOpsManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Process;

import java.io.File;
import java.io.FileInputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Storage & performance utilities: exact MD5 duplicate finder, empty folder & temp cleaner,
 * and UsageStatsManager screen-time insights.
 */
final class StorageOptimizer {
    static final class DuplicateGroup {
        final String md5;
        final long fileSize;
        final List<File> files;

        DuplicateGroup(String md5, long fileSize, List<File> files) {
            this.md5 = md5;
            this.fileSize = fileSize;
            this.files = files;
        }

        long reclaimableBytes() {
            return fileSize * Math.max(0, files.size() - 1);
        }
    }

    static final class JunkReport {
        final List<File> tempFiles;
        final List<File> emptyDirs;
        final long tempBytes;

        JunkReport(List<File> tempFiles, List<File> emptyDirs, long tempBytes) {
            this.tempFiles = tempFiles;
            this.emptyDirs = emptyDirs;
            this.tempBytes = tempBytes;
        }
    }

    static final class AppUsageEntry {
        final String label;
        final String packageName;
        final long foregroundMinutes;

        AppUsageEntry(String label, String packageName, long foregroundMinutes) {
            this.label = label;
            this.packageName = packageName;
            this.foregroundMinutes = foregroundMinutes;
        }
    }

    private StorageOptimizer() {}

    static List<DuplicateGroup> findDuplicates(File root, int maxFiles) {
        if (root == null || !root.exists() || !root.canRead()) {
            return Collections.emptyList();
        }
        Map<Long, List<File>> bySize = new HashMap<>();
        int[] count = {0};
        collectFiles(root, bySize, count, maxFiles);

        List<DuplicateGroup> groups = new ArrayList<>();
        for (Map.Entry<Long, List<File>> e : bySize.entrySet()) {
            if (e.getValue().size() < 2) continue;
            Map<String, List<File>> byHash = new HashMap<>();
            for (File f : e.getValue()) {
                String hash = md5File(f);
                if (hash == null) continue;
                byHash.computeIfAbsent(hash, k -> new ArrayList<>()).add(f);
            }
            for (Map.Entry<String, List<File>> h : byHash.entrySet()) {
                if (h.getValue().size() >= 2) {
                    h.getValue().sort((a, b) -> Long.compare(b.lastModified(), a.lastModified()));
                    groups.add(new DuplicateGroup(h.getKey(), e.getKey(), h.getValue()));
                }
            }
        }
        groups.sort((a, b) -> Long.compare(b.reclaimableBytes(), a.reclaimableBytes()));
        return groups;
    }

    static long deleteDuplicatesKeepNewest(List<DuplicateGroup> groups) {
        long freed = 0L;
        for (DuplicateGroup g : groups) {
            for (int i = 1; i < g.files.size(); i++) {
                File f = g.files.get(i);
                long len = f.length();
                if (f.delete()) {
                    freed += len;
                }
            }
        }
        return freed;
    }

    static JunkReport scanJunkAndEmptyDirs(File root) {
        List<File> tempFiles = new ArrayList<>();
        List<File> emptyDirs = new ArrayList<>();
        long[] tempBytes = {0L};
        if (root != null && root.exists() && root.canRead()) {
            scanJunkRecursive(root, tempFiles, emptyDirs, tempBytes);
        }
        return new JunkReport(tempFiles, emptyDirs, tempBytes[0]);
    }

    static int cleanJunk(JunkReport report) {
        int removed = 0;
        for (File f : report.tempFiles) {
            if (f.delete()) removed++;
        }
        for (int i = report.emptyDirs.size() - 1; i >= 0; i--) {
            File d = report.emptyDirs.get(i);
            File[] children = d.listFiles();
            if (children != null && children.length == 0 && d.delete()) {
                removed++;
            }
        }
        return removed;
    }

    static boolean hasUsageStatsPermission(Context ctx) {
        AppOpsManager appOps = (AppOpsManager) ctx.getSystemService(Context.APP_OPS_SERVICE);
        if (appOps == null) return false;
        int mode = appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.getPackageName());
        return mode == AppOpsManager.MODE_ALLOWED;
    }

    static List<AppUsageEntry> getTodayUsage(Context ctx, int limit) {
        if (!hasUsageStatsPermission(ctx)) return Collections.emptyList();
        UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
        if (usm == null) return Collections.emptyList();

        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        long start = cal.getTimeInMillis();
        long end = System.currentTimeMillis();

        List<UsageStats> stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end);
        if (stats == null || stats.isEmpty()) return Collections.emptyList();

        PackageManager pm = ctx.getPackageManager();
        Map<String, Long> totals = new HashMap<>();
        for (UsageStats u : stats) {
            long ms = u.getTotalTimeInForeground();
            if (ms < 60000L) continue;
            totals.merge(u.getPackageName(), ms, Long::sum);
        }

        List<AppUsageEntry> out = new ArrayList<>();
        for (Map.Entry<String, Long> e : totals.entrySet()) {
            String pkg = e.getKey();
            String label = pkg;
            try {
                label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
            } catch (Exception ignored) {}
            out.add(new AppUsageEntry(label, pkg, e.getValue() / 60000L));
        }
        out.sort((a, b) -> Long.compare(b.foregroundMinutes, a.foregroundMinutes));
        return out.size() > limit ? out.subList(0, limit) : out;
    }

    private static void collectFiles(File dir, Map<Long, List<File>> bySize, int[] count, int maxFiles) {
        if (count[0] >= maxFiles) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File f : children) {
            if (count[0] >= maxFiles) break;
            String name = f.getName();
            if (name.startsWith(".")) continue;
            if (f.isDirectory()) {
                if ("Android".equals(name)) continue;
                collectFiles(f, bySize, count, maxFiles);
            } else if (f.length() > 0) {
                count[0]++;
                bySize.computeIfAbsent(f.length(), k -> new ArrayList<>()).add(f);
            }
        }
    }

    private static void scanJunkRecursive(File dir, List<File> tempFiles, List<File> emptyDirs, long[] tempBytes) {
        File[] children = dir.listFiles();
        if (children == null) return;
        String dirName = dir.getName();
        if (dirName.startsWith(".") || "Android".equals(dirName)) return;

        if (children.length == 0) {
            emptyDirs.add(dir);
            return;
        }
        for (File f : children) {
            if (f.isDirectory()) {
                scanJunkRecursive(f, tempFiles, emptyDirs, tempBytes);
            } else {
                String lower = f.getName().toLowerCase(Locale.US);
                if (f.length() == 0 || lower.endsWith(".tmp") || lower.endsWith(".temp") || lower.endsWith(".bak")) {
                    tempFiles.add(f);
                    tempBytes[0] += f.length();
                }
            }
        }
    }

    private static String md5File(File f) {
        try (FileInputStream fis = new FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] buf = new byte[16384];
            int r;
            while ((r = fis.read(buf)) != -1) {
                md.update(buf, 0, r);
            }
            byte[] d = md.digest();
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) {
                sb.append(String.format(Locale.US, "%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }
}
