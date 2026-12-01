package com.zfdang.zsmth_android.helpers;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.ImageSpan;
import android.view.View;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.klinker.android.link_builder.LinkBuilder;
import com.zfdang.zsmth_android.R;
import com.zfdang.zsmth_android.models.ContentSegment;

/**
 * 帖子/邮件正文文本段的统一绑定：引文（冒号开头）默认折叠成一行提示，
 * 折叠提示左边有一个 ▶ 小三角；只有点三角才展开（由 RecyclerViewGestureListener
 * 统一判断点击坐标后调用 toggleQuote），点文字区域不展开、不误触翻页。
 */
public class QuoteTextHelper {
  // 折叠引文提示颜色；与「大作中提到」标题行、引文正文统一为 nForum 苹果绿(#00B4AE)
  private static final int QUOTE_HINT_COLOR = 0xFF00B4AE;
  private static final String TRIANGLE = "▶";

  public static void bind(final TextView tv, final ContentSegment content, Activity activity, boolean addLinks) {
    if (content.isQuote()) {
      final Spanned full = content.getSpanned();
      final int lineCount = countQuoteLines(full);
      tv.setTag(R.id.quote_expanded, Boolean.FALSE);
      // 保存原文与行数到 tag，供 toggleQuote 使用
      tv.setTag(R.id.quote_full_text, full);
      tv.setTag(R.id.quote_line_count, lineCount);
      tv.setText(hint(tv, lineCount));
      // 三角点击由父容器统一处理(帖子页 RecyclerViewGestureListener / 邮件页 MailContentActivity)，
      // 共用 handleTapQuote：因为父容器的 OnTouchListener 会吞掉子 TextView 的点击事件。
    } else {
      tv.setTag(R.id.quote_expanded, null);
      tv.setTag(R.id.quote_full_text, null);
      tv.setText(content.getSpanned());
      if (addLinks) {
        LinkBuilder.on(tv).addLinks(ActivityUtils.getPostSupportedLinks(activity)).build();
      }
    }
  }

  private static long sLastToggleTime = 0;

  /** 切换引文展开/折叠。返回 true 表示这次点击被处理了 */
  public static boolean toggleQuote(TextView tv) {
    if (tv == null) return false;
    // 防抖：帖子页 TextView 自身 OnTouch 与 RecyclerView 手势可能都识别到同一次点击，
    // 300ms 内只处理一次，避免展开后立刻又被收起。
    long now = System.currentTimeMillis();
    Object expandedTag = tv.getTag(R.id.quote_expanded);
    Object full = tv.getTag(R.id.quote_full_text);
    Object lineCount = tv.getTag(R.id.quote_line_count);
    DiagLogger.log("Quote", "TOGGLE_ENTER", DiagLogger.PASS,
        "tv=" + tv.hashCode() + " sinceLast=" + (now - sLastToggleTime)
            + " expanded=" + expandedTag + " hasFull=" + (full != null)
            + " lineCount=" + lineCount);
    if (now - sLastToggleTime < 300) return true;
    sLastToggleTime = now;
    if (!(expandedTag instanceof Boolean)) return false; // 不是引文 TextView
    if (full == null || !(lineCount instanceof Integer)) return false;

    boolean expanded = (Boolean) expandedTag;
    if (expanded) {
      tv.setTag(R.id.quote_expanded, Boolean.FALSE);
      tv.setText(hint(tv, (Integer) lineCount));
    } else {
      tv.setTag(R.id.quote_expanded, Boolean.TRUE);
      tv.setText((CharSequence) full);
    }
    return true;
  }

  /** 判断这个 TextView 当前是不是折叠状态 */
  public static boolean isQuoteCollapsed(TextView tv) {
    return tv != null && Boolean.FALSE.equals(tv.getTag(R.id.quote_expanded));
  }

  /**
   * 让引文 TextView 自己响应点击（展开/收起）。
   *
   * <p>用于没有「父容器会消费触摸」的场景，例如邮件正文页：那里容器是普通 LinearLayout，
   * 容器的 OnTouchListener 对 ACTION_DOWN 返回 false，就不会成为手势目标，
   * 后续的 ACTION_UP 根本收不到，导致三角点了没反应。给 TextView 挂 OnClickListener
   * 后它会变成 clickable，直接消费点击，稳妥得多。
   */
  public static void makeQuoteClickable(final TextView tv) {
    if (tv == null) return;
    if (!(tv.getTag(R.id.quote_expanded) instanceof Boolean)) return; // 不是引文 TextView
    tv.setClickable(true);
    tv.setOnClickListener(v -> {
      DiagLogger.log("Quote", "CLICK", DiagLogger.PASS, "tv=" + v.hashCode());
      toggleQuote((TextView) v);
    });
  }

