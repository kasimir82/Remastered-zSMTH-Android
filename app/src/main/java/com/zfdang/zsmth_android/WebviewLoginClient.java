package com.zfdang.zsmth_android;

import android.app.Activity;
import android.content.Intent;
import android.net.http.SslError;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.webkit.CookieManager;
import android.webkit.SslErrorHandler;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

/**
 * 水木 2026-12-17 新版登录链路(www2 首页):
 *   https://www2.newsmth.net/  -> 表单 #f_login(#id/#pwd/#b_login)
 *     -> 点登录 -> GeeTest v4 极验浮层 #geetest_login
 *       -> 验证成功 -> 页面 JS POST /nForum/user/ajax_login.json 建会话
 *       -> location.replace('/nForum/#!mainpage')
 *
 * 本类自动填写、提交登录，并延迟点击验证条一次。额外验证仍由用户完成。
 * 登录成功与否通过 Cookie main[UTMPUSERID] 非 guest 且 UTMPKEY 变化判断。
 */
public class WebviewLoginClient extends WebViewClient {

    private static final String TAG = "WebviewLoginClient";
    private static final String COOKIE_URL = "https://www.newsmth.net/";
    private static final int POLL_INTERVAL_MS = 1000;
    // 极验 v4 首次加载 CDN + 真人点选常超 25s, 放宽到 120s, 避免没点完就弹失败框
    private static final int MAX_POLL = 120;

    private final Activity activity;
    private final String username;
    private final String password;
    /** 进入登录页时的UTMPKEY基线：表单提交后必须变化才算真登录成功 */
    private final String baselineKey;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private int pollCount;
    private boolean polling;
    private boolean done;

    public WebviewLoginClient(Activity activity, String username, String password) {
        this.activity = activity;
        this.username = username;
        this.password = password;
        this.baselineKey = readUtmpKey();
        Log.i(TAG, "baseline UTMPKEY=" + baselineKey + " (登录成功后必须变化)");
    }

    /** 读取当前 Cookie 里的登录用户 ID(兼容新旧cookie名), 未登录时返回 "guest" 或 null */
    public static String readUserId() {
        return com.zfdang.zsmth_android.helpers.UtmpCookie.readUserId(COOKIE_URL);
    }

    /** 读取当前cookie里的UTMPKEY(兼容新旧cookie名)，用于判断登录是否真的重建了会话 */
    private static String readUtmpKey() {
        return com.zfdang.zsmth_android.helpers.UtmpCookie.readKey(COOKIE_URL);
    }

    /** 登录链路诊断: 全部落本地 zsmth_debug.log, 避免 logcat 被冲走 */
    private static void diag(String code, String detail) {
        com.zfdang.zsmth_android.helpers.DiagLogger.log("LoginWeb", code,
            com.zfdang.zsmth_android.helpers.DiagLogger.PASS, detail);
    }

    /** 脱敏列出三个候选域下的 cookie 名(不记 value), 定位新会话 cookie 名与域 */
    private static void dumpCookieNames() {
        String[] urls = {"https://www.newsmth.net/",
            "https://.newsmth.net/", "https://newsmth.net/"};
        for (String u : urls) {
            try {
                String cs = CookieManager.getInstance().getCookie(u);
                StringBuilder names = new StringBuilder();
                if (cs != null) {
                    for (String part : cs.split(";")) {
                        String p = part.trim();
                        int eq = p.indexOf('=');
                        if (eq > 0) names.append(p.substring(0, eq)).append(" ");
                    }
                }
                diag("COOKIES", u + " -> " + (cs == null ? "NULL" : names.toString()));
            } catch (Throwable t) {
                diag("COOKIES", u + " -> ERR " + t);
            }
        }
    }

    @Override
    public boolean shouldOverrideUrlLoading(WebView view, String url) {
        diag("URL_LOAD", String.valueOf(url));
        return false;
    }

