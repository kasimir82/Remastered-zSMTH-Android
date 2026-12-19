package com.zfdang.zsmth_android.models;

import android.text.Html;
import android.text.TextUtils;
import android.util.Log;

import com.zfdang.zsmth_android.Settings;
import com.zfdang.zsmth_android.helpers.DiagLogger;
import com.zfdang.zsmth_android.helpers.StringUtils;
import com.zfdang.zsmth_android.newsmth.SMTHHelper;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

/**
 * Post object.
 * Created by zfdang on 2016-3-14.
 */
public class Post {
  private static final String ATTACHMENT_MARK = "###ZSMTH_ATTACHMENT###";
  // 可下载附件（mp4 等）占位符：正文里不再显示长 URL，改由附件图标行呈现
  private static final String DOWNLOAD_MARK = "###ZSMTH_DOWNLOAD###";
  // 冒号开头的引文块用这个标记包起来，parseContentToSegments 会拆成可折叠的独立段
  private static final String QUOTE_MARK = "###ZSMTH_QUOTE###";
  // 来源/修改行用这个标记包起来，ContentSegment 里转成半号字体
  public static final String SMALL_MARK = "###ZSMTH_SMALL###";
  // 「在 XXX 的大作中提到」标题行的颜色，与引文/折叠提示统一为 nForum 苹果绿(#00B4AE)
  private static final String QUOTE_HEADER_HTML_COLOR = "#00B4AE";
  public static int ACTION_DEFAULT = 0;
  public static int ACTION_FIRST_POST_IN_SUBJECT = 1;
  public static int ACTION_PREVIOUS_POST_IN_SUBJECT = 2;
  public static int ACTION_NEXT_POST_IN_SUBJECT = 3;
  private String postID;
  private String title;
  private String author;
  private String nickName;
  private Date date;
  private String position;

  private List<Like> likes;
  private List<Attachment> attachFiles;
  /** /nForum/att/ 下的非图片附件（mp4 等），与图片分开记录，按占位符插入段落 */
  private List<Attachment> downloadFiles = new ArrayList<Attachment>();

  private String htmlContent; // likes are not included
  private String htmlContentAndLikes; // contents and likes are merged together
  private List<ContentSegment> mSegments;  // parsed from htmlCompleteContent

  public Post() {
    date = new Date();
  }

  public String getPostID() {
    return postID;
  }

  public void setPostID(String postID) {
    this.postID = postID;
  }

  public String getTitle() {
    return this.title;
  }

  public void setTitle(String title) {
    this.title = title;
  }

  public String getAuthor() {
    if (nickName == null || nickName.length() == 0) {
      return this.author;
    } else {
      return String.format("%s(%s)", this.author, this.nickName);
    }
  }

  public void setAuthor(String author) {
    this.author = author;
  }

  public String getRawAuthor() {
    return this.author;
  }

  public void setNickName(String nickName) {
    final int MAX_NICKNAME_LENGTH = 12;
    if (nickName.length() > MAX_NICKNAME_LENGTH) {
      nickName = nickName.substring(0, MAX_NICKNAME_LENGTH) + "..";
    }
    this.nickName = nickName;
  }

  public void setDate(Date date) {
    this.date = date;
  }

  public String getFormatedDate() {
    return StringUtils.getFormattedString(this.date);
  }

  public String getPosition() {
    return position;
  }

  public void setPosition(String position) {
    this.position = position;
  }

