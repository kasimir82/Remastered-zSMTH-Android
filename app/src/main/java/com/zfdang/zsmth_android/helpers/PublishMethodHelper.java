package com.zfdang.zsmth_android.helpers;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * DEBUG 测试用的「敏感词绕过」发布方式工具：
 *  - 把 EditText 内容切成「用户输入」和「引用块」两段
 *  - 用户输入转成竖排诗歌风格文本
 *  - 用户输入渲染成 PNG 图片（作为附件发送）
 *
 * 引用块格式（ComposePostActivity 生成）：
 *   \n\n【 在 XXX 的大作中提到: 】\n: 引用行1\n: 引用行2\n
 * 分界线就是含「大作中提到」的那一行。
 */
public final class PublishMethodHelper {
  private static final String TAG = "PublishMethod";
  public static final String QUOTE_MARKER = "大作中提到";

  private PublishMethodHelper() {}

  /** 文本切分结果 */
  public static class SplitResult {
    public String userText;   // 用户输入（分界线之前，去掉尾部空行）
    public String quotePart;  // 引用块（含分界线本身及其后所有内容，保留前导换行）
    public boolean hasQuote;
  }

  /**
   * 按「大作中提到」行把编辑器内容切成两段。
   * 未找到分界线时，整段都算用户输入。
   */
  public static SplitResult split(String content) {
    SplitResult r = new SplitResult();
    if (content == null) {
      r.userText = "";
      r.quotePart = "";
      r.hasQuote = false;
      return r;
    }
    int marker = content.indexOf(QUOTE_MARKER);
    if (marker < 0) {
      r.userText = content;
      r.quotePart = "";
      r.hasQuote = false;
      return r;
    }
    // 找到分界线所在行的行首
    int lineStart = marker;
    while (lineStart > 0 && content.charAt(lineStart - 1) != '\n') lineStart--;
    r.userText = stripTrailingNewlines(content.substring(0, lineStart));
    r.quotePart = content.substring(lineStart);
    r.hasQuote = true;
    return r;
  }

  private static String stripTrailingNewlines(String s) {
    int end = s.length();
    while (end > 0 && (s.charAt(end - 1) == '\n' || s.charAt(end - 1) == '\r')) end--;
    return s.substring(0, end);
  }

  /**
   * 压缩引用块：只保留「【 在 xxx 的大作中提到: 】」这一行，其后的引用正文用「…」省略。
   * 目的：回帖被 0405 拦截时，引用内容本身可能含敏感词，去掉引用正文避免二次拦截。
   */
  public static String abbreviateQuote(String quotePart) {
    if (quotePart == null || quotePart.trim().isEmpty()) return quotePart;
    String[] lines = quotePart.replace("\r\n", "\n").replace("\r", "\n").split("\n");
    for (String line : lines) {
      if (line.contains(QUOTE_MARKER)) {
        return line.trim() + "\n…";
      }
    }
    return quotePart;
  }

  /**
   * 竖排诗歌风格：现代顺序，从左上角开始写，列从左往右，每列从上往下读。
   *
   * 做法：
   *  - 按每列 maxCharsPerColumn 个字把文本分成若干列
   *  - 最左列是原文开头；纯文本从左到右输出时列序与原文一致（原文开头的列放每行最前/视觉最左）
   *  - 每行用英文空格作为格子间分隔符，两端不加
   *
   * 例：原文 "床前明月光疑是地上霜"，每列5字 →
   *   床 疑
   *   前 是
   *   明 地
   *   月 上
   *   光 霜
   * （竖着从左往右读：左列 床前明月光，右列 疑是地上霜）
   */
  public static String toVerticalPoem(String text, int maxCharsPerColumn) {
    if (text == null || text.trim().isEmpty()) return text;
    if (maxCharsPerColumn < 2) maxCharsPerColumn = 5;

    // 只处理非换行字符；原文换行视为段落分隔，转成竖排时用分隔符
    String normalized = text.replace("\r\n", "\n").replace("\r", "\n");
    // 去掉换行，并把半角字符(英文/数字/标点/空格)转成全角，
    // 让每个字符都占一个中文宽度，丨格子才能对齐
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < normalized.length(); i++) {
      char c = normalized.charAt(i);
      if (c != '\n') sb.append(toFullWidth(c));
    }
    String chars = sb.toString();
    if (chars.isEmpty()) return text;

