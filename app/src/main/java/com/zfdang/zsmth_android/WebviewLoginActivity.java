package com.zfdang.zsmth_android;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.WindowManager;
import android.widget.TextView;
import android.webkit.ConsoleMessage;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;

public class WebviewLoginActivity extends SMTHBaseActivity {

    private static final String TAG = "WebviewLoginActivity";
    private WebView mWebView;
    // 水木 2026-12-17 改版: 老 /bbslogin1203.php 已 502。新版登录内嵌在 www2 首页,
    // 表单 #f_login(#id/#pwd), 需真人点 GeeTest v4 极验浮层 #geetest_login,
    // 验证通过后由页面 JS POST /nForum/user/ajax_login.json 建会话。
    // 本窗口只负责展示页面让用户手动点极验; 账号密码可自动填入, 但不自动提交。
    private String url = "https://www.newsmth.net/";

    private String username;
    private String password;

    /**
     * 登录失败统一处理：完全登出 + 暂停自动登录，并把错误类型带回第一页。
     * @param errorType LoginActivity.ERR_TYPE_PASSWORD / ERR_TYPE_OTHER
     */
    void failAndFinish(String errorType, String reason) {
        // 密码错误：撤销自动登录意愿（用错密码自动重试无意义），其它失败走常规处理
        if (LoginActivity.ERR_TYPE_PASSWORD.equals(errorType)) {
            com.zfdang.zsmth_android.helpers.LoginStateManager.onPasswordError();
        } else {
            com.zfdang.zsmth_android.helpers.LoginThrottle.onAnyLoginFailure(reason);
        }
        android.content.Intent data = new android.content.Intent();
        data.putExtra(LoginActivity.EXTRA_LOGIN_ERROR_TYPE, errorType);
        setResult(Activity.RESULT_CANCELED, data);
        finish();
    }

    /** 从水木弹窗文案判断是否明确的密码错误 */
    static boolean isPasswordError(String message) {
        if (message == null) return false;
        return message.contains("密码") && (message.contains("错误") || message.contains("不正确")
            || message.contains("有误") || message.contains("不对"));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_webview_login);

        // 底部小窗口样式: 复用圆角描边背景, 宽度满屏、高度 72% 屏高、Gravity.BOTTOM。
        // 背后仍是半透明父亲页面(主题 windowIsTranslucent=true), 用户可看到自己停在哪。
        if (getWindow() != null) {
            getWindow().setBackgroundDrawableResource(R.drawable.dialog_bottom_sheet_bg);
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.width = WindowManager.LayoutParams.MATCH_PARENT;
            lp.height = (int) (getResources().getDisplayMetrics().heightPixels * 0.72f);
            lp.gravity = android.view.Gravity.BOTTOM;
            lp.x = 0;
            lp.y = 0;
            lp.dimAmount = 0.45f;
            getWindow().setAttributes(lp);
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }

        // 提示条关闭按钮
        TextView closeBtn = findViewById(R.id.webview_login_hint_close);
        if (closeBtn != null) closeBtn.setOnClickListener(v -> finish());

        // get username & password
        Bundle extras = getIntent().getExtras();
        if(extras != null) {
            username = extras.getString(LoginActivity.USERNAME);
            password = extras.getString(LoginActivity.PASSWORD);
        }
        boolean forceLogin = extras != null && extras.getBoolean(LoginActivity.FORCE_LOGIN, false);

        // cookie 里已经有有效登录用户时，不要重复打开登录页提交表单——
        // 水木对短时间内重复登录有限制（"账号过多/请勿频繁登录"）。
        // 但用户主动点"登录"时(FORCE_LOGIN)必须走真登录，绕过此短路。
        String existingUser = WebviewLoginClient.readUserId();
        if (!forceLogin && existingUser != null && !existingUser.isEmpty()
                && !"guest".equalsIgnoreCase(existingUser)) {
            Log.i(TAG, "already logged in as " + existingUser + ", skip login form");
            com.zfdang.zsmth_android.helpers.LoginThrottle.onLoginSuccess();
            setResult(Activity.RESULT_OK);
            finish();
            return;
        }

        // 处于登录频繁冷却期，直接拒绝，不再向水木提交登录
        if (com.zfdang.zsmth_android.helpers.LoginThrottle.inCooldown()) {
            Log.w(TAG, "in login cooldown, skip webview login");
            new android.app.AlertDialog.Builder(this)
                    .setTitle("登录受限")
                    .setMessage(com.zfdang.zsmth_android.helpers.LoginThrottle.getCooldownMessage())
                    .setPositiveButton("知道了", (dialog, which) -> finish())
                    .setOnCancelListener(dialog -> finish())
                    .show();
            return;
        }

        mWebView = (WebView) findViewById(R.id.webview_login);