  public void parsePostContent(Element content, boolean isPost) {
    Element pureContent = null;
    if (isPost) {
      // 1. parse likes node first
      // <div class="likes">
      Elements likeNodes = content.select("div.likes");
      if (likeNodes.size() == 1) {
        Element likeNode = likeNodes.first();
        ParseLikeElementInPostContent(likeNode);
        likeNode.remove();
      }

      // 2. remove like button
      // <button class="button add_like"
      Elements likeButtons = content.select("button.add_like");
      if(likeButtons.size() == 1) {
        Element likeButton = likeButtons.get(0);
        likeButton.remove();
      }

      // on Oct.19, SMTH add topic id in front of author
      // <font style="display: none">1026567117</font>发信人: areshuang (壹剑客), 信区: SecondDigi
      // remove this meaningless block
      for (Element font : content.select("font[style='display: none']")) {
        font.remove();
      }

      // 4. take td content as the pure post content
      pureContent = Jsoup.parse(content.html());
    } else {
      // from email, content not enclosed by <p> tag
      pureContent = content;
    }

    // 2. parse post pure content, result in htmlContent
    parsePostPureContent(pureContent);

    // 3. merge contents and likes, result in htmlContentAndLikes
    mergePureContentAndLikes();

    // 4. parse contents into segments
    parseContentToSegments();
  }

    // parse like list in post content
    public void ParseLikeElementInPostContent(Element likeNode) {
      if(likes == null) {
          likes = new ArrayList<>();
      }
      likes.clear();

        // <div class="like_name">有36位用户评价了这篇文章：</div>
        Elements nodes = likeNode.select("div.like_name");
        if (nodes.size() == 1) {
            Element node = nodes.first();
        }

        // <li><span class="like_score_0">[&nbsp;&nbsp;]</span><span class="like_user">fly891198061:</span>
        // <span class="like_msg">无法忍受，我不会变节，先斗智，不行就自杀！来个痛快的~！</span>
        // <span class="like_time">(2016-03-27 15:04)</span></li>
        nodes = likeNode.select("li");
        for (Element n : nodes) {
          Elements spans = n.select("span");
          if(spans.size() == 4) {
            Like like = new Like(spans.get(0).text(), spans.get(1).text(), spans.get(2).text(), spans.get(3).text());
            likes.add(like);
          }
        }
    }

