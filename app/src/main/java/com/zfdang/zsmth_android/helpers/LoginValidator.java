package com.zfdang.zsmth_android.helpers;

import com.zfdang.zsmth_android.newsmth.SessionCheck;

import com.zfdang.zsmth_android.newsmth.SMTHHelper;

/**
 * 登录态验证：全 App 唯一验证入口。
 *
 * 判定"真的登录了"必须同时满足两个条件：
 *  1. WebView cookie 里有有效用户名(非 guest)——readUserId()
 *  2. 实际访问版面成功(服务端会话真的建立)——SMTHHelper.checkBoardSession()
 *
 * 只验第1条会"假成功"：水木窗口过多时 cookie 会被短暂写入用户名，
 * 但会话没建立，紧接着就被踢出来。所有自动登录的成功判定都必须走这里。
 */
public final class LoginValidator {
  private LoginValidator() {}

  /** 后台线程池执行验证(checkBoardSession 是同步阻塞的 HTTP 调用) */
  private static final java.util.concurrent.ExecutorService EXECUTOR =
      java.util.concurrent.Executors.newSingleThreadExecutor();

  public interface Callback {
    void onResult(String userId);
  }

  static final class Result {
    final SessionCheck state;
    final String userId;

    Result(SessionCheck state, String userId) {
      this.state = state;
      this.userId = state == SessionCheck.VALID ? userId : null;
    }
  }

  static Result verifySync() {
    String userId = SilentLoginHelper.readUserId();
    if (userId == null || userId.isEmpty() || "guest".equalsIgnoreCase(userId)) {
      return new Result(SessionCheck.INVALID, null);
    }
    return new Result(SMTHHelper.checkBoardSession(), userId);
  }

  public static void verify(Callback callback) {
    check(result -> callback.onResult(result.userId));
  }

  interface ResultCallback {
    void onResult(Result result);
  }

  static void check(ResultCallback callback) {
    EXECUTOR.execute(() -> {
      Result result = verifySync();
      new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> callback.onResult(result));
    });
  }
}
