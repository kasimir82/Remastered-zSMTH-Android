package com.zfdang.zsmth_android.newsmth;

import com.zfdang.zsmth_android.BuildConfig;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.media.ExifInterface;
import android.os.Environment;
import android.text.TextUtils;
import android.util.Log;

import com.esotericsoftware.kryo.Kryo;
import com.esotericsoftware.kryo.io.Input;
import com.esotericsoftware.kryo.io.Output;
import com.zfdang.SMTHApplication;
import com.zfdang.zsmth_android.Settings;
import com.zfdang.zsmth_android.WebviewCookieHandler;
import com.zfdang.zsmth_android.helpers.MakeList;
import com.zfdang.zsmth_android.helpers.StringUtils;
import com.zfdang.zsmth_android.models.Board;
import com.zfdang.zsmth_android.models.BoardListContent;
import com.zfdang.zsmth_android.models.BoardSection;
import com.zfdang.zsmth_android.models.Mail;
import com.zfdang.zsmth_android.models.MailListContent;
import com.zfdang.zsmth_android.models.Post;
import com.zfdang.zsmth_android.models.Topic;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.security.cert.CertificateException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

import io.reactivex.Observable;
import io.reactivex.annotations.NonNull;
import io.reactivex.functions.Function;
import io.reactivex.functions.Predicate;
import io.reactivex.schedulers.Schedulers;
import okhttp3.Cache;
import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okhttp3.logging.HttpLoggingInterceptor;
import retrofit2.Retrofit;
import retrofit2.adapter.rxjava2.RxJava2CallAdapterFactory;
import retrofit2.converter.gson.GsonConverterFactory;
import retrofit2.converter.scalars.ScalarsConverterFactory;

/**
 * Created by zfdang on 2016-3-16.
 */
public class SMTHHelper {

  static final private String TAG = "SMTHHelper";
  public static final String USER_AGENT = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_11_6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/53.0.2785.101 Safari/537.36";

  public OkHttpClient mHttpClient;

  // WWW service of SMTH, but actually most of services are actually from nForum
  // 水木 2026-12-17 改版: www.newsmth.net 的 nForum ajax 接口全部返回 502,
  // 新版后端迁到 www2.newsmth.net (直连实测 www 全 502 / www2 全 200)。
  static private final String SMTH_WWW_URL = "https://www2.newsmth.net/";
  static private final String SMTH_IMAGE_PREFIX_CDN = "https://static.mysmth.net";
  // 附件图片(/nForum/att/)需要带登录会话; 新版会话cookie是 www2 host-only,
  // 走 www 域读不到(USERID=null)导致404。改走 www2 才能带上新会话。
  static private final String SMTH_IMAGE_PREFIX_DIRECT = "https://www2.newsmth.net";
  // Mobile service of SMTH; this is used for webchat sharing & open in browser
  static public final String SMTH_MOBILE_URL = "https://m.newsmth.net";

  public SMTHWWWService wService;
  static private final String SMTH_WWW_ENCODING = "GB2312";

  // All boards cache file
  public static int BOARD_TYPE_FAVORITE = 1;
  public static int BOARD_TYPE_ALL = 2;
  static private final String ALL_BOARD_CACHE_FILE = "SMTH_ALLBD_CACHE_KRYO";
  static private final String FAVORITE_BOARD_CACHE_PREFIX = "SMTH_FAVBD_CACHE_KYRO";

  // singleton
  private static SMTHHelper instance = null;

  public static synchronized SMTHHelper getInstance() {
    if (instance == null) {
      instance = new SMTHHelper();
    }
    return instance;
  }

  // response from WWW is GB2312, we need to conver it to UTF-8
  // http://www.newsmth.net/mainpage.html
  public static String DecodeResponseFromWWW(byte[] bytes) {
    String result = null;
    try {
      result = new String(bytes, SMTH_WWW_ENCODING);
    } catch (UnsupportedEncodingException e) {
      Log.d("DecodeResponseFromWWW", e.toString());
    }
    return result;
  }

