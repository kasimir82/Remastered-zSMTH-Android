package com.zfdang.zsmth_android;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ConsoleMessage;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.TextView;
import android.widget.Toast;

import com.zfdang.zsmth_android.models.CaptchaProof;

import org.json.JSONObject;

/**
 * 发帖专用极验窗口(2026-12-18)。
 * 水木新版发帖/回帖接口 ajax_post.json 现在要求带 GeeTest v4 凭证, 否则 ajax_code:1103。
 * 本窗口复用登录的 www2 首页极验浮层, 让用户真人点一次极验, 从 ajax_login.json 请求体里
 * 抓出 proof(lot_number/captcha_output/pass_token/gen_time/captcha_id) 回传发帖页,
 * 同时阻止真正的登录提交(避免"账号过多")。
 */
public class PostCaptchaActivity extends Activity {
    private static final String TAG = "PostCaptcha";
    public static final String EXTRA_PROOF = "captcha_proof";

    private WebView mWebView;
    private volatile boolean proofReceived = false;
    /** 窗口是否已显示给用户(无感验证时全程透明, 不打扰用户) */
    private volatile boolean windowVisible = false;
    private final Handler handler = new Handler(Looper.getMainLooper());

    /** JS 回传极验凭证 */
    public class JsBridge {
        @JavascriptInterface
        public void onProof(String json) {
            if (proofReceived) return;
            try {
                JSONObject o = new JSONObject(json);
                CaptchaProof proof = new CaptchaProof();
                proof.ticket = o.optString("ticket", "");
                proof.randstr = o.optString("randstr", "");
                com.zfdang.zsmth_android.helpers.DiagLogger.log("PostCaptcha", "PROOF_GOT",
                    com.zfdang.zsmth_android.helpers.DiagLogger.PASS, proof.toString());
                if (!proof.isValid()) {
                    handler.post(() -> Toast.makeText(PostCaptchaActivity.this, "极验凭证无效，请重试", Toast.LENGTH_SHORT).show());
                    return;
                }
                proofReceived = true;
                Intent data = new Intent();
                data.putExtra(EXTRA_PROOF, proof);
                setResult(RESULT_OK, data);
                handler.post(PostCaptchaActivity.this::finish);
            } catch (Throwable t) {
                com.zfdang.zsmth_android.helpers.DiagLogger.log("PostCaptcha", "PROOF_PARSE_FAIL",
                    com.zfdang.zsmth_android.helpers.DiagLogger.FAIL, String.valueOf(t));
            }
        }
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_webview_login);

        // 透明启动: WebView 在后台静默验证, 无感验证通过时用户完全看不到窗口。
        // 只有 2 秒后仍未拿到 proof(需要真人点滑块)才把窗口显示出来。
        if (getWindow() != null) {
            getWindow().setBackgroundDrawableResource(R.drawable.dialog_bottom_sheet_bg);
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.alpha = 0f;
            lp.dimAmount = 0f;
            getWindow().setAttributes(lp);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }

        TextView hintText = findViewById(R.id.webview_login_hint_text);
        if (hintText != null) hintText.setText("发帖验证：请完成下方腾讯验证码，验证后自动发帖");
        TextView hint = findViewById(R.id.webview_login_hint_close);
        if (hint != null) hint.setOnClickListener(v -> finish());

