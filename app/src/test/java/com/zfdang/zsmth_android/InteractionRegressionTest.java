package com.zfdang.zsmth_android;

import com.zfdang.zsmth_android.models.MailListContent;
import com.zfdang.zsmth_android.newsmth.AjaxResponse;
import com.zfdang.zsmth_android.newsmth.SMTHHelper;
import io.reactivex.Observable;
import org.junit.Test;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import static com.zfdang.zsmth_android.ReadingRestore.Action.*;
import static org.junit.Assert.*;

public class InteractionRegressionTest {
  @Test public void filteredFloorDoesNotLoopAcrossPages() {
    ReadingRestore restore = new ReadingRestore();
    assertEquals(APPEND, restore.missing(2, 2, 50, 2));
    assertEquals(STOP, restore.missing(3, 3, 50, 2));
    assertEquals(STOP, restore.missing(3, 3, 50, 2));
  }

  @Test public void correctOnceThenProbeOnceAtMost() {
    ReadingRestore restore = new ReadingRestore();
    assertEquals(CORRECT, restore.missing(8, 8, 10, 2));
    assertEquals(APPEND, restore.missing(2, 2, 10, 2));
    assertEquals(STOP, restore.missing(3, 3, 10, 2));
    assertEquals(STOP, new ReadingRestore().missing(1, 1, 1, 7));
  }

  private AjaxResponse response(int st) {
    AjaxResponse r = new AjaxResponse();
    r.setAjax_st(st);
    return r;
  }

  @Test public void businessFailurePreventsPublishing() {
    AtomicInteger sent = new AtomicInteger();
    AjaxResponse ok = response(1);
    PublishSequence.submit(Observable.just(ok, response(0), ok), Observable.defer(() -> {
      sent.incrementAndGet();
      return Observable.just(ok);
    })).test().assertFailure(IOException.class, ok);
    assertEquals(0, sent.get());
  }

  @Test public void successfulUploadsAreFollowedByOnePost() {
    AjaxResponse ok = response(1), post = response(1);
    PublishSequence.submit(Observable.just(ok,ok), Observable.just(post)).test().assertResult(ok,ok,post);
    PublishSequence.submit(Observable.empty(), Observable.just(post)).test().assertResult(post);
    PublishSequence.submit(Observable.just(ok), Observable.empty()).test().assertFailure(IOException.class, ok);
  }

  @Test public void parsingDifferentMailboxesCannotChangeAnotherPageCount() {
    MailListContent a = new MailListContent(), b = new MailListContent();
    String start = "<div class='page'><ul><li class='page-pre'><i>";
    String end = "</i></li></ul></div>";
    SMTHHelper.ParseMailsFromWWW(start + "41" + end, a);
    SMTHHelper.ParseMailsFromWWW(start + "20" + end, b);
    assertEquals(3, a.totalPages);
    assertEquals(1, b.totalPages);
    assertNotSame(a.MAILS, b.MAILS);
  }
}
