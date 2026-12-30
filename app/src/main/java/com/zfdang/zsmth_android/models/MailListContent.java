package com.zfdang.zsmth_android.models;

import java.util.ArrayList;
import java.util.List;

public class MailListContent {

  public int totalPages = 1;
  public final List<Mail> MAILS = new ArrayList<>();

  public void setTotalMails(int total) {
    totalPages = total <= 0 ? 1 : (total - 1) / 20 + 1;
  }

  public void clear() {
    MAILS.clear();
    totalPages = 1;
  }
}
