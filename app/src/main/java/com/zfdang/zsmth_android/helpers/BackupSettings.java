package com.zfdang.zsmth_android.helpers;

/** 以 Settings 的实际字段类型为准，兼容旧包没有类型标记的数字。 */
public final class BackupSettings {
  private BackupSettings() {}

  static Object value(String key, Object raw) {
    switch (key) {
      case "username": case "device_signature": case "forward_target":
        if (raw instanceof String) return raw;
        break;
      case "PAGE_TURN_VIBRATE_MS": case "ZSMTH_FONT_INDEX": case "LAST_LAUNCH_VERSION":
      case "TOPIC_SORT_MODE": case "FEED_SORT_MODE":
        if (raw instanceof Integer || raw instanceof Long) {
          long n = ((Number) raw).longValue();
          if (n < 0 || n > Integer.MAX_VALUE) break;
          if (key.endsWith("_SORT_MODE") && n > 1) break;
          if ("ZSMTH_FONT_INDEX".equals(key) && n > 5) break;
          return (int) n;
        }
        break;
      case "save_info": case "use_device_signature": case "hide_zero_reply": case "show_sticky_topic":
      case "LOAD_ORIGINAL_IMAGE": case "IMAGE_GRID_MODE": case "LOGIN_WITH_VERIFICATION":
      case "IMAGE_SOURCE_CDN": case "BOARD_MASTER_ONLY": case "NIGHT_MODE":
      case "NOTIFICATION_MAIL": case "NOTIFICATION_AT": case "NOTIFICATION_LIKE":
      case "NOTIFICATION_REPLY": case "LAUNCH_HOTTOPIC_AS_ENTRY": case "VOLUME_KEY_SCROLL":
      case "PAGE_TURN_VIBRATE":
        if (raw instanceof Boolean) return raw;
        break;
      default:
        // 密码、草稿、登录态、重试锁和未知字段均不在可迁移设置中。
        return null;
    }
    throw new IllegalArgumentException("备份设置值无效 " + key);
  }

  static boolean canRestoreUsername(String current, String incoming, boolean hasPassword) {
    return current.equals(incoming) || (current.isEmpty() && !hasPassword);
  }
}