  // parse post pure content, then merge them to htmlCompleteContent, then split it into htmlSegments
  public void parsePostPureContent(Element content) {
    // find all attachment from node
    // <a target="_blank" href="http://att.newsmth.net/nForum/att/AutoWorld/1939790539/4070982">
    // <img border="0" title="单击此查看原图" src="http://att.newsmth.net/nForum/att/AutoWorld/1939790539/4070982/large" class="resizeable">
    // </a>
    // special image attachment: webp. newsmth does not support webp now, so it's not displayed as img
    // <a href="http://att.newsmth.net/nForum/att/MMJoke/1634780953/211" target="_blank">1.webp</a>

    // new image URL after 2017-06-28
    // <a target="_blank" href="//att.newsmth.net/nForum/att/Picture/1726713/228774">
    // <img border="0" title="单击此查看原图" src="//att.newsmth.net/nForum/att/Picture/1726713/228774/large" class="resizeable" /></a>

    // new image url after 2020-06-10
    // <a target="_blank" href="//static.mysmth.net/nForum/att/FamilyLife/1763462541/17096">
    // <img border="0" title="单击此查看原图" src="//static.mysmth.net/nForum/att/FamilyLife/1763462541/17096/large" class="resizeable" /></a>

    // other attachment
    // 		<a href="//static.mysmth.net/nForum/att/Test/943486/245" target="_blank">《三国演义》_(果麦经典)_罗贯中.epub</a>

    Elements as = content.select("a[href]");
    for (Element a : as) {
      // process each a|href
      Elements imgs = a.select("img[src]");
      if (imgs.size() == 1) {
        // find one image attachment
        String origImageSrc = a.attr("href");

        Element img = imgs.first();
        String resizedImageSrc = img.attr("src");

        Attachment attach = new Attachment(origImageSrc, resizedImageSrc);
        this.addAttachFile(attach);

        // replace a[href] with MARK
        // we will split the string with MARK, so make sure no two MAKR will stay together
        a.html(ATTACHMENT_MARK + " ");
      } else if (imgs.size() == 0) {
        // does not find any image element, handle the special webp
        String attachName = a.text();
        if (attachName != null && attachName.endsWith(".webp")) {
          // this is a webp attachment, show it as image
          String origImageSrc = a.attr("href");
          Attachment attach = new Attachment(origImageSrc, origImageSrc);
          this.addAttachFile(attach);

          a.html(ATTACHMENT_MARK + " ");
        } else {
          // other attachment, add link for downloading
          String downloadURL = a.attr("href");
          downloadURL = SMTHHelper.preprocessSMTHImageURL(downloadURL);
          // 2026-12-18: 可下载附件(视频播放行)只对主楼(第1楼)生效。
          // 其它楼层引用楼主的图/附件链接时也会被解析成 /nForum/att/ 链接,
          // 若照样生成播放按钮会误显示。非主楼一律按普通链接追加文本处理。
          // 主楼 position 字符串是"楼主"(firstNumber=0); "第1楼"是第一个回复(firstNumber=1), 不是主楼。
          boolean isFirstFloor = position != null
              && (position.contains("楼主")
                  || com.zfdang.zsmth_android.helpers.ReadProgressManager.firstNumber(position) == 0);
          if (isFirstFloor && downloadURL.contains("/nForum/att/")) {
            // mp4 等非图片附件：不再把 URL 塞成正文，改为占位符 + 可点击附件行
            Attachment attach = new Attachment(downloadURL, downloadURL);
            attach.setType(Attachment.ATTACHMENT_TYPE_DOWNLOADABLE);
            String name = a.text() == null ? "" : a.text().trim();
            if (name.isEmpty()) {
              name = downloadURL.substring(downloadURL.lastIndexOf('/') + 1);
            }
            attach.setFileName(name);
            attach.setSizeText(extractAttachmentSize(a));
            DiagLogger.log("PostAttach", "FOUND", DiagLogger.PASS,
                "file=" + name + " size=" + attach.getSizeText() + " url=" + downloadURL);
            downloadFiles.add(attach);
            a.html(DOWNLOAD_MARK + " ");
          } else {
            // 普通外链：链接文本本身通常就是完整 URL（如 https://...），
            // 再 append 一遍 URL 会在详情里显示成两遍。仅当链接文本不是 URL 时
            // 才补 URL（保留站内附件"文件名 + 地址"的旧行为）。
            String linkText = a.text();
            String trimmed = linkText == null ? "" : linkText.trim();
            boolean textIsUrl = trimmed.contains("://") || trimmed.startsWith("www.") || trimmed.startsWith("//");
            if (!textIsUrl) {
              a.append("<br>" + downloadURL);
            }
          }
        }
      }
    }

    // process pure post content
    // it's important to know that not all HTML tags are supported by Html.fromHtml, see the supported list
    // https://commonsware.com/blog/Android/2010/05/26/html-tags-supported-by-textview.html
    // http://stackoverflow.com/questions/18295881/android-textview-html-font-size-tag
    String formattedEscapedPlainText = TextUtils.htmlEncode(Html.fromHtml(content.html()).toString());
    this.htmlContent = this.parsePostPureContentFormat(formattedEscapedPlainText);
  }

  /** 从 <a> 之前的 HTML 里取「附件(787.8KB)」这类大小说明（previousSibling 常常只是空的文本节点） */
  private static String extractAttachmentSize(Element a) {
    String beforeHtml = "";
    if (a.parent() != null) {
      String parentHtml = a.parent().html();
      int idx = parentHtml.indexOf(a.outerHtml());
      beforeHtml = idx >= 0 ? parentHtml.substring(0, idx) : parentHtml;
    } else if (a.previousSibling() != null) {
      beforeHtml = a.previousSibling().toString();
    }
    String plain = Html.fromHtml(beforeHtml.replace("<br />", "\n").replace("<br>", "\n")).toString();
    java.util.regex.Matcher m = Pattern.compile("附件\\s*[（(]([^）)]+)[）)]").matcher(plain);
    String found = null;
    while (m.find()) found = m.group(1);
    String tail = plain.length() > 160 ? plain.substring(plain.length() - 160) : plain;
    DiagLogger.log("PostAttach", "SIZE_PARSE", found == null ? DiagLogger.FAIL : DiagLogger.PASS,
        "found=" + found + " tail=" + tail.replace("\n", "|"));
    return found;
  }

