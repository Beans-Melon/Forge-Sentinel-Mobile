package com.codelinecore.forgesentinel;

import android.app.admin.DeviceAdminReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.UserHandle;

/**
 * Listens for failed and successful lockscreen unlock attempts via Android Device Admin.
 * Triggers IntruderCaptureService after 3 consecutive failed attempts (configurable).
 */
public class IntruderAdminReceiver extends DeviceAdminReceiver {
    @Override
    public void onPasswordFailed(Context context, Intent intent, UserHandle user) {
        super.onPasswordFailed(context, intent, user);
        if (!IntruderConfig.isGuardEnabled(context)) {
            return;
        }
        int attempts = IntruderConfig.incrementFailedAttempts(context);
        int threshold = IntruderConfig.getThreshold(context);
        if (attempts >= threshold && attempts % threshold == 0) {
            Intent svc = new Intent(context, IntruderCaptureService.class);
            svc.putExtra(IntruderCaptureService.EXTRA_ATTEMPTS, attempts);
            svc.putExtra(IntruderCaptureService.EXTRA_SIMULATED, false);
            context.startForegroundService(svc);
        }
    }

    @Override
    public void onPasswordSucceeded(Context context, Intent intent, UserHandle user) {
        super.onPasswordSucceeded(context, intent, user);
        IntruderConfig.resetFailedAttempts(context);
    }
}
