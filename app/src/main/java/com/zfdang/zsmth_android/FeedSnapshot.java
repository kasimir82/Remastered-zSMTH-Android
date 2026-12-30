package com.zfdang.zsmth_android;

import com.zfdang.zsmth_android.models.Board;
import com.zfdang.zsmth_android.models.Topic;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 每轮生成独立快照。保留未过滤的数据，黑名单变化后可以重新筛选。 */
final class FeedSnapshot {
  static final class BoardPages {
    final Board board;
    final List<Topic> topics = new ArrayList<>();
    boolean more;
    boolean failed;
    boolean guestError;
    BoardPages(Board board) { this.board = board; }
  }

  /** 仅在串行的计算线程接收首页，未返回的版面暂用上轮内容。 */
  static final class FirstPages {
    private final Map<String, BoardPages> slots = new LinkedHashMap<>();
    private int remaining;
    private long lastPreview = -1;

    FirstPages(List<Board> boards) {
      for (Board b : boards) {
        BoardPages pending = new BoardPages(b);
        pending.more = true;
        slots.put(b.getBoardEngName(), pending);
      }
      remaining = slots.size();
    }

    boolean accept(BoardPages page, long now) {
      slots.put(page.board.getBoardEngName(), page);
      remaining--;
      // 第一个有内容的版面立即显示，密集返回时合并更新；最后一次始终交付。
      if (remaining > 0 && (page.topics.isEmpty()
          || (lastPreview >= 0 && now - lastPreview < 250))) return false;
      lastPreview = now;
      return true;
    }

    List<BoardPages> parts() { return new ArrayList<>(slots.values()); }
  }

  private final Map<String, List<Topic>> byBoard = new HashMap<>();
  final List<Topic> sorted = new ArrayList<>();
  boolean failed;
  boolean guestError;
  boolean more;

  static String id(Topic topic) {
    return topic.getBoardEngName() + "/" + topic.getTopicID();
  }

  // 优先保留前页的新副本。旧版面只在仍需翻页或请求失败时补入。
  FeedSnapshot(List<BoardPages> parts, FeedSnapshot previous, boolean byPublish) {
    for (BoardPages part : parts) {
      String name = part.board.getBoardEngName();
      List<Topic> old = previous == null ? null : previous.byBoard.get(name);
      Map<String, Topic> topics = new LinkedHashMap<>();
      addUnique(topics, part.topics);
      if ((part.more || part.failed) && old != null) addUnique(topics, old);
      // 顺序为本轮新帖在前、上轮旧帖在后。连续失败也要保留最近成功取到的新帖。
      List<Topic> rows = new ArrayList<>(topics.values());
      if (part.failed && rows.size() > FeedWindow.FALLBACK_ROWS) {
        rows.subList(FeedWindow.FALLBACK_ROWS, rows.size()).clear();
      }
      sorted.addAll(rows);
      byBoard.put(name, rows);
      failed |= part.failed;
      guestError |= part.guestError;
      more |= part.more;
    }
    Collections.sort(sorted, (a, b) -> {
      int order = byPublish
          ? Long.compare(b.getPublishSortKeyCached(), a.getPublishSortKeyCached())
          : Long.compare(b.getReplySortKey(), a.getReplySortKey());
      return order; // 日期相同且无时刻时，稳定保留版面原始次序。
    });
  }

  private static void addUnique(Map<String, Topic> out, List<Topic> input) {
    for (Topic t : input) {
      String key = id(t);
      if (t.getTopicID() == null || t.getTopicID().isEmpty()) continue;
      if (!out.containsKey(key)) out.put(key, t);
    }
  }
}