  public void mergePureContentAndLikes(){
      htmlContentAndLikes = this.htmlContent;

      if (likes != null && likes.size() > 0) {
        StringBuilder wordList = new StringBuilder();
        wordList.append("有" + likes.size() + "位用户评价了这篇文章:");
        wordList.append("<br/>");
        wordList.append("<small>");
        for (Like like : likes) {
          wordList.append("[<font face='monospace'>" + like.score + "</font>]");
          wordList.append(" " + like.msg);
          wordList.append(" ( " + like.user);
          wordList.append(" @ " + like.time);
          wordList.append(" )<br/>");
        }
        wordList.append("</small>");
        htmlContentAndLikes += new String(wordList);
    }
  }

  // split complete content with ATTACHMENT_MARK
  private void parseContentToSegments() {
    if (mSegments == null) {
      mSegments = new ArrayList<>();
    }
    mSegments.clear();

    boolean hasImages = attachFiles != null && !attachFiles.isEmpty();
    if (!hasImages && downloadFiles.isEmpty()) {
      // no attachment, split quotes out so they can be collapsed
      addTextSegmentsSplittingQuotes(htmlContentAndLikes, true);
    } else {
      // 按图片/可下载附件两类占位符切分，保持原文顺序
      String html = htmlContentAndLikes == null ? "" : htmlContentAndLikes;
      java.util.regex.Pattern markPattern = java.util.regex.Pattern.compile(
          "(" + java.util.regex.Pattern.quote(ATTACHMENT_MARK) + "|"
              + java.util.regex.Pattern.quote(DOWNLOAD_MARK) + ")");
      java.util.regex.Matcher matcher = markPattern.matcher(html);
      List<String> texts = new ArrayList<String>();
      List<String> marks = new ArrayList<String>();
      int cursor = 0;
      while (matcher.find()) {
        texts.add(html.substring(cursor, matcher.start()));
        marks.add(matcher.group());
        cursor = matcher.end();
      }
      texts.add(html.substring(cursor));

      int imageIndex = 0;
      int downloadIndex = 0;
      for (int i = 0; i < texts.size(); i++) {
        if (!StringUtils.isEmptyString(texts.get(i)) || i == 0) {
          addTextSegmentsSplittingQuotes(texts.get(i), true);
        }
        if (i >= marks.size()) continue;
        String mark = marks.get(i);
        if (mark.equals(ATTACHMENT_MARK) && hasImages && imageIndex < attachFiles.size()) {
          Attachment attach = attachFiles.get(imageIndex);
          String imageURL = Settings.getInstance().isLoadOriginalImage()
              ? attach.getOriginalImageSource() : attach.getResizedImageSource();
          ContentSegment img = new ContentSegment(ContentSegment.SEGMENT_IMAGE, imageURL);
          img.setImgIndex(imageIndex);
          mSegments.add(img);
          imageIndex++;
        } else if (mark.equals(DOWNLOAD_MARK) && downloadIndex < downloadFiles.size()) {
          ContentSegment dl = new ContentSegment(ContentSegment.SEGMENT_ATTACHMENT, "");
          dl.setAttachment(downloadFiles.get(downloadIndex));
          mSegments.add(dl);
          downloadIndex++;
        }
      }
    }

    //        Log.d("ContentSegment", String.format("Total segments here: %d", mSegments.size()));
    //        for (ContentSegment content : mSegments) {
    //            if (content.getType() == ContentSegment.SEGMENT_IMAGE) {
    //                Log.d("ContentSegment", String.format("Image %s, index = %d", content.getUrl(), content.getImgIndex()));
    //            } else if (content.getType() == ContentSegment.SEGMENT_TEXT) {
    //                Log.d("ContentSegment", String.format("Text, {%s}", content.getSpanned().toString()));
    //            }
    //        }
  }

