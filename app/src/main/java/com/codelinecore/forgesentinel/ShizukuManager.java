package com.codelinecore.forgesentinel;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.widget.Toast;

import java.util.Locale;

import rikka.shizuku.Shizuku;

/**
 * Dedicated Shizuku Lifecycle, Permission & Silent Command Manager for Forge Sentinel Mobile.
 * Uses sticky binder listeners and a whitelisted UserService (ChargeShellUserService)
 * for zero-root, Play Store-compliant privileged batch uninstallation.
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

    private final Context appContext;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private StatusListener listener;

    private IChargeShellService shellService;
    private boolean userServiceBound = false;
    private boolean started = false;

    private final Shizuku.UserServiceArgs serviceArgs = new Shizuku.UserServiceArgs(
            new ComponentName("com.codelinecore.forgesentinel", ChargeShellUserService.class.getName()))
            .daemon(false)
            .processNameSuffix("uninstaller_shell")
            .debuggable(false)
            .version(2);

    private final ServiceConnection serviceConn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            shellService = IChargeShellService.Stub.asInterface(service);
            userServiceBound = true;
            notifyListener();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            shellService = null;
            userServiceBound = false;
            notifyListener();
        }
    };

    private final Shizuku.OnBinderReceivedListener binderReceivedListener = () -> {
        if (isPermissionGranted()) {
            bindShellService();
        }
        notifyListener();
    };

    private final Shizuku.OnBinderDeadListener binderDeadListener = () -> {
        shellService = null;
        userServiceBound = false;
        notifyListener();
    };

    private final Shizuku.OnRequestPermissionResultListener permissionListener = (requestCode, grantResult) -> {
        if (requestCode == REQ_SHIZUKU_PERMISSION) {
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                bindShellService();
            }
            notifyListener();
        }
    };

    public ShizukuManager(Context context) {
        this.appContext = context.getApplicationContext();
    }

    public void start(StatusListener statusListener) {
        this.listener = statusListener;
        if (started) {
            notifyListener();
            return;
        }
        started = true;
        try {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener);
            Shizuku.addBinderDeadListener(binderDeadListener);
            Shizuku.addRequestPermissionResultListener(permissionListener);
            if (isBinderAlive() && isPermissionGranted()) {
                bindShellService();
            }
        } catch (Throwable ignored) {}
        notifyListener();
    }

    public void stop() {
        if (!started) return;
        started = false;
        listener = null;
        try {
            Shizuku.removeBinderReceivedListener(binderReceivedListener);
            Shizuku.removeBinderDeadListener(binderDeadListener);
            Shizuku.removeRequestPermissionResultListener(permissionListener);
            if (userServiceBound) {
                Shizuku.unbindUserService(serviceArgs, serviceConn, true);
                userServiceBound = false;
            }
        } catch (Throwable ignored) {}
        shellService = null;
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

    public void requestPermissionOrOpen(Activity activity) {
        Status s = getStatus();
        if (s == Status.ACTIVE) {
            if (!userServiceBound) bindShellService();
            Toast.makeText(activity, "Shizuku is active — 1-click silent batch uninstall ready.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (s == Status.PERMISSION_NEEDED) {
            try {
                Shizuku.requestPermission(REQ_SHIZUKU_PERMISSION);
            } catch (Throwable e) {
                Toast.makeText(activity, "Could not request Shizuku permission.", Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if (s == Status.NOT_RUNNING) {
            Intent launch = activity.getPackageManager().getLaunchIntentForPackage(SHIZUKU_PACKAGE);
            if (launch != null) {
                activity.startActivity(launch);
                Toast.makeText(activity, "Start Shizuku service, then return to FS Uninstaller.", Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(activity, "Open Shizuku and start the service for silent uninstall.", Toast.LENGTH_LONG).show();
            }
            return;
        }
        Toast.makeText(activity, "Install & start Shizuku for 1-click silent batch uninstall.", Toast.LENGTH_LONG).show();
    }

    /**
     * Silently uninstalls a package via Shizuku UserService. Must be called off the main thread.
     * Returns null on success, or an error string on failure.
     */
    public String uninstallSilently(String packageName) {
        if (shellService == null) {
            return "Shizuku service not bound";
        }
        try {
            String out = shellService.execCommand("pm uninstall " + packageName);
            if (out != null && out.toLowerCase(Locale.US).contains("success")) {
                return null;
            }
            String outUser0 = shellService.execCommand("pm uninstall --user 0 " + packageName);
            if (outUser0 != null && outUser0.toLowerCase(Locale.US).contains("success")) {
                return null;
            }
            return (outUser0 != null && !outUser0.isEmpty()) ? outUser0 : (out != null ? out : "Uninstall failed");
        } catch (Throwable e) {
            return e.getMessage() != null ? e.getMessage() : "Shizuku IPC error";
        }
    }

    private void notifyListener() {
        StatusListener l = this.listener;
        if (l == null) return;
        Status current = getStatus();
        mainHandler.post(() -> l.onShizukuStatusChanged(current));
    }
}
