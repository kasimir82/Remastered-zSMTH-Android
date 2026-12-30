package com.zfdang.zsmth_android.helpers;

import org.junit.Test;
import static org.junit.Assert.*;

public class BackupSettingsTest {
  @Test public void oldNumbersHaveCorrectPreferenceType() {
    for (String key : new String[]{"ZSMTH_FONT_INDEX", "FEED_SORT_MODE", "TOPIC_SORT_MODE",
        "PAGE_TURN_VIBRATE_MS", "LAST_LAUNCH_VERSION"}) {
      assertEquals(Integer.valueOf(1), BackupSettings.value(key, 1L));
    }
  }

  @Test public void rejectPrivateAndSessionValues() {
    for (String key : new String[]{"password","COMPOSE_POST_CACHE","login_state","user_online",
        "last_login_success","last_login_time","auto_login_locked_until","login_cooldown_until","unknown"}) {
      assertNull(BackupSettings.value(key, true));
    }
    assertFalse(BackupSettings.canRestoreUsername("a", "b", true));
    assertFalse(BackupSettings.canRestoreUsername("", "b", true));
    assertTrue(BackupSettings.canRestoreUsername("", "b", false));
  }

  @Test(expected=IllegalArgumentException.class) public void wrongPreferenceTypeFails() {
    BackupSettings.value("NIGHT_MODE", 1L);
  }
}