  /**
   * 把一段 HTML 文本按 QUOTE_MARK 拆开：奇数下标是引文（标记对之间的内容），
   * 生成 quote=true 的段供界面折叠。避免出现空段，第一段即使为空也保留（保证图片前有文本视图）。
   */
  private void addTextSegmentsSplittingQuotes(String html, boolean keepFirstIfEmpty) {
    if (html == null) {
      return;
    }
    String[] parts = html.split(Pattern.quote(QUOTE_MARK));
    for (int i = 0; i < parts.length; i++) {
      String part = parts[i];
      boolean isQuote = (i % 2 == 1);
      if (StringUtils.isEmptyString(part) && !(i == 0 && keepFirstIfEmpty)) {
        continue;
      }
      ContentSegment seg = new ContentSegment(ContentSegment.SEGMENT_TEXT, part);
      seg.setQuote(isQuote);
      mSegments.add(seg);
    }
  }

  /** 客户端来源行：http(s)://(m|www|exp).mysmth.net·[FROM: ...] 及 newsmth 变体 */
  private static final Pattern CLIENT_SOURCE_PATTERN = Pattern.compile(
      "^https?://[A-Za-z0-9.-]*(mysmth|newsmth)\\.net·\\[FROM:", Pattern.CASE_INSENSITIVE);

  private static boolean isMobileClientSourceLine(String line) {
    if (line == null) return false;
    return CLIENT_SOURCE_PATTERN.matcher(line.trim()).find();
  }

  /** 来源/修改行统一转成小字灰色文本；去掉网址与"客户端"字样，保留 FROM/IP */
  private static String formatSourceLine(String line, boolean isSource) {
    String processed = line.replace("·", "")
        .replace("http://www.mysmth.net", "").replace("http://www.newsmth.net", "")
        .replace("http://m.mysmth.net", "").replace("http://m.newsmth.net", "")
        .replace("http://mysmth.net", "").replace("https://exp.mysmth.net", "")
        .replace("http://newsmth.net", "").replace("mysmth.net", "")
        .replace("newsmth.net", "").replace("m.mysmth.net", "").replace("m.newsmth.net", "")
        .replace("官方应用", "").replace("客户端", "");
    if (!isSource) processed = processed.replace("修改本文", "");
    return SMALL_MARK + "<font color=#727272>" + StringUtils.lookupIPLocation(processed)
        + "</font>" + SMALL_MARK;
  }