  // https://stackoverflow.com/questions/25509296/trusting-all-certificates-with-okhttp
  private static OkHttpClient getUnsafeOkHttpClient() {
    try {
      // Create a trust manager that does not validate certificate chains
      final TrustManager[] trustAllCerts = new TrustManager[] {
          new X509TrustManager() {
            @Override
            public void checkClientTrusted(java.security.cert.X509Certificate[] chain, String authType)
                throws CertificateException {
            }

            @Override
            public void checkServerTrusted(java.security.cert.X509Certificate[] chain, String authType)
                throws CertificateException {
            }

            @Override
            public java.security.cert.X509Certificate[] getAcceptedIssuers() {
              return new java.security.cert.X509Certificate[] {};
            }
          }
      };

      // Install the all-trusting trust manager
      final SSLContext sslContext = SSLContext.getInstance("SSL");
      sslContext.init(null, trustAllCerts, new java.security.SecureRandom());
      // Create an ssl socket factory with our all-trusting manager
      final SSLSocketFactory sslSocketFactory = sslContext.getSocketFactory();

      OkHttpClient.Builder builder = new OkHttpClient.Builder();
      builder.sslSocketFactory(sslSocketFactory, (X509TrustManager) trustAllCerts[0]);
      builder.hostnameVerifier(new HostnameVerifier() {
        @Override
        public boolean verify(String hostname, SSLSession session) {
          return true;
        }
      });

      OkHttpClient okHttpClient = builder.build();
      return okHttpClient;
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  // protected constructor, can only be called by getInstance
  protected SMTHHelper() {

    // set your desired log level
    HttpLoggingInterceptor logging = new HttpLoggingInterceptor();
    logging.setLevel(HttpLoggingInterceptor.Level.NONE);

    // 设置缓存路径
    File httpCacheDirectory = new File(SMTHApplication.getAppContext().getCacheDir(), "Responses");
    int cacheSize = 250 * 1024 * 1024; // 250 MiB
    Cache cache = new Cache(httpCacheDirectory, cacheSize);

    mHttpClient = getUnsafeOkHttpClient().newBuilder().addInterceptor(logging).addInterceptor(new Interceptor() {
      @Override
      public Response intercept(Chain chain) throws IOException {
        // 水木 2026-12-17 改版: 新版 nForum(desktop-php85) 要求 X-NForum-Desktop:85,
        // 缺这个 header 的 POST(如回帖 ajax_post.json)会返回 405 Method Not Allowed。
        // WebView 登录 fetch 就是带这个 header 成功的, OkHttp 请求统一补上。
        Request request = chain.request().newBuilder()
            .header("User-Agent", USER_AGENT)
            .header("X-NForum-Desktop", "85")
            .header("Origin", "https://www2.newsmth.net")
            .header("Referer", "https://www2.newsmth.net/nForum/")
            .build();
        Response response = chain.proceed(request);

        // DEBUG: 记录发帖/回帖/发信相关接口的原始响应体，用于分析站方敏感词/审核拦截
        if (BuildConfig.DEBUG) {
          String url = request.url().toString();
          if (url.contains("ajax_post") || url.contains("ajax_add") || url.contains("ajax_send")
              || url.contains("ajax_edit") || url.contains("ajax_forward")) {
            try {
              okio.BufferedSource source = response.body().source();
              source.request(Long.MAX_VALUE); // 读完整 body
              okio.Buffer buffer = source.getBuffer().clone();
              String body = buffer.readUtf8();
              String detail = "URL=" + url + " | HTTP=" + response.code()
                  + " | Allow=" + response.header("Allow")
                  + " | REQHDR=" + request.headers().toString().replace("\n", " ")
                  + " | RESPHDR=" + response.headers().toString().replace("\n", " ")
                  + " | BODY=" + body;
              Log.d("PublishRawResp", detail);
              com.zfdang.zsmth_android.helpers.LoginFailureLogger.log("publish_raw_response", detail);
            } catch (Throwable t) {
              Log.w("PublishRawResp", "read body failed", t);
            }
          }
        }
        return response;
      }
    }).addNetworkInterceptor(new Interceptor() {
      // for error response, do not cache its content
      @Override
      public Response intercept(Chain chain) throws IOException {
        Response originalResponse = chain.proceed(chain.request());
        // 诊断：附件图片请求记录服务端实际返回的Content-Type和正文头部字节，
        // 用于排查"curl能拿到JPEG但app报unknown image format"
        String reqUrl = chain.request().url().toString();
        if (reqUrl.contains("/nForum/att/")) {
          try {
            String ct = originalResponse.header("Content-Type");
            String enc = originalResponse.header("Content-Encoding");
            long len = originalResponse.body().contentLength();
            okio.BufferedSource peek = originalResponse.peekBody(64).source();
            byte[] head = peek.readByteArray();
            StringBuilder hex = new StringBuilder();
            for (byte b : head) hex.append(String.format("%02x", b));
            com.zfdang.zsmth_android.helpers.DiagLogger.log("ImageResp", "ATT_RESPONSE",
                com.zfdang.zsmth_android.helpers.DiagLogger.PASS,
                "url=" + reqUrl + " | HTTP=" + originalResponse.code()
                    + " | CT=" + ct + " | ENC=" + enc + " | len=" + len
                    + " | head=" + hex);
          } catch (Throwable t) {
            com.zfdang.zsmth_android.helpers.DiagLogger.log("ImageResp", "ATT_RESPONSE_FAIL",
                com.zfdang.zsmth_android.helpers.DiagLogger.FAIL, "url=" + reqUrl + " | " + t);
          }
        }
        // if (originalResponse.isSuccessful() &&
        // originalResponse.body().toString().contains("您未登录,请登录后继续操作")) {
        if (originalResponse.isSuccessful() && originalResponse.body().contentLength() > 4096) {
          // only cache large response
          // the size of response with "您未登录,请登录后继续操作" is 2033
          return originalResponse;
        } else {
          return originalResponse.newBuilder().header("Cache-Control", "no-cache").build();
        }
      }
    }).cookieJar(new WebviewCookieHandler()) // https://gist.github.com/scitbiz/8cb6d8484bb20e47d241cc8e117fa705
        .cache(cache).readTimeout(15, TimeUnit.SECONDS).connectTimeout(10, TimeUnit.SECONDS).build();

    // mRetrofit = new Retrofit.Builder()
    // .baseUrl(SMTH_MOBILE_URL)
    // .addCallAdapterFactory(RxJavaCallAdapterFactory.create())
    // .addConverterFactory(ScalarsConverterFactory.create())
    // .client(mHttpClient)
    // .build();

    Retrofit wRetrofit = new Retrofit.Builder().baseUrl(SMTH_WWW_URL)
        .addCallAdapterFactory(RxJava2CallAdapterFactory.create())
        .addConverterFactory(ScalarsConverterFactory.create())
        .addConverterFactory(GsonConverterFactory.create())
        .client(mHttpClient)
        .build();
    wService = wRetrofit.create(SMTHWWWService.class);
  }

  // query active user status
  /**
   * 通过实际访问 FamilyLife 版面 ajax 验证登录态是否真的有效（不能只信 json 的 session 接口）。
   * 用 FamilyLife 而非 NewExpress：后者有积分门槛，积分不足的已登录账号访问会返回错误页被误判未登录。
   * 同步阻塞调用，须在 IO 线程执行。
   * 判定异常：HTTP 非200 / 返回体为空或过短 / 含未登录或错误页的 ASCII 结构特征(GBK编码，中文不可用)。
   * @return true=登录态有效；false=异常(应视为未登录)
   */
  public static boolean isSessionValidByBoard() {
    try {
      retrofit2.Response<String> resp = getInstance().wService.keepAlive().execute();
      if (resp == null || !resp.isSuccessful()) {
        android.util.Log.w("SMTHHelper", "session check: keepAlive http failed "
            + (resp == null ? "null" : resp.code()));
        return false;
      }
      String body = resp.body();
      if (body == null || body.trim().length() < 200) {
        android.util.Log.w("SMTHHelper", "session check: body too short "
            + (body == null ? 0 : body.trim().length()));
        return false;
      }
      // 页面是 GBK 编码，中文关键词会乱码，故只用 ASCII 结构特征判断。
      // 关键教训：登录状态下页面模板依然保留登录框 DOM(u_login_id/login_form)，
      // 不能用这些"登录表单特征"判未登录——那会把已登录误判掉。
      // 可靠区分：未登录返回约6KB的 page404 错误页，无帖子列表；
      //          已登录返回几十KB的版面页，含帖子列表 board-list/title_9。
      String lower = body.toLowerCase(java.util.Locale.US);
      boolean isErrorPage = lower.contains("page404") || lower.contains("class=\"error\"");
      boolean hasBoardList = lower.contains("board-list") || lower.contains("title_9");
      boolean valid = !isErrorPage && hasBoardList;
      android.util.Log.d("SMTHHelper", "session check: len=" + body.length()
          + " isErrorPage=" + isErrorPage + " hasBoardList=" + hasBoardList
          + " -> " + (valid ? "VALID" : "INVALID"));
      return valid;
    } catch (Throwable t) {
      android.util.Log.w("SMTHHelper", "session check exception: " + t.getMessage());
      return false;
    }
  }

  // since wService.queryActiveUserStatus does not return correct faceurl, try to
  // query user information again
  public static Observable<UserStatus> queryActiveUserStatus() {
    final SMTHHelper helper = SMTHHelper.getInstance();
    return helper.wService.queryActiveUserStatus()
        .subscribeOn(Schedulers.io())
        .observeOn(Schedulers.io())
        .map(new Function<UserStatus, UserStatus>() {
          @Override
          public UserStatus apply(@NonNull UserStatus userStatus) throws Exception {
            String userid = userStatus.getId();
            if (userid != null && !userid.equals("guest")) {
              // get correct faceURL
              UserInfo user = helper.wService.queryUserInformation(userid).blockingFirst();
              if (user != null) {
                userStatus.setFace_url(user.getFace_url());
              }
            }
            return userStatus;
          }
        });
  }

  private static Bitmap loadResizedBitmapFromFile(final String filename, final int targetWidth, final int targetHeight,
      boolean bCompress) {
    try {
      Bitmap bitmap;

      // o.inPurgeable = true;
      bitmap = BitmapFactory.decodeFile(filename, null);
      Log.d(TAG, "loadResizedBitmapFromFile: "
          + String.format("Pre-sized bitmap size: (%dx%d).", bitmap.getWidth(), bitmap.getHeight()));

      if (bCompress) {
        // create bitmap which matches exactly within the target size
        // calc exact destination size
        // http://developer.android.com/reference/android/graphics/Matrix.ScaleToFit.html
        Matrix m = new Matrix();
        RectF inRect = new RectF(0, 0, bitmap.getWidth(), bitmap.getHeight());
        RectF outRect = new RectF(0, 0, targetWidth, targetHeight);
        m.setRectToRect(inRect, outRect, Matrix.ScaleToFit.CENTER);
        float[] values = new float[9];
        m.getValues(values);

        Log.d(TAG, "loadResizedBitmapFromFile: " + String.format("Zoom: (%fx%f).", values[0], values[4]));
        if (values[0] < 1.0 || values[4] < 1.0) {
          bitmap = Bitmap.createScaledBitmap(bitmap, (int) (bitmap.getWidth() * values[0]),
              (int) (bitmap.getHeight() * values[4]), true);
          Log.d(TAG, "loadResizedBitmapFromFile: " + "reduce size");
        }
      }

      Log.d(TAG, "loadResizedBitmapFromFile: "
          + String.format("Final bitmap size: (%dx%d).", bitmap.getWidth(), bitmap.getHeight()));
      return bitmap;
    } catch (final OutOfMemoryError e) {
      return null;
    }
  }

  /**
   * Returns the contents of the file in a byte array
   *
   * @param file File this method should read
   * @return byte[] Returns a byte[] array of the contents of the file
   */
  private static byte[] getBytesFromFile(File file) {
    byte[] bytes = null;
    try {
      InputStream is = new FileInputStream(file);

      // Get the size of the file
      long length = file.length();
      if (length > Integer.MAX_VALUE) {
        Log.e(TAG, "getBytesFromFile: " + "File is too large to process");
        return null;
      }

      // Create the byte array to hold the data
      bytes = new byte[(int) length];

      // Read in the bytes
      int offset = 0;
      int numRead;
      while ((offset < bytes.length) && ((numRead = is.read(bytes, offset, bytes.length - offset)) >= 0)) {
        offset += numRead;
      }

      // Ensure all the bytes have been read in
      if (offset < bytes.length) {
        throw new IOException("Could not completely read file " + file.getName());
      }
      is.close();
    } catch (IOException e) {
      Log.e(TAG, "getBytesFromFile: " + Log.getStackTraceString(e));
    }

    return bytes;
  }

  public static String saveBitmapToFile(final Bitmap bitmap, final String filename) {
    try {
      // if (TextUtils.equals(Environment.getExternalStorageState(),
      // Environment.MEDIA_MOUNTED)) {
      String path = SMTHApplication.getAppContext().getCacheDir().getPath() + "/uploaded";
      File dir = new File(path);
      if (!dir.exists()) {
        dir.mkdirs();
      }

      File outFile = new File(dir, new File(filename).getName());

      FileOutputStream fstream = new FileOutputStream(outFile);
      // 按文件扩展名决定编码格式：.png 用无损 PNG（文字图避免 JPEG 有损模糊/上传异常），
      // 其它仍用 JPEG。文件名由生成方(textToImages)带 .png，上传链路保持一致。
      if (filename != null && filename.toLowerCase(java.util.Locale.US).endsWith(".png")) {
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, fstream);
      } else {
        bitmap.compress(Bitmap.CompressFormat.JPEG, 85, fstream);
      }
      fstream.flush();
      fstream.close();

      Log.d(TAG, "saveBitmapToFile: " + outFile.getAbsolutePath());
      return outFile.getAbsolutePath();
      // }
    } catch (Exception e) {
      Log.e(TAG, "saveBitmapToFile: ", e);
    }
    return null;
  }

  public static void copyExif(String oldPath, String newPath) {
    try {
      ExifInterface oldExif = new ExifInterface(oldPath);
      String[] attributes = new String[] {
          ExifInterface.TAG_APERTURE, ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_DIGITIZED,
          ExifInterface.TAG_EXPOSURE_TIME,
          ExifInterface.TAG_FLASH, ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_GPS_ALTITUDE,
          ExifInterface.TAG_GPS_ALTITUDE_REF,
          ExifInterface.TAG_GPS_DATESTAMP, ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
          ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF, ExifInterface.TAG_GPS_PROCESSING_METHOD,
          ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_IMAGE_LENGTH, ExifInterface.TAG_IMAGE_WIDTH,
          ExifInterface.TAG_ISO,
          ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_ORIENTATION, ExifInterface.TAG_SUBSEC_TIME,
          ExifInterface.TAG_SUBSEC_TIME_DIG, ExifInterface.TAG_SUBSEC_TIME_ORIG, ExifInterface.TAG_WHITE_BALANCE
      };

      ExifInterface newExif = new ExifInterface(newPath);
      for (String attribute : attributes) {
        String value = oldExif.getAttribute(attribute);
        if (value != null)
          newExif.setAttribute(attribute, value);
      }
      newExif.saveAttributes();
    } catch (IOException e) {
      Log.e(TAG, "copyExif: ", e);
    }
  }

  /** 附件大小上限：4.8MB触发压缩（水木限制5MB） */
  private static final long ATTACH_LIMIT_BYTES = (long) (4.8 * 1024 * 1024);
  /** 压缩目标：4.7MB，留0.1MB余量 */
  private static final int ATTACH_TARGET_BYTES = (int) (4.7 * 1024 * 1024);

  /**
   * 把超大附件二分压缩到约4.7MB：
   * 1) JPEG：固定尺寸，二分quality(50~95)，6~8次逼近；quality=50仍超→等比缩小尺寸重来
   * 2) PNG：无损，quality无效，用等比缩小尺寸逼近
   * 全程在内存ByteArrayOutputStream里编码测大小，不写磁盘。
   */
  private static byte[] compressToTargetSize(final String filename) {
    Bitmap bitmap = BitmapFactory.decodeFile(filename);
    if (bitmap == null) return null;
    boolean isPng = filename.toLowerCase(java.util.Locale.US).endsWith(".png");
    try {
      for (int scaleRound = 0; scaleRound < 6; scaleRound++) {
        if (isPng) {
          byte[] out = encodeBitmap(bitmap, Bitmap.CompressFormat.PNG, 100);
          if (out != null && out.length <= ATTACH_TARGET_BYTES) return out;
          bitmap = scaleBitmap(bitmap, 0.8f);
          if (bitmap == null) return null;
        } else {
          byte[] lowOut = encodeBitmap(bitmap, Bitmap.CompressFormat.JPEG, 50);
          if (lowOut == null) return null;
          if (lowOut.length > ATTACH_TARGET_BYTES) {
            bitmap = scaleBitmap(bitmap, 0.8f);
            if (bitmap == null) return null;
            continue;
          }
          int low = 50, high = 95, best = 50;
          byte[] bestOut = lowOut;
          while (low <= high) {
            int mid = (low + high) / 2;
            byte[] out = encodeBitmap(bitmap, Bitmap.CompressFormat.JPEG, mid);
            if (out == null) break;
            if (out.length <= ATTACH_TARGET_BYTES) {
              best = mid;
              bestOut = out;
              low = mid + 1;
            } else {
              high = mid - 1;
            }
          }
          Log.d(TAG, "compressToTargetSize: JPEG quality=" + best + " size=" + bestOut.length);
          return bestOut;
        }
      }
    } catch (OutOfMemoryError e) {
      Log.e(TAG, "compressToTargetSize OOM", e);
    }
    return null;
  }

  private static Bitmap scaleBitmap(Bitmap src, float ratio) {
    int w = (int) (src.getWidth() * ratio);
    int h = (int) (src.getHeight() * ratio);
    if (w < 1 || h < 1) return null;
    return Bitmap.createScaledBitmap(src, w, h, true);
  }

  private static byte[] encodeBitmap(Bitmap bitmap, Bitmap.CompressFormat format, int quality) {
    java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
    try {
      bitmap.compress(format, quality, bos);
      return bos.toByteArray();
    } finally {
      try { bos.close(); } catch (java.io.IOException ignore) {}
    }
  }

  public static byte[] getBitmapBytesWithResize(final String filename, boolean bCompress) {
    // final SMTHHelper helper = SMTHHelper.getInstance();
    Log.d(TAG, "getBitmapBytesWithResize: " + filename);

    if (filename.toLowerCase().endsWith(".gif")) {
      // GIF：原图直接上传，不处理
      return getBytesFromFile(new File(filename));
    } else if (!bCompress) {
      // 压缩开关关闭：原图直传；但若超过4.8MB(水木附件限5MB)则二分压缩到4.7MB
      File infile = new File(filename);
      byte[] raw = getBytesFromFile(infile);
      if (raw != null && raw.length > ATTACH_LIMIT_BYTES) {
        Log.d(TAG, "getBitmapBytesWithResize: raw=" + raw.length + " > 4.8MB, compress to target");
        byte[] compressed = compressToTargetSize(filename);
        if (compressed != null) {
          Log.d(TAG, "getBitmapBytesWithResize: compressed=" + compressed.length);
          return compressed;
        }
      }
      return raw;
    } else {
      // 压缩开启：缩放到<=1200x1200后重编码保存
      Bitmap theBitmap = loadResizedBitmapFromFile(filename, 1200, 1200, true);

      // save bitmap to temp file
      String newfilename = saveBitmapToFile(theBitmap, filename);

      // copy exif information from old file to new file
      copyExif(filename, newfilename);

      // read data
      File infile = new File(newfilename);
      return getBytesFromFile(infile);
    }
  }

  public static Observable<AjaxResponse> publishPost(String boardEngName, String subject, String content,
      String signature, String replyPostID,
      com.zfdang.zsmth_android.models.CaptchaProof proof) {
    // 2026-12 新版: 发新帖必须传 id=0, 传 null/空串会 404。
    // 回帖传目标主题id; 发新帖时 ComposePostActivity 的 getPostId() 为 null, 这里兜底。
    if (replyPostID == null || replyPostID.isEmpty()) {
      replyPostID = "0";
    }
    // 2026-12-18: 发帖/回帖要求腾讯滑块验证码凭证(ticket/randstr), 否则 ajax_code:1103。
    // (CDP抓包铁证: 网页端 ajax_post.json 带 ticket=terror_...&randstr=...)
    String ticket = "", randstr = "";
    if (proof != null) {
      ticket = proof.ticket == null ? "" : proof.ticket;
      randstr = proof.randstr == null ? "" : proof.randstr;
    }
    SMTHHelper helper = SMTHHelper.getInstance();
    return helper.wService.publishPost(boardEngName, subject, content, signature, replyPostID,
        ticket, randstr)
        .subscribeOn(Schedulers.io())
        .observeOn(Schedulers.io());
  }

  public static Observable<AjaxResponse> editPost(String boardEngName, String postID, String subject, String content) {
    SMTHHelper helper = SMTHHelper.getInstance();
    return helper.wService.editPost(boardEngName, postID, subject, content).subscribeOn(Schedulers.io())
        .observeOn(Schedulers.io());
  }

  public static Observable<AjaxResponse> sendMail(String userid, String title, String content) {
    SMTHHelper helper = SMTHHelper.getInstance();
    return helper.wService.sendMail("NULL", userid, title, content, "0", "on", "").subscribeOn(Schedulers.io())
        .observeOn(Schedulers.io());
  }

  public static Post ParseMailContentFromWWW(String content) {
    Document doc = Jsoup.parse(content);

    Post post = new Post();
    post.parsePostContent(doc, false);
    return post;
  }

  public static List<Post> ParsePostListFromWWW(String content, Topic topic) {
    // final String TAG = "ParsePostListFromWWW";
    List<Post> results = new ArrayList<>();

    Document doc = Jsoup.parse(content);
    GuestReadVerificationException.check(doc);

    // find total posts for this topic, and total pages
    Elements lis = doc.select("li.page-pre");
    if (lis.size() > 0) {
      Element li = lis.first();
      // 贴数:152 分页:
      // Log.d(TAG, li.text());

      Pattern pattern = Pattern.compile("(\\d+)", Pattern.DOTALL);
      Matcher matcher = pattern.matcher(li.text());
      if (matcher.find()) {
        String totalPostString = matcher.group(0);
        topic.setTotalPostNoFromString(totalPostString);
        // Log.d(TAG, totalPostString);
      }
    }

    // find all posts
    Elements tables = doc.select("table.article");
    for (Element table : tables) {
      Post post = new Post();

      // find author for this post
      // <span class="a-u-name"><a href="/nForum/user/query/CZB">CZB</a></span>
      Elements authors = table.select("span.a-u-name");
      if (authors.size() > 0) {
        Element author = authors.get(0);
        String authorName = author.text();
        post.setAuthor(authorName);
      }

      // find post id for this post
      // <samp class="ico-pos-reply"></samp><a
      // href="/nForum/article/WorkLife/post/1113865" class="a-post">回复</a></li>
      Elements links = table.select("li a.a-post");
      if (links.size() > 0) {
        Element link = links.first();
        String postID = StringUtils.getLastStringSegment(link.attr("href"));
        post.setPostID(postID);
      }

      // find post position
      // <span class="a-pos">第1楼</span>
      Elements positions = table.select("span.a-pos");
      if (positions.size() > 0) {
        Element position = positions.first();
        post.setPosition(position.text());
      }

      // find & parse post content
      Elements contents = table.select("td.a-content");
      if (contents.size() == 1) {
        post.parsePostContent(contents.get(0), true);
      }
      results.add(post);
    }

    if (results.size() == 0) {
      // there might be some problems with the response
      // <div class="error">
      // <h5>产生错误的可能原因：</h5>
      // <ul>
      // <li>
      // <samp class="ico-pos-dot"></samp>指定的文章不存在或链接错误</li>
      // </ul>
      // </div>
      Elements divs = doc.select("div.error");
      if (divs.size() > 0) {
        Element div = divs.first();

        topic.setTotalPostNoFromString("1");

        Post post = new Post();
        post.setAuthor("错误信息");
        post.setRawContent(div.toString());
        results.add(post);
      }
    }

    return results;
  }

  public static Topic ParseTopicFromElement(Element ele, String type) {
    if ("top10".equals(type) || "sectionhot".equals(type)) {
      // two <A herf> nodes

      // normal hot topic
      // <li><a href="/nForum/article/OurEstate/1685281"
      // title="lj让我走垫资(114)">lj让我走垫资&nbsp;(114)</a></li>

      // special hot topic -- 近期热帖: 1. board信息，没有reply_count
      // <li>
      // <div><a href="/nForum/board/Picture"><span class="board">[贴图]</span></a><a
      // href="/nForum/article/ShiDa/59833" title=" 南都副总编及编辑被处分开除"><span
      // class="title"> 南都副总编及编辑被处分开除</span></a></div>
      // </li>

      Elements as = ele.select("a[href]");
      if (as.size() == 2) {
        Element a1 = as.get(0);
        Element a2 = as.get(1);

        String boardChsName = a1.text().replace("]", "").replace("[", "");
        String boardEngName = StringUtils.getLastStringSegment(a1.attr("href"));

        String title = a2.attr("title");
        String topicID = StringUtils.getLastStringSegment(a2.attr("href"));

        Topic topic = new Topic();
        String reply_count = StringUtils.getReplyCountInParentheses(title);
        if (reply_count.length() > 0) {
          title = title.substring(0, title.length() - reply_count.length() - 2);
          topic.setTotalPostNoFromString(reply_count);
        }

        topic.setBoardEngName(boardEngName);
        topic.setBoardChsName(boardChsName);
        topic.setTopicID(topicID);
        topic.setTitle(title);

        // Log.d(TAG, topic.toString());
        return topic;
      }
    } else if ("pictures".equals(type)) {
      // three <A herf> nodes

      // <li>
      // <a href="/nForum/article/SchoolEstate/430675"><img
      // src="http://images.newsmth.net/nForum/img/hotpic/SchoolEstate_430675.jpg"
      // title="点击查看原帖" /></a>
      // <br /><a class="board" href="/nForum/board/SchoolEstate">[学区房]</a>
      // <br /><a class="title" href="/nForum/article/SchoolEstate/430675"
      // title="这个小学排名还算靠谱吧， AO爸爸排的。。。">这个小学排名还算靠谱吧， AO爸爸排的。。。</a>
      // </li>
      Elements as = ele.select("a[href]");
      if (as.size() == 3) {
        Element a1 = as.get(1);
        Element a2 = as.get(2);

        String boardChsName = a1.text().replace("]", "").replace("[", "");
        String boardEngName = StringUtils.getLastStringSegment(a1.attr("href"));

        String title = a2.attr("title");
        String topicID = StringUtils.getLastStringSegment(a2.attr("href"));

        Topic topic = new Topic();
        topic.setBoardEngName(boardEngName);
        topic.setBoardChsName(boardChsName);
        topic.setTopicID(topicID);
        topic.setTitle(title);

        // Log.d(TAG, topic.toString());
        return topic;
      }
    }
    return null;
  }

  // parse guidance page, to find all hot topics
  public static List<Topic> ParseHotTopicsFromWWW(String content) {
    List<Topic> results = new ArrayList<>();
    if (content == null || content.length() == 0) {
      return results;
    }

    Topic topic;
    Document doc = Jsoup.parse(content);

    // find top10
    // <div id="top10">
    Elements top10s = doc.select("div#top10");
    if (top10s.size() == 1) {
      // add separator
      topic = new Topic("本日十大热门话题");
      results.add(topic);

      // parse hot hopic
      Element top10 = top10s.first();
      Elements lis = top10.getElementsByTag("li");

      for (Element li : lis) {
        topic = ParseTopicFromElement(li, "top10");
        if (topic != null) {
          // Log.d(TAG, topic.toString());
          results.add(topic);
        }
      }
    }

    // find hotspot
    // <div id="hotspot" class="block">
    // skip this part, it's tedious
    // Elements hotspots = doc.select("div#hotspot div.topics");
    // if(hotspots.size() == 1) {
    // // add separator
    // topic = new Topic("近期热帖");
    // results.add(topic);
    //
    // // parse hot hopic
    // Element hotspot = hotspots.first();
    // Elements lis = hotspot.getElementsByTag("li");
    //
    // for(Element li: lis) {
    // topic = ParseTopicFromElement(li, "hotspot");
    // if(topic != null) {
    //// Log.d(TAG, topic.toString());
    // results.add(topic);
    // }
    // }
    // }

    // find hot picture
    // <div id="pictures" class="block">
    Elements pictures = doc.select("div#pictures");
    for (Element section : pictures) {
      // add separator
      Elements sectionNames = section.getElementsByTag("h3");
      if (sectionNames.size() == 1) {
        Element sectionName = sectionNames.first();
        topic = new Topic(sectionName.text());
        results.add(topic);
      }

      Elements lis = section.select("div li");
      for (Element li : lis) {
        // Log.d(TAG, li.toString());
        topic = ParseTopicFromElement(li, "pictures");
        if (topic != null) {
          // Log.d(TAG, topic.toString());
          results.add(topic);
        }
      }
    }

    // find hot topics from each section
    // <div id="hotspot" class="block">
    Elements sections = doc.select("div.b_section");
    for (Element section : sections) {
      // add separator
      Elements sectionNames = section.getElementsByTag("h3");
      if (sectionNames.size() == 1) {
        Element sectionName = sectionNames.first();
        String name = sectionName.text();
        if (name.equals("系统与祝福")) {
          continue;
        }
        topic = new Topic(name);
        results.add(topic);
      }

      Elements lis = section.select("div.topics li");
      for (Element li : lis) {
        // Log.d(TAG, li.toString());
        topic = ParseTopicFromElement(li, "sectionhot");
        if (topic != null) {
          // Log.d(TAG, topic.toString());
          results.add(topic);
        }
      }
    }

    return results;
  }

  // parse board topics from WWW
  /**
   * 从版面 HTML 里解析总页数：取分页导航里所有 ?p=N 的最大值。
   * 没有分页导航时返回 1。供「按发表时间全局排序」加载全部页用。
   */
  public static int parseBoardTotalPages(String content) {
    if (content == null) return 1;
    Document doc = Jsoup.parse(content);
    Elements links = doc.select("ol.page-main a[href]");
    int max = 1;
    for (Element a : links) {
      String href = a.attr("href");
      java.util.regex.Matcher m = java.util.regex.Pattern.compile("[?&]p=(\\d+)").matcher(href);
      if (m.find()) {
        try {
          int p = Integer.parseInt(m.group(1));
          if (p > max) max = p;
        } catch (NumberFormatException ignored) {
        }
      }
    }
    return max;
  }

  public static List<Topic> ParseBoardTopicsFromWWW(String content) {
    List<Topic> results = new ArrayList<>();
    if (content == null) {
      return results;
    }

    Document doc = Jsoup.parse(content);
    // 未登录时服务端可能返回「您未登录」提示页而非版面列表，及早抛出避免把它当正文显示
    GuestReadVerificationException.check(doc);

    // <li class="page-select"><a title="当前页">2</a></li>
    String currentPage = null;
    Elements lis = doc.select("li.page-select");
    if (lis.size() > 0) {
      Element li = lis.first();
      currentPage = li.text();
      // Log.d(TAG, "ParseBoardTopicsFromWWW: " + currentPage);
    }

    // <tr class="top">
    // <td class="title_8">
    // <a target="_blank" href="/nForum/article/FamilyLife/1757972219"
    // title="在新窗口打开此主题">
    // <samp class="tag ico-pos-article-light"></samp>
    // </a>
    // </td>
    // <td class="title_9"><a href="/nForum/article/FamilyLife/1757972219">2岁女孩找妈妈
    // 其父母终于被找到</a>
    // <samp class="tag-att ico-pos-article-attach"></samp><span
    // class="threads-tab">[<a
    // href="/nForum/article/FamilyLife/1757972219?p=2">2</a>]</span></td>
    // <td class="title_10">2016-05-05</td>
    // <td class="title_12">|&ensp;<a href="/nForum/user/query/Muscle"
    // class="c63f">Muscle</a></td>
    // <td class="title_11 middle"></td>
    // <td class="title_11 middle"></td>
    // <td class="title_11 middle">14</td>
    // <td class="title_10"><a href="/nForum/article/FamilyLife/1757972219?p=2#a14"
    // title="跳转至最后回复">21:38:58&emsp;</a></td>
    // <td class="title_12">|&ensp;<a href="/nForum/user/query/kxxx"
    // class="c09f">kxxx</a></td>
    // </tr>

    // get all trs
    Elements trs = doc.select("table.board-list tbody tr");
    for (Element tr : trs) {
      // Log.d(TAG, "ParseBoardTopicsFromWWW: " + tr.toString());
      Topic topic = new Topic();

      String trClass = tr.attr("class");
      if (TextUtils.equals(trClass, "top")) {
        // is sticky
        topic.isSticky = true;
      }

      Elements tds = tr.getElementsByTag("td");
      for (Element td : tds) {
        String tdClass = td.attr("class");
        // Log.d(TAG, "ParseBoardTopicsFromWWW: td.class = " + tdClass);

        if (TextUtils.equals(tdClass, "title_9")) {
          // <td class="title_9"><a href="/nForum/article/FamilyLife/1757972219">2岁女孩找妈妈
          // 其父母终于被找到</a>
          Elements as = td.getElementsByTag("a");
          if (as.size() > 0) {
            Element a = as.first();
            topic.setTitle(a.text());

            String topicURL = a.attr("href");
            topic.setTopicID(StringUtils.getLastStringSegment(topicURL));
          }
          // <samp class="tag-att ico-pos-article-attach"></samp>
          // find attachment flag
          Elements samps = td.getElementsByTag("samp");
          if (samps.size() > 0) {
            topic.setHasAttach(true);
          }
        } else if (TextUtils.equals(tdClass, "title_10")) {
          // <td class="title_10">2016-05-05</td>
          // <td class="title_10"><a href="/nForum/article/FamilyLife/1757972219?p=2#a14"
          // title="跳转至最后回复">21:38:58&emsp;</a></td>
          String publishDate = topic.getPublishDate();
          if (publishDate == null || publishDate.length() == 0) {
            topic.setPublishDate(td.text());
          } else {
            topic.setReplyDate(td.text());
          }
        } else if (TextUtils.equals(tdClass, "title_12")) {
          // <td class="title_12">|&ensp;<a href="/nForum/user/query/Muscle"
          // class="c63f">Muscle</a></td>
          // <td class="title_12">|&ensp;<a href="/nForum/user/query/kxxx"
          // class="c09f">kxxx</a></td>
          String author = topic.getAuthor();
          String value = td.text().replace("|", "").trim();
          if (author == null || author.length() == 0) {
            topic.setAuthor(value);
          } else {
            topic.setReplier(value);
          }
        } else if (TextUtils.equals(tdClass, "title_11 middle")) {
          // <td class="title_11 middle">评分</td>
          // <td class="title_11 middle">like</td>
          // <td class="title_11 middle">回复: 14</td>
          String score = topic.getScore();
          String likes = topic.getLikes();
          String value = td.text();
          if (score == null) {
            topic.setScore(value);
          } else if (likes == null) {
            topic.setLikes(value);
          } else {
            topic.setReplyCounts(value);
          }
        }
      }

      // 把帖子的发帖/回复日期与时间写入本地缓存。
      // 服务端对「今天」的时间返回 HH:mm:ss（精确），对更早的只返回 yyyy-MM-dd；
      // 缓存把两种都存下来，纯时刻里的精确时间过了今天服务端就不再给。
      if (topic.getTopicID() != null && !topic.getTopicID().isEmpty()) {
        com.zfdang.zsmth_android.helpers.TopicTimeCache.getInstance().save(
            topic.getTopicID(), topic.getPublishDate(), topic.getReplyDate());
      }

      // Log.d("ParseBoardTopics", topic.toString());
      if (topic.getTitle() != null && topic.getTitle().length() > 0) {
        results.add(topic);
      }
    }

    return results;
  }

  // parse topics from nForum search results
  // <tr>
  // <td class="title_8">1.</td>
  // <td class="title_14">
  // <a target="_blank" href="/nForum/article/PocketLife/2217534"
  // title="在新窗口打开此主题">
  // <samp class="tag ico-pos-article-normal"></samp>
  // </a>
  // </td>
  // <td class="title_9"><a
  // href="/nForum/article/PocketLife/2217534">更改了一下zSMTH&#45;Android的颜色搭配</a></td>
  // <td class="title_10">08:47:21&emsp;</td>
  // <td class="title_12">|&ensp;<a href="/nForum/user/query/mozilla"
  // class="c63f">mozilla</a></td>
  // <td class="title_11 middle">9</td>
  // <td class="title_10"><a href="/nForum/article/PocketLife/2217534?p=1#a9"
  // title="跳转至最后回复">11:04:03&emsp;</a></td>
  // <td class="title_12">|&ensp;<a href="/nForum/user/query/mozilla"
  // class="c09f">rasper</a></td>
  // </tr>
  public static List<Topic> ParseSearchResultFromWWW(String content) {
    final String TAG = "ParseSearchResult";

    List<Topic> results = new ArrayList<>();
    if (content == null) {
      return results;
    }
    // Log.d(TAG, content);

    // parse topics using Jsoup
    Document doc = Jsoup.parse(content);

    // get all lis
    Elements divs = doc.select("div.b-content");
    if (divs.size() == 0) {
      Log.d(TAG, "ParseSearchResultFromWWW: " + "Did not find div.b-content");
      return results;
    }
    Element div = divs.first();

    Elements trs = div.getElementsByTag("tr");
    for (Element tr : trs) {
      // Log.d(TAG, "ParseSearchResultFromWWW: " + tr.toString());
      Elements tds = tr.getElementsByTag("td");
      if (tds.size() == 0) {
        continue;
      }

      Topic topic = new Topic();
      String title = "";
      String author = "";
      String replier = "";
      String publishDate = "";
      String replyDate = "";
      String topicID = "";

      for (Element td : tds) {
        if (TextUtils.equals(td.attr("class"), "title_9")) {
          title = td.text();
          Elements As = td.getElementsByTag("A");
          if (As.size() > 0) {
            Element A = As.first();
            topicID = StringUtils.getLastStringSegment(A.attr("href"));
          }
        } else if (TextUtils.equals(td.attr("class"), "title_10")) {
          if (publishDate.length() == 0) {
            publishDate = td.text();
          } else {
            replyDate = td.text();
          }
        } else if (TextUtils.equals(td.attr("class"), "title_12")) {
          String person = td.text().replace("|", "").trim();
          if (author.length() == 0) {
            author = person;
          } else {
            replier = person;
          }
        }
      }
      topic.setAuthor(author);
      topic.setTopicID(topicID);
      topic.setTitle(title);
      topic.setReplier(replier);
      topic.setPublishDate(publishDate);
      topic.setReplyDate(replyDate);

      // Log.d(TAG, "ParseSearchResultFromWWW: " + topic.toString());
      if (topic.getTitle() != null && topic.getTitle().length() > 0) {
        results.add(topic);
      }
    }

    return results;
  }

  public static List<Board> ParseFavoriteBoardsFromWWW(String content) {
    List<Board> boards = new ArrayList<>();

    // o.f(1,'次常用版面 ',5,'');
    // o.o(false,1,134,84878,'[生活]','AutoWorld','汽车世界','solorist freshcool hairstal
    // alba',13450,133,2);
    // o.o(false,1,1250,435,'[学科]','ChildEducation','儿童教育','cococi',391,1249,0);
    // o.o(true,1,678,59144,'[供求]','SecondHand','二手货交易','[目录]',981,677,0);
    // o.o(false,1,1108,87992,'[游戏]','TVGame','视频游戏','ibriano',68756,1107,0);

    final String error_msg = "您还没有登录，或者长时间没有动作，请您重新登录";
    if (content.contains(error_msg)) {
      Board board = new Board();
      board.initAsInvalid(error_msg + "！\n" + "登录后，请点击右上角'刷新'收藏夹内容。");
      boards.add(board);

      return boards;
    }

    // 先提取用户创建的目录
    // o.f(1,'次常用版面 ',5,'');
    Pattern pattern = Pattern.compile("o\\.f\\((\\d+),'([^']+)',\\d+,''\\);");
    Matcher matcher = pattern.matcher(content);
    while (matcher.find()) {
      Board board = new Board();
      board.initAsFolder(matcher.group(1), matcher.group(2));

      // Log.d(TAG, board.toString());
      boards.add(board);
    }

    // 再提取收藏的版面, 或者系统的二级目录
    // o.o(false,1,998,22156,'[站务]','Ask','新用户疑难解答','haning BJH',733,997,0);
    // o.o(true,1,678,59144,'[供求]','SecondHand','二手货交易','[目录]',981,677,0);
    pattern = Pattern
        .compile("o\\.o\\((\\w+),\\d+,(\\d+),\\d+,'\\[([^']+)\\]','([^']+)','([^']+)','([^']*)',\\d+,\\d+,\\d+\\)");
    matcher = pattern.matcher(content);
    while (matcher.find()) {
      String boardType = matcher.group(1);
      // String boardID = matcher.group(2);
      String category = matcher.group(3);
      String engName = matcher.group(4);
      String chsName = matcher.group(5);
      String moderator = matcher.group(6);

      Board board = new Board();
      if (TextUtils.equals(boardType, "true") || TextUtils.equals(moderator, "[目录]")) {
        // o.o(true,1,1368,0,'[数码]','SmartLife','智能生活','[目录]',0,1367,0);
        board.initAsSection(engName, chsName);
      } else {
        board.initAsBoard(engName, chsName, category, moderator);
      }

      // Log.d(TAG, board.toString());
      boards.add(board);
    }

    // Log.d(TAG, boards.toString());
    return boards;
  }

  // sample input: mailbox_response.html, refer_at_posts.html
  /**
   * 统计收件箱 HTML 里未读邮件数（tr.no-read）。轻量无副作用，供「我的」页角标用。
   * 若返回错误页(div.error)返回 -1 表示请求失败。
   */
  public static int countUnreadMails(String content) {
    if (content == null) return -1;
    org.jsoup.nodes.Document doc = org.jsoup.Jsoup.parse(content);
    if (doc.select("div.error").size() > 0) return -1;
    return doc.select("table.m-table tr.no-read").size();
  }

  public static List<Mail> ParseMailsFromWWW(String content) {
    List<Mail> mails = new ArrayList<>();

    Document doc = Jsoup.parse(content);

    // <div class="error"><h5>产生错误的可能原因：</h5><ul><li><samp
    // class="ico-pos-dot"></samp>请勿频繁登录</li></ul></div>
    Elements errors = doc.select("div.error");
    if (errors.size() > 0) {
      Element error = errors.first();
      Mail mail = new Mail(error.text());
      mails.add(mail);
      return mails;
    }

    // <li class="page-pre">邮件总数:<i>177</i>&emsp;分页:</li>
    // <li class="page-pre">文章总数:<i>17</i>&emsp;分页:</li>
    Elements is = doc.select("div.page li.page-pre i");
    if (is.size() > 0) {
      Element i = is.first();
      String totalMails = i.text();
      // Log.d(TAG, "ParseMailsFromWWW: " + totalMails);
      MailListContent.setTotalMails(Integer.parseInt(totalMails));
    }

    // <li class="page-select"><a title="当前页">1</a></li>
    Elements lis = doc.select("div.page li.page-select");
    // Log.d(TAG, "ParseMailsFromWWW: " + lis.toString());
    if (lis.size() > 0) {
      // find
      Element li = lis.first();
      String page = li.text();
      Mail mail = new Mail(String.format("第 %s 页", page));
      mails.add(mail);
    }

    Elements trs = doc.select("table.m-table tr");
    // <tr class="no-read">
    // <td class="title_1">
    // <input type="checkbox" name="m_175" class="mail-item" />
    // </td>
    // <td class="title_2"><a href="/nForum/user/query/mozilla">mozilla</a></td>
    // <td class="title_3"><a href="/nForum/mail/inbox/175.json"
    // class="mail-detail">Re: 求助，dish的机顶盒到货了，锅怎么办？？？&#40;转寄&#41;</a></td>
    // <td class="title_4">2016-04-27 16:38:54</td>
    // </tr>
    for (Element tr : trs) {
      Mail mail = new Mail();

      if (TextUtils.equals(tr.attr("class"), "no-read")) {
        mail.isNew = true;
      }

      Elements tds = tr.getElementsByTag("td");
      for (Element td : tds) {
        if (TextUtils.equals(td.attr("class"), "title_2")) {
          // <td class="title_2"><a href="/nForum/user/query/Wunderman">Wunderman</a></td>
          // <td class="title_2"><a href="/nForum/board/PocketLife">PocketLife</a></td>
          if (mail.author == null || mail.author.length() == 0) {
            mail.author = td.text();
          } else {
            mail.fromBoard = td.text();
          }
        } else if (TextUtils.equals(td.attr("class"), "title_3")) {
          // <td class="title_3"><a
          // href="/nForum/article/PocketLife/ajax_single/2228708.json" class="m-single"
          // _index="16">Re: zSMTH 1.0.0版发布</a></td>
          mail.title = td.text();
          Elements as = td.getElementsByTag("a");
          if (as.size() > 0) {
            Element a = as.first();
            mail.url = a.attr("href");
            mail.referIndex = a.attr("_index");
          }
        } else if (TextUtils.equals(td.attr("class"), "title_4")) {
          // <td class="title_4">2016-05-06 04:13:55</td>
          mail.date = td.text();
        }
      }

      if (mail.author != null && mail.author.length() > 0 && !TextUtils.equals(mail.author, "作者")) {
        // only valid mail will be added
        // referred post have table head, so we make sure author != "作者"
        mails.add(mail);
      }
    }

    if (mails.size() == 0) {
      Mail mail = new Mail(".无信件.");
      mails.add(mail);
    }

    return mails;
  }

  // sample response: assets/deletion_response.html
  public static String parseDeleteResponse(String response) {
    String result = "";
    Document doc = Jsoup.parse(response);
    Elements bodies = doc.getElementsByTag("body");

    if (bodies.size() > 0) {
      Element body = bodies.first();

      Elements divs = body.select("div.nav");
      for (Element div : divs) {
        div.remove();
      }

      Elements as = body.getElementsByTag("a");
      for (Element a : as) {
        a.remove();
      }

      result = body.text();
    }

    result = result.replaceAll("用户名：", "");
    result = result.replaceAll("密　码：", "");
    return result;
  }

  // sample response: assets/deletion_response.html
  public static String parseRepostResponse(String response) {
    if (response == null) {
      return "错误的返回结果";
    }

    if (response.contains("操作成功: 转贴成功！")) {
      return "操作成功: 转贴成功！";
    }

    Document doc = Jsoup.parse(response);
    Elements errors = doc.select("table.error");
    if (errors.size() > 0) {
      Element error = errors.first();
      return error.text();
    }

    return "未识别的返回";
  }

  /*
   * All Boards related methods
   * Starts here
   */
  public static String getCacheFile(int type, String folder) {
    if (type == BOARD_TYPE_ALL) {
      return ALL_BOARD_CACHE_FILE;
    } else if (type == BOARD_TYPE_FAVORITE) {
      if (folder == null || folder.length() == 0) {
        folder = "ROOT";
      }
      return String.format("%s-%s", FAVORITE_BOARD_CACHE_PREFIX, folder);
    }
    return null;
  }

  public static List<Board> LoadBoardListFromCache(int type, String folder) {
    String filename = getCacheFile(type, folder);
    List<Board> boards = new ArrayList<>();
    try {
      Kryo kryo = new Kryo();
      Input input = new Input(SMTHApplication.getAppContext().openFileInput(filename));
      boards = kryo.readObject(input, ArrayList.class);
      input.close();
      Log.d("LoadBoardListFromCache", String.format("%d boards loaded from cache file %s", boards.size(), filename));
    } catch (Exception e) {
      Log.d("LoadBoardListFromCache", e.toString());
      Log.d("LoadBoardListFromCache", "failed to load boards from cache file " + filename);
    }
    return boards;
  }

  public static void SaveBoardListToCache(List<Board> boards, int type, String folder) {
    String filename = getCacheFile(type, folder);
    try {
      Kryo kryo = new Kryo();
      Output output = new Output(SMTHApplication.getAppContext().openFileOutput(filename, Context.MODE_PRIVATE));
      kryo.writeObject(output, boards);
      output.close();
      Log.d("SaveBoardListToCache", String.format("%d boards saved to cache file %s", boards.size(), filename));
    } catch (Exception e) {
      Log.d("SaveBoardListToCache", e.toString());
      Log.d("SaveBoardListToCache", "failed to save boards to cache file " + filename);
    }
  }

  public static void ClearBoardListCache(int type, String folder) {
    String filename = getCacheFile(type, folder);
    try {
      if (SMTHApplication.getAppContext().deleteFile(filename)) {
        Log.d("ClearBoardListCache", String.format("delete cache file %s successfully", filename));
      }
    } catch (Exception e) {
      Log.d("ClearBoardListCache", e.toString());
      Log.d("ClearBoardListCache", "Failed to delete cache file " + filename);
    }
  }

  /**
   * 新版收藏夹(2026-12 水木改版): 老 bbsfav.php 已废弃, 改用 /nForum/fav/0.json。
   * 返回扁平 JSON 数组, 每项 name=英文版名, description=中文名, class=分类, manager=版主, type=board。
   * 该方法同步执行(供信息流设置后台线程调用), 失败返回空列表。
   */
  public static List<Board> LoadFavoriteBoardsNew() {
    List<Board> results = new ArrayList<>();
    try {
      String json = SMTHHelper.getInstance().wService.getFavoriteBoardsNew()
          .blockingFirst().string();
      com.google.gson.JsonArray arr = new com.google.gson.JsonParser().parse(json).getAsJsonArray();
      for (int i = 0; i < arr.size(); i++) {
        com.google.gson.JsonObject obj = arr.get(i).getAsJsonObject();
        String type = obj.has("type") ? obj.get("type").getAsString() : "";
        if (!"board".equals(type)) {
          continue;
        }
        String eng = obj.has("name") ? obj.get("name").getAsString() : null;
        if (TextUtils.isEmpty(eng)) {
          continue;
        }
        String chs = obj.has("description") ? obj.get("description").getAsString() : "";
        String category = obj.has("class") ? obj.get("class").getAsString() : "";
        String moderator = obj.has("manager") ? obj.get("manager").getAsString() : "";
        Board board = new Board();
        board.initAsBoard(eng, chs, category, moderator);
        results.add(board);
      }
      SaveBoardListToCache(results, BOARD_TYPE_FAVORITE, "");
      Log.d(TAG, "LoadFavoriteBoardsNew: " + results.size() + " boards");
    } catch (Exception e) {
      // 游客访问 /nForum/fav/0.json 返回 403 + ajax_code 0002；
      // 必须抛给调用方走统一登录恢复，不能被当成"空收藏夹"吞掉。
      if (isGuestLoadError(e)) {
        throw new GuestReadVerificationException();
      }
      Log.e(TAG, "LoadFavoriteBoardsNew failed: " + e);
    }
    return results;
  }

  private static boolean isGuestLoadError(Exception e) {
    if (e instanceof GuestReadVerificationException) return true;
    if (e instanceof retrofit2.HttpException) {
      retrofit2.HttpException he = (retrofit2.HttpException) e;
      if (he.code() == 403 && he.response() != null && he.response().errorBody() != null) {
        try {
          String body = he.response().errorBody().string();
          if (body.contains("0002") || body.contains("未登录")) return true;
        } catch (Exception ignored) {}
      }
    }
    String msg = e.getMessage();
    return msg != null && (msg.contains("未登录") || msg.contains("登录后继续"));
  }

  public static List<Board> LoadFavoriteBoardsInFolder(final String path) {
    Iterable<Board> its = SMTHHelper.getInstance().wService.getFavoriteBoardsInFolder(path)
        .flatMap(new Function<ResponseBody, Observable<Board>>() {
          @Override
          public Observable<Board> apply(@NonNull ResponseBody responseBody) throws Exception {
            try {
              String response = SMTHHelper.DecodeResponseFromWWW(responseBody.bytes());
              // Log.d(TAG, response);
              List<Board> boards = SMTHHelper.ParseFavoriteBoardsFromWWW(response);
              return Observable.fromIterable(boards);
            } catch (Exception e) {
              Log.e(TAG, "Failed to load favorite {" + path + "}");
              Log.e(TAG, Log.getStackTraceString(e));
              return null;
            }
          }
        }).blockingIterable();

    List<Board> results = MakeList.makeList(its);

    SaveBoardListToCache(results, BOARD_TYPE_FAVORITE, path);

    return results;
  }

  public static List<Board> LoadFavoriteBoardsInSection(final String path) {
    Iterable<Board> its = SMTHHelper.getInstance().wService.getFavoriteBoardsInSection(path)
        .flatMap(new Function<ResponseBody, Observable<Board>>() {
          @Override
          public Observable<Board> apply(@NonNull ResponseBody responseBody) throws Exception {
            try {
              String response = SMTHHelper.DecodeResponseFromWWW(responseBody.bytes());
              // Log.d(TAG, response);
              List<Board> boards = SMTHHelper.ParseFavoriteBoardsFromWWW(response);
              return Observable.fromIterable(boards);
            } catch (Exception e) {
              Log.e(TAG, "Failed to load favorite {" + path + "}");
              Log.e(TAG, Log.getStackTraceString(e));
              return null;
            }
          }
        }).blockingIterable();

    List<Board> results = MakeList.makeList(its);

    SaveBoardListToCache(results, BOARD_TYPE_FAVORITE, path);

    return results;
  }

  // load all boards from WWW, recursively
  // http://stackoverflow.com/questions/31246088/how-to-do-recursive-observable-call-in-rxjava
  public static List<Board> LoadAllBoardsFromWWW() {
    final String[] SectionNames = { "社区管理", "国内院校", "休闲娱乐", "五湖四海", "游戏运动", "社会信息", "知性感性", "文化人文", "学术科学", "电脑技术",
        "终止版面" };
    final String[] SectionURLs = { "0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "A" };
    final List<BoardSection> sections = new ArrayList<>();
    for (int index = 0; index < SectionNames.length; index++) {
      BoardSection section = new BoardSection();
      section.sectionURL = SectionURLs[index];
      section.sectionName = SectionNames[index];
      sections.add(section);
    }

    Iterable<Board> its = Observable.fromIterable(sections).flatMap(new Function<BoardSection, Observable<Board>>() {
      @Override
      public Observable<Board> apply(@NonNull BoardSection boardSection) throws Exception {
        return SMTHHelper.loadBoardsInSectionFromWWW(boardSection);
      }
    }).flatMap(new Function<Board, Observable<Board>>() {
      @Override
      public Observable<Board> apply(@NonNull Board board) throws Exception {
        return SMTHHelper.loadChildBoardsRecursivelyFromWWW(board);
      }
    }).filter(new Predicate<Board>() {
      @Override
      public boolean test(@NonNull Board board) throws Exception {
        return board.isBoard();
      }
    }).blockingIterable();

    List<Board> boards = MakeList.makeList(its);

    // sort the board list by chinese name
    Collections.sort(boards, new BoardListContent.ChineseComparator());
    Log.d("LoadAllBoardsFromWWW", String.format("%d boards loaded from network", boards.size()));

    // save boards to disk
    SaveBoardListToCache(boards, BOARD_TYPE_ALL, null);

    return boards;
  }

  public static Observable<Board> loadChildBoardsRecursivelyFromWWW(Board board) {
    if (board.isSection()) {
      BoardSection section = new BoardSection();
      section.sectionURL = board.getSectionID();
      section.sectionName = board.getSectionName();
      section.parentName = board.sectionPath;

      // Log.d(TAG, section.toString());

      // load recruisively
      return SMTHHelper.loadBoardsInSectionFromWWW(section)
          .subscribeOn(Schedulers.io())
          .observeOn(Schedulers.io())
          .flatMap(new Function<Board, Observable<Board>>() {
            @Override
            public Observable<Board> apply(@NonNull Board board) throws Exception {
              return loadChildBoardsRecursivelyFromWWW(board);
            }
          });
    } else {
      return Observable.just(board);
    }
  }

  public static Observable<Board> loadBoardsInSectionFromWWW(final BoardSection section) {
    String sectionURL = section.sectionURL;
    return SMTHHelper.getInstance().wService.getBoardsBySection(sectionURL)
        .flatMap(new Function<ResponseBody, Observable<Board>>() {
          @Override
          public Observable<Board> apply(@NonNull ResponseBody responseBody) throws Exception {
            try {
              String response = responseBody.string();
              List<Board> boards = SMTHHelper.ParseBoardsInSectionFromWWW(response, section);
              return Observable.fromIterable(boards);
            } catch (Exception e) {
              Log.e(TAG, Log.getStackTraceString(e));
              return null;
            }
          }
        });
  }

  public static List<Board> ParseBoardsInSectionFromWWW(String content, BoardSection section) {
    List<Board> boards = new ArrayList<>();

    // <tr><td class="title_1"><a href="/nForum/section/Association">协会社团</a><br
    // />Association</td><td class="title_2">[二级目录]<br /></td><td
    // class="title_3">&nbsp;</td><td class="title_4 middle c63f">&nbsp;</td><td
    // class="title_5 middle c09f">&nbsp;</td><td class="title_6 middle
    // c63f">&nbsp;</td><td class="title_7 middle c09f">&nbsp;</td></tr>
    // <tr><td class="title_1"><a href="/nForum/board/BIT">北京理工大学</a><br
    // />BIT</td><td class="title_2"><a
    // href="/nForum/user/query/mahenry">mahenry</a><br /></td><td
    // class="title_3"><a
    // href="/nForum/article/BIT/250116">今年几万斤苹果都滞销了，果农欲哭无泪！</a><br
    // />发贴人:&ensp;jingling6787 日期:&ensp;2016-03-22 09:19:09</td><td class="title_4
    // middle c63f">11</td><td class="title_5 middle c09f">2</td><td class="title_6
    // middle c63f">5529</td><td class="title_7 middle c09f">11854</td></tr>
    // <tr><td class="title_1"><a href="/nForum/board/Orienteering">定向越野</a><br
    // />Orienteering</td><td class="title_2"><a
    // href="/nForum/user/query/onceloved">onceloved</a><br /></td><td
    // class="title_3"><a href="/nForum/article/Orienteering/59193">圆明园定向</a><br
    // />发贴人:&ensp;jiang2000 日期:&ensp;2016-03-19 14:19:10</td><td class="title_4
    // middle c63f">0</td><td class="title_5 middle c09f">0</td><td class="title_6
    // middle c63f">4725</td><td class="title_7 middle c09f">18864</td></tr>

    Document doc = Jsoup.parse(content);
    // get all tr
    Elements trs = doc.select("table.board-list tr");
    for (Element tr : trs) {
      // Log.d("Node", tr.toString());

      Elements t1links = tr.select("td.title_1 a[href]");
      if (t1links.size() == 1) {
        Element link1 = t1links.first();
        String temp = link1.attr("href");

        String chsBoardName;
        String engBoardName;
        String moderator = "";
        String folderChsName;
        String folderEngName;

        Pattern boardPattern = Pattern.compile("/nForum/board/(\\w+)");
        Matcher boardMatcher = boardPattern.matcher(temp);
        if (boardMatcher.find()) {
          engBoardName = boardMatcher.group(1);
          chsBoardName = link1.text();
          // it's a normal board
          Elements t2links = tr.select("td.title_2 a[href]");
          if (t2links.size() == 1) {
            // if we can find link to moderator, set moderator
            // it's also possible that moderator is empty, so no link can be found
            Element link2 = t2links.first();
            moderator = link2.text();
          }

          Board board = new Board();
          board.initAsBoard(engBoardName, chsBoardName, section.getSectionPath(), moderator);

          boards.add(board);

          // Log.d(TAG, board.toString());
        }

        Pattern sectionPattern = Pattern.compile("/nForum/section/(\\w+)");
        Matcher sectionMatcher = sectionPattern.matcher(temp);
        if (sectionMatcher.find()) {
          // it's a section
          folderEngName = sectionMatcher.group(1);
          folderChsName = link1.text();

          Board board = new Board();
          board.initAsSection(folderEngName, folderChsName);
          board.sectionPath = section.getSectionPath();
          boards.add(board);

          // Log.d(TAG, board.toString());
        }
      }
    }

    return boards;
  }
  /*
   * All Boards related methods
   * Ends here
   */

  // smth images might be relative URLs
  // <a target="_blank"
  // href="//static.mysmth.net/nForum/att/FamilyLife/1763462541/17096">
  // <img border="0" title="单击此查看原图"
  // src="//static.mysmth.net/nForum/att/FamilyLife/1764693655/787/large"
  // class="resizeable">
  // <img border="0" title="单击此查看原图" src="/nForum/att/Stock/8466915/7182/large"
  // class="resizeable">

  public static String preprocessSMTHImageURL(String original) {
    String url = original;
    if (null != original) {
      if (original.startsWith("//")) {
        // images in post or avatar
        url = "https:" + original;
      } else if (original.startsWith("/nForum")) {
        url = SMTH_IMAGE_PREFIX_CDN + original;
      }

      // 附件图片（/nForum/att/）必须走主站：登录 Cookie 属于 .newsmth.net，
      // static.mysmth.net 是另一个域，带不上会话，只会返回「未登录」的 HTML，
      // 于是正文里的图片全部变成破损图标。
      if (url.contains("/nForum/att/")) {
        return url.replace(SMTH_IMAGE_PREFIX_CDN, SMTH_IMAGE_PREFIX_DIRECT)
            .replace("https://www.mysmth.net", SMTH_IMAGE_PREFIX_DIRECT);
      }

      if (Settings.getInstance().isImageSourceCDN()) {
        url = url.replace(SMTH_IMAGE_PREFIX_DIRECT, SMTH_IMAGE_PREFIX_CDN);
      } else {
        url = url.replace(SMTH_IMAGE_PREFIX_CDN, SMTH_IMAGE_PREFIX_DIRECT);
      }
      // 记录附件图片的URL转换（原始→最终），便于排查"www能看app不能看"
      if (original != null && original.contains("/nForum/att/")) {
        com.zfdang.zsmth_android.helpers.DiagLogger.log("ImageURL", "ATT",
            com.zfdang.zsmth_android.helpers.DiagLogger.PASS,
            "original=" + original + " | final=" + url);
      }
    }

    return url;
  }

}
