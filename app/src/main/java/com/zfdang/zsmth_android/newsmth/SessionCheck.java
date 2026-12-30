package com.zfdang.zsmth_android.newsmth;

import java.util.Locale;

public enum SessionCheck {
  VALID, INVALID, UNKNOWN;

  static SessionCheck classify(int httpCode, String body) {
    if (httpCode == 401) return INVALID;
    if (httpCode != 200 || body == null || body.trim().length() < 200) return UNKNOWN;
    // FamilyLife 的游客页含 page404。普通错误和限流页不能证明会话已失效。
    String html = body.toLowerCase(Locale.US);
    if (html.contains("board-list") || html.contains("title_9")) return VALID;
    if (html.contains("page404")) return INVALID;
    return UNKNOWN;
  }
}
