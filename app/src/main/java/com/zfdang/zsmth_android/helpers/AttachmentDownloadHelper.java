package com.zfdang.zsmth_android.helpers;

import android.content.Context;
import com.zfdang.zsmth_android.models.Attachment;
import com.zfdang.zsmth_android.newsmth.SMTHHelper;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import okhttp3.Request;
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

  /** 用附件 URL 末段做文件名主体，避免不同帖子的同名文件互相覆盖 */
  public static File getLocalFile(Context context, Attachment attach) {
    File dir = getCacheDir(context);
    if (!dir.exists()) dir.mkdirs();
    String url = attach.getOriginalImageSource();
    String id = url == null ? "att" : url.substring(url.lastIndexOf('/') + 1);
    id = id.replaceAll("[^A-Za-z0-9_-]", "_");
    String name = attach.getFileName();
    String ext = "";
    if (name != null && name.lastIndexOf('.') > 0) {
      ext = name.substring(name.lastIndexOf('.')).toLowerCase();
    }
    if (ext.isEmpty()) ext = ".bin";
    return new File(dir, id + ext);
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
    File tmp = new File(target.getAbsolutePath() + ".tmp");
    Request request = new Request.Builder().url(attach.getOriginalImageSource()).build();
    Response response = SMTHHelper.getInstance().mHttpClient.newCall(request).execute();
    try {
      if (!response.isSuccessful() || response.body() == null) {
        throw new IOException("HTTP " + response.code());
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
      if (callback != null) callback.onProgress(100);
      if (!tmp.renameTo(target)) {
        throw new IOException("cannot rename temp file");
      }
      return target;
    } finally {
      response.close();
    }
  }

  public static String mimeType(File file) {
    String name = file.getName().toLowerCase();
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
