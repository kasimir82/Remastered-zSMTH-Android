package com.zfdang.zsmth_android;

/** 时间均来自 elapsedRealtime，包含息屏休眠。-1 代表没有匹配当前配置的请求或缓存。 */
final class FeedRefreshPolicy {
  static final long TTL_MS = 10 * 60 * 1000L;
  enum Action { JOIN, CACHE, WAIT_FOR_LOGIN, FETCH }

  private FeedRefreshPolicy() {}

  private static boolean fresh(long now, long start) {
    return start >= 0 && now >= start && now - start < TTL_MS;
  }

  // 调用前已排除主动注销。已有本次会话的列表时，回前台不重复等待冷启动验证。
  static Action decide(long now, long requestStart, long cacheStart, boolean manual,
                       boolean sessionReady, boolean hasSessionRows) {
    if (fresh(now, requestStart)) return Action.JOIN;
    if (!manual && fresh(now, cacheStart)) return Action.CACHE;
    if (manual || requestStart >= 0 || hasSessionRows || sessionReady) return Action.FETCH;
    return Action.WAIT_FOR_LOGIN;
  }
}