  /**
   * 通用：判断一次点击(rawX/rawY 为屏幕坐标)是否落在 root 下某个引文的三角上，命中则展开/收起。
   * 供父容器(RecyclerView/ScrollView)因自身 OnTouchListener 吞掉子 View 事件时调用。
   * @return 命中并处理返回 true，否则 false。
   */
  public static boolean handleTapQuote(View root, float rawX, float rawY) {
    if (root == null) return false;
    java.util.List<TextView> quotes = new java.util.ArrayList<>();
    findQuoteTextViews(root, quotes);
    for (TextView tv : quotes) {
      int[] loc = new int[2];
      tv.getLocationOnScreen(loc);
      float localX = rawX - loc[0] - tv.getPaddingLeft();
      float localY = rawY - loc[1] - tv.getPaddingTop();
      if (localY < 0 || localY > tv.getHeight()) continue;
      android.text.Layout layout = tv.getLayout();
      if (layout == null || localY >= layout.getHeight()) continue;
      // 扩展三角的点击响应范围：三角 ImageSpan 宽度 w = textSize*1.1，
      // 命中矩形 = [左边界 - w*10%, 三角右边界 + w*80%]，纵向覆盖整个 TextView。
      // 原来只认 charIndex<=0（三角那个字符本身），太难点中。
      // 只在折叠态用扩展矩形：展开态显示全文，点正文首字不应误收起。
      if (isQuoteCollapsed(tv)) {
        float triangleWidth = tv.getTextSize() * 1.1f;
        float lineLeft = 0f;
        try {
          lineLeft = layout.getLineLeft(0);
        } catch (IndexOutOfBoundsException ignore) {}
        float hitLeft = lineLeft - triangleWidth * 0.1f;
        float hitRight = lineLeft + triangleWidth * 1.8f; // 三角宽 + 右边80%
        if (localX >= hitLeft && localX <= hitRight) {
          return toggleQuote(tv);
        }
      } else {
        // 展开态：保持原逻辑，点第一行第一个字符才收起
        try {
          int line = layout.getLineForVertical((int) localY);
          int charIndex = layout.getOffsetForHorizontal(line, Math.max(0, localX));
          if (charIndex <= 0) return toggleQuote(tv);
        } catch (IndexOutOfBoundsException ignore) {}
      }
    }
    return false;
  }

  /** 递归查找 view 树里所有引文 TextView（带 quote_expanded tag） */
  private static void findQuoteTextViews(View view, java.util.List<TextView> out) {
    if (view instanceof TextView && view.getTag(R.id.quote_expanded) instanceof Boolean) {
      out.add((TextView) view);
    }
    if (view instanceof android.view.ViewGroup) {
      android.view.ViewGroup group = (android.view.ViewGroup) view;
      for (int i = 0; i < group.getChildCount(); i++) {
        findQuoteTextViews(group.getChildAt(i), out);
      }
    }
  }

  /** 折叠提示：三角 ImageSpan + 灰色文字 */
  private static CharSequence hint(TextView tv, int lineCount) {
    SpannableString s = new SpannableString(TRIANGLE + " 展开引文（" + lineCount + " 行）");
    Drawable d = ContextCompat.getDrawable(tv.getContext(), R.drawable.ic_quote_expand);
    if (d != null) {
      int size = Math.round(tv.getTextSize() * 1.1f);
      d.setBounds(0, 0, size, size);
      s.setSpan(new ImageSpan(d, ImageSpan.ALIGN_BASELINE), 0, TRIANGLE.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
    s.setSpan(new ForegroundColorSpan(QUOTE_HINT_COLOR), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    return s;
  }

  private static int countQuoteLines(Spanned spanned) {
    String[] lines = spanned.toString().split("\n");
    int count = 0;
    for (String line : lines) {
      if (line.trim().length() > 0) count++;
    }
    return Math.max(1, count);
  }
}
