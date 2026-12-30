package com.zfdang.zsmth_android.helpers;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;

import com.zfdang.SMTHApplication;
import com.zfdang.zsmth_android.models.Topic;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 帖子发帖/回复时间的本地缓存。
 *
 * 水木版面列表对「今天」的时间返回纯时刻(HH:mm:ss)，对更早的只返回日期(yyyy-MM-dd)。
 * 纯时刻里的精确时间在帖子过了今天后服务端就不再给，所以趁它还是今天时存下来。
 * 每条记录存 5 项：topicID / 发帖日期 / 发帖时间 / 最后回复日期 / 最后回复时间。
 * 时间字段在服务端只给日期时为空串。
 *
 * 沿用 v2 表，topic_id 用「版面/帖子ID」隔离；读取旧数据时兼容纯数字 ID。
 */
public final class TopicTimeCache {
  private static final String TAG = "TopicTimeCache";

  private static final String DB_NAME = "topic_time_cache.db";
  private static final int DB_VERSION = 2;
  private static final String TABLE = "topic_time";
  private static final String COL_ID = "topic_id";
  private static final String COL_PUB_DATE = "publish_date";
  private static final String COL_PUB_TIME = "publish_time";
  private static final String COL_REPLY_DATE = "reply_date";
  private static final String COL_REPLY_TIME = "reply_time";

  private static class Holder {
    private static final TopicTimeCache INSTANCE = new TopicTimeCache();
  }

  public static TopicTimeCache getInstance() {
    return Holder.INSTANCE;
  }

  private final DbHelper dbHelper;

  private TopicTimeCache() {
    dbHelper = new DbHelper(SMTHApplication.getAppContext());
  }

  private static class DbHelper extends SQLiteOpenHelper {
    DbHelper(Context context) {
      super(context, DB_NAME, null, DB_VERSION);
    }

