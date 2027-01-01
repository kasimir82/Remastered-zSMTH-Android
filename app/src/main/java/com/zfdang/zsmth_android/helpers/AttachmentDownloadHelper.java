package com.zfdang.zsmth_android.helpers;

import android.content.Context;
import com.zfdang.zsmth_android.models.Attachment;
import com.zfdang.zsmth_android.newsmth.SMTHHelper;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import okhttp3.Request;
import okio.ByteString;
import okhttp3.Response;

/** /nForum/att/ 下可下载附件的本地缓存：统一放在 cache/attachments，跟随"清除图片/附件缓存"清理 */
public final class AttachmentDownloadHelper {
  private static final String DIR = "attachments";

  public interface ProgressCallback {
    void onProgress(int percent);
  }

  private AttachmentDownloadHelper() {}

  public static File getCacheDir(Context context) {
    return new File(context.getCacheDir(), DIR);
  }

  public static String displayName(Attachment attach) {
    String name = attach.getFileName();
    if (name == null) return "附件";
    name = name.replaceAll("[\\\\/\\p{Cntrl}]", "_").trim();
    return name.isEmpty() || name.equals(".") || name.equals("..") ? "附件" : name;
  }

  // 水木不同主题的附件 URL 末段可能相同。按完整地址区分，避免分享成另一篇的文件。
  static String cacheName(Attachment attach) {
    String url = attach.getOriginalImageSource();
    String name = displayName(attach);
    int dot = name.lastIndexOf('.');
    String ext = dot > 0 ? name.substring(dot).toLowerCase(Locale.ROOT) : "";
    if (!ext.matches("\\.[a-z0-9]{1,12}")) ext = ".bin";
    return ByteString.encodeUtf8(url == null ? name : url).sha256().hex() + ext;
  }

  public static File getLocalFile(Context context, Attachment attach) {
    return new File(getCacheDir(context), cacheName(attach));
  }

  /** 已下载就直接返回；否则带登录 Cookie 下载，先写 .tmp 再改名，避免半截文件 */
  public static File ensureDownloaded(Context context, Attachment attach) throws IOException {
    return ensureDownloaded(context, attach, null);
  }

  /** 带下载进度回调（0~100），已下载完成的文件直接返回，不会回调 */
  public static File ensureDownloaded(Context context, Attachment attach, ProgressCallback callback)
      throws IOException {
    File target = getLocalFile(context, attach);
    if (target.exists() && target.length() > 0) {
      if (callback != null) callback.onProgress(100);
      return target;
    }
    File dir = getCacheDir(context);
    if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
      throw new IOException("无法创建附件缓存目录");
    }
    Request request = new Request.Builder().url(attach.getOriginalImageSource()).build();
    File tmp = File.createTempFile("att-", ".tmp", dir);
    try (Response response = SMTHHelper.getInstance().mHttpClient.newCall(request).execute()) {
      if (!response.isSuccessful() || response.body() == null) {
        throw new IOException("HTTP " + response.code());
      }
      String type = response.header("Content-Type", "").toLowerCase(Locale.ROOT);
      if (type.contains("text/html") || type.contains("application/json")) {
        throw new IOException("未获取到附件，请检查登录状态");
      }
      long total = response.body().contentLength();
      long downloaded = 0;
      int lastPercent = -1;
      try (InputStream in = new BufferedInputStream(response.body().byteStream());
          FileOutputStream out = new FileOutputStream(tmp)) {
        byte[] buf = new byte[8 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) {
          out.write(buf, 0, n);
          downloaded += n;
          if (callback != null && total > 0) {
            int percent = (int) (downloaded * 100 / total);
            if (percent > 100) percent = 100;
            if (percent != lastPercent) {
              callback.onProgress(percent);
              lastPercent = percent;
            }
          }
        }
      }
      if (downloaded == 0 || (total >= 0 && downloaded != total)) {
        throw new IOException("附件下载不完整");
      }
      if (!tmp.renameTo(target) && !(target.isFile() && target.length() > 0)) {
        throw new IOException("无法保存附件");
      }
      if (callback != null) callback.onProgress(100);
      return target;
    } finally {
      if (tmp.exists()) tmp.delete();
    }
  }

  public static String mimeType(File file) {
    String name = file.getName().toLowerCase(Locale.ROOT);
    if (name.endsWith(".mp4")) return "video/mp4";
    if (name.endsWith(".m4v")) return "video/x-m4v";
    if (name.endsWith(".3gp")) return "video/3gpp";
    if (name.endsWith(".webm")) return "video/webm";
    if (name.endsWith(".mkv")) return "video/x-matroska";
    if (name.endsWith(".pdf")) return "application/pdf";
    if (name.endsWith(".png")) return "image/png";
    if (name.endsWith(".gif")) return "image/gif";
    if (name.endsWith(".jpg") || name.endsWith(".jpeg")) return "image/jpeg";
    return "application/octet-stream";
  }

  public static void clearCache(Context context) {
    File dir = getCacheDir(context);
    if (dir.exists()) FileLess.$del(dir);
  }
}
