package com.zfdang.zsmth_android.newsmth;

import okhttp3.HttpUrl;
import org.junit.Test;
import static org.junit.Assert.*;

public class ForumTransportTest {
  @Test public void scopeIsLimitedToForumHttps() {
    assertTrue(ForumTransport.accepts(HttpUrl.get("https://www.newsmth.net/nForum/")));
    assertTrue(ForumTransport.accepts(HttpUrl.get("https://www2.newsmth.net/")));
    assertFalse(ForumTransport.accepts(HttpUrl.get("https://www.newsmth.net.example.org/")));
    assertFalse(ForumTransport.accepts(HttpUrl.get("https://example.org/?host=www.newsmth.net")));
    assertFalse(ForumTransport.accepts(HttpUrl.get("http://www.newsmth.net/")));
    assertFalse(ForumTransport.accepts(HttpUrl.get("https://www.newsmth.net:8000/")));
  }

  @Test public void uncompressedDownloadLengthOnly() {
    assertEquals(-1L, ForumTransport.responseLength("gzip", "450"));
    assertEquals(-1L, ForumTransport.responseLength("br", "450"));
    assertEquals(-1L, ForumTransport.responseLength(null, "oops"));
    assertEquals(450L, ForumTransport.responseLength(null, "450"));
    assertEquals(5000000000L, ForumTransport.responseLength("identity", "5000000000"));
  }
}
