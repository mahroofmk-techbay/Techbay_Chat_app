package com.techbay.chat;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

public class CallWatchService extends Service {

    public static final String CHANNEL_BG = "techbay_call_watch";
    public static final String CHANNEL_INCOMING = "techbay_incoming_call";
    public static final String EXTRA_PHONE = "watch_phone";
    public static final String ACTION_STOP_RING = "com.techbay.chat.STOP_RING";

    private static final String SUPABASE_URL = "https://ibqdujwkwgqptajgpjll.supabase.co";
    private static final String SUPABASE_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImlicWR1andrd2dxcHRhamdwamxsIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTU2Nzk3ODMsImV4cCI6MjExMTI1NTc4M30.KmPNvy8aEnL3GyYS03lS0dW7slnRMaddIN0B0N_qw30";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private String watchedPhone = null;
    private String lastAlertedCallId = null;
    private Ringtone ringtone = null;
    private boolean running = false;

    private final Runnable pollRunnable = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            if (watchedPhone != null && !watchedPhone.isEmpty() && isOnline()) {
                new Thread(CallWatchService.this::checkIncomingCall).start();
            }
            handler.postDelayed(this, 2000);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        createChannels();
        startForeground(101, buildBackgroundNotification());
        running = true;
        handler.post(pollRunnable);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            if (ACTION_STOP_RING.equals(intent.getAction())) {
                stopRing();
                return START_STICKY;
            }
            String p = intent.getStringExtra(EXTRA_PHONE);
            if (p != null && !p.isEmpty()) {
                watchedPhone = p;
                getSharedPreferences("tb_watch", MODE_PRIVATE).edit().putString("phone", p).apply();
            }
        }
        if (watchedPhone == null) {
            watchedPhone = getSharedPreferences("tb_watch", MODE_PRIVATE).getString("phone", null);
        }
        return START_STICKY;
    }

    private boolean isOnline() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Network net = cm.getActiveNetwork();
            if (net == null) return false;
            NetworkCapabilities caps = cm.getNetworkCapabilities(net);
            return caps != null && (
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            );
        } else {
            android.net.NetworkInfo info = cm.getActiveNetworkInfo();
            return info != null && info.isConnected();
        }
    }

    private void checkIncomingCall() {
        HttpURLConnection conn = null;
        try {
            String endpoint = SUPABASE_URL + "/rest/v1/chat_calls"
                    + "?receiver_phone=eq." + watchedPhone
                    + "&status=eq.ringing"
                    + "&order=created_at.desc&limit=1";

            URL url = new URL(endpoint);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("apikey", SUPABASE_KEY);
            conn.setRequestProperty("Authorization", "Bearer " + SUPABASE_KEY);
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(4000);

            if (conn.getResponseCode() == 200) {
                BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                br.close();

                JSONArray arr = new JSONArray(sb.toString());
                if (arr.length() > 0) {
                    JSONObject call = arr.getJSONObject(0);
                    String callId = call.optString("id", "");
                    String caller = call.optString("caller_phone", "Unknown");
                    if (!callId.isEmpty() && !callId.equals(lastAlertedCallId)) {
                        lastAlertedCallId = callId;
                        handler.post(() -> triggerIncomingAlert(caller));
                    }
                } else {
                    lastAlertedCallId = null;
                    handler.post(this::stopRing);
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void triggerIncomingAlert(String callerPhone) {
        startRing();
        postIncomingNotification(callerPhone);

        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        openIntent.putExtra("incoming_caller", callerPhone);
        try {
            startActivity(openIntent);
        } catch (Exception ignored) {}
    }

    public void startRing() {
        stopRing();
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am != null && am.getRingerMode() == AudioManager.RINGER_MODE_NORMAL) {
            Uri alert = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            if (alert == null) alert = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            ringtone = RingtoneManager.getRingtone(this, alert);
            if (ringtone != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    ringtone.setLooping(true);
                }
                ringtone.play();
            }
        }
    }

    public void stopRing() {
        if (ringtone != null) {
            try {
                if (ringtone.isPlaying()) ringtone.stop();
            } catch (Exception ignored) {}
            ringtone = null;
        }
    }

    private void postIncomingNotification(String callerPhone) {
        Intent tapIntent = new Intent(this, MainActivity.class);
        tapIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(
                this, 202, tapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Notification.Builder nb = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_INCOMING)
                : new Notification.Builder(this);

        nb.setContentTitle("Incoming Techbay Call")
                .setContentText("Call from " + callerPhone)
                .setSmallIcon(android.R.drawable.sym_call_incoming)
                .setContentIntent(pi)
                .setAutoCancel(true);

        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(102, nb.build());
    }

    private Notification buildBackgroundNotification() {
        Intent tapIntent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(
                this, 100, tapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Notification.Builder nb = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_BG)
                : new Notification.Builder(this);

        nb.setContentTitle("Techbay Chat Ready")
                .setContentText("Listening for incoming calls when online")
                .setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentIntent(pi);

        return nb.build();
    }

    private void createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;

            NotificationChannel bgCh = new NotificationChannel(
                    CHANNEL_BG, "Techbay Call Standby", NotificationManager.IMPORTANCE_LOW
            );
            nm.createNotificationChannel(bgCh);

            NotificationChannel callCh = new NotificationChannel(
                    CHANNEL_INCOMING, "Techbay Incoming Calls", NotificationManager.IMPORTANCE_HIGH
            );
            nm.createNotificationChannel(callCh);
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacks(pollRunnable);
        stopRing();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
