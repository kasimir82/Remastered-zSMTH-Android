package com.zfdang.zsmth_android.newsmth;

import org.junit.Test;
import static org.junit.Assert.*;
import static com.zfdang.zsmth_android.newsmth.SessionCheck.*;

public class SessionCheckTest {
  private final String text = new String(new char[220]).replace((char) 0, 'x');

  @Test public void serverErrorsAreNotLogout() {
    for (int code : new int[]{403,429,500,502,503,504}) assertEquals(UNKNOWN, classify(code,text));
    assertEquals(UNKNOWN, classify(200,null));
    assertEquals(UNKNOWN, classify(200,"short"));
    assertEquals(UNKNOWN, classify(200,text + "class=\"error\""));
  }

  @Test public void recognizeAuthenticatedAndGuestPages() {
    assertEquals(VALID, classify(200,text + "login_form board-list"));
    assertEquals(INVALID, classify(200,text + "page404"));
    assertEquals(INVALID, classify(401,null));
  }
}