        mWebView = findViewById(R.id.webview_login);
        scheduleShowWindow();
        try {
            android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
            cm.setAcceptCookie(true);
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
                cm.setAcceptThirdPartyCookies(mWebView, true);
            }
        } catch (Throwable t) { Log.w(TAG, "third party cookie", t); }

        WebSettings ws = mWebView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setCacheMode(WebSettings.LOAD_DEFAULT);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);
        ws.setSupportZoom(true);
        ws.setBuiltInZoomControls(true);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
            ws.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        }

        mWebView.addJavascriptInterface(new JsBridge(), "SMTHProve");

        mWebView.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onConsoleMessage(ConsoleMessage m) {
                String msg = m.message();
                if (msg != null && msg.contains("[SMTH]")) {
                    Log.i(TAG, "JS: " + msg);
                    com.zfdang.zsmth_android.helpers.DiagLogger.log("PostCaptcha", "JS",
                        com.zfdang.zsmth_android.helpers.DiagLogger.PASS, msg);
                }
                return true;
            }
        });

        mWebView.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                com.zfdang.zsmth_android.helpers.DiagLogger.log("PostCaptcha", "PAGE_FINISHED",
                    com.zfdang.zsmth_android.helpers.DiagLogger.PASS, String.valueOf(url));
                // 页面是自构造空白 HTML, 无条件注入即可
                injectCaptchaJs(view);
            }
            @Override public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
                super.onReceivedError(view, errorCode, description, failingUrl);
                com.zfdang.zsmth_android.helpers.DiagLogger.log("PostCaptcha", "PAGE_ERROR",
                    com.zfdang.zsmth_android.helpers.DiagLogger.FAIL, errorCode + " " + description + " " + failingUrl);
            }
        });

        loadCaptchaPage();
    }

    /**
     * 加载自构造的空白验证页。
     * 不能用 www2 首页: 它有严格 CSP(script-src 不含 ssl.captcha.qq.com), 会拦截 TCaptcha.js。
     * baseURL 仍用 www2 提供合法 origin, 但页面内容是我们自己的(无 CSP meta), 脚本可正常加载。
     */
    private void loadCaptchaPage() {
        if (mWebView == null) return;
        String html = "<!DOCTYPE html><html><head><meta charset='utf-8'>"
            + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
            + "</head><body style='margin:0;background:#fff;'>"
            + "<div style='padding:24px;color:#666;font-size:15px;text-align:center;'>正在加载发帖验证码…</div>"
            + "</body></html>";
        mWebView.loadDataWithBaseURL("https://www2.newsmth.net/", html, "text/html", "UTF-8", null);
    }

    /**
     * 2 秒后若还没拿到 proof(说明需要真人点滑块), 才把透明窗口显示给用户。
     * 无感验证通常 1 秒内完成 → 窗口全程透明 → 用户完全无感。
     */
    private void scheduleShowWindow() {
        handler.postDelayed(() -> {
            if (proofReceived || isFinishing()) return;
            showWindow();
        }, 2000);
    }

    /** 把透明窗口切换成可见的底部小窗口(需要真人验证时) */
    private void showWindow() {
        if (windowVisible || isFinishing() || getWindow() == null) return;
        windowVisible = true;
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.width = WindowManager.LayoutParams.MATCH_PARENT;
        lp.height = (int) (getResources().getDisplayMetrics().heightPixels * 0.72f);
        lp.gravity = android.view.Gravity.BOTTOM;
        lp.x = 0; lp.y = 0;
        lp.alpha = 1f;
        lp.dimAmount = 0.45f;
        getWindow().setAttributes(lp);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        com.zfdang.zsmth_android.helpers.DiagLogger.log("PostCaptcha", "WINDOW_SHOWN",
            com.zfdang.zsmth_android.helpers.DiagLogger.PASS, "need human verification");
    }

    /** 超时兜底: 验证码 JS 加载失败/网络不通时不能卡死, 12 秒后弹重试对话框 */
    private void scheduleTimeout() {
        handler.postDelayed(() -> {
            if (proofReceived || isFinishing()) return;
            showWindow(); // 超时弹对话框前先显示窗口, 否则用户看不到对话框
            com.zfdang.zsmth_android.helpers.DiagLogger.log("PostCaptcha", "TIMEOUT",
                com.zfdang.zsmth_android.helpers.DiagLogger.FAIL, "captcha not complete in 12s");
            new android.app.AlertDialog.Builder(PostCaptchaActivity.this)
                .setTitle("验证加载失败")
                .setMessage("验证码未能加载（网络问题）。请检查网络后重试，或取消发帖。")
                .setPositiveButton("重试", (d, w) -> {
                    loadCaptchaPage();  // 重新加载自构造页面(不能 reload, 否则会回到有CSP的www2首页)
                    scheduleTimeout(); // 重试后重新计时
                })
                .setNegativeButton("取消", (d, w) -> finish())
                .setOnCancelListener(d -> finish())
                .setCancelable(false)
                .show();
        }, 12000);
    }

    /**
     * 注入 JS: 加载腾讯滑块验证码 TCaptcha.js(appid=2068091125), 弹出滑块让用户点,
     * 验证成功回调 {ret:0, ticket, randstr}, 通过 JS interface 回传 Native。
     * CDP 抓包铁证: 水木新版发帖表单 captcha="true", 提交必弹腾讯滑块,
     * ajax_post.json 必须带 ticket+randstr, 否则 ajax_code:1103。
     */
    private void injectCaptchaJs(WebView view) {
        final String APPID = "2068091125";
        final String js = "javascript:(function(){"
            + "var L=function(m){console.log('[SMTH] '+m);};"
            // 清空 mainpage 内容(已登录时 www2 首页会跳 #!mainpage, 满屏广告), 只留验证码浮层。
            // 腾讯验证码是独立浮层, show() 时动态插入 body, 不依赖页面原有内容。
            + "try{document.body.innerHTML='<div style=\"padding:24px;color:#666;font-size:15px;text-align:center;\">正在加载发帖验证码…</div>';document.body.style.background='#fff';}catch(e){L('CLEAR_ERR '+e);}"
            + "function show(){"
            + "  try{"
            + "    L('TCAPTCHA_SHOW');"
            + "    var captcha=new window.TencentCaptcha(" + JSONObject.quote(APPID) + ", function(result){"
            + "      try{captcha.destroy();}catch(e){}"
            + "      L('TCAPTCHA_RESULT ret='+result.ret);"
            + "      if(result.ret===0 && result.ticket && result.randstr){"
            + "        var p={ticket:result.ticket,randstr:result.randstr};"
            + "        L('PROOF '+JSON.stringify(p));"
            + "        window.SMTHProve.onProof(JSON.stringify(p));"
            + "      }else{L('TCAPTCHA_FAIL '+JSON.stringify(result));}"
            + "    });"
            + "    captcha.show();"
            + "  }catch(e){L('SHOW_ERR '+e);}"
            + "}"
            + "if(typeof window.TencentCaptcha==='function'){show();}"
            + "else{"
            + "  var s=document.createElement('script');"
            + "  s.src='https://ssl.captcha.qq.com/TCaptcha.js';"
            + "  s.onload=function(){L('TCAPTCHA_JS_LOADED');show();};"
            + "  s.onerror=function(){L('TCAPTCHA_JS_FAIL');};"
            + "  document.head.appendChild(s);"
            + "}"
            + "L('PROBE_READY');"
            + "})();";
        try {
            if (android.os.Build.VERSION.SDK_INT >= 19) {
                view.evaluateJavascript(js, value -> com.zfdang.zsmth_android.helpers.DiagLogger.log(
                    "PostCaptcha", "INJECT_DONE", com.zfdang.zsmth_android.helpers.DiagLogger.PASS,
                    "result=" + String.valueOf(value)));
            } else {
                view.loadUrl(js);
            }
        } catch (Throwable t) {
            Log.e(TAG, "inject js failed", t);
            com.zfdang.zsmth_android.helpers.DiagLogger.log("PostCaptcha", "INJECT_FAIL",
                com.zfdang.zsmth_android.helpers.DiagLogger.FAIL, String.valueOf(t));
        }
    }

    @Override protected void onDestroy() {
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