    @Override
    public WebResourceResponse shouldInterceptRequest(WebView view, String url) {
        // 抓极验全流程请求: gt4.js / gcaptcha4.js / verify / ajax_login.json
        if (url != null && (url.contains("geetest") || url.contains("geevisit")
                || url.contains("gt4.js") || url.contains("ajax_login")
                || url.contains("gcaptcha"))) {
            diag("REQ", url);
        }
        if (url.contains("ads")) {
            return new WebResourceResponse("text/javascript", "UTF-8", null);
        }
        return null;
    }

    @Override
    public void onPageFinished(WebView view, String url) {
        super.onPageFinished(view, url);
        diag("PAGE_FINISH", String.valueOf(url) + " | user=" + readUserId() + " key=" + readUtmpKey());
        // 保护期内：WebView自己写cookie不经过OkHttp拦截器，页面加载后检查并写回真三件套
        com.zfdang.zsmth_android.WebviewCookieHandler.restoreTripleIfNeeded(view);
        if (done || url == null || !url.contains("newsmth.net")) {
            return;
        }
        injectCredentials(view);
        startPolling();
    }

    /**
     * 水木 2026-12-17 新版登录页(www2 首页): 表单 #f_login, 输入 #id / #pwd, 按钮 #b_login。
     * 流程: 自动填账号密码 -> 自动点 #b_login -> 页面 JS verify() 弹 <dialog> 极验浮层
     *       -> 延迟点击极验验证条 -> onSuccess 自动 POST ajax_login.json 建会话。
     * 注意: 必须"点 #b_login"(走 .click()), 而不是 form.submit()——
     *       form 的 submit 事件被 verify() 拦截并 preventDefault, 只有点按钮才弹极验 dialog。
     * 极验面板用 CSS 放大 1.3 倍, 方便手指点。
     * username/password 为空时跳过自动填写/点击, 让用户手动操作(换账号场景)。
     */
    private void injectCredentials(WebView view) {
        if (username == null || username.isEmpty() || password == null || password.isEmpty()) {
            Log.w(TAG, "username/password empty, let user fill manually");
            return;
        }

        final String js = "javascript:(function(){"
                + "var L=function(m){console.log('[SMTH] '+m);};"
                // 探针1: hook fetch, 抓 ajax_login.json 请求体与响应(判断是否验证成功后提交成功)
                + "var of=window.fetch;"
                + "window.fetch=function(u,o){"
                + "  if(String(u).indexOf('ajax_login')>=0){L('FETCH_REQ '+String(u));"
                + "    try{L('FETCH_BODY '+JSON.stringify(o&&o.body||''));}catch(e){}"
                + "    return of.apply(this,arguments).then(function(r){"
                + "      L('FETCH_RES status='+r.status+' ok='+r.ok);"
                + "      try{r.clone().text().then(function(t){L('FETCH_TEXT '+t.slice(0,300));});}catch(e){}"
                + "      return r;}).catch(function(e){L('FETCH_ERR '+e);throw e;});"
                + "  } return of.apply(this,arguments);};"
                // 探针2: hook alert, 页面失败弹窗文案全记下来
                + "var oa=window.alert;window.alert=function(m){L('ALERT '+m);oa(m);};"
                // 探针3: 监听 dialog 打开 + 极验面板插入
                + "try{var mo=new MutationObserver(function(){"
                + "  var d=document.querySelector('dialog');"
                + "  if(d&&d.open&&!window.__dlg){window.__dlg=1;L('DIALOG_OPEN');}"
                + "  if(document.querySelector('.geetest_panel')&&!window.__gp){window.__gp=1;L('GEETEST_PANEL_SHOWN');}"
                + "});mo.observe(document.documentElement,{childList:true,subtree:true,attributes:true});}catch(e){L('MO_ERR '+e);}"
                // 探针5: 等 initGeetest4 出现后 hook 它, 把极验按钮放大到接近满宽(340px),
                //        这样"点击按钮开始验证"的条就是绿色区域那么大, 好点。
                + "var hooked=false,hticks=0;"
                + "var htimer=setInterval(function(){"
                + "  hticks++;"
                + "  if(!hooked&&typeof window.initGeetest4==='function'){"
                + "    try{var origG=window.initGeetest4;"
                + "      window.initGeetest4=function(cfg,cb){"
                + "        cfg=cfg||{};"
                + "        cfg.nativeButton={width:'340px',height:'96px'};"
                + "        L('G4_HOOK width=340 height=96');"
                + "        return origG(cfg,cb);"
                + "      };"
                + "      hooked=true;L('G4_HOOKED');"
                + "    }catch(e){L('G4_HOOK_ERR '+e);}"
                + "  }"
                + "  if(hooked||hticks>200){clearInterval(htimer);}"
                + "},100);"
                // 探针4: 填账号密码 + 自动点登录
                + "var user=" + JSONObject.quote(username) + ";"
                + "var pass=" + JSONObject.quote(password) + ";"
                + "var filled=false,clicked=false,ticks=0;"
                + "var timer=setInterval(function(){"
                + "  ticks++;"
                + "  var u=null,p=null;"
                + "  try{ u=document.getElementById('id'); p=document.getElementById('pwd'); }catch(e){}"
                + "  if(!filled&&u&&p&&!u.disabled&&!p.disabled){"
                + "    u.value=user; p.value=pass;"
                + "    try{ u.dispatchEvent(new Event('input',{bubbles:true})); }catch(e){}"
                + "    try{ p.dispatchEvent(new Event('input',{bubbles:true})); }catch(e){}"
                + "    filled=true; L('AUTO_FILLED');"
                + "  }"
                + "  if(filled&&!clicked){"
                + "    var b=document.getElementById('b_login');"
                + "    if(b&&!b.disabled){"
                + "      try{ b.click(); clicked=true; L('AUTO_CLICK_LOGIN'); }catch(e){L('CLICK_ERR '+e);}"
                + "    }"
                + "  }"
                + "  if(filled&&clicked||ticks>80){ clearInterval(timer); }"
                + "},250);"
                // 极验浮层改造: 底部全宽大面板, 只显示验证码按钮区, 方便手指点。
                // 注意极验 class 带哈希后缀(如 geetest_holder_6c2d00a7), 必须用属性选择器 [class*="..."]。
                + "var css='[SMTH-geetest-zoom]';"
                + "var st=document.getElementById(css);"
                + "if(!st){st=document.createElement('style');st.id=css;"
                + "st.textContent='"
                // dialog: 从居中小条改成底部全宽大面板
                + "dialog[aria-label=\"登录验证\"]{position:fixed!important;left:0!important;right:0!important;"
                + "bottom:0!important;top:auto!important;margin:0!important;"
                + "width:100vw!important;max-width:100vw!important;min-height:230px!important;"
                + "padding:20px 16px 36px!important;border-radius:20px 20px 0 0!important;"
                + "background:#fff!important;box-shadow:0 -6px 24px rgba(0,0,0,.25)!important;} "
                // 隐藏 dialog 自带的"取消"小按钮, 只留验证码区
                + "dialog[aria-label=\"登录验证\"]>button{display:none!important;} "
                // slot(外层280px容器): 满宽
                + "dialog[aria-label=\"登录验证\"]>div:first-child{width:100%!important;min-height:150px!important;margin-bottom:0!important;} "
                // geetest mount/holder: 满宽(覆盖 inline width:280px), 加高
                + "#geetest_login{width:100%!important;} "
                + "[class*=\"geetest_holder_\"]{width:100%!important;min-height:130px!important;} "
                // 点击按钮区: 铺满整个 holder
                + "[class*=\"geetest_btn_click_\"]{inset:0!important;min-height:130px!important;} "
                + "[class*=\"geetest_content_\"]{min-height:130px!important;} "
                + "[class*=\"geetest_tip_\"]{font-size:26px!important;line-height:130px!important;} "
                // 验证面板(点按钮后弹出的图): 满宽
                + "[class*=\"geetest_box_wrap_\"],[class*=\"geetest_box_\"]{width:100%!important;max-width:100%!important;}';"
                + "document.head.appendChild(st);}"
                // 验证条可见后等待 800–1800ms，仅点击一次；用户操作时取消。
                + "(function(){"
                + "if(window.__smthVerifyAutoStarted)return;"
                + "window.__smthVerifyAutoStarted=true;"
                + "var end=Date.now()+60000, pending=false, finished=false, delayTimer;"
                + "function visible(el){"
                + " if(!el||!el.isConnected)return false;"
                + " var r=el.getBoundingClientRect(),s=getComputedStyle(el);"
                + " return r.width>0&&r.height>0&&s.visibility!=='hidden'&&s.display!=='none'&&!el.disabled;"
                + "}"
                + "function findButton(){"
                + " return document.querySelector('#geetest_login [class*=\"geetest_btn_click\"],dialog[open] [class*=\"geetest_btn_click\"]');"
                + "}"
                + "function stop(){finished=true;clearInterval(scan);clearTimeout(delayTimer);}"
                + "function manual(e){if(e.isTrusted)stop();}"
                + "document.addEventListener('pointerdown',manual,true);"
                + "window.addEventListener('pagehide',stop,{once:true});"
                + "var scan=setInterval(function(){"
                + " if(finished||Date.now()>end){stop();document.removeEventListener('pointerdown',manual,true);return;}"
                + " var b=findButton();"
                + " if(pending||!visible(b))return;"
                + " pending=true;"
                + " var delay=800+Math.floor(Math.random()*1001);"
                + " console.log('[SMTH] AUTO_VERIFY_SCHEDULED delay='+delay);"
                + " delayTimer=setTimeout(function(){"
                + "  pending=false;"
                + "  if(finished)return;"
                + "  if(document.hidden||!visible(b)||findButton()!==b)return;"
                + "  stop();"
                + "  document.removeEventListener('pointerdown',manual,true);"
                + "  var r=b.getBoundingClientRect();"
                + "  console.log('[SMTH] VERIFY_TOUCH '+JSON.stringify({x:(r.left+r.width/2)/innerWidth,y:(r.top+r.height/2)/innerWidth}));"
                + "  console.log('[SMTH] AUTO_VERIFY_CLICK');"
                + " },delay);"
                + "},250);"
                + "})();"
                + "L('PROBE_READY CSS_GEETEST');"
                + "})();";

        try {
            if (Build.VERSION.SDK_INT >= 19) {
                view.evaluateJavascript(js, null);
            } else {
                view.loadUrl(js);
            }
        } catch (Throwable t) {
            Log.e(TAG, "inject credentials failed", t);
        }
    }