        // 极验 v4 在 iframe(gcaptcha4.geetest.com) 里验证, 需要允许第三方 cookie,
        // 否则 challenge 写完 cookie 后校验通不过, 浮层会一直转或报 error。
        try {
            android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
            cm.setAcceptCookie(true);
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
                cm.setAcceptThirdPartyCookies(mWebView, true);
            }
        } catch (Throwable t) {
            Log.w(TAG, "setAcceptThirdPartyCookies failed", t);
        }

        try {
            WebSettings webSettings = mWebView.getSettings();
            webSettings.setCacheMode(WebSettings.LOAD_DEFAULT);
            webSettings.setGeolocationEnabled(false);
            webSettings.setSaveFormData(false);
            webSettings.setSavePassword(false);
            webSettings.setJavaScriptEnabled(true); ///------- 设置javascript 可用

            // https://stackoverflow.com/questions/9602124/enable-horizontal-scrolling-in-a-webview
            webSettings.setLoadWithOverviewMode(true);
            webSettings.setUseWideViewPort(true);
//        mWebView.setInitialScale(120);
//        mWebView.getSettings().setTextZoom(200);

            //支持屏幕缩放
            webSettings.setSupportZoom(true);
            webSettings.setBuiltInZoomControls(true);

            // Android 16兼容性修复：启用必要的WebView功能
            // Fix for Android 16: Enable necessary WebView features
            webSettings.setDomStorageEnabled(true);  // 启用DOM存储，现代网页必需
            webSettings.setDatabaseEnabled(true);     // 启用数据库存储

            // 允许混合内容 (需要 API 21+)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
                webSettings.setMixedContentMode(android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
            }

            // Android 16兼容性修复：确保WebView渲染器不会因为错误而白屏
            // Fix for Android 16: Ensure WebView renderer doesn't crash
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                webSettings.setSafeBrowsingEnabled(true);
            }

            // Ensure user agent has a modern token to avoid some sites returning mobile-empty pages
            String ua = webSettings.getUserAgentString();
            if (ua == null || !ua.contains("Mobile")) {
                webSettings.setUserAgentString(ua + " Mobile-SMTH-App");
            }

            // Only set hardware layer on API 17+ to be safe
            if (android.os.Build.VERSION.SDK_INT >= 17) {
                mWebView.setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null);
            }

        } catch (Throwable t) {
            Log.e(TAG, "Exception while configuring WebView settings", t);
        }

        mWebView.setWebChromeClient(new WebChromeClient()
        {
            @Override
            public void onProgressChanged(WebView view, int newProgress)
            {
                super.onProgressChanged(view, newProgress);
                view.requestFocus();
            }

            @Override
            public boolean onConsoleMessage(ConsoleMessage consoleMessage) {
                String msg = consoleMessage.message();
                // Only accept the app's one-shot request on the expected login origin.
                if (msg != null && msg.startsWith("[SMTH] VERIFY_TOUCH ") && mWebView != null) {
                    try {
                        android.net.Uri current = android.net.Uri.parse(mWebView.getUrl());
                        String host = current.getHost();
                        if ("https".equals(current.getScheme())
                                && ("www.newsmth.net".equals(host) || "www2.newsmth.net".equals(host))) {
                            org.json.JSONObject point = new org.json.JSONObject(
                                    msg.substring("[SMTH] VERIFY_TOUCH ".length()));
                            final WebView target = mWebView;
                            float x = (float) (point.getDouble("x") * target.getWidth());
                            float y = (float) (point.getDouble("y") * target.getWidth());
                            if (x > 0 && x < target.getWidth() && y > 0 && y < target.getHeight()
                                    && target.hasWindowFocus()) {
                                long time = android.os.SystemClock.uptimeMillis();
                                android.view.MotionEvent down = android.view.MotionEvent.obtain(
                                        time, time, android.view.MotionEvent.ACTION_DOWN, x, y, 0);
                                down.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
                                target.dispatchTouchEvent(down);
                                down.recycle();
                                target.postDelayed(() -> {
                                    if (mWebView != target || isFinishing()) return;
                                    android.view.MotionEvent up = android.view.MotionEvent.obtain(
                                            time, android.os.SystemClock.uptimeMillis(),
                                            android.view.MotionEvent.ACTION_UP, x, y, 0);
                                    up.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
                                    target.dispatchTouchEvent(up);
                                    up.recycle();
                                    Log.i(TAG, "AUTO_VERIFY_NATIVE_TOUCH");
                                }, 80);
                            }
                        }
                    } catch (Exception e) {
                        Log.w(TAG, "Auto verify touch failed", e);
                    }
                    return true;
                }
                String src = consoleMessage.sourceId();
                Log.i(TAG, "Console: " + msg + " -- " + src + ":" + consoleMessage.lineNumber());
                // 诊断: JS console 全量写本地 zsmth_debug.log(logcat会被冲走)。
                // 重点抓 [SMTH] 探针 与 gcaptcha4.js 的 Error。
                try {
                    boolean interesting = (msg != null && (msg.contains("[SMTH]") || msg.contains("Error")
                            || msg.contains("error") || msg.contains("geetest") || msg.contains("captcha")))
                            || (src != null && (src.contains("geetest") || src.contains("geevisit") || src.contains("gt4")));
                    if (interesting || (msg != null && !msg.trim().isEmpty())) {
                        com.zfdang.zsmth_android.helpers.DiagLogger.log("LoginConsole", "MSG",
                            com.zfdang.zsmth_android.helpers.DiagLogger.PASS,
                            String.valueOf(msg) + " @ " + String.valueOf(src));
                    }
                } catch (Throwable ignore) {}
                return super.onConsoleMessage(consoleMessage);
            }

            /**
             * 水木在登录过于频繁时会用 JS 弹窗提示"账号过多/无法重复登录/是否踢掉多余窗口"。
             * 识别到就进入冷却、停止后续自动登录，并给出明确提示，而不是让用户反复点确定重试。
             */
            @Override
            public boolean onJsAlert(WebView view, String url, String message, final android.webkit.JsResult result) {
                // 记录所有 JS 弹窗原文，便于定位登录页返回的具体错误
                Log.w(TAG, "JS alert: " + message + " (url=" + url + ")");
                com.zfdang.zsmth_android.helpers.LoginFailureLogger.log("js_alert", message + " (url=" + url + ")");
                if (com.zfdang.zsmth_android.helpers.LoginThrottle.isTooFrequentDialog(message)
                        || isPasswordError(message)) {
                    String errType = isPasswordError(message) ? LoginActivity.ERR_TYPE_PASSWORD : LoginActivity.ERR_TYPE_OTHER;
                    com.zfdang.zsmth_android.helpers.LoginFailureLogger.log("login_fail_alert", message);
                    Log.w(TAG, "login fail alert: " + message);
                    new android.app.AlertDialog.Builder(WebviewLoginActivity.this)
                            .setTitle("登录失败")
                            .setMessage("水木提示：" + message + "。请返回重新登录。")
                            .setPositiveButton("返回", (dialog, which) -> {
                                result.confirm();
                                failAndFinish(errType, message);
                            })
                            .setOnCancelListener(dialog -> {
                                result.cancel();
                                failAndFinish(errType, message);
                            })
                            .show();
                    return true;
                }
                return super.onJsAlert(view, url, message, result);
            }

            @Override
            public boolean onJsConfirm(WebView view, String url, String message, final android.webkit.JsResult result) {
                // 记录所有 JS confirm 原文（含「踢掉多余窗口」类提示）
                Log.w(TAG, "JS confirm: " + message + " (url=" + url + ")");
                com.zfdang.zsmth_android.helpers.LoginFailureLogger.log("js_confirm", message + " (url=" + url + ")");
                if (com.zfdang.zsmth_android.helpers.LoginThrottle.isTooFrequentDialog(message)
                        || isPasswordError(message)) {
                    String errType = isPasswordError(message) ? LoginActivity.ERR_TYPE_PASSWORD : LoginActivity.ERR_TYPE_OTHER;
                    com.zfdang.zsmth_android.helpers.LoginFailureLogger.log("login_fail_confirm", message);
                    Log.w(TAG, "login fail confirm: " + message);
                    // 「踢掉多余窗口」类确认不能点确定（会挤掉其它设备），这里取消并结束
                    new android.app.AlertDialog.Builder(WebviewLoginActivity.this)
                            .setTitle("登录失败")
                            .setMessage("水木提示：" + message + "。请返回重新登录。")
                            .setPositiveButton("返回", (dialog, which) -> {
                                result.cancel();
                                failAndFinish(errType, message);
                            })
                            .setOnCancelListener(dialog -> {
                                result.cancel();
                                failAndFinish(errType, message);
                            })
                            .show();
                    return true;
                }
                return super.onJsConfirm(view, url, message, result);
            }
        });

        // 创建自定义的 WebViewClient 并添加渲染器崩溃处理
        WebviewLoginClient webViewClient = new WebviewLoginClient(this, username, password) {
            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    Log.e(TAG, "WebView渲染器进程崩溃 - didCrash: " + detail.didCrash());
                    // 清理当前的 WebView
                    if (mWebView != null) {
                        mWebView.destroy();
                        mWebView = null;
                    }
                    // 通知用户并关闭活动
                    runOnUiThread(() -> {
                        android.widget.Toast.makeText(WebviewLoginActivity.this,
                            "WebView加载失败，请重试",
                            android.widget.Toast.LENGTH_LONG).show();
                        finish();
                    });
                    return true; // 表示我们已经处理了崩溃
                }
                return super.onRenderProcessGone(view, detail);
            }
        };

        mWebView.setWebViewClient(webViewClient);

        try {
            mWebView.loadUrl(url);
        } catch (Throwable t) {
            Log.e(TAG, "Exception while loading URL", t);
            // Show a simple fallback message instead of a white screen
            if (mWebView != null) {
                mWebView.loadData("<html><body><h3>加载失败，请检查网络或重试</h3></body></html>", "text/html", "UTF-8");
            }
        }
    }

    @Override
    protected void onDestroy() {
        // 正确清理 WebView 以防止内存泄漏和崩溃
        if (mWebView != null) {
            mWebView.stopLoading();
            mWebView.setWebViewClient(null);
            mWebView.setWebChromeClient(null);
            mWebView.destroy();
            mWebView = null;
        }
        super.onDestroy();
    }
}
