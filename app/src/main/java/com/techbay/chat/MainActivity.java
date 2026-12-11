package com.techbay.chat;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    private WebView webView;
    private ValueCallback<Uri[]> filePathCallback;
    private Ringtone incomingRingtone;
    private static final int FILE_CHOOSER_CODE = 1001;
    private static final int PERMISSION_CODE = 1002;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        requestAppPermissions();

        webView = new WebView(this);
        setContentView(webView);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setMediaPlaybackRequiresUserGesture(false);

        webView.addJavascriptInterface(new AndroidBridge(this), "AndroidBridge");
        webView.setWebViewClient(new WebViewClient());

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                runOnUiThread(() -> request.grant(request.getResources()));
            }

            @Override
            public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> filePathCallback, FileChooserParams fileChooserParams) {
                if (MainActivity.this.filePathCallback != null) {
                    MainActivity.this.filePathCallback.onReceiveValue(null);
                }
                MainActivity.this.filePathCallback = filePathCallback;
                Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                try {
                    startActivityForResult(Intent.createChooser(intent, "Select File"), FILE_CHOOSER_CODE);
                } catch (Exception e) {
                    MainActivity.this.filePathCallback = null;
                    return false;
                }
                return true;
            }
        });

        webView.loadUrl("file:///android_asset/index.html");
    }

    public class AndroidBridge {
        private final Context ctx;
        AndroidBridge(Context ctx) { this.ctx = ctx; }

        @JavascriptInterface
        public void startCallWatcher(String phoneNumber) {
            if (phoneNumber == null || phoneNumber.trim().isEmpty()) return;
            runOnUiThread(() -> {
                Intent svc = new Intent(ctx, CallWatchService.class);
                svc.putExtra(CallWatchService.EXTRA_PHONE, phoneNumber.trim());
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ctx.startForegroundService(svc);
                } else {
                    ctx.startService(svc);
                }
            });
        }

        @JavascriptInterface
        public void startIncomingRingtone() {
            runOnUiThread(() -> {
                stopIncomingRingtone();
                AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
                if (am != null && am.getRingerMode() == AudioManager.RINGER_MODE_NORMAL) {
                    Uri alert = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
                    if (alert == null) {
                        alert = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
                    }
                    incomingRingtone = RingtoneManager.getRingtone(ctx, alert);
                    if (incomingRingtone != null) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            incomingRingtone.setLooping(true);
                        }
                        incomingRingtone.play();
                    }
                }
            });
        }

        @JavascriptInterface
        public void stopIncomingRingtone() {
            runOnUiThread(() -> {
                if (incomingRingtone != null) {
                    try {
                        if (incomingRingtone.isPlaying()) incomingRingtone.stop();
                    } catch (Exception ignored) {}
                    incomingRingtone = null;
                }
                Intent stopSvcRing = new Intent(ctx, CallWatchService.class);
                stopSvcRing.setAction(CallWatchService.ACTION_STOP_RING);
                try {
                    ctx.startService(stopSvcRing);
                } catch (Exception ignored) {}
            });
        }
    }

    private void requestAppPermissions() {
        List<String> neededList = new ArrayList<>();
        neededList.add(Manifest.permission.RECORD_AUDIO);
        neededList.add(Manifest.permission.CAMERA);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            neededList.add(Manifest.permission.READ_MEDIA_IMAGES);
            neededList.add(Manifest.permission.POST_NOTIFICATIONS);
        } else {
            neededList.add(Manifest.permission.READ_EXTERNAL_STORAGE);
        }

        List<String> toAsk = new ArrayList<>();
        for (String p : neededList) {
            if (ContextCompat.checkSelfPermission(this, p) != PackageManager.PERMISSION_GRANTED) {
                toAsk.add(p);
            }
        }
        if (!toAsk.isEmpty()) {
            ActivityCompat.requestPermissions(this, toAsk.toArray(new String[0]), PERMISSION_CODE);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_CHOOSER_CODE && filePathCallback != null) {
            Uri[] results = (resultCode == RESULT_OK && data != null && data.getData() != null)
                    ? new Uri[]{data.getData()}
                    : null;
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    protected void onDestroy() {
        if (incomingRingtone != null) {
            try { incomingRingtone.stop(); } catch (Exception ignored) {}
            incomingRingtone = null;
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }
}
