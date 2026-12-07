package com.codelinecore.forgesentinel;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Restarts SentinelService after device reboot when auto-start on boot is enabled,
 * and checks for SIM-swap changes when SIM-Watch is armed.
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            return;
        }
        if (SentinelService.isStartOnBootEnabled(context) && SentinelService.wasBackgroundEnabled(context)) {
            context.startForegroundService(new Intent(context, SentinelService.class));
        }
        com.codelinecore.forgesentinel.notebook.EmailDispatchScheduler.rescheduleAllFromBoot(context);
        if (IntruderConfig.isSimWatchEnabled(context) && IntruderConfig.isGuardEnabled(context)) {
            String saved = IntruderConfig.getSavedSimSignature(context);
            String current = IntruderConfig.currentSimSignature(context);
            if (!saved.isEmpty() && !saved.equals(current)) {
                Intent svc = new Intent(context, IntruderCaptureService.class);
                svc.putExtra(IntruderCaptureService.EXTRA_ATTEMPTS, 1);
                svc.putExtra(IntruderCaptureService.EXTRA_SIMULATED, false);
                context.startForegroundService(svc);
            }
        }
    }
}
