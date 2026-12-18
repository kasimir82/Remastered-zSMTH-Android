package com.zfdang.zsmth_android.helpers;

import android.content.Context;
import android.content.SharedPreferences;

import com.zfdang.SMTHApplication;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * UTMP 三件套持久化存储(SharedPreferences)。
 *
 * 背景: 2026-12-18 之前「恢复UTMP并注销」只能从 zsmth_debug.log 读历史三件套,
 * 日志一旦被清空(抓调试时)就找不到, 导致功能失效。
 * 这里改为登录成功时把三件套 + 接收时间落盘, 支持多条历史记录, 自动清理 12 小时前的旧记录。
 *
 * 存储格式(单个 JSON 数组字符串):
 *   [{"userId":"xxx","key":"xxx","num":"xxx","ts":1766000000000}, ...]
 * 按 ts 升序, 最后一条即最新登录会话。
 */
public final class TripleStore {
  private TripleStore() {}

  private static final String PREF_NAME = "ZSMTH_UTMP_Triples";
  private static final String KEY_TRIPLES = "triples";
  /** 只保留最近 12 小时的三件套 */
  public static final long KEEP_WINDOW_MS = 12L * 60 * 60 * 1000;

  private static SharedPreferences pref() {
    return SMTHApplication.getAppContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
  }

  /**
   * 保存一条成功登录的三件套。写入前先删除 12 小时前的旧记录;
   * 若相同 KEY+NUM 已存在则更新其时间戳(同一次登录重复上报不产生重复记录)。
   */
  public static void save(String userId, String key, String num) {
    if (userId == null || userId.isEmpty() || "guest".equalsIgnoreCase(userId)
        || key == null || key.isEmpty() || num == null || num.isEmpty()) {
      return;
    }
    try {
      long now = System.currentTimeMillis();
      JSONArray arr = loadArray();
      JSONArray kept = new JSONArray();
      boolean updated = false;
      for (int i = 0; i < arr.length(); i++) {
        JSONObject o = arr.getJSONObject(i);
        long ts = o.optLong("ts", 0);
        if (now - ts > KEEP_WINDOW_MS) {
          continue; // 12 小时前的丢弃
        }
        String k = o.optString("key", "");
        String n = o.optString("num", "");
        if (k.equals(key) && n.equals(num)) {
          JSONObject updatedObj = new JSONObject();
          updatedObj.put("userId", userId);
          updatedObj.put("key", key);
          updatedObj.put("num", num);
          updatedObj.put("ts", now);
          kept.put(updatedObj);
          updated = true;
        } else {
          kept.put(o);
        }
      }
      if (!updated) {
        JSONObject obj = new JSONObject();
        obj.put("userId", userId);
        obj.put("key", key);
        obj.put("num", num);
        obj.put("ts", now);
        kept.put(obj);
      }
      pref().edit().putString(KEY_TRIPLES, kept.toString()).apply();
      DiagLogger.log("TripleStore", "SAVE", DiagLogger.PASS,
          "userId=" + userId + " total=" + kept.length());
    } catch (Throwable t) {
      DiagLogger.log("TripleStore", "SAVE_FAIL", DiagLogger.FAIL, String.valueOf(t));
    }
  }

  /** 读取所有仍在 12 小时窗口内的三件套, 按时间升序。读取时顺带清理过期记录。 */
  public static List<TripleLogReader.Triple> readAll() {
    List<TripleLogReader.Triple> result = new ArrayList<>();
    try {
      long now = System.currentTimeMillis();
      JSONArray arr = loadArray();
      JSONArray kept = new JSONArray();
      for (int i = 0; i < arr.length(); i++) {
        JSONObject o = arr.getJSONObject(i);
        long ts = o.optLong("ts", 0);
        if (now - ts > KEEP_WINDOW_MS) {
          continue;
        }
        kept.put(o);
        String userId = o.optString("userId", "");
        String key = o.optString("key", "");
        String num = o.optString("num", "");
        TripleLogReader.Triple t = new TripleLogReader.Triple(userId, key, num, ts);
        if (t.isValid()) {
          result.add(t);
        }
      }
      // 读取时持久化清理结果(去掉过期记录)
      if (kept.length() != arr.length()) {
        pref().edit().putString(KEY_TRIPLES, kept.toString()).apply();
      }
    } catch (Throwable t) {
      DiagLogger.log("TripleStore", "READ_FAIL", DiagLogger.FAIL, String.valueOf(t));
    }
    return result;
  }

  /** 只读最新一条(最后一次登录的三件套), 没有返回 null */
  public static TripleLogReader.Triple readLast() {
    List<TripleLogReader.Triple> all = readAll();
    return all.isEmpty() ? null : all.get(all.size() - 1);
  }

  /** 清空所有三件套记录(注销成功后不主动清, 保留历史供"恢复UTMP并注销"批量清理) */
  public static void clear() {
    pref().edit().remove(KEY_TRIPLES).apply();
  }

  private static JSONArray loadArray() {
    String json = pref().getString(KEY_TRIPLES, null);
    if (json == null || json.isEmpty()) {
      return new JSONArray();
    }
    try {
      return new JSONArray(json);
    } catch (Throwable t) {
      return new JSONArray();
    }
  }
}
