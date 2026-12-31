package com.zfdang.zsmth_android;

import com.zfdang.zsmth_android.models.ComposePostContext;
import com.zfdang.zsmth_android.newsmth.AjaxResponse;
import com.zfdang.zsmth_android.newsmth.SMTHHelper;

import org.junit.Test;

import static org.junit.Assert.*;

public class ReplyHistoryTest {
  private final ComposePostContext context = new ComposePostContext();
  private final AjaxResponse response = new AjaxResponse();

  private ReplyHistory.Pending reply() {
    context.setComposingMode(ComposePostContext.MODE_REPLY_POST);
    context.setBoardEngName("Test");
    context.setPostId("456");
    context.setPostTitle("Re: Re: 原帖");
    response.setAjax_st(1);
    response.setAjax_code("0406");
    return new ReplyHistory.Pending("alice", context);
  }

  @Test public void useThreadInsteadOfQuotedFloor() {
    context.setTopicId("123");
    ReplyHistory.Pending pending = reply();
    assertEquals("原帖", pending.title);
    assertEquals("123", pending.confirmedTopic(response));
  }

  @Test public void requireThreadFromContextOrResponse() {
    ReplyHistory.Pending pending = reply();
    assertNull(pending.confirmedTopic(response));
    response.setGroup_id(789);
    assertEquals("789", pending.confirmedTopic(response));
  }

  @Test public void failedAndModeratedRepliesAreExcluded() {
    context.setTopicId("123");
    ReplyHistory.Pending pending = reply();
    response.setAjax_code("0405");
    assertNull(pending.confirmedTopic(response));
    response.setAjax_code("0403");
    assertNull(pending.confirmedTopic(response));
    response.setAjax_code("0406");
    response.setAjax_msg("需经审核");
    assertNull(pending.confirmedTopic(response));
    response.setAjax_msg("");
    response.setAjax_st(0);
    assertNull(pending.confirmedTopic(response));
  }

  @Test public void ignoreOtherComposeModes() {
    for (int mode : new int[]{ComposePostContext.MODE_REPLY_MAIL, ComposePostContext.MODE_NEW_POST,
        ComposePostContext.MODE_EDIT_POST, ComposePostContext.MODE_NEW_MAIL}) {
      context.setComposingMode(mode);
      assertNull(ReplyHistory.capture(context));
    }
  }

  @Test public void normalizeAccountsAndExcludeGuests() {
    assertEquals("", ReplyHistory.normalize(null));
    assertEquals("", ReplyHistory.normalize("Guest"));
    assertEquals("", ReplyHistory.normalize("deleted"));
    assertEquals("alice", ReplyHistory.normalize(" Alice "));
  }

  @Test public void preferCdnExceptAuthenticatedAttachments() {
    assertEquals("https://static.mysmth.net/nForum/icon.png",
        SMTHHelper.preprocessSMTHImageURL("https://www.newsmth.net/nForum/icon.png"));
    assertEquals("https://www.newsmth.net/nForum/att/Test/123/456",
        SMTHHelper.preprocessSMTHImageURL("/nForum/att/Test/123/456"));
  }
}
