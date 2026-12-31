package com.zfdang.zsmth_android;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;

import com.zfdang.SMTHApplication;
import com.zfdang.zsmth_android.helpers.LoginStateManager;
import com.zfdang.zsmth_android.helpers.SilentLoginHelper;
import com.zfdang.zsmth_android.helpers.UtmpCookie;
import com.zfdang.zsmth_android.models.ComposePostContext;
import com.zfdang.zsmth_android.newsmth.AjaxResponse;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 只在本机保存回帖索引，不保存正文、引用、账号凭证。 */
final class ReplyHistory extends SQLiteOpenHelper {
  private static ReplyHistory instance;

  static synchronized ReplyHistory get() {
    if (instance == null) instance = new ReplyHistory(SMTHApplication.getAppContext());
    return instance;
  }

  private ReplyHistory(Context context) {
    super(context, new File(context.getNoBackupFilesDir(), "sent_replies.db").getPath(), null, 1);
  }

  @Override public void onCreate(SQLiteDatabase db) {
    db.execSQL("CREATE TABLE replies (account TEXT NOT NULL, board TEXT NOT NULL COLLATE NOCASE,"
        + " topic TEXT NOT NULL, label TEXT NOT NULL, title TEXT NOT NULL,"
        + " replied_at INTEGER NOT NULL, replies_count INTEGER NOT NULL,"
        + " PRIMARY KEY(account, board, topic))");
    db.execSQL("CREATE INDEX recent_replies ON replies(account, replied_at DESC)");
  }

  @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
    throw new IllegalStateException("Unsupported reply history version");
  }

  static String normalize(String id) {
    String name = id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
    return name.equals("guest") || name.equals("deleted") ? "" : name;
  }

  static String account() {
    if (LoginStateManager.isUserLoggedOut()) return "";
    String id = UtmpCookie.readUserId(SilentLoginHelper.COOKIE_URL);
    if (id == null && SMTHApplication.isValidUser()) {
      com.zfdang.zsmth_android.newsmth.UserStatus user = SMTHApplication.activeUser;
      if (user != null) id = user.getId();
    }
    return normalize(id);
  }

  static Pending capture(ComposePostContext context) {
    if (context.getComposingMode() != ComposePostContext.MODE_REPLY_POST) return null;
    return new Pending(account(), context);
  }

  static final class Pending {
    final String account, board, label, topic, title;

    Pending(String account, ComposePostContext context) {
      this.account = account;
      board = context.getBoardEngName();
      label = context.getBoardLabel() == null ? "" : context.getBoardLabel();
      topic = context.getTopicId();
      String raw = context.getPostTitle();
      title = raw == null ? "" : raw.replaceFirst("(?i)^(?:Re[:：]\\s*)+", "").trim();
    }

    String confirmedTopic(AjaxResponse result) {
      if (result == null || result.getAjax_st() != AjaxResponse.AJAX_RESULT_OK
          || PublishSequence.needsReview(result) || "0403".equals(result.getAjax_code())
          || board == null || board.isEmpty()) return null;
      if (topic != null && topic.matches("[1-9][0-9]*")) return topic;
      return result.getGroup_id() > 0 ? Integer.toString(result.getGroup_id()) : null;
    }

    void recordIfConfirmed(AjaxResponse result) {
      String id = confirmedTopic(result);
      if (id == null) return;
      try {
        if (!account.isEmpty()) get().record(account, this, id, System.currentTimeMillis());
      } catch (RuntimeException e) {
        // 正文已发布，索引失败不能把发送结果改成失败，避免误重发。
        Log.w("ReplyHistory", "Cannot save local reply index", e);
      }
    }
  }

  private void record(String owner, Pending reply, String id, long time) {
    SQLiteDatabase db = getWritableDatabase();
    db.beginTransaction();
    try {
      db.execSQL("INSERT OR IGNORE INTO replies(account,board,topic,label,title,replied_at,replies_count)"
          + " VALUES (?,?,?,?,?,?,0)", new Object[]{owner, reply.board, id, reply.label, reply.title, time});
      db.execSQL("UPDATE replies SET replies_count=replies_count+1, replied_at=?,"
          + " title=COALESCE(NULLIF(?,''),title), label=COALESCE(NULLIF(?,''),label)"
          + " WHERE account=? AND board=? AND topic=?",
          new Object[]{time, reply.title, reply.label, owner, reply.board, id});
      db.setTransactionSuccessful();
    } finally {
      db.endTransaction();
    }
  }

  static final class Row {
    final String board, topic, label, title;
    final long repliedAt;
    final int count;

    Row(Cursor c) {
      board = c.getString(0);
      topic = c.getString(1);
      label = c.getString(2).isEmpty() ? board : c.getString(2);
      title = c.getString(3).isEmpty() ? board + " #" + topic : c.getString(3);
      repliedAt = c.getLong(4);
      count = c.getInt(5);
    }
  }

  List<Row> load(String owner) {
    List<Row> rows = new ArrayList<>();
    try (Cursor cursor = getReadableDatabase().rawQuery(
        "SELECT board,topic,label,title,replied_at,replies_count FROM replies"
            + " WHERE account=? ORDER BY replied_at DESC, rowid DESC", new String[]{owner})) {
      while (cursor.moveToNext()) rows.add(new Row(cursor));
    }
    return rows;
  }
}
