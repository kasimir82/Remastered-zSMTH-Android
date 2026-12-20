package com.zfdang.zsmth_android.helpers;

import android.app.Activity;
import android.content.Intent;
import android.text.TextUtils;
import android.widget.Toast;

import com.zfdang.zsmth_android.LoginActivity;
import com.zfdang.zsmth_android.Settings;
import com.zfdang.zsmth_android.WebviewLoginActivity;
import com.zfdang.zsmth_android.newsmth.AjaxResponse;
import com.zfdang.zsmth_android.newsmth.GuestReadVerificationException;

/**
 * 「服务端返回未登录/需阅读验证」的统一恢复入口。
 * 帖子、版面、信息流、收藏夹等所有需要登录的场景都走这里。
 *
 * 2026-12-19 改版：
 * - 自动登录场景（SESSION_LOST，用户没点过注销）：直接打开 WebviewLoginActivity，
 *   带已保存账号密码 + force_login，自动填表并点登录，用户只需在底部极验窗口点一下验证。
 *   不再弹「需要登录 / 去登录」对话框，避免用户多点一次。
 * - 只有用户主动注销（USER_LOGGED_OUT）才停在用户名密码输入页，让用户手动登录。
 */
public final class LoginRecoveryHelper {
  private LoginRecoveryHelper() {}

  private static long sLastAttempt = 0;
  private static final long DEBOUNCE_MS = 30 * 1000;
  public static final int LOGIN_REQUEST_CODE = 9101;

  /** 登录成功后由各 Activity 的 onActivityResult 调用 */
  public static boolean isLoginResult(int requestCode) {
    return requestCode == LOGIN_REQUEST_CODE;
  }

  /** 统一判断「未登录/需验证」类错误，供各页面错误回调复用。 */
  public static boolean isGuestError(Throwable e) {
    if (e == null) return false;
    if (e instanceof GuestReadVerificationException) return true;

    // errorBody().string() 只能读一次：先读一次到字符串，再统一判断 JSON 或 HTML 错误页
    String body = null;
    int httpCode = 0;
    if (e instanceof retrofit2.HttpException) {
      retrofit2.HttpException he = (retrofit2.HttpException) e;
      httpCode = he.code();
      if (he.response() != null && he.response().errorBody() != null) {
        try {
          body = he.response().errorBody().string();
        } catch (Exception ignored) {}
      }
    }
    if (body != null && !body.isEmpty()) {
      // JSON 型：{"ajax_st":0,"ajax_code":"0002","ajax_msg":"您未登录..."}
      if (body.contains("0002") || body.contains("未登录") || body.contains("请登录")
          || body.contains("登录后继续")) {
        return true;
      }
      try {
        AjaxResponse ajax = new com.google.gson.Gson().fromJson(body, AjaxResponse.class);
        if (ajax != null && "0002".equals(ajax.getAjax_code())) return true;
      } catch (Exception ignored) {}
    }
    // 403 且 body 为空时也要认（部分接口只给状态码）
    if (httpCode == 403) return true;

    String msg = e.getMessage();
    return msg != null && (msg.contains("您未登录") || msg.contains("请登录后继续操作"));
  }

  /**
   * @param activity   触发的 Activity（用于跳转/生命周期判断）
   * @param where      日志标签，区分来源(post/board/feed/favorite)
   * @param onReload   预留：登录成功后由各 Activity 自己刷新，这里不直接使用
   */
  public static void handleGuestError(final Activity activity, final String where, final Runnable onReload) {
    LoginThrottle.dumpState("LoginRecovery[" + where + "]-enter");
    if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
      android.util.Log.w(LoginThrottle.TAG_DBG, "LoginRecovery[" + where + "] skipped: activity gone");
      return;
    }
    LoginThrottle.onCookieLost(); // cookie失效：清静默成功锁

    long now = System.currentTimeMillis();
    if (now - sLastAttempt < DEBOUNCE_MS) {
      android.util.Log.d(LoginThrottle.TAG_DBG, "LoginRecovery[" + where + "] SKIP debounce " + (now - sLastAttempt) + "ms");
      return;
    }
    sLastAttempt = now;

    boolean manualOnly = LoginStateManager.isUserLoggedOut();
    if (manualOnly) {
      // 用户主动注销：停在用户名密码输入页，由用户自己登录
      android.util.Log.d(LoginThrottle.TAG_DBG, "LoginRecovery[" + where + "] -> manual login (user logged out)");
      launchLoginPage(activity, false);
    } else {
      // 自动恢复：带账号密码+force_login，网页自动填表点登录，用户只需点极验
      android.util.Log.d(LoginThrottle.TAG_DBG, "LoginRecovery[" + where + "] -> auto login (saved credentials, wait GeeTest)");
      Toast.makeText(activity.getApplicationContext(), "正在恢复登录，请完成验证", Toast.LENGTH_SHORT).show();
      launchLoginPage(activity, true);
    }
  }

  /**
   * auto=true：自动登录，带已存账号密码拉起 WebviewLoginActivity，自动填表并点登录，
   *            用户只需在底部极验点一下；
   * auto=false：手动登录，停在 app 原生的 LoginActivity 输入用户名密码
   *            （点登录后再由 LoginActivity 拉起 WebviewLoginActivity 过极验）。
   */
  private static void launchLoginPage(Activity activity, boolean auto) {
    if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
    Intent intent;
    if (auto) {
      intent = new Intent(activity, WebviewLoginActivity.class);
      String username = Settings.getInstance().getUsername();
      String password = Settings.getInstance().getPassword();
      if (!TextUtils.isEmpty(username) && !TextUtils.isEmpty(password)) {
        intent.putExtra("USERNAME", username);
        intent.putExtra("PASSWORD", password);
      }
      intent.putExtra("force_login", true);
    } else {
      intent = new Intent(activity, LoginActivity.class);
    }
    try {
      activity.startActivityForResult(intent, LOGIN_REQUEST_CODE);
    } catch (Throwable t) {
      Toast.makeText(activity.getApplicationContext(), "无法打开登录页: " + t.getMessage(), Toast.LENGTH_LONG).show();
    }
  }
}
