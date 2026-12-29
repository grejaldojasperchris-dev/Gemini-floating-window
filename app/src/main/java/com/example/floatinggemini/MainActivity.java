package com.example.floatinggemini;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

public class MainActivity extends AppCompatActivity {

    private static final String GEMINI_PACKAGE = "com.google.android.apps.bard";
    private static final int REQUEST_OVERLAY_CODE = 1001;
    private static final int REQUEST_NOTIF_CODE = 1002;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Color.WHITE);
        int pad = dp(24);
        root.setPadding(pad, pad, pad, pad);

        Button startBtn = new Button(this);
        startBtn.setText("START FLOATING GEMINI");
        startBtn.setTextColor(Color.BLACK);
        startBtn.setOnClickListener(v -> ensureOverlayAndStart());
        root.addView(startBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        Button stopBtn = new Button(this);
        stopBtn.setText("STOP");
        stopBtn.setTextColor(Color.BLACK);
        stopBtn.setOnClickListener(v -> {
            try {
                stopService(new Intent(this, FloatingGeminiService.class));
            } catch (Exception ignored) { }
        });
        LinearLayout.LayoutParams stopLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        stopLp.topMargin = dp(12);
        root.addView(stopBtn, stopLp);

        Button installGeminiBtn = new Button(this);
        installGeminiBtn.setText("Install Gemini App");
        installGeminiBtn.setTextColor(Color.BLACK);
        installGeminiBtn.setOnClickListener(v -> handleInstallGeminiClick());
        LinearLayout.LayoutParams installLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        installLp.topMargin = dp(12);
        root.addView(installGeminiBtn, installLp);

        setContentView(root);
        requestNotificationPermissionIfNeeded();
    }

    private void handleInstallGeminiClick() {
        if (isGeminiAppInstalled()) {
            Toast.makeText(this, "You already have the app!", Toast.LENGTH_SHORT).show();
            return;
        }

        Uri marketUri = Uri.parse("market://details?id=" + GEMINI_PACKAGE);
        Intent marketIntent = new Intent(Intent.ACTION_VIEW, marketUri);
        marketIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        try {
            startActivity(marketIntent);
        } catch (ActivityNotFoundException e) {
            Uri webUri = Uri.parse("https://play.google.com/store/apps/details?id=" + GEMINI_PACKAGE);
            Intent webIntent = new Intent(Intent.ACTION_VIEW, webUri);
            webIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(webIntent);
        }
    }

    private boolean isGeminiAppInstalled() {
        PackageManager pm = getPackageManager();
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(GEMINI_PACKAGE, PackageManager.PackageInfoFlags.of(0));
            } else {
                pm.getPackageInfo(GEMINI_PACKAGE, 0);
            }
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private void ensureOverlayAndStart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Intent intent = new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())
            );
            startActivityForResult(intent, REQUEST_OVERLAY_CODE);
            return;
        }
        startFloatingService();
    }

    private void startFloatingService() {
        Intent svc = new Intent(this, FloatingGeminiService.class);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(this, svc);
            } else {
                startService(svc);
            }
        } catch (Exception e) {
            Toast.makeText(this, "Failed to start service: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
                    ActivityCompat.requestPermissions(
                            this,
                            new String[]{Manifest.permission.POST_NOTIFICATIONS},
                            REQUEST_NOTIF_CODE
                    );
                }
            } catch (Exception ignored) { }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_OVERLAY_CODE) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Settings.canDrawOverlays(this)) {
                startFloatingService();
            } else {
                Toast.makeText(this, "Display over other apps permission is required.", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
