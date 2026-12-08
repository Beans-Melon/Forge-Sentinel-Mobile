package com.codelinecore.forgesentinel;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

import rikka.shizuku.Shizuku;

/**
 * App-wide Singleton Shizuku Lifecycle, Permission & Privileged Shell Engine for Forge Sentinel Mobile.
 * Powers FS Uninstaller (1-click silent batch uninstall), Overview Boost (force-stop & cache trim),
 * and Charge Sentinel (pass-through control) with zero root calls.
 */
public final class ShizukuManager {

    public static final String SHIZUKU_PACKAGE = "moe.shizuku.privileged.api";
    public static final int REQ_SHIZUKU_PERMISSION = 6103;

    public enum Status {
        ACTIVE,
        PERMISSION_NEEDED,
        NOT_RUNNING,
        NOT_INSTALLED
    }

    public interface StatusListener {
        void onShizukuStatusChanged(Status status);
    }

    private static volatile ShizukuManager instance;

    public static ShizukuManager getInstance(Context context) {
        if (instance == null) {
            synchronized (ShizukuManager.class) {
                if (instance == null) {
                    instance = new ShizukuManager(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    private final Context appContext;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Set<StatusListener> listeners = new CopyOnWriteArraySet<>();

    private volatile IChargeShellService shellService;
    private volatile boolean userServiceBound = false;
    private boolean initialized = false;

    private final Shizuku.UserServiceArgs serviceArgs = new Shizuku.UserServiceArgs(
            new ComponentName("com.codelinecore.forgesentinel", ChargeShellUserService.class.getName()))
            .daemon(false)
            .processNameSuffix("sentinel_shizuku")
            .debuggable(false)
            .version(3);

    private final ServiceConnection serviceConn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            shellService = IChargeShellService.Stub.asInterface(service);
            userServiceBound = true;
            notifyAllListeners();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            shellService = null;
            userServiceBound = false;
            notifyAllListeners();
        }
    };

    private final Shizuku.OnBinderReceivedListener binderReceivedListener = () -> {
        if (isPermissionGranted()) {
            bindShellService();
        }
        notifyAllListeners();
    };

    private final Shizuku.OnBinderDeadListener binderDeadListener = () -> {
        shellService = null;
        userServiceBound = false;
        notifyAllListeners();
    };

    private final Shizuku.OnRequestPermissionResultListener permissionListener = (requestCode, grantResult) -> {
        if (requestCode == REQ_SHIZUKU_PERMISSION) {
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                bindShellService();
            }
            notifyAllListeners();
        }
    };

    public ShizukuManager(Context context) {
        this.appContext = context.getApplicationContext();
    }

    public synchronized void ensureInitialized() {
        if (initialized) return;
        initialized = true;
        try {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener);
            Shizuku.addBinderDeadListener(binderDeadListener);
            Shizuku.addRequestPermissionResultListener(permissionListener);
            if (isBinderAlive() && isPermissionGranted()) {
                bindShellService();
            }
        } catch (Throwable ignored) {}
    }

    public void addListener(StatusListener listener) {
        ensureInitialized();
        if (listener != null) {
            listeners.add(listener);
            Status current = getStatus();
            mainHandler.post(() -> listener.onShizukuStatusChanged(current));
        }
    }

    public void removeListener(StatusListener listener) {
        if (listener != null) listeners.remove(listener);
    }

    /** Backwards-compatible helper for Activity lifecycle. */
    public void start(StatusListener statusListener) {
        addListener(statusListener);
    }

    /** Backwards-compatible helper; removes listener without tearing down singleton binder. */
    public void stop() {
        // Singleton stays alive across Activities; individual listeners use removeListener().
    }

    public boolean isShizukuInstalled() {
        try {
            appContext.getPackageManager().getPackageInfo(SHIZUKU_PACKAGE, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    public boolean isBinderAlive() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public boolean isPermissionGranted() {
        try {
            return isBinderAlive() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public boolean isSilentReady() {
        return isPermissionGranted() && userServiceBound && shellService != null;
    }

    public int getShizukuUid() {
        try {
            return isBinderAlive() ? Shizuku.getUid() : -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    public int getShizukuVersion() {
        try {
            return isBinderAlive() ? Shizuku.getVersion() : -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    public Status getStatus() {
        if (!isShizukuInstalled()) return Status.NOT_INSTALLED;
        if (!isBinderAlive()) return Status.NOT_RUNNING;
        if (!isPermissionGranted()) return Status.PERMISSION_NEEDED;
        return Status.ACTIVE;
    }

    public void bindShellService() {
        try {
            if (!userServiceBound && isBinderAlive() && isPermissionGranted()) {
                Shizuku.bindUserService(serviceArgs, serviceConn);
            }
        } catch (Throwable ignored) {}
    }

    public void requestPermission(Activity activity) {
        try {
            if (isBinderAlive() && !isPermissionGranted()) {
                Shizuku.requestPermission(REQ_SHIZUKU_PERMISSION);
            } else if (isPermissionGranted()) {
                bindShellService();
                Toast.makeText(activity, "Shizuku is already authorized & active.", Toast.LENGTH_SHORT).show();
            } else {
                openShizukuApp(activity);
            }
        } catch (Throwable e) {
            Toast.makeText(activity, "Could not request Shizuku permission.", Toast.LENGTH_SHORT).show();
        }
    }

    public void requestPermissionOrOpen(Activity activity) {
        Status s = getStatus();
        if (s == Status.PERMISSION_NEEDED) {
            requestPermission(activity);
        } else {
            ShizukuHubDialog.show(activity);
        }
    }

    public void openShizukuApp(Activity activity) {
        Intent launch = activity.getPackageManager().getLaunchIntentForPackage(SHIZUKU_PACKAGE);
        if (launch != null) {
            activity.startActivity(launch);
        } else {
            openInstallShizuku(activity);
        }
    }

    public void openInstallShizuku(Activity activity) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + SHIZUKU_PACKAGE)));
        } catch (Exception e) {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/RikkaApps/Shizuku/releases")));
        }
    }

    public void openDeveloperOptions(Activity activity) {
        try {
            activity.startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
        } catch (Exception e) {
            activity.startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    /** Silently uninstalls a package via Shizuku UserService. Call off main thread. Returns null on success. */
    public String uninstallSilently(String packageName) {
        if (!ensureBoundSync()) return "Shizuku service not bound";
        try {
            String out = shellService.execCommand("pm uninstall " + packageName);
            if (out != null && out.toLowerCase(Locale.US).contains("success")) return null;
            String outUser0 = shellService.execCommand("pm uninstall --user 0 " + packageName);
            if (outUser0 != null && outUser0.toLowerCase(Locale.US).contains("success")) return null;
            return (outUser0 != null && !outUser0.isEmpty()) ? outUser0 : (out != null ? out : "Uninstall failed");
        } catch (Throwable e) {
            return e.getMessage() != null ? e.getMessage() : "Shizuku IPC error";
        }
    }

    /** Silently force-stops a background package via Shizuku. Call off main thread. */
    public boolean forceStopPackage(String packageName) {
        if (!ensureBoundSync()) return false;
        try {
            String out = shellService.execCommand("am force-stop " + packageName);
            return out != null && !out.startsWith("ERR:");
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Trims system-wide app caches via Shizuku. Call off main thread. */
    public boolean trimAllCaches() {
        if (!ensureBoundSync()) return false;
        try {
            String out = shellService.execCommand("pm trim-caches 999999999999");
            return out != null && !out.startsWith("ERR:");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean ensureBoundSync() {
        if (isSilentReady()) return true;
        if (!isPermissionGranted()) return false;
        bindShellService();
        int tries = 0;
        while (!isSilentReady() && tries < 15) {
            try { Thread.sleep(100L); } catch (InterruptedException ignored) { break; }
            tries++;
        }
        return isSilentReady();
    }

    private void notifyAllListeners() {
        Status current = getStatus();
        mainHandler.post(() -> {
            for (StatusListener l : listeners) {
                l.onShizukuStatusChanged(current);
            }
        });
    }
}
