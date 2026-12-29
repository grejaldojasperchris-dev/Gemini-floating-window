package com.example.floatinggemini;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

public class FloatingGeminiService extends Service {

    private static final String GEMINI_URL = "https://gemini.google.com/";
    private static final String CHANNEL_ID = "floating_gemini_channel";
    private static final int NOTIF_ID = 1042;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private WindowManager windowManager;
    private View bubbleView;
    private View windowView;
    private WindowManager.LayoutParams bubbleParams;
    private WindowManager.LayoutParams windowParams;
    private FrameLayout webHost;
    private WebView webView;
    private ProgressBar progressBar;
    private boolean isWindowOpen = false;
    private boolean hasLoadedOnce = false;
    private boolean isResizingOrDragging = false;
    private boolean selectionHookInstalled = false;
    private long lastResizeUpdateMs = 0L;
    private int lastScaledWidth = -1;
    private volatile String cachedSelection = "";

    @Override
    public void onCreate() {
        super.onCreate();
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        startAsForegroundSafe();
        createBubble();
        createFloatingWindow();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        mainHandler.post(this::fitOverlaysToCurrentScreen);
    }

    @SuppressLint("NewApi")
    private void startAsForegroundSafe() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID,
                        "Floating Gemini",
                        NotificationManager.IMPORTANCE_LOW
                );
                nm.createNotificationChannel(ch);
            }
            Notification notif = new Notification.Builder(this, CHANNEL_ID)
                    .setContentTitle("Gemini Floating Window")
                    .setContentText("Bubble active")
                    .setSmallIcon(R.drawable.ic_gemini_spark)
                    .build();
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_ID, notif);
            }
        }
    }

    private int overlayType() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    private DisplayMetrics screenMetrics() {
        DisplayMetrics dm = new DisplayMetrics();
        if (windowManager != null && windowManager.getDefaultDisplay() != null) {
            windowManager.getDefaultDisplay().getRealMetrics(dm);
        } else {
            dm = getResources().getDisplayMetrics();
        }
        return dm;
    }

    private void fitOverlaysToCurrentScreen() {
        DisplayMetrics dm = screenMetrics();
        int sw = Math.max(dp(240), dm.widthPixels);
        int sh = Math.max(dp(240), dm.heightPixels);

        if (bubbleView != null && bubbleParams != null) {
            bubbleParams.x = clamp(bubbleParams.x, 0, Math.max(0, sw - bubbleParams.width));
            bubbleParams.y = clamp(bubbleParams.y, 0, Math.max(0, sh - bubbleParams.height));
            try { windowManager.updateViewLayout(bubbleView, bubbleParams); } catch (Exception ignored) { }
        }

        if (windowView != null && windowParams != null) {
            int maxW = Math.max(dp(190), sw - dp(12));
            int maxH = Math.max(dp(220), sh - dp(16));
            windowParams.width = clamp(windowParams.width, dp(190), maxW);
            windowParams.height = clamp(windowParams.height, dp(220), maxH);
            windowParams.x = clamp(windowParams.x, 0, Math.max(0, sw - windowParams.width));
            windowParams.y = clamp(windowParams.y, 0, Math.max(0, sh - windowParams.height));
            try { windowManager.updateViewLayout(windowView, windowParams); } catch (Exception ignored) { }
            if (isWindowOpen) {
                applyWebViewScaleToWindow(false);
            }
        }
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
                        DisplayMetrics dm = screenMetrics();
                        int dx = Math.round(e.getRawX() - touchX);
                        int dy = Math.round(e.getRawY() - touchY);
                        if (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6)) moved = true;
                        bubbleParams.x = clamp(initX + dx, 0, Math.max(0, dm.widthPixels - bubbleParams.width));
                        bubbleParams.y = clamp(initY + dy, 0, Math.max(0, dm.heightPixels - bubbleParams.height));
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

    @SuppressLint("JavascriptInterface")
    private void createFloatingWindow() {
        FrameLayout container = new FrameLayout(this);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setCornerRadius(dp(12));
        cardBg.setColor(Color.parseColor("#1E1E1E"));
        cardBg.setStroke(dp(1), Color.parseColor("#424242"));
        container.setBackground(cardBg);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);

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

        TextView copyBtn = new TextView(this);
        copyBtn.setText("Copy");
        copyBtn.setTextColor(Color.parseColor("#90CAF9"));
        copyBtn.setTextSize(13f);
        copyBtn.setPadding(dp(8), dp(2), dp(8), dp(2));
        copyBtn.setOnClickListener(v -> copySelectionFromWebView());
        header.addView(copyBtn);

        TextView reloadBtn = new TextView(this);
        reloadBtn.setText("↻");
        reloadBtn.setTextColor(Color.WHITE);
        reloadBtn.setTextSize(16f);
        reloadBtn.setPadding(dp(8), dp(2), dp(8), dp(2));
        reloadBtn.setOnClickListener(v -> {
            if (webView != null) {
                hasLoadedOnce = true;
                lastScaledWidth = -1;
                selectionHookInstalled = false;
                webView.reload();
            }
        });
        header.addView(reloadBtn);

        TextView closeBtn = new TextView(this);
        closeBtn.setText("✕");
        closeBtn.setTextColor(Color.parseColor("#EF5350"));
        closeBtn.setTextSize(16f);
        closeBtn.setPadding(dp(8), dp(2), dp(6), dp(2));
        closeBtn.setOnClickListener(v -> toggleWindow());
        header.addView(closeBtn);

        header.setOnTouchListener(new View.OnTouchListener() {
            private int initX, initY;
            private float touchX, touchY;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        isResizingOrDragging = true;
                        initX = windowParams.x;
                        initY = windowParams.y;
                        touchX = e.getRawX();
                        touchY = e.getRawY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        DisplayMetrics dm = screenMetrics();
                        int nx = initX + Math.round(e.getRawX() - touchX);
                        int ny = initY + Math.round(e.getRawY() - touchY);
                        windowParams.x = clamp(nx, 0, Math.max(0, dm.widthPixels - windowParams.width));
                        windowParams.y = clamp(ny, 0, Math.max(0, dm.heightPixels - windowParams.height));
                        windowManager.updateViewLayout(windowView, windowParams);
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        isResizingOrDragging = false;
                        return true;
                }
                return false;
            }
        });

        content.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setVisibility(View.GONE);
        content.addView(progressBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));

        webHost = new FrameLayout(this);
        webHost.setClipChildren(true);
        webHost.setClipToPadding(true);

        webView = new WebView(this);
        webView.setLongClickable(true);
        webView.setFocusable(true);
        webView.setFocusableInTouchMode(true);
        webView.addJavascriptInterface(new SelectionBridge(), "GeminiBridge");

        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setJavaScriptCanOpenWindowsAutomatically(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setCacheMode(WebSettings.LOAD_DEFAULT);
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);
        ws.setSupportZoom(false);
        ws.setBuiltInZoomControls(false);
        ws.setSupportMultipleWindows(false);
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

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                request.grant(request.getResources());
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                lastScaledWidth = -1;
                applyWebViewScaleToWindow(true);
                installSelectionListenerOnce();
            }
        });

        webHost.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        content.addView(webHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        container.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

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
                        isResizingOrDragging = true;
                        initW = windowParams.width;
                        initH = windowParams.height;
                        touchX = e.getRawX();
                        touchY = e.getRawY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        DisplayMetrics dm = screenMetrics();
                        int maxW = Math.max(dp(190), dm.widthPixels - windowParams.x - dp(8));
                        int maxH = Math.max(dp(220), dm.heightPixels - windowParams.y - dp(8));
                        windowParams.width = clamp(initW + Math.round(e.getRawX() - touchX), dp(190), maxW);
                        windowParams.height = clamp(initH + Math.round(e.getRawY() - touchY), dp(220), maxH);
                        long now = System.currentTimeMillis();
                        if (now - lastResizeUpdateMs >= 66L) {
                            lastResizeUpdateMs = now;
                            windowManager.updateViewLayout(windowView, windowParams);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        isResizingOrDragging = false;
                        fitOverlaysToCurrentScreen();
                        mainHandler.postDelayed(() -> applyWebViewScaleToWindow(false), 120L);
                        return true;
                }
                return false;
            }
        });
        container.addView(resizeHandle, handleLp);

        DisplayMetrics dm = screenMetrics();
        int initW = Math.min(dp(320), Math.max(dp(220), (int) (dm.widthPixels * 0.85f)));
        int initH = Math.min(dp(460), Math.max(dp(260), (int) (dm.heightPixels * 0.62f)));

        windowParams = new WindowManager.LayoutParams(
                initW, initH, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        windowParams.gravity = Gravity.TOP | Gravity.START;
        windowParams.x = dp(24);
        windowParams.y = dp(100);

        windowView = container;
        windowView.setVisibility(View.GONE);
        windowManager.addView(windowView, windowParams);
    }

    private void installSelectionListenerOnce() {
        if (webView == null || selectionHookInstalled) return;
        selectionHookInstalled = true;
        String js = "(function(){"
                + "if(window.__fgSelHook)return;window.__fgSelHook=true;"
                + "function saveSel(){"
                + "  try{"
                + "    var s=window.getSelection?String(window.getSelection()):'';"
                + "    if(s&&s.trim().length>0){"
                + "      window.__fgLastSel=s;"
                + "      if(window.GeminiBridge&&GeminiBridge.onSelection){GeminiBridge.onSelection(s);}"
                + "    }"
                + "  }catch(e){}"
                + "}"
                + "document.addEventListener('selectionchange',saveSel,true);"
                + "document.addEventListener('touchend',function(){setTimeout(saveSel,50);},true);"
                + "document.addEventListener('mouseup',function(){setTimeout(saveSel,50);},true);"
                + "})();";
        webView.evaluateJavascript(js, null);
    }

    private void copySelectionFromWebView() {
        if (webView == null) return;
        String js = "(function(){"
                + "var s=window.getSelection?String(window.getSelection()):'';"
                + "if(s&&s.trim().length>0)return s;"
                + "if(window.__fgLastSel&&window.__fgLastSel.trim().length>0)return window.__fgLastSel;"
                + "var ae=document.activeElement;"
                + "if(ae&&(ae.tagName==='TEXTAREA'||ae.tagName==='INPUT')){"
                + "  return ae.value.substring(ae.selectionStart||0,ae.selectionEnd||0)||ae.value||'';"
                + "}"
                + "var msgs=document.querySelectorAll('message-content,.model-response-text,.markdown,article');"
                + "if(msgs&&msgs.length>0){"
                + "  var last=msgs[msgs.length-1];"
                + "  if(last&&last.innerText&&last.innerText.trim().length>0)return last.innerText.trim();"
                + "}"
                + "return '';"
                + "})();";
        webView.evaluateJavascript(js, value -> {
            String text = unescapeJsString(value);
            if (text == null || text.trim().isEmpty()) {
                text = cachedSelection;
            }
            if (text == null || text.trim().isEmpty()) {
                Toast.makeText(this, "No text found to copy", Toast.LENGTH_SHORT).show();
                return;
            }
            cachedSelection = text;
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Gemini", text));
                Toast.makeText(this, "Copied (" + text.length() + " chars)", Toast.LENGTH_SHORT).show();
            }
        });
    }

    public class SelectionBridge {
        @JavascriptInterface
        public void onSelection(String text) {
            if (text != null && !text.trim().isEmpty()) {
                cachedSelection = text;
            }
        }
    }

    private String unescapeJsString(String raw) {
        if (raw == null || raw.equals("null")) return null;
        if (raw.length() >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
            raw = raw.substring(1, raw.length() - 1);
        }
        return raw.replace("\\n", "\n")
                .replace("\\r", "\r")
                .replace("\\t", "\t")
                .replace("\\\"", "\"")
                .replace("\\\\", "\\");
    }

    private void applyWebViewScaleToWindow(boolean forceJs) {
        if (webView == null || webHost == null || windowParams == null || isResizingOrDragging) return;
        int hostW = webHost.getWidth() > 0 ? webHost.getWidth() : windowParams.width;
        int hostH = webHost.getHeight() > 0
                ? webHost.getHeight()
                : Math.max(dp(140), windowParams.height - dp(48));

        float targetRefPx = dp(360);
        float scale = Math.max(0.55f, Math.min(1.0f, hostW / targetRefPx));

        webView.setPivotX(0f);
        webView.setPivotY(0f);
        webView.setScaleX(scale);
        webView.setScaleY(scale);

        int virtualW = Math.round(hostW / scale);
        int virtualH = Math.round(hostH / scale);
        ViewGroup.LayoutParams lp = webView.getLayoutParams();
        if (lp == null || lp.width != virtualW || lp.height != virtualH) {
            webView.setLayoutParams(new FrameLayout.LayoutParams(virtualW, virtualH));
        }

        if (!forceJs && Math.abs(hostW - lastScaledWidth) < dp(12)) return;
        lastScaledWidth = hostW;

        String js = "(function(){"
                + "var s=document.documentElement;"
                + "if(s){s.style.setProperty('min-width','0','important');s.style.setProperty('overflow-x','hidden','important');}"
                + "})();";
        webView.evaluateJavascript(js, null);
    }

    private void toggleWindow() {
        isWindowOpen = !isWindowOpen;
        if (isWindowOpen) {
            windowView.setVisibility(View.VISIBLE);
            windowParams.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
            fitOverlaysToCurrentScreen();
            if (!hasLoadedOnce && webView != null) {
                hasLoadedOnce = true;
                webView.loadUrl(GEMINI_URL);
            } else {
                windowView.post(() -> applyWebViewScaleToWindow(false));
            }
        } else {
            windowView.setVisibility(View.GONE);
            windowParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            windowManager.updateViewLayout(windowView, windowParams);
        }
    }

    private int clamp(int val, int min, int max) {
        return Math.max(min, Math.min(max, val));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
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