    private void startPolling() {
        if (polling || done) return;
        polling = true;
        pollCount = 0;
        handler.post(pollRunnable);
    }

    private final Runnable pollRunnable = new Runnable() {
        @Override public void run() {
            if (done) return;

            String userId = readUserId();
            String currentKey = readUtmpKey();
            boolean keyChanged = currentKey != null && !currentKey.equals(baselineKey);
            if (userId != null && userId.length() > 0 && !"guest".equalsIgnoreCase(userId)
                    && keyChanged) {
                Log.i(TAG, "login success, UTMPUSERID=" + userId
                    + " UTMPKEY " + baselineKey + " -> " + currentKey + " (changed)");
                finishWithResultOk();
                return;
            }
            // 用户名还在但UTMPKEY没变 = 表单提交后服务端没下发新会话(可能是旧cookie残留/登录被拒)
            if (pollCount % 5 == 0) {
                diag("POLL", "#" + pollCount + " user=" + userId + " key=" + currentKey
                        + " baseline=" + baselineKey + " keyChanged=" + keyChanged);
                // 诊断: 列出各域下的 cookie 名(脱敏只留名字), 查清新会话 cookie 叫啥/写在哪个域
                dumpCookieNames();
            }

            if (++pollCount > MAX_POLL) {
                // 轮询结束仍未登录成功：密码错误/账号异常/网络失败都会走到这里。
                // 必须结束当前页面并返回，否则用户卡在 WebView 错误页无法重新输入密码。
                diag("TIMEOUT", "after " + MAX_POLL + "s, user=" + userId + " key=" + currentKey);
                Log.w(TAG, "login not confirmed after " + MAX_POLL + "s, back to login form");
                done = true;
                polling = false;
                handler.removeCallbacks(pollRunnable);
                activity.runOnUiThread(new Runnable() {
                    @Override public void run() {
                        Runnable doFail = () -> {
                            if (activity instanceof com.zfdang.zsmth_android.WebviewLoginActivity) {
                                ((com.zfdang.zsmth_android.WebviewLoginActivity) activity).failAndFinish(
                                    com.zfdang.zsmth_android.LoginActivity.ERR_TYPE_OTHER, "login timeout");
                            } else {
                                activity.finish();
                            }
                        };
                        try {
                            new android.app.AlertDialog.Builder(activity)
                                .setTitle("登录失败")
                                .setMessage("未能登录，请返回重新检查账号密码或稍后重试。")
                                .setPositiveButton("返回", (dialog, which) -> doFail.run())
                                .setOnCancelListener(dialog -> doFail.run())
                                .setCancelable(false)
                                .show();
                        } catch (Throwable t) {
                            Log.e(TAG, "show login failed dialog error", t);
                            doFail.run();
                        }
                    }
                });
                return;
            }
            handler.postDelayed(this, POLL_INTERVAL_MS);
        }
    };

