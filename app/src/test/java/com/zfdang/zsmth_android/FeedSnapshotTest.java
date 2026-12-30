package com.zfdang.zsmth_android;

import com.zfdang.zsmth_android.FeedSnapshot.BoardPages;
import com.zfdang.zsmth_android.models.Board;
import com.zfdang.zsmth_android.models.Topic;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class FeedSnapshotTest {
  private static BoardPages page(String board, String... ids) {
    Board b = new Board();
    b.initAsBoard(board, "", "", "");
    BoardPages part = new BoardPages(b);
    for (String id : ids) {
      Topic t = new Topic();
      t.setBoardEngName(board);
      t.setTopicID(id);
      t.setPublishDate("2026-12-27");
      part.topics.add(t);
    }
    return part;
  }

  @Test public void fastBoardCanRenderBeforeSlowBoardWithoutDroppingCachedPosts() {
    BoardPages a = page("A", "1"), b = page("B", "2"), c = page("C", "3");
    FeedSnapshot old = new FeedSnapshot(Arrays.asList(page("B", "4")), null, true);
    FeedSnapshot.FirstPages first = new FeedSnapshot.FirstPages(Arrays.asList(a.board,b.board,c.board));
    assertTrue(first.accept(a, 10));
    FeedSnapshot preview = new FeedSnapshot(first.parts(), old, true);
    assertTrue(preview.more);
    assertEquals(2, preview.sorted.size());
    assertFalse(first.accept(b, 35));
    assertTrue(first.accept(c, 45));
    FeedSnapshot done = new FeedSnapshot(first.parts(), old, true);
    assertFalse(done.more);
    assertEquals(3, done.sorted.size());
    assertEquals(2, preview.sorted.size());
  }

  @Test public void failedFirstBoardDoesNotDelayFirstUsablePage() {
    BoardPages a = page("A"), b = page("B","1"), c = page("C","2");
    a.failed = true;
    FeedSnapshot.FirstPages first = new FeedSnapshot.FirstPages(Arrays.asList(a.board,b.board,c.board));
    assertFalse(first.accept(a, 10));
    assertTrue(first.accept(b, 15));
    assertTrue(first.accept(c, 30));
    assertTrue(new FeedSnapshot(first.parts(), null, true).failed);
  }

  @Test public void dedupWithinBoardButNotAcrossBoards() {
    BoardPages a = page("A", "1", "1");
    BoardPages b = page("B", "1");
    FeedSnapshot s = new FeedSnapshot(Arrays.asList(a, b), null, true);
    assertEquals(2, s.sorted.size());
    assertTrue(s.sorted.contains(a.topics.get(0)));
    assertTrue(s.sorted.contains(b.topics.get(0)));
  }

  @Test public void previewAndFailureKeepOlderPagesButSuccessfulRefreshReplacesThem() {
    FeedSnapshot old = new FeedSnapshot(Arrays.asList(page("A","1","2"),page("B","1")), null,true);
    BoardPages a = page("A","3","1");
    BoardPages b = page("B");
    a.more = true;
    b.failed = true;
    FeedSnapshot preview = new FeedSnapshot(Arrays.asList(a,b), old,true);
    assertEquals(4, preview.sorted.size());
    assertTrue(preview.failed);
    assertTrue(preview.more);
    a.more = false;
    FeedSnapshot done = new FeedSnapshot(Arrays.asList(a,b), old,true);
    assertEquals(3, done.sorted.size());
    assertEquals(4, preview.sorted.size());
    assertEquals(2, new FeedSnapshot(Arrays.asList(a), old,true).sorted.size());
  }

  @Test public void exactCachedTimesDecideOrderEvenWithIdenticalDisplayedDates() {
    BoardPages a = page("A","1","2");
    a.topics.get(0).resolveSortTimes("2026-12-27","09:12:17","2026-12-28","09:30:00");
    a.topics.get(1).resolveSortTimes("2026-12-27","09:12:18","2026-12-27","22:10:00");
    assertEquals("2", new FeedSnapshot(Arrays.asList(a), null,true).sorted.get(0).getTopicID());
    assertEquals("1", new FeedSnapshot(Arrays.asList(a), null,false).sorted.get(0).getTopicID());
  }

  @Test public void partialThenTotalFailureRetainsNewAndCachedTopicsUntilSuccess() {
    FeedSnapshot old = new FeedSnapshot(Arrays.asList(page("A","1","2")), null, true);
    BoardPages partial = page("A","3","1");
    partial.failed = true;
    FeedSnapshot first = new FeedSnapshot(Arrays.asList(partial), old, true);
    BoardPages failure = page("A");
    failure.failed = true;
    FeedSnapshot second = new FeedSnapshot(Arrays.asList(failure), first, true);
    assertEquals(3, second.sorted.size());
    assertTrue(second.sorted.contains(partial.topics.get(0)));
    assertEquals(1, new FeedSnapshot(Arrays.asList(page("A","4")), second, true).sorted.size());
  }

  @Test public void dateOnlyTiesRetainServerOrder() {
    BoardPages first = page("A","9","11","2");
    FeedSnapshot snapshot = new FeedSnapshot(Arrays.asList(first), null, true);
    assertEquals(first.topics, snapshot.sorted);
  }
}