  /*
  the expected input is formatted plain text, no html tag is expected
  line break by \n, but not <br>
  */
  private String parsePostPureContentFormat(String content) {
    // &nbsp; is converted as code=160, but not a whitespace (ascii=32)
    content = content.replace(String.valueOf((char) 160), " ");

    String[] lines = content.split("\n");

    // find signature start line
    int signatureStartLine = -1;
    for (int i = lines.length - 1; i >= 0; i--) {
      String line = lines[i];
      if (line.startsWith("--") && line.length() <= 3) {
        signatureStartLine = i;
        break;
      }
    }

    // ===== 三块分离：正文 / 引文标题 / 引文内容(折叠) =====
    StringBuilder body = new StringBuilder();       // 正文
    StringBuilder quoteHeader = new StringBuilder(); // 【 在 xxx 的大作中提到: 】
    StringBuilder quoteContent = new StringBuilder();// : 引文行，折叠区
    StringBuilder sourceLine = new StringBuilder();  // 来源/修改行(放最后)
    int linebreak = 0;
    int signatureMode = 0;
    // 上一条来源片段类型：1=手机客户端FROM，2=标准来源，3=修改行；用于决定片段间是否换行
    int lastSourceKind = 0;

    for (int i = 0; i < lines.length; i++) {
      String line = lines[i];

      // 头部信息(发信人/标题/发信站)解析，跳过
      if ((line.startsWith("发信人:") || line.startsWith("寄信人:")) && i <= 3) {
        String nickName = StringUtils.subStringBetween(line, "(", ")");
        if (nickName != null && nickName.length() > 0) this.setNickName(nickName);
        continue;
      } else if (line.startsWith("标  题:") && i <= 3) {
        continue;
      } else if (line.startsWith("发信站:") && i <= 3) {
        line = StringUtils.subStringBetween(line, "(", ")");
        SimpleDateFormat simpleFormat = new SimpleDateFormat("EEE MMM d HH:mm:ss yyyy", Locale.US);
        try {
          Date localdate = simpleFormat.parse(line);
          this.setDate(localdate);
          continue;
        } catch (ParseException e1) {
          e1.printStackTrace();
        }
      }

      // 附件标记：跟正文走
      if (line.contains(ATTACHMENT_MARK)) {
        body.append(line);
        linebreak = 0;
        continue;
      }

      // 签名档 "--" 分隔符：进入签名模式(隐藏签名正文，只留来源行)
      if (i == signatureStartLine) {
        signatureMode = 1;
        continue;
      }

      // 手机客户端落款 "--发自 xxx"：不显示在正文
      if (line.startsWith("--发自") || line.startsWith("--来自")) {
        linebreak = 0;
        continue;
      }

      // ismth 等手机客户端的来源行：http://m.mysmth.net·[FROM: x.x.x.*]
      // 旧版只认「※ 来源:·」，这类行会漏进正文，这里单独识别并挪到底部小字来源
      if (isMobileClientSourceLine(line)) {
        signatureMode = 0;
        // 标准来源行可能已经带 [FROM: ...]，避免同一楼重复显示两次
        if (sourceLine.indexOf("[FROM:") < 0) {
          if (sourceLine.length() > 0) {
            sourceLine.append(lastSourceKind == 3 ? "<br />" : " ");
          }
          sourceLine.append(formatSourceLine(line, true));
          lastSourceKind = 1;
        }
        DiagLogger.log("PostSource", "ISMTH", DiagLogger.PASS, "moved to source: " + line);
        linebreak = 0;
        continue;
      }

      // 来源 / 修改行：单独收集，组装时放最后(引文之后)，且退出签名模式
      if (line.contains("※ 来源:·") || line.contains("※ 修改:·")) {
        signatureMode = 0;
        boolean isSource = line.contains("※ 来源:·");
        String processed = formatSourceLine(line, isSource);
        if (sourceLine.length() > 0) {
          sourceLine.append(lastSourceKind == 3 ? "<br />" : " ");
        }
        sourceLine.append(processed);
        lastSourceKind = isSource ? 2 : 3;
        linebreak = 0;
        continue;
      }

      if (signatureMode == 1) continue; // 签名档正文隐藏

      // ===== 引文内容行(: 开头)，收集到折叠区 =====
      // 必须先于「标题行」判断：嵌套引文的标题行(如 ": 【 在 xxx 的大作中提到: 】")
      // 是引文内容的一部分，如果先按标题处理会把外层标题覆盖成内层作者。
      if (line.startsWith(":")) {
        quoteContent.append("<font color=#00B4AE>").append(line).append("</font><br />");
        linebreak = 0;
        continue;
      }

      // ===== 引文标题行(可能正文与标题挤在同一行) =====
      if (line.contains("的大作中提到")) {
        int qIdx = line.indexOf("【 在");
        if (qIdx < 0) qIdx = line.indexOf("的大作中提到") - 2; // 兜底
        if (qIdx < 0) qIdx = 0;
        if (qIdx > 0) {
          String bodyPrefix = line.substring(0, qIdx).trim();
          if (!bodyPrefix.isEmpty()) appendBodyLine(body, bodyPrefix);
        }
        String headerLine = line.substring(Math.max(0, qIdx)).trim();
        quoteHeader.setLength(0);
        quoteHeader.append("<font color=").append(QUOTE_HEADER_HTML_COLOR).append(">")
            .append(headerLine).append("</font>");
        linebreak = 0;
        continue;
      }

      // 空行：正文区内全部过滤掉(用户要求正文不留空白行，行与行紧贴)
      if (line.trim().length() == 0) {
        continue;
      }
      // 只有一个冒号的行是引文块的分隔残留，不作为正文显示
      if (line.trim().equals(":")) {
        continue;
      }
      linebreak = 0;

      // 普通正文行
      appendBodyLine(body, line.trim());
    }

    // ===== 各块 trim 首尾空行/<br /> =====
    String bodyStr = trimBr(body.toString());
    String headerStr = trimBr(quoteHeader.toString());
    String quoteStr = trimBr(quoteContent.toString());
    String sourceStr = trimBr(sourceLine.toString());

    // ===== 固定组装：正文 + 一行空行 + 引文标题 + 折叠引文 + 来源 =====
    // 标题与引文紧贴、引文与来源紧贴(无空行)；只有正文与引文标题之间空一行。
    StringBuilder out = new StringBuilder();
    if (!bodyStr.isEmpty()) out.append(bodyStr);
    boolean hasQuote = !headerStr.isEmpty() || !quoteStr.isEmpty();
    if (!bodyStr.isEmpty() && hasQuote) {
      out.append("<br /><br />"); // 正文与引文标题之间空一行
    }
    if (!headerStr.isEmpty()) {
      out.append(headerStr);
      // 有折叠引文段时，标题后不加 <br />：QUOTE_MARK 会把标题和引文拆成两个独立 TextView，
      // 段末尾的 <br /> 会在标题段渲染出一个多余空行。无引文时才需要 <br /> 换行。
      if (quoteStr.isEmpty()) out.append("<br />");
    }
    if (!quoteStr.isEmpty()) {
      out.append(QUOTE_MARK).append(quoteStr).append(QUOTE_MARK);
    }
    if (!sourceStr.isEmpty()) {
      // 同理：有折叠引文段时来源段开头不加 <br />(否则多一个空行)；
      // 无引文时正文与来源在同一段，正文下方总要空一行 → 加两个 <br />。
      if (!hasQuote && !bodyStr.isEmpty()) out.append("<br /><br />");
      out.append(sourceStr);
    }
    return out.toString().trim();
  }

