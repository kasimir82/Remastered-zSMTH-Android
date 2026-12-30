package com.zfdang.zsmth_android;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 水木版面按最后回复倒序。只控制翻页，保留边界页的全部普通帖。 */
final class FeedWindow {
  private static final int MAX_PAGES = 5;
  static final int FALLBACK_ROWS = MAX_PAGES * 30;
  private static final long FOUR_HOURS = 4L * 60 * 60 * 1000;
  private static final TimeZone ZONE = TimeZone.getTimeZone("Asia/Shanghai");
  private static final Pattern REPLY = Pattern.compile(
      "(?:(今天|昨天)|(?:(\\d{4})-)?(\\d{1,2})-(\\d{1,2}))?\\s*"
          + "(?:(\\d{1,2}):(\\d{2})(?::(\\d{2}))?)?");

  static boolean needsNext(int page, int added, boolean crossed) {
    return page < MAX_PAGES && added > 0 && !crossed;
  }

  static boolean olderThanFourHours(String raw, long now) {
    if (raw == null) return false;
    Matcher m = REPLY.matcher(raw.replaceAll("\\p{Z}", " ").trim());
    if (!m.matches() || m.group(0).isEmpty()) return false;
    Calendar c = Calendar.getInstance(ZONE, Locale.US);
    c.setTimeInMillis(now);
    c.setLenient(false);
    try {
      if ("昨天".equals(m.group(1))) c.add(Calendar.DAY_OF_MONTH, -1);
      if (m.group(3) != null) {
        int year = m.group(2) == null ? c.get(Calendar.YEAR) : Integer.parseInt(m.group(2));
        int month = Integer.parseInt(m.group(3)) - 1;
        if (m.group(2) == null && month > c.get(Calendar.MONTH)) year--;
        c.set(year, month, Integer.parseInt(m.group(4)));
      }
      // 只给日期或分钟时取该区间末尾，避免提前截断。未知格式继续读到页数上限。
      boolean dateOnly = m.group(5) == null;
      c.set(Calendar.HOUR_OF_DAY, dateOnly ? 23 : Integer.parseInt(m.group(5)));
      c.set(Calendar.MINUTE, dateOnly ? 59 : Integer.parseInt(m.group(6)));
      c.set(Calendar.SECOND, m.group(7) == null ? 59 : Integer.parseInt(m.group(7)));
      c.set(Calendar.MILLISECOND, 999);
      return c.getTimeInMillis() < now - FOUR_HOURS;
    } catch (IllegalArgumentException badDate) {
      return false;
    }
  }
}
