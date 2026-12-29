package com.example.floatinggemini;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    private static final int REQ_OVERLAY = 1001;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding(48, 48, 48, 48);

        TextView title = new TextView(this);
        title.setText("Floating Gemini");
        title.setTextSize(22f);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        Button startBtn = new Button(this);
        startBtn.setText("START FLOATING GEMINI");
        startBtn.setOnClickListener(v -> ensureOverlayAndStart());
        root.addView(startBtn);

        Button stopBtn = new Button(this);
        stopBtn.setText("STOP");
        stopBtn.setOnClickListener(v -> {
            stopService(new Intent(this, FloatingGeminiService.class));
            Toast.makeText(this, "Stopped", Toast.LENGTH_SHORT).show();
        });
        root.addView(stopBtn);

        setContentView(root);
    }

    private void ensureOverlayAndStart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Intent intent = new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivityForResult(intent, REQ_OVERLAY);
            Toast.makeText(this, "Allow 'Display over other apps'", Toast.LENGTH_LONG).show();
            return;
        }
        startService(new Intent(this, FloatingGeminiService.class));
        finish();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OVERLAY) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)) {
                startService(new Intent(this, FloatingGeminiService.class));
                finish();
            }
        }
    }
}
