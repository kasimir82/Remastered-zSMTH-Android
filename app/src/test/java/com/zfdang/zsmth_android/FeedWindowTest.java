package com.zfdang.zsmth_android;

import org.junit.Test;
import java.time.Instant;
import static org.junit.Assert.*;

public class FeedWindowTest {
  @Test public void fourHourBoundaryInBeijing() {
    long now = Instant.parse("2026-12-28T09:00:00Z").toEpochMilli();
    assertFalse(FeedWindow.olderThanFourHours("13:00:00", now));
    assertTrue(FeedWindow.olderThanFourHours("12:59:59\u2003", now));
    assertTrue(FeedWindow.olderThanFourHours("今天 12:00", now));
    assertFalse(FeedWindow.olderThanFourHours("未知", now));
    assertFalse(FeedWindow.olderThanFourHours(null, now));
    assertTrue(FeedWindow.olderThanFourHours("2026-12-27", now));
  }

  @Test public void acrossMidnight() {
    long now = Instant.parse("2026-12-31T17:00:00Z").toEpochMilli();
    assertFalse(FeedWindow.olderThanFourHours("昨天 21:00", now));
    assertFalse(FeedWindow.olderThanFourHours("2026-12-31", now));
    assertTrue(FeedWindow.olderThanFourHours("12-31 20:59:59", now));
    assertTrue(FeedWindow.olderThanFourHours("2026-12-30", now));
  }

  @Test public void fivePagesMaximumForActiveBoard() {
    for (int page = 1; page < 5; page++) {
      assertTrue(FeedWindow.needsNext(page, 30, false));
    }
    assertFalse(FeedWindow.needsNext(5, 30, false));
    assertFalse(FeedWindow.needsNext(6, 30, false));
    assertEquals(150, FeedWindow.FALLBACK_ROWS);
  }

  @Test public void emptyOrOldPageStopsEarly() {
    for (int page = 1; page < 5; page++) {
      assertFalse(FeedWindow.needsNext(page, 0, false));
      assertFalse(FeedWindow.needsNext(page, 30, true));
    }
  }
}
