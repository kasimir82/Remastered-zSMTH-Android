package com.zfdang.zsmth_android;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static com.zfdang.zsmth_android.FeedRefreshPolicy.Action.*;
import static com.zfdang.zsmth_android.FeedRefreshPolicy.decide;

public class FeedRefreshPolicyTest {
  @Test public void warmResumeRefreshesExactlyAtTenMinutesWithoutAnotherLoginEvent() {
    assertEquals(CACHE, decide(600999, -1, 1000, false, false, true));
    assertEquals(FETCH, decide(601000, -1, 1000, false, false, true));
    assertEquals(FETCH, decide(3601000, -1, 1000, false, true, true));
  }

  @Test public void loadingBeforeDeviceSleepCannotBlockResumeOrRenewExpiredCache() {
    assertEquals(JOIN, decide(599999, 0, -1, false, true, true));
    assertEquals(FETCH, decide(600000, 0, -1, false, false, false));
    // 完成回调刚刚送到，但本轮在休眠前已发出，不能从回调时刻再算十分钟。
    assertEquals(FETCH, decide(720000, -1, 0, false, true, true));
  }

  @Test public void coldStartWaitsForConfirmationEvenWhenItArrivesLate() {
    assertEquals(WAIT_FOR_LOGIN, decide(1, -1, -1, false, false, false));
    assertEquals(WAIT_FOR_LOGIN, decide(16001, -1, -1, false, false, false));
    assertEquals(FETCH, decide(23001, -1, -1, false, true, false));
  }

  @Test public void manualRefreshAndConfigurationChangesDoNotReuseFreshCache() {
    assertEquals(FETCH, decide(5000, -1, 3000, true, false, true));
    assertEquals(FETCH, decide(5000, -1, -1, false, true, true));
    assertEquals(JOIN, decide(5000, 3000, -1, true, true, true));
  }
}