    int colCount = (chars.length() + maxCharsPerColumn - 1) / maxCharsPerColumn;
    List<String> columns = new ArrayList<>();
    for (int c = 0; c < colCount; c++) {
      int start = c * maxCharsPerColumn;
      int end = Math.min(start + maxCharsPerColumn, chars.length());
      columns.add(chars.substring(start, end));
    }
    // 现代顺序从左到右读 → 输出列顺序与原文一致（第一列出现在视觉最左）
    int maxRows = 0;
    for (String col : columns) maxRows = Math.max(maxRows, col.length());

    StringBuilder out = new StringBuilder();
    // 格子分隔符：英文半角空格(U+0020)。原来用「丨」/「｜」随机混用，现改为纯空格。
    final char CELL = ' ';
    for (int row = 0; row < maxRows; row++) {
      List<String> rowCells = new ArrayList<>();
      // 现代顺序：从左上角开始，列从左往右。最左列是原文开头(cols[0])。
      // 纯文本从左到右输出，列序与原文一致：原开头的列放在每行最前(视觉最左)。
      for (int c = 0; c < colCount; c++) {
        String col = columns.get(c);
        rowCells.add(row < col.length() ? String.valueOf(col.charAt(row)) : "　");
      }
      // 去掉行尾的空单元格
      while (!rowCells.isEmpty() && "　".equals(rowCells.get(rowCells.size() - 1))) {
        rowCells.remove(rowCells.size() - 1);
      }
      if (rowCells.isEmpty()) continue;
      // 只在格子之间放分隔符，左右两端不加
      for (int i = 0; i < rowCells.size(); i++) {
        if (i > 0) out.append(CELL);
        out.append(rowCells.get(i));
      }
      if (row < maxRows - 1) out.append("\n");
    }
    return out.toString();
  }

  /**
   * 半角字符转全角：ASCII 空格(0x20)→全角空格(U+3000)，其它可打印 ASCII(0x21~0x7E)→+0xFEE0。
   * 中文、全角、其它字符原样返回。用于竖排时让英文/数字/标点/空格与中文等宽。
   */
  private static char toFullWidth(char c) {
    if (c == ' ') return '\u3000';
    if (c >= 0x21 && c <= 0x7E) return (char) (c + 0xFEE0);
    return c;
  }

  /** 渲染文字为图片的参数 */
  public static class ImageResult {
    public List<File> files = new ArrayList<>();
  }

  /**
   * 把文本渲染成 PNG 图片（横排正常语序，不竖排、不加制表符），存到 cache/attachments 目录。
   * 每行最多 MAX_COLS 个字符（宽度上限），图片尺寸按实际行数/字宽自适应，正好包住文字。
   * PNG 无损压缩(避免 JPG 有损压缩导致文字模糊/上传异常)。超长文本分页，每页自适应。
   * @param maxLinesPerPage 每页最多行数，防止单张图片过高
   */
  public static ImageResult textToImages(Context context, String text, int maxLinesPerPage) {
    ImageResult result = new ImageResult();
    if (text == null || text.trim().isEmpty()) return result;

    final int MAX_COLS = 14;   // 每行最多14个字符（用户实测手机可承受的横向宽度）
    final int paddingH = 20;
    final int paddingV = 16;
    final int fontSize = 34;
    final int lineHeight = 52;

    TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    paint.setColor(Color.rgb(30, 30, 30));
    paint.setTextSize(fontSize);

    // 按原文顺序切成每行最多 MAX_COLS 个字符（保留原有换行）
    java.util.List<String> allLines = new java.util.ArrayList<>();
    String[] paras = text.replace("\r\n", "\n").replace("\r", "\n").split("\n", -1);
    for (String para : paras) {
      if (para.isEmpty()) {
        allLines.add("");
        continue;
      }
      for (int i = 0; i < para.length(); i += MAX_COLS) {
        allLines.add(para.substring(i, Math.min(i + MAX_COLS, para.length())));
      }
    }
    if (allLines.isEmpty()) return result;

    // 每页最多 maxLinesPerPage 行
    if (maxLinesPerPage < 1) maxLinesPerPage = 20;
    int pages = (allLines.size() + maxLinesPerPage - 1) / maxLinesPerPage;

    float charW = paint.measureText("国"); // 中文近似字宽
    int imgW = Math.max(120, (int) Math.ceil(charW * MAX_COLS) + paddingH * 2);

    File dir = new File(context.getCacheDir(), "attachments");
    if (!dir.exists() && !dir.mkdirs()) {
      Log.e(TAG, "cannot create attachments dir");
      return result;
    }

    for (int p = 0; p < pages; p++) {
      int from = p * maxLinesPerPage;
      int to = Math.min(from + maxLinesPerPage, allLines.size());
      java.util.List<String> lines = allLines.subList(from, to);

      // 高度 = 首行字高 + 行间距 + 上下边距，正好包住
      int imgH = fontSize + (lines.size() - 1) * lineHeight + paddingV * 2;

      Bitmap bitmap = Bitmap.createBitmap(imgW, imgH, Bitmap.Config.RGB_565);
      Canvas canvas = new Canvas(bitmap);
      canvas.drawColor(Color.WHITE);

      float y = paddingV + fontSize;
      for (String line : lines) {
        canvas.drawText(line, paddingH, y, paint);
        y += lineHeight;
      }

      // 加 15% 椒盐噪点：随机把像素点变成纯黑或纯白，干扰图片敏感词识别，人眼仍可读
      applySaltPepperNoise(bitmap, 0.15f);

      // 文件名必须全局唯一：站方按文件名去重，同名附件第二次上传会报 1205
      File file = new File(dir, "text-image-" + java.util.UUID.randomUUID().toString().replace("-", "") + "-" + p + ".png");
      try (FileOutputStream out = new FileOutputStream(file)) {
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        out.flush();
        result.files.add(file);
        Log.d(TAG, "text image " + p + ": " + imgW + "x" + imgH + " lines=" + lines.size()
            + " size=" + file.length());
      } catch (Exception e) {
        Log.e(TAG, "save image failed", e);
      }
      bitmap.recycle();
    }
    return result;
  }

  /**
   * Captcha 风格图片：逐字符不同深色 + 网格波浪扭曲(非单纯旋转) + 轻微旋转/缩放 + 椒盐噪点，
   * 不加干扰线；每行最多 CAPTCHA_COLS 字，JPEG quality=50。用于绕过站方图片文字识别。
   */
  private static final int CAPTCHA_COLS = 7;
  private static final int CAPTCHA_FONT = 44;
  private static final int CAPTCHA_PAD = 20;
  private static final int CAPTCHA_LINE_H = CAPTCHA_FONT + 26; // 与 Java 原型一致
  private static final int CAPTCHA_CHAR_PAD = 8; // 单字离屏画布留白，给扭曲形变留空间

  /**
   * 单字波浪扭曲：先把字画到离屏 bitmap，再用 drawBitmapMesh 对网格顶点做逐行横向错位，
   * 每个字的幅度/频率/相位/倾斜都不同，模拟参考图里字形被扭动、拉扯的效果（不是单纯旋转）。
   */
  private static Bitmap createWarpedCharBitmap(char c, Paint paint, float charW, Random rnd) {
    int pad = CAPTCHA_CHAR_PAD;
    int bw = (int) Math.ceil(charW) + pad * 2;
    int bh = CAPTCHA_FONT + pad * 2;
    Bitmap src = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
    Canvas sc = new Canvas(src);
    sc.drawText(String.valueOf(c), pad, CAPTCHA_FONT + pad, paint);

    final int cols = 6;
    final int rows = 8;
    float[] verts = new float[cols * rows * 2];
    float amp = 2f + rnd.nextFloat() * 2f;       // 横向错位 2~4px（字距收紧后继续避免压字）
    float freq = 1f + rnd.nextFloat() * 2f;      // 竖向 1~3 个波形周期
    float phase = rnd.nextFloat() * 2f * (float) Math.PI;
    float tilt = (rnd.nextFloat() * 2f - 1f) * 3f;
    float phaseY = rnd.nextFloat() * 2f * (float) Math.PI;
    for (int r = 0; r < rows; r++) {
      float yn = r / (float) (rows - 1);
      for (int col = 0; col < cols; col++) {
        float xn = col / (float) (cols - 1);
        float dx = tilt * yn
            + amp * (float) Math.sin(yn * freq * 2f * (float) Math.PI + phase)
                * (0.6f + 0.4f * xn);
        float dy = 2.5f * (float) Math.sin(xn * 2f * (float) Math.PI + phaseY) * yn;
        int idx = (r * cols + col) * 2;
        verts[idx] = col * bw / (float) (cols - 1) + dx;
        verts[idx + 1] = r * bh / (float) (rows - 1) + dy;
      }
    }
    Bitmap out = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
    Canvas oc = new Canvas(out);
    oc.drawBitmapMesh(src, cols - 1, rows - 1, verts, 0, null, 0, null);
    src.recycle();
    return out;
  }

  public static ImageResult textToCaptchaImages(Context context, String text) {
    ImageResult result = new ImageResult();
    if (text == null || text.trim().isEmpty()) return result;

    // 长短分流：>40字用干净模式(正常字体/白底/无噪音/每行14字)，<=40字才走captcha噪音风格
    String flatForLen = text.replace("\r\n", "").replace("\r", "").replace("\n", "").replace(" ", "");
    if (flatForLen.length() > 40) {
      return textToCleanImages(context, flatForLen);
    }

    // 按每行 CAPTCHA_COLS 个中文字切行
    List<String> lines = new ArrayList<>();
    String flat = text.replace("\r\n", "\n").replace("\r", "\n").replace("\n", "");
    for (int i = 0; i < flat.length(); i += CAPTCHA_COLS) {
      lines.add(flat.substring(i, Math.min(i + CAPTCHA_COLS, flat.length())));
    }
    if (lines.isEmpty()) return result;

    Random rnd = new Random(text.hashCode()); // 同文本可复现

    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    paint.setTextSize(CAPTCHA_FONT);
    // 每个字随机挑一种字体；早期"混排重叠"的根因是拿统一字宽排版，这里改为逐字量实际宽度
    Typeface[] fonts = new Typeface[] {
        Typeface.create("sans-serif", Typeface.NORMAL),
        Typeface.create("serif", Typeface.NORMAL),
        Typeface.create("sans-serif", Typeface.BOLD),
        Typeface.create("serif", Typeface.BOLD),
        Typeface.create("monospace", Typeface.NORMAL)
    };
    float maxCharW = 0;
    for (Typeface f : fonts) {
      paint.setTypeface(f);
      maxCharW = Math.max(maxCharW, paint.measureText("测"));
    }
    paint.setTypeface(fonts[0]);

    int w = CAPTCHA_PAD * 2
        + (int) Math.ceil(maxCharW * 1.08f + 9f) * CAPTCHA_COLS
        + CAPTCHA_CHAR_PAD * 2;
    int h = CAPTCHA_PAD * 2 + CAPTCHA_LINE_H * lines.size();

    File dir = new File(context.getCacheDir(), "attachments");
    if (!dir.exists() && !dir.mkdirs()) {
      Log.e(TAG, "cannot create captcha attachments dir");
      return result;
    }

    Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
    Canvas canvas = new Canvas(bitmap);
    canvas.drawColor(Color.WHITE);

    for (int li = 0; li < lines.size(); li++) {
      String line = lines.get(li);
      float baselineY = CAPTCHA_PAD + CAPTCHA_FONT * 0.85f + li * CAPTCHA_LINE_H;
      float x = CAPTCHA_PAD;
      for (int i = 0; i < line.length(); i++) {
        char c = line.charAt(i);
        // 逐字随机字体 + 按该字实际宽度排版，字距可以收紧也不会压字
        paint.setTypeface(fonts[rnd.nextInt(fonts.length)]);
        float cw = paint.measureText(String.valueOf(c));
        if (cw <= 0) cw = maxCharW;
        float rot = (rnd.nextFloat() * 2 - 1) * 10f;      // ±10°：轻微倾斜
        float scale = 1f + (rnd.nextFloat() * 2 - 1) * 0.12f;
        float dy = (rnd.nextFloat() * 2 - 1) * 4f;

        // 每个字用不同深色：HSV 取不同色相，明度压在 0.28~0.46(约 RGB 71~117)，
        // 保证不是浅色；相邻字色相按序号错开，肉眼能分辨但整体仍像普通正文。
        float hue = ((li * CAPTCHA_COLS + i) * 47f + rnd.nextFloat() * 20f) % 360f;
        float sat = 0.5f + rnd.nextFloat() * 0.4f;
        float val = 0.28f + rnd.nextFloat() * 0.18f;
        paint.setColor(Color.HSVToColor(new float[] {hue, sat, val}));
        // 先画出字符并做波浪扭曲，再叠加轻微的旋转/缩放
        Bitmap glyph = createWarpedCharBitmap(c, paint, cw, rnd);
        canvas.save();
        canvas.translate(x + cw / 2f, baselineY + dy);
        canvas.rotate(rot);
        canvas.scale(scale, scale);
        canvas.drawBitmap(glyph, -cw / 2f - CAPTCHA_CHAR_PAD,
            -(CAPTCHA_FONT + CAPTCHA_CHAR_PAD), null);
        canvas.restore();
        glyph.recycle();

        x += cw * 1.08f + 6f + rnd.nextFloat() * 3f; // 按本字实际宽度排版，字距更紧且仍不重叠
      }
    }

    // 噪点保留（3000 个 2x2 灰色小块）；干扰线按用户要求暂不加
    Paint noisePaint = new Paint();
    noisePaint.setColor(Color.GRAY);
    for (int i = 0; i < 3000; i++) {
      int px = rnd.nextInt(w), py = rnd.nextInt(h);
      canvas.drawRect(px, py, px + 2, py + 2, noisePaint);
    }

    File file = new File(dir, "captcha-" + java.util.UUID.randomUUID().toString().replace("-", "") + ".jpg");
    try (FileOutputStream out = new FileOutputStream(file)) {
      bitmap.compress(Bitmap.CompressFormat.JPEG, 50, out); // Q50
      out.flush();
      appendJpegPadding(file, JPEG_PADDING_TARGET_BYTES); // 撑到目标体积，避免小图被站方屏蔽
      result.files.add(file);
      Log.d(TAG, "captcha image: " + w + "x" + h + " lines=" + lines.size() + " size=" + file.length());
    } catch (Exception e) {
      Log.e(TAG, "save captcha failed", e);
    }
    bitmap.recycle();
    return result;
  }

  /**
   * 敏感词图片JPG目标大小：EOI(FFD9)后追加随机数据撑到约200KB。
   * 实测水木对过小图片有屏蔽，撑大体积可正常发出；解码器遇EOI即停，追加数据不影响显示。设为0可关闭填充。
   */
  private static final int JPEG_PADDING_TARGET_BYTES = 200 * 1024;

  /**
   * 在JPEG文件末尾(EOI标记之后)追加随机字节，把文件撑到目标大小。
   * JPEG解码器遇EOI即停止，之后的数据被忽略——像素内容完全不变。
   */
  private static void appendJpegPadding(File file, int targetBytes) {
      if (targetBytes <= 0 || !file.exists() || file.length() >= targetBytes) return;
      try {
          java.io.RandomAccessFile raf = new java.io.RandomAccessFile(file, "rw");
          try {
              raf.seek(raf.length());
              long remain = targetBytes - raf.length();
              byte[] buf = new byte[(int) Math.min(8192, remain)];
              Random rnd = new Random();
              while (remain > 0) {
                  int n = (int) Math.min(buf.length, remain);
                  rnd.nextBytes(buf);
                  raf.write(buf, 0, n);
                  remain -= n;
              }
          } finally {
              raf.close();
          }
          Log.d(TAG, "jpeg padding: file=" + file.getName() + " size=" + file.length());
      } catch (Exception e) {
          Log.e(TAG, "append jpeg padding failed", e);
      }
  }

  /** 干净模式参数：每行14字、无旋转/无干扰线/无噪点 */
  private static final int CLEAN_COLS = 14;
  private static final int CLEAN_FONT = 40;
  private static final int CLEAN_PAD = 24;
  private static final int CLEAN_LINE_H = CLEAN_FONT + 18;

  /**
   * 干净模式图片：正文超过40字时使用。正常字体、白底、无旋转/干扰线/噪点，
   * 每行 CLEAN_COLS 个字，JPEG quality=50。保证长文可读性。
   */
  public static ImageResult textToCleanImages(Context context, String text) {
    ImageResult result = new ImageResult();
    if (text == null || text.trim().isEmpty()) return result;

    List<String> lines = new ArrayList<>();
    for (int i = 0; i < text.length(); i += CLEAN_COLS) {
      lines.add(text.substring(i, Math.min(i + CLEAN_COLS, text.length())));
    }
    if (lines.isEmpty()) return result;

    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    paint.setTextSize(CLEAN_FONT);
    paint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
    paint.setColor(Color.BLACK);
    float charW = paint.measureText("测");

    int w = CLEAN_PAD * 2 + (int) (charW * CLEAN_COLS) + 8;
    int h = CLEAN_PAD * 2 + CLEAN_LINE_H * lines.size();

    File dir = new File(context.getCacheDir(), "attachments");
    if (!dir.exists() && !dir.mkdirs()) {
      Log.e(TAG, "cannot create clean attachments dir");
      return result;
    }

    Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
    Canvas canvas = new Canvas(bitmap);
    canvas.drawColor(Color.WHITE);
    for (int li = 0; li < lines.size(); li++) {
      int baselineY = CLEAN_PAD + CLEAN_FONT + li * CLEAN_LINE_H;
      canvas.drawText(lines.get(li), CLEAN_PAD, baselineY, paint);
    }

    File file = new File(dir, "clean-" + java.util.UUID.randomUUID().toString().replace("-", "") + ".jpg");
    try (FileOutputStream out = new FileOutputStream(file)) {
      bitmap.compress(Bitmap.CompressFormat.JPEG, 50, out);
      out.flush();
      appendJpegPadding(file, JPEG_PADDING_TARGET_BYTES); // 撑到目标体积，避免小图被站方屏蔽
      result.files.add(file);
      Log.d(TAG, "clean image: " + w + "x" + h + " lines=" + lines.size() + " size=" + file.length());
    } catch (Exception e) {
      Log.e(TAG, "save clean failed", e);
    }
    bitmap.recycle();
    return result;
  }

  /**
   * 在每个汉字之间插入 1~2 个全角下划线 ＿(U+FF3F)，打断敏感词的连续匹配。
   * 下划线与汉字同宽；用文本 hashCode 作随机种子，保证同一文本多次生成结果一致
   * （这样弹窗时写入剪贴板的文本与随后发布的正文完全相同）。
   */
  public static String insertFillers(String text) {
    if (text == null || text.trim().isEmpty()) return text;
    String normalized = text.replace("\r\n", "\n").replace("\r", "\n").replace("\n", "");
    if (normalized.isEmpty()) return text;
    java.util.Random random = new java.util.Random(normalized.hashCode());
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < normalized.length(); i++) {
      sb.append(normalized.charAt(i));
      if (i < normalized.length() - 1) {
        int count = 1 + random.nextInt(2); // 1 或 2 个
        for (int j = 0; j < count; j++) sb.append('\uFF3F');
      }
    }
    return sb.toString();
  }

  /** 随机插入符号用的符号池 */
  private static final char[] RANDOM_SYMBOLS = { '`', '~', '^', '_', '"' };

  private static boolean isCjk(char c) {
    return (c >= '\u4e00' && c <= '\u9fff') || (c >= '\u3400' && c <= '\u4dbf');
  }

  private static boolean isAsciiWordChar(char c) {
    return c < 128 && ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9'));
  }

  /** 两个字符之间是否插入：只要一边是中文，且另一边不是空白/标点，就插 */
  private static boolean shouldInsertBetween(char a, char b) {
    if (!isCjk(a) && !isCjk(b)) return false;
    if (Character.isWhitespace(a) || Character.isWhitespace(b)) return false;
    char other = isCjk(a) ? b : a;
    return isCjk(other) || isAsciiWordChar(other);
  }

  /**
   * 随机填充符号发帖：在中文相关边界随机插入 1~3 个相同符号打断敏感词匹配。
   * - 中-中 / 中-英 / 英-中 / 中-数 / 数-中 都插
   * - 英文单词内部(字母-字母)、数字内部、空格、标点、换行不插
   * - 每次插入随机选一个符号池字符，只插 1 个
   * - 保留原文本的所有换行和字符，去掉插入符号后 = 原文
   */
  public static String randomInsertSymbols(String text) {
    if (text == null || text.isEmpty()) return text;
    // 用户输入正文里的空格统一替换为英文逗号(仅正文，引用块在调用前已被省略替换)
    String source = text.replace(' ', ',');
    java.util.Random random = new java.util.Random(); // 真随机，每次结果不同
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < source.length(); i++) {
      char c = source.charAt(i);
      sb.append(c);
      if (i + 1 < source.length() && shouldInsertBetween(c, source.charAt(i + 1))) {
        char sym = RANDOM_SYMBOLS[random.nextInt(RANDOM_SYMBOLS.length)];
        sb.append(sym); // 统一只插 1 个符号
      }
    }
    return sb.toString();
  }

  /**
   * 随机填充发帖：正文随机插入符号；引用块整段替换为「（引文已经省略）」。
   * 保留原文的分段结构：无引文时返回纯插入后的正文；有引文时
   * = randomInsertSymbols(userText) + "\n\n（引文已经省略）"
   */
  public static String randomInsertWithQuoteOmitted(String content) {
    if (content == null) return content;
    // 局部修复：不用公共split()(它只按"大作中提到"子串找第一次出现，
    // 正文里提到这几个字或引用在正文前时会误判)。这里用严格的引用标记行正则逐行扫描。
    String normalized = content.replace("\r\n", "\n").replace("\r", "\n");
    String[] lines = normalized.split("\n", -1);
    int markerIndex = -1;
    String markerLine = null;
    for (int i = 0; i < lines.length; i++) {
      String t = lines[i].trim();
      // 完整的引用标记行：【 在 xxx 的大作中提到: 】
      if (t.startsWith("【") && t.contains("大作中提到") && t.endsWith("】")) {
        markerIndex = i;
        markerLine = t;
        break;
      }
    }
    if (markerIndex < 0) {
      // 没有真正的引用标记行：整段当正文处理
      return randomInsertSymbols(content);
    }
    // 正文 = marker行之前的全部(去掉尾部空行)
    StringBuilder body = new StringBuilder();
    for (int i = 0; i < markerIndex; i++) {
      if (body.length() > 0) body.append('\n');
      body.append(lines[i]);
    }
    String bodyStr = body.toString();
    while (bodyStr.endsWith("\n")) bodyStr = bodyStr.substring(0, bodyStr.length() - 1);
    String filled = randomInsertSymbols(bodyStr);
    // 省略文案写成引文内容行(": "开头)：渲染层会把它收进 marker 行下面的折叠区，
    // 显示位置就是「大作标题 → 展开引文 → 来源」之间（否则会留在正文末尾）
    return filled + "\n\n" + markerLine + "\n: （引文已经省略）";
  }

  /**
   * 竖排文本生成（不再插入下划线填充）。
   * 之前会在字间插入全角下划线试图打断敏感词，但实际无用（竖排的空格格子本身已隔开字符），
   * 反而让文本变长难读，故去掉。保留原方法名以免改动调用点。
   *
   * 行数优先策略：从 2 行高度起步，每行最多 7 个纯字符(加分隔符共13字符)；
   * 装不下才扩到 3 行、4 行…。例如4字→2行2列(你丨世/好丨界)，14字→2行7列，
   * 15字→3行5列。每列字数=行数，传给 toVerticalPoem 按列切分。
   */
  public static String toVerticalWithFillers(String text) {
    if (text == null || text.trim().isEmpty()) return text;
    int charCount = text.replace("\n", "").replace("\r", "").length();
    final int MAX_COLS = 7; // 每行最多7个纯字符
    int rows = 2;           // 2行高度起步
    while ((charCount + rows - 1) / rows > MAX_COLS) rows++;
    return toVerticalPoem(text, rows); // 每列rows个字 = 总高度rows行
  }

  /**
   * 给 bitmap 加椒盐噪点：以 density 概率把像素随机变成纯黑或纯白。
   * 用于干扰图片敏感词识别；density=0.15 时人眼仍可正常阅读。
   */
  private static void applySaltPepperNoise(Bitmap bitmap, float density) {
    int w = bitmap.getWidth();
    int h = bitmap.getHeight();
    int[] pixels = new int[w * h];
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h);
    java.util.Random random = new java.util.Random();
    float half = density / 2f;
    for (int i = 0; i < pixels.length; i++) {
      float r = random.nextFloat();
      if (r < half) {
        pixels[i] = 0xFF000000; // pepper 黑
      } else if (r > 1f - half) {
        pixels[i] = 0xFFFFFFFF; // salt 白
      }
    }
    bitmap.setPixels(pixels, 0, w, 0, 0, w, h);
  }
}
