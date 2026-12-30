package com.zfdang.zsmth_android.helpers;

import com.zfdang.zsmth_android.helpers.TopicTimeCache.DateTime;
import com.zfdang.zsmth_android.helpers.TopicTimeCache.TopicTime;
import com.zfdang.zsmth_android.models.Topic;
import org.junit.Test;
import java.time.Instant;
import java.util.TimeZone;
import static org.junit.Assert.*;

public class TopicTimeCacheTest {
  private static final long NOW = Instant.parse("2026-12-31T16:20:00Z").toEpochMilli();

  @Test public void beijingMidnight() {
    DateTime today = TopicTimeCache.parseDateTime("00:19:38\u2003", NOW);
    assertEquals("2027-01-01", today.date);
    assertEquals("00:19:38", today.time);
    assertEquals("2026-12-31", TopicTimeCache.parseDateTime("23:59:59", NOW).date);
    assertEquals("", TopicTimeCache.parseDateTime("2026-12-31", NOW).time);
    assertEquals("", TopicTimeCache.parseDateTime(null, NOW).date);
  }

  @Test public void exactPublicationSurvivesDateOnlyAndNewReply() {
    TopicTime old = new TopicTime("2026-12-31", "20:33:29", "2026-12-31", "22:55:47");
    TopicTime next = new TopicTime("2026-12-31", "", "2027-01-01", "");
    TopicTime result = TopicTimeCache.merge(old, next, false);
    assertEquals("20:33:29", result.publishTime);
    assertEquals("", result.replyTime);
    assertEquals("2027-01-01", result.replyDate);
    assertEquals("20:33:29", TopicTimeCache.merge(old, next, true).publishTime);
    assertEquals("20:33:29", TopicTimeCache.merge(next, old, true).publishTime);
    assertEquals("2027-01-01", TopicTimeCache.merge(next, old, true).replyDate);
  }

  @Test public void dateCanBeCorrectedWithoutLosingTime() {
    TopicTime old = new TopicTime("2026-12-30", "00:15:42", "", "");
    TopicTime next = new TopicTime("2026-12-31", "", "", "");
    TopicTime joined = TopicTimeCache.merge(old, next, false);
    assertEquals("00:15:42", joined.publishTime);
    assertEquals("2026-12-31", joined.publishDate);
    TimeZone before = TimeZone.getDefault();
    try {
      TimeZone.setDefault(TimeZone.getTimeZone("GMT"));
      assertTrue(TopicTimeCache.legacyMatches(new DateTime("2026-12-31", ""), old));
      assertFalse(TopicTimeCache.legacyMatches(new DateTime("2026-12-27", ""), old));
    } finally {
      TimeZone.setDefault(before);
    }
  }

  @Test public void replyOnOldPostCanBeToday() {
    Topic topic = new Topic();
    topic.setPublishDate("2026-12-24");
    topic.setReplyDate("00:12:15");
    topic.resolveSortTimes("2026-12-24", "19:25:31", "2027-01-01", "00:12:15");
    assertEquals(20261224L*100000 + 19*3600 + 25*60 + 31, topic.getPublishSortKeyCached());
    assertEquals(20270101L*100000 + 12*60 + 15, topic.getReplySortKey());
    assertEquals("2026-12-24", topic.getPublishDate());
  }

  @Test public void migrateLegacyMidnightOnlyWhenClockMatches() {
    TimeZone before = TimeZone.getDefault();
    try {
      TimeZone.setDefault(TimeZone.getTimeZone("GMT"));
      TopicTime old = new TopicTime("2026-12-30", "00:15:42", "", "");
      TopicTime scoped = new TopicTime("2026-12-31", "", "", "");
      DateTime published = new DateTime("2026-12-31", "");
      TopicTime result = TopicTimeCache.migrate(scoped, old, published);
      assertEquals("00:15:42", result.publishTime);
      assertEquals("2026-12-31", result.publishDate);
      assertNull(TopicTimeCache.migrate(new TopicTime("2026-12-31", "21:14:35", "", ""), old, published));
      assertNull(TopicTimeCache.migrate(scoped, old, new DateTime("2026-12-31", "08:16:00")));
      assertNull(TopicTimeCache.migrate(scoped, old, new DateTime("2026-12-26", "")));
    } finally {
      TimeZone.setDefault(before);
    }
  }
}
