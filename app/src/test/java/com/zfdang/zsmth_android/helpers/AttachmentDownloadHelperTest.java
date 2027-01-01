package com.zfdang.zsmth_android.helpers;

import com.zfdang.zsmth_android.models.Attachment;
import java.io.File;
import org.junit.Test;
import static org.junit.Assert.*;

public class AttachmentDownloadHelperTest {
  private Attachment video(String post) {
    Attachment a = new Attachment("/nForum/att/Test/" + post + "/123", null);
    a.setFileName("视频.MP4");
    return a;
  }

  @Test public void sameOffsetDifferentPostsDoNotShareFiles() {
    String first = AttachmentDownloadHelper.cacheName(video("11"));
    assertNotEquals(first, AttachmentDownloadHelper.cacheName(video("12")));
    assertEquals(first, AttachmentDownloadHelper.cacheName(video("11")));
    assertEquals("video/mp4", AttachmentDownloadHelper.mimeType(new File(first)));
  }

  @Test public void displayNameIsNotAPath() {
    Attachment a = video("11");
    assertEquals("视频.MP4", AttachmentDownloadHelper.displayName(a));
    a.setFileName("a/b\\c.mp4");
    assertEquals("a_b_c.mp4", AttachmentDownloadHelper.displayName(a));
    a.setFileName("a.mp4/..");
    assertTrue(AttachmentDownloadHelper.cacheName(a).endsWith(".bin"));
  }
}