  /** 正文追加一行：非空行直接加，空行转成 <br /> */
  private static void appendBodyLine(StringBuilder sb, String line) {
    if (line.isEmpty()) {
      sb.append("<br />");
    } else {
      sb.append(line).append("<br />");
    }
  }

  /** 去掉字符串首尾的所有 <br /> 与空白 */
  private static String trimBr(String s) {
    if (s == null) return "";
    String r = s.trim();
    String br = "<br />";
    while (r.startsWith(br)) r = r.substring(br.length()).trim();
    while (r.endsWith(br)) r = r.substring(0, r.length() - br.length()).trim();
    return r;
  }

  public List<ContentSegment> getContentSegments() {
    return mSegments;
  }

  // used by copy post content menu, or quoted content while replying
  public String getRawContent() {
    String text = Html.fromHtml(this.htmlContent
        .replace(ATTACHMENT_MARK, "")
        .replace(DOWNLOAD_MARK, "")).toString();
    // 去掉内部富文本标记，避免回帖引用/复制时暴露给用户
    return text.replace(QUOTE_MARK, "").replace(SMALL_MARK, "");
  }

  // this method will be called when post content can't be fetched properly
  // error message is returned in this case
  public void setRawContent(String rawContent) {
    this.htmlContent = rawContent;
    this.htmlContentAndLikes = rawContent;
    parseContentToSegments();
  }

  public void addAttachFile(Attachment attach) {
    if (attachFiles == null) {
      attachFiles = new ArrayList<>();
    }
    if (attach != null) {
      attachFiles.add(attach);
    }
  }

  public List<Attachment> getAttachFiles() {
    return attachFiles;
  }

  @Override public String toString() {
    return "Post{"
        + "postID='"
        + postID
        + '\''
        + ", title='"
        + title
        + '\''
        + ", author='"
        + author
        + '\''
        + ", nickName='"
        + nickName
        + '\''
        + ", date="
        + date
        + ", position='"
        + position
        + '\''
        + '}';
  }
}
