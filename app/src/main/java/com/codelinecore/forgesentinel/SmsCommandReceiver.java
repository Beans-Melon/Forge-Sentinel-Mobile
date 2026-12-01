package com.codelinecore.forgesentinel;

import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;
import android.telephony.SmsMessage;

import java.util.Locale;

/**
 * Listens for incoming SMS messages containing the user's predetermined secret password
 * to remotely trigger a loud alarm beep, lock down the phone, or capture & email evidence.
 *
 * Supported SMS formats:
 *   <SECRET_PASSWORD> BEEP   (or just <SECRET_PASSWORD>) -> Loud max-volume alarm beep
 *   <SECRET_PASSWORD> LOCK   -> Locks device immediately + Lockdown mode + Intruder capture
 *   <SECRET_PASSWORD> LOCATE -> Captures GPS + front/rear photos + 5s video & emails alert
 */
public class SmsCommandReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) {
            return;
        }
        String secret = IntruderConfig.getEmergencyPassword(context);
        if (secret.isEmpty()) {
            return;
        }

        SmsMessage[] messages = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (messages == null) return;

        for (SmsMessage msg : messages) {
            if (msg == null || msg.getMessageBody() == null) continue;
            String body = msg.getMessageBody().trim();
            if (!matchesSecret(body, secret)) continue;

            String upper = body.toUpperCase(Locale.US);
            if (upper.contains("LOCK")) {
                IntruderConfig.setLockdownActive(context, true);
                DevicePolicyManager dpm = (DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
                if (dpm != null && IntruderConfig.isDeviceAdminActive(context)) {
                    dpm.lockNow();
                }
                startCapture(context, IntruderConfig.getThreshold(context));
                context.startForegroundService(new Intent(context, AlarmBeepService.class));
            } else if (upper.contains("LOCATE")) {
                startCapture(context, 1);
            } else {
                // Default / BEEP command
                context.startForegroundService(new Intent(context, AlarmBeepService.class));
            }
        }
    }

    private static boolean matchesSecret(String body, String secret) {
        if (body.equals(secret)) return true;
        return body.startsWith(secret + " ");
    }

    private static void startCapture(Context context, int attempts) {
        Intent svc = new Intent(context, IntruderCaptureService.class);
        svc.putExtra(IntruderCaptureService.EXTRA_ATTEMPTS, attempts);
        svc.putExtra(IntruderCaptureService.EXTRA_SIMULATED, false);
        context.startForegroundService(svc);
    }
}
