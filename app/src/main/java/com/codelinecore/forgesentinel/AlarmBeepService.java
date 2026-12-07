package com.codelinecore.forgesentinel;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.os.IBinder;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Foreground service that maximizes alarm volume and plays a loud alternating siren
 * on demand (triggered locally or via SMS secret command), bypassing Silent/Vibrate mode.
 */
public class AlarmBeepService extends Service {
    static final String ACTION_STOP = "com.codelinecore.forgesentinel.ACTION_STOP_BEEP";
    private static final String CHANNEL_ID = "fs_alarm_beep";
    private static final int NOTIF_ID = 3003;
    private static final int MAX_DURATION_MS = 60000;

    static volatile boolean ringing = false;
    private final AtomicBoolean stopFlag = new AtomicBoolean(false);
    private Thread toneThread;

    @Override
    public void onCreate() {
        super.onCreate();
        ensureChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopAlarm();
            return START_NOT_STICKY;
        }

        if (ringing) {
            return START_NOT_STICKY;
        }

        ringing = true;
        stopFlag.set(false);
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, n);
        }

        toneThread = new Thread(this::playLoudSirenLoop, "fs-alarm-beep");
        toneThread.start();
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        stopFlag.set(true);
        ringing = false;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void stopAlarm() {
        stopFlag.set(true);
        ringing = false;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void playLoudSirenLoop() {
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am != null) {
            try {
                int max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM);
                am.setStreamVolume(AudioManager.STREAM_ALARM, max, 0);
            } catch (SecurityException ignored) {}
        }

        int sampleRate = 44100;
        int chunkSamples = sampleRate / 4; // 250ms alternating tones
        short[] toneHigh = buildTone(sampleRate, chunkSamples, 3400.0);
        short[] toneLow = buildTone(sampleRate, chunkSamples, 2700.0);

        AudioTrack track = null;
        try {
            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setBufferSizeInBytes(chunkSamples * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();

            track.play();
            long startMs = System.currentTimeMillis();
            boolean high = true;
            while (!stopFlag.get() && (System.currentTimeMillis() - startMs) < MAX_DURATION_MS) {
                short[] buf = high ? toneHigh : toneLow;
                track.write(buf, 0, buf.length);
                high = !high;
            }
        } catch (Exception ignored) {
        } finally {
            if (track != null) {
                try {
                    track.stop();
                } catch (Exception ignored) {}
                track.release();
            }
            ringing = false;
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    private static short[] buildTone(int sampleRate, int count, double freqHz) {
        short[] out = new short[count];
        for (int i = 0; i < count; i++) {
            double angle = 2.0 * Math.PI * i * freqHz / sampleRate;
            out[i] = (short) (Math.sin(angle) * Short.MAX_VALUE);
        }
        return out;
    }

    private Notification buildNotification() {
        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(
                this, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stopIntent = new Intent(this, AlarmBeepService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(
                this, 2, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_fs)
                .setContentTitle("Forge Sentinel Loud Alarm")
                .setContentText("Remote anti-theft siren active. Tap Stop to silence.")
                .setOngoing(true)
                .setContentIntent(openPi)
                .addAction(new Notification.Action.Builder(null, "Stop Alarm", stopPi).build())
                .build();
    }

    private void ensureChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID,
                "Forge Sentinel Loud Alarm",
                NotificationManager.IMPORTANCE_HIGH
        );
        nm.createNotificationChannel(ch);
    }
}
