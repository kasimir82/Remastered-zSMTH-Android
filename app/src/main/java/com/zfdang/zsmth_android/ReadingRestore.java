package com.zfdang.zsmth_android;

/** 楼层被删或被过滤时，最多校正一次页码、向后探测一次，不反复重载。 */
final class ReadingRestore {
  enum Action { CORRECT, APPEND, STOP }
  private boolean corrected, appended;

  Action missing(int current, int last, int total, int expected) {
    if (!corrected && !appended && expected > 0 && expected <= total && expected != current) {
      corrected = true;
      return Action.CORRECT;
    }
    if (!appended && last < total) {
      appended = true;
      return Action.APPEND;
    }
    return Action.STOP;
  }
}
