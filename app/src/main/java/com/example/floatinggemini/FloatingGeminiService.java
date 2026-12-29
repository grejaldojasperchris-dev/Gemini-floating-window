package com.example.floatinggemini;

import android.app.Service;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.IBinder;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

public class FloatingGeminiService extends Service {

    private static final String GEMINI_URL = "https://gemini.google.com/";

    private WindowManager windowManager;
    private View bubbleView;
    private View windowView;
    private WindowManager.LayoutParams bubbleParams;
    private WindowManager.LayoutParams windowParams;
    private WebView webView;
    private ProgressBar progressBar;
    private boolean isWindowOpen = false;
    private boolean hasLoadedOnce = false;
    private long lastResizeUpdateMs = 0L;

    @Override
    public void onCreate() {
        super.onCreate();
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        createBubble();
        createFloatingWindow();
    }

    private int overlayType() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    private void createBubble() {
        FrameLayout bubble = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(Color.parseColor("#121622"));
        bg.setStroke(dp(2), Color.parseColor("#64B5F6"));
        bubble.setBackground(bg);

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_gemini_spark);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int pad = dp(9);
        icon.setPadding(pad, pad, pad, pad);
        bubble.addView(icon, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        int size = dp(56);
        bubbleParams = new WindowManager.LayoutParams(
                size, size, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        bubbleParams.gravity = Gravity.TOP | Gravity.START;
        bubbleParams.x = dp(12);
        bubbleParams.y = dp(200);

        bubble.setOnTouchListener(new View.OnTouchListener() {
            private int initX, initY;
            private float touchX, touchY;
            private boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        initX = bubbleParams.x;
                        initY = bubbleParams.y;
                        touchX = e.getRawX();
                        touchY = e.getRawY();
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = Math.round(e.getRawX() - touchX);
                        int dy = Math.round(e.getRawY() - touchY);
                        if (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6)) moved = true;
                        bubbleParams.x = Math.max(0, initX + dx);
                        bubbleParams.y = Math.max(0, initY + dy);
                        windowManager.updateViewLayout(bubbleView, bubbleParams);
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved) toggleWindow();
                        return true;
                }
                return false;
            }
        });

        bubbleView = bubble;
        windowManager.addView(bubbleView, bubbleParams);
    }

    private void createFloatingWindow() {
        FrameLayout container = new FrameLayout(this);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setCornerRadius(dp(12));
        cardBg.setColor(Color.parseColor("#1E1E1E"));
        cardBg.setStroke(dp(1), Color.parseColor("#424242"));
        container.setBackground(cardBg);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);

        // Draggable header bar
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(Color.parseColor("#2A2A2A"));
        header.setPadding(dp(12), dp(8), dp(8), dp(8));

        TextView title = new TextView(this);
        title.setText("Gemini");
        title.setTextColor(Color.WHITE);
        title.setTextSize(14f);
        title.setMaxLines(1);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        header.addView(title, titleLp);

        TextView reloadBtn = new TextView(this);
        reloadBtn.setText("↻");
        reloadBtn.setTextColor(Color.WHITE);
        reloadBtn.setTextSize(16f);
        reloadBtn.setPadding(dp(10), dp(2), dp(10), dp(2));
        reloadBtn.setOnClickListener(v -> {
            if (webView != null) {
                hasLoadedOnce = true;
                webView.reload();
            }
        });
        header.addView(reloadBtn);

        TextView closeBtn = new TextView(this);
        closeBtn.setText("✕");
        closeBtn.setTextColor(Color.parseColor("#EF5350"));
        closeBtn.setTextSize(16f);
        closeBtn.setPadding(dp(10), dp(2), dp(8), dp(2));
        closeBtn.setOnClickListener(v -> toggleWindow());
        header.addView(closeBtn);

        header.setOnTouchListener(new View.OnTouchListener() {
            private int initX, initY;
            private float touchX, touchY;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        initX = windowParams.x;
                        initY = windowParams.y;
                        touchX = e.getRawX();
                        touchY = e.getRawY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        windowParams.x = Math.max(0, initX + Math.round(e.getRawX() - touchX));
                        windowParams.y = Math.max(0, initY + Math.round(e.getRawY() - touchY));
                        windowManager.updateViewLayout(windowView, windowParams);
                        return true;
                }
                return false;
            }
        });

        content.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Top progress bar so opening feels instant
        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(0);
        progressBar.setVisibility(View.GONE);
        content.addView(progressBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));

        // WebView loading Gemini (lazy-loaded on first open)
        webView = new WebView(this);
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setJavaScriptCanOpenWindowsAutomatically(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setCacheMode(WebSettings.LOAD_DEFAULT);
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);
        ws.setSupportZoom(true);
        ws.setBuiltInZoomControls(false);
        ws.setSupportMultipleWindows(true);
        ws.setTextZoom(90);
        ws.setUserAgentString(ws.getUserAgentString().replace("; wv", ""));

        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (progressBar == null) return;
                if (newProgress < 100) {
                    progressBar.setVisibility(View.VISIBLE);
                    progressBar.setProgress(newProgress);
                } else {
                    progressBar.setProgress(100);
                    progressBar.setVisibility(View.GONE);
                }
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                applyResponsiveZoomToPage();
            }
        });

        content.addView(webView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        container.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Bottom-right resize handle
        TextView resizeHandle = new TextView(this);
        resizeHandle.setText("◢");
        resizeHandle.setTextColor(Color.parseColor("#90CAF9"));
        resizeHandle.setTextSize(16f);
        resizeHandle.setGravity(Gravity.CENTER);
        resizeHandle.setBackgroundColor(Color.parseColor("#CC1E1E1E"));
        FrameLayout.LayoutParams handleLp = new FrameLayout.LayoutParams(
                dp(32), dp(32), Gravity.BOTTOM | Gravity.END);
        resizeHandle.setOnTouchListener(new View.OnTouchListener() {
            private int initW, initH;
            private float touchX, touchY;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        initW = windowParams.width;
                        initH = windowParams.height;
                        touchX = e.getRawX();
                        touchY = e.getRawY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int newW = Math.max(dp(180), initW + Math.round(e.getRawX() - touchX));
                        int newH = Math.max(dp(200), initH + Math.round(e.getRawY() - touchY));
                        windowParams.width = newW;
                        windowParams.height = newH;
                        long now = System.currentTimeMillis();
                        if (now - lastResizeUpdateMs >= 32L) {
                            lastResizeUpdateMs = now;
                            windowManager.updateViewLayout(windowView, windowParams);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        windowManager.updateViewLayout(windowView, windowParams);
                        applyResponsiveZoomToPage();
                        return true;
                }
                return false;
            }
        });
        container.addView(resizeHandle, handleLp);

        windowParams = new WindowManager.LayoutParams(
                dp(300), dp(420), overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        windowParams.gravity = Gravity.TOP | Gravity.START;
        windowParams.x = dp(36);
        windowParams.y = dp(110);

        windowView = container;
        windowView.setVisibility(View.GONE);
        windowManager.addView(windowView, windowParams);
    }

    private void applyResponsiveZoomToPage() {
        if (webView == null || windowParams == null) return;
        float widthDp = windowParams.width / Math.max(1f, getResources().getDisplayMetrics().density);
        float zoom = Math.max(0.60f, Math.min(1.0f, widthDp / 360f));
        webView.setInitialScale(Math.round(zoom * 100f));
        String js = "(function(){"
                + "var b=document.body,h=document.documentElement;"
                + "if(h){h.style.zoom='" + zoom + "';h.style.minWidth='0';h.style.width='100%';}"
                + "if(b){b.style.minWidth='0';b.style.width='100%';b.style.overflowX='hidden';}"
                + "})();";
        webView.evaluateJavascript(js, null);
    }

    private void toggleWindow() {
        isWindowOpen = !isWindowOpen;
        if (isWindowOpen) {
            windowView.setVisibility(View.VISIBLE);
            windowParams.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
            if (!hasLoadedOnce && webView != null) {
                hasLoadedOnce = true;
                webView.loadUrl(GEMINI_URL);
            }
        } else {
            windowView.setVisibility(View.GONE);
            windowParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        }
        windowManager.updateViewLayout(windowView, windowParams);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onDestroy() {
        if (webView != null) {
            webView.destroy();
            webView = null;
        }
        if (windowView != null) {
            try { windowManager.removeView(windowView); } catch (Exception ignored) { }
            windowView = null;
        }
        if (bubbleView != null) {
            try { windowManager.removeView(bubbleView); } catch (Exception ignored) { }
            bubbleView = null;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
