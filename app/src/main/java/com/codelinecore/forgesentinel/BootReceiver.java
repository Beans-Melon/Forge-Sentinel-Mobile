package com.codelinecore.forgesentinel;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Restarts SentinelService after device reboot when auto-start on boot is enabled.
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
    }
}
