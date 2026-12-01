package com.zfdang.zsmth_android.helpers;

import com.zfdang.SMTHApplication;

import java.io.File;

/**
 * 清除 OkHttp 帖子缓存（cacheDir/Responses），与"我的 → 清除帖子缓存"按钮效果一致。
 * 在登录成功（含自动重登）和用户主动注销时调用，避免旧会话缓存的"未登录"页面
 * 在新会话里被继续复用。
 */
public final class PostCacheCleaner {
  private PostCacheCleaner() {}

  /** 后台线程清除帖子缓存，不阻塞调用方（登录/注销在主线程） */
  public static void clearAsync(final String reason) {
    new Thread(() -> {
      try {
        File cache = new File(SMTHApplication.getAppContext().getCacheDir(), "Responses");
        FileLess.$del(cache);
        if (!cache.exists()) {
          cache.mkdirs();
        }
        DiagLogger.log("PostCache", "CLEAR", DiagLogger.PASS,
            "cleared cacheDir/Responses | reason=" + reason);
      } catch (Throwable t) {
        DiagLogger.log("PostCache", "CLEAR_FAIL", DiagLogger.FAIL,
            "reason=" + reason + " | " + t);
      }
    }, "post-cache-clean").start();
  }
}