    @Override public void onCreate(SQLiteDatabase db) {
      db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE + " ("
          + COL_ID + " TEXT PRIMARY KEY, "
          + COL_PUB_DATE + " TEXT DEFAULT '', "
          + COL_PUB_TIME + " TEXT DEFAULT '', "
          + COL_REPLY_DATE + " TEXT DEFAULT '', "
          + COL_REPLY_TIME + " TEXT DEFAULT '')");
      db.execSQL("CREATE INDEX IF NOT EXISTS idx_topic_time_pubdate ON " + TABLE + "(" + COL_PUB_DATE + ")");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
      // 升级时保留已有时刻；旧表若缺少字段，只补字段。
      List<String> columns = new ArrayList<>();
      try (Cursor c = db.rawQuery("PRAGMA table_info(" + TABLE + ")", null)) {
        while (c.moveToNext()) columns.add(c.getString(1));
      }
      if (!columns.isEmpty()) {
        for (String field : new String[]{COL_PUB_DATE, COL_PUB_TIME, COL_REPLY_DATE, COL_REPLY_TIME}) {
          if (!columns.contains(field)) {
            db.execSQL("ALTER TABLE " + TABLE + " ADD COLUMN " + field + " TEXT DEFAULT ''");
          }
        }
      }
      onCreate(db);
    }
  }

  /** 日期+时间的解析结果 */
  public static class DateTime {
    public final String date; // yyyy-MM-dd
    public final String time; // HH:mm:ss，纯时刻时有值；只有日期时为空串

    DateTime(String date, String time) {
      this.date = date;
      this.time = time;
    }
  }

  private static final TimeZone BEIJING = TimeZone.getTimeZone("Asia/Shanghai");
  private static final Pattern RAW = Pattern.compile(
      "(?:(\\d{4})-(\\d{1,2})-(\\d{1,2})\\s*)?(?:(\\d{1,2}):(\\d{2})(?::(\\d{2}))?)?");
  private static final Pattern SPACE = Pattern.compile("\\p{Z}");

  /** 每页只取一次时间，避免跨零点时把同一页分配给两个日期。 */
  static DateTime parseDateTime(String raw, long now) {
    String text = raw == null ? "" : SPACE.matcher(raw).replaceAll(" ").trim();
    Matcher m = RAW.matcher(text);
    if (text.isEmpty() || !m.matches()) return new DateTime("", "");
    String date;
    if (m.group(1) != null) {
      date = m.group(1) + "-" + pad(m.group(2)) + "-" + pad(m.group(3));
    } else {
      // 23:59 的响应可能在次日 00:00 才到达，避免把它当作今晚的帖子。
      java.util.Calendar c = java.util.Calendar.getInstance(BEIJING, Locale.US);
      c.setTimeInMillis(now);
      if (Integer.parseInt(m.group(4)) > c.get(java.util.Calendar.HOUR_OF_DAY) + 1) {
        c.add(java.util.Calendar.DAY_OF_MONTH, -1);
      }
      date = c.get(java.util.Calendar.YEAR) + "-" + pad("" + (c.get(java.util.Calendar.MONTH) + 1))
          + "-" + pad("" + c.get(java.util.Calendar.DAY_OF_MONTH));
    }
    String time = m.group(4) == null ? "" : pad(m.group(4)) + ":" + m.group(5) + ":"
        + (m.group(6) == null ? "00" : m.group(6));
    return new DateTime(date, time);
  }

  private static String pad(String n) { return n.length() == 1 ? "0" + n : n; }

  // 日期可由服务器纠正；发帖时刻不可由日期覆盖。回复日期改变时则不能沿用旧时刻。
  static TopicTime merge(TopicTime old, TopicTime incoming, boolean importing) {
    if (old == null) return incoming;
    String pd = incoming.publishDate.isEmpty() || (importing && !old.publishDate.isEmpty())
        ? old.publishDate : incoming.publishDate;
    String pt = old.publishTime;
    if (pt.isEmpty() && (!importing || pd.equals(incoming.publishDate))) pt = incoming.publishTime;
    String rd = incoming.replyDate;
    String rt = incoming.replyTime;
    if (rd.isEmpty() || (importing && old.replyDate.compareTo(rd) > 0)) {
      rd = old.replyDate;
      rt = old.replyTime;
    } else if (rd.equals(old.replyDate) && (rt.isEmpty() || (importing && old.replyTime.compareTo(rt) > 0))) {
      rt = old.replyTime;
    }
    return new TopicTime(pd, pt, rd, rt);
  }

  static boolean legacyMatches(DateTime pub, TopicTime legacy) {
    if (pub.date.isEmpty()) return false;
    if (pub.date.equals(legacy.publishDate)) return true;
    // 旧版用设备日期补全时刻。仅在旧设备时区能解释日期差异时才借用旧时刻。
    if (legacy.publishTime.isEmpty()) return false;
    java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
    fmt.setTimeZone(BEIJING);
    fmt.setLenient(false);
    try {
      java.util.Date instant = fmt.parse(pub.date + " " + legacy.publishTime);
      java.text.SimpleDateFormat local = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US);
      return legacy.publishDate.equals(local.format(instant));
    } catch (java.text.ParseException e) {
      return false;
    }
  }

  /** 先把能核实的历史时刻归到服务器日期，确认未丢精度后才允许删除旧键。 */
  static TopicTime migrate(TopicTime scoped, TopicTime legacy, DateTime pub) {
    if (legacy == null || !legacyMatches(pub, legacy)) return null;
    if (!pub.time.isEmpty() && !legacy.publishTime.isEmpty() && !pub.time.equals(legacy.publishTime)) return null;
    if (scoped != null && !scoped.publishTime.isEmpty() && !legacy.publishTime.isEmpty()
        && !scoped.publishTime.equals(legacy.publishTime)) return null;
    TopicTime corrected = new TopicTime(pub.date, legacy.publishTime, legacy.replyDate, legacy.replyTime);
    TopicTime result = merge(scoped, corrected, true);
    if (!legacy.publishTime.isEmpty() && !legacy.publishTime.equals(result.publishTime)) return null;
    return result;
  }

  private static String key(String board, String id) {
    return board == null || board.isEmpty() ? id : board + "/" + id;
  }

  private static final String[] FIELDS = {COL_ID, COL_PUB_DATE, COL_PUB_TIME, COL_REPLY_DATE, COL_REPLY_TIME};

  private static Map<String, TopicTime> read(SQLiteDatabase db, List<String> keys) {
    Map<String, TopicTime> found = new HashMap<>();
    // 兼容较旧 SQLite 的绑定变量数量限制。
    for (int i = 0; i < keys.size(); i += 500) {
      List<String> chunk = keys.subList(i, Math.min(i + 500, keys.size()));
      String args = android.text.TextUtils.join(",", java.util.Collections.nCopies(chunk.size(), "?"));
      try (Cursor c = db.query(TABLE, FIELDS, COL_ID + " IN (" + args + ")",
          chunk.toArray(new String[0]), null, null, null)) {
        while (c.moveToNext()) {
          found.put(c.getString(0), new TopicTime(nullToEmpty(c.getString(1)), nullToEmpty(c.getString(2)),
              nullToEmpty(c.getString(3)), nullToEmpty(c.getString(4))));
        }
      }
    }
    return found;
  }

  private static void put(SQLiteDatabase db, String id, TopicTime t) {
    ContentValues v = new ContentValues();
    v.put(COL_ID, id);
    v.put(COL_PUB_DATE, t.publishDate);
    v.put(COL_PUB_TIME, t.publishTime);
    v.put(COL_REPLY_DATE, t.replyDate);
    v.put(COL_REPLY_TIME, t.replyTime);
    if (db.insertWithOnConflict(TABLE, null, v, SQLiteDatabase.CONFLICT_REPLACE) == -1) {
      throw new android.database.sqlite.SQLiteException("Cannot store topic time");
    }
  }

  public synchronized void resolvePage(String board, List<Topic> topics, long now) {
    if (topics.isEmpty()) return;
    try {
      resolvePage(dbHelper.getWritableDatabase(), board, topics, now);
    } catch (RuntimeException e) {
      Log.w(TAG, "Time cache unavailable, using page timestamps", e);
    }
  }

  static void resolvePage(SQLiteDatabase db, String board, List<Topic> topics, long now) {
    List<String> keys = new ArrayList<>();
    for (Topic t : topics) {
      String id = t.getTopicID();
      if (id == null || id.isEmpty()) continue;
      keys.add(key(board, id));
      keys.add(id);
    }
    db.beginTransaction();
    try {
      Map<String, TopicTime> found = read(db, keys);
      for (Topic t : topics) {
        String id = t.getTopicID();
        if (id == null || id.isEmpty()) continue;
        String k = key(board, id);
        DateTime pub = parseDateTime(t.getPublishDate(), now);
        DateTime rep = parseDateTime(t.getReplyDate(), now);
        TopicTime old = found.get(k);
        TopicTime legacy = found.get(id);
        // 老备份没有版面信息。只在日期可核对且时刻不冲突时认领。
        TopicTime migrated = k.equals(id) ? null : migrate(old, legacy, pub);
        if (migrated != null) {
          old = migrated;
          db.delete(TABLE, COL_ID + "=?", new String[]{id});
          found.remove(id);
        }
        TopicTime joined = merge(old, new TopicTime(pub.date, pub.time, rep.date, rep.time), false);
        if (!joined.publishDate.isEmpty() || !joined.replyDate.isEmpty()) {
          if (!joined.sameAs(found.get(k))) put(db, k, joined);
          found.put(k, joined);
          t.resolveSortTimes(joined.publishDate, joined.publishTime, joined.replyDate, joined.replyTime);
        }
      }
      db.setTransactionSuccessful();
    } finally {
      db.endTransaction();
    }
  }

  /** 一条缓存记录 */
  public static class TopicTime {
    public final String publishDate;
    public final String publishTime;
    public final String replyDate;
    public final String replyTime;

    boolean sameAs(TopicTime other) {
      return other != null && publishDate.equals(other.publishDate) && publishTime.equals(other.publishTime)
          && replyDate.equals(other.replyDate) && replyTime.equals(other.replyTime);
    }

    TopicTime(String publishDate, String publishTime, String replyDate, String replyTime) {
      this.publishDate = publishDate;
      this.publishTime = publishTime;
      this.replyDate = replyDate;
      this.replyTime = replyTime;
    }
  }

  public synchronized int count() {
    try (Cursor c = dbHelper.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM " + TABLE, null)) {
      return c.moveToFirst() ? c.getInt(0) : 0;
    }
  }

  /** 导出全部记录为 JSON 数组字符串 */
  public synchronized String exportJson() {
    SQLiteDatabase db = dbHelper.getReadableDatabase();
    StringBuilder sb = new StringBuilder("[");
    boolean first = true;
    try (Cursor c = db.query(TABLE, FIELDS, null, null, null, null, null)) {
      while (c.moveToNext()) {
        if (!first) sb.append(",");
        first = false;
        sb.append("{\"id\":")
            .append(org.json.JSONObject.quote(nullToEmpty(c.getString(0))))
            .append(",\"pd\":").append(org.json.JSONObject.quote(nullToEmpty(c.getString(1))))
            .append(",\"pt\":").append(org.json.JSONObject.quote(nullToEmpty(c.getString(2))))
            .append(",\"rd\":").append(org.json.JSONObject.quote(nullToEmpty(c.getString(3))))
            .append(",\"rt\":").append(org.json.JSONObject.quote(nullToEmpty(c.getString(4))))
            .append("}");
      }
    }
    sb.append("]");
    return sb.toString();
  }

  private static String nullToEmpty(String s) {
    return s == null ? "" : s;
  }

  /** 从 JSON 数组导入记录（合并同 id，保留本机精确时刻），返回导入条数 */
  public synchronized int importJson(String json) {
    if (json == null || json.isEmpty()) return 0;
    int imported = 0;
    try {
      org.json.JSONArray arr = new org.json.JSONArray(json);
      SQLiteDatabase db = dbHelper.getWritableDatabase();
      db.beginTransaction();
      try {
        for (int i = 0; i < arr.length(); i++) {
          org.json.JSONObject o = arr.getJSONObject(i);
          String id = o.optString("id", "");
          if (id.isEmpty()) continue;
          TopicTime local = read(db, java.util.Collections.singletonList(id)).get(id);
          TopicTime incoming = new TopicTime(o.optString("pd", ""), o.optString("pt", ""),
              o.optString("rd", ""), o.optString("rt", ""));
          put(db, id, merge(local, incoming, true));
          imported++;
        }
        db.setTransactionSuccessful();
      } finally {
        db.endTransaction();
      }
      Log.i(TAG, "importJson: " + imported + " records");
    } catch (Exception t) {
      Log.w(TAG, "importJson failed: " + t.getMessage());
      throw new IllegalStateException("时间缓存导入失败", t);
    }
    return imported;
  }

  /** 仅清理过期且没有精确发帖时刻的记录。 */
  public synchronized int cleanObsolete(String cutoffDate) {
    if (cutoffDate == null || cutoffDate.isEmpty()) return 0;
    try {
      SQLiteDatabase db = dbHelper.getWritableDatabase();
      String where = COL_PUB_TIME + " = '' AND " + COL_REPLY_DATE + " < ? AND " + COL_PUB_DATE + " < ?";
      int deleted = db.delete(TABLE, where, new String[] { cutoffDate, cutoffDate });
      Log.i(TAG, "cleanObsolete before " + cutoffDate + ": deleted " + deleted);
      return deleted;
    } catch (Throwable t) {
      Log.w(TAG, "cleanObsolete failed: " + t.getMessage());
      return 0;
    }
  }

  /**
   * 清理 publish_date 早于 cutoffDate(yyyy-MM-dd) 的记录。
   * 返回删除条数。
   */
  public synchronized int cleanBefore(String cutoffDate) {
    if (cutoffDate == null || cutoffDate.isEmpty()) return 0;
    try {
      SQLiteDatabase db = dbHelper.getWritableDatabase();
      int deleted = db.delete(TABLE, COL_PUB_DATE + " < ? AND " + COL_PUB_DATE + " != ''",
          new String[] { cutoffDate });
      Log.i(TAG, "cleanBefore " + cutoffDate + ": deleted " + deleted);
      return deleted;
    } catch (Throwable t) {
      Log.w(TAG, "cleanBefore failed: " + t.getMessage());
      return 0;
    }
  }
}