    private void finishWithResultOk() {
        if (done) return;
        done = true;
        polling = false;
        handler.removeCallbacks(pollRunnable);
        // 真登录成功 → 通知状态机转 LOGGED_IN。
        // 覆盖所有登录入口(我的页/版面/帖子/验证码页)，不依赖各调用方onActivityResult是否处理。
        String okUser = readUserId();
        // 手动登录成功也记完整三件套到日志(和静默登录SUCCESS_KEY_CHANGED一致)
        com.zfdang.zsmth_android.helpers.DiagLogger.log("ManualLogin", "SUCCESS",
            com.zfdang.zsmth_android.helpers.DiagLogger.PASS,
            "userId=" + okUser + " | "
                + com.zfdang.zsmth_android.helpers.SilentLoginHelper.readUtmpTriple());
        // 同步落盘到 SharedPreferences(带时间戳), 不受日志被清空影响, 供"恢复UTMP并注销"使用
        String okKey = com.zfdang.zsmth_android.helpers.UtmpCookie.readKey(COOKIE_URL);
        String okNum = com.zfdang.zsmth_android.helpers.UtmpCookie.readNum(COOKIE_URL);
        com.zfdang.zsmth_android.helpers.TripleStore.save(okUser, okKey, okNum);
        com.zfdang.zsmth_android.helpers.LoginStateManager.onLoginSuccess(okUser);
        try {
            Intent resultIntent = new Intent();
            activity.setResult(Activity.RESULT_OK, resultIntent);
            activity.finish();
        } catch (Throwable t) {
            Log.e(TAG, "finish activity failed", t);
        }
    }

    @Override
    public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
        super.onReceivedError(view, request, error);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Log.e(TAG, "WebView error: " + error.getDescription() + " for URL: " + request.getUrl());
        }
    }

    @Override
    public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
        super.onReceivedError(view, errorCode, description, failingUrl);
        Log.e(TAG, "WebView error: " + description + " (code: " + errorCode + ") for URL: " + failingUrl);
    }

    @Override
    public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
        try {
            String host = (error != null && error.getUrl() != null) ? error.getUrl() : null;
            if (host == null && view != null && view.getUrl() != null) {
                host = view.getUrl();
            }
            Log.e(TAG, "onReceivedSslError for host: " + host + ", primaryError=" + (error != null ? error.getPrimaryError() : "null"));
            if (host != null && host.contains("newsmth.net")) {
                handler.proceed();
                Log.w(TAG, "Proceeding SSL error for trusted host: " + host);
            } else {
                handler.cancel();
                Log.w(TAG, "Cancelled SSL for host: " + host);
            }
        } catch (Exception e) {
            Log.e(TAG, "Exception in onReceivedSslError", e);
            try {
                handler.cancel();
            } catch (Exception ignored) {}
        }
    }
}
