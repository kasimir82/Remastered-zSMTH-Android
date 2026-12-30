package com.zfdang.zsmth_android.newsmth;

import android.net.http.HttpEngine;
import android.os.Build;
import android.os.ext.SdkExtensions;
import androidx.annotation.RequiresExtension;
import com.zfdang.SMTHApplication;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.util.List;
import java.util.Map;
import okhttp3.Cookie;
import okhttp3.CookieJar;
import okhttp3.Headers;
import okhttp3.HttpUrl;
import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;
import okio.BufferedSink;
import okio.BufferedSource;
import okio.ForwardingSource;
import okio.Okio;

/** 水木站点使用 Android 自带的 Chromium 网络栈。证书、域名、协议均由系统验证。 */
final class ForumTransport implements Interceptor {
  private final CookieJar cookies;

  ForumTransport(CookieJar cookies) {
    this.cookies = cookies;
  }

  static boolean accepts(HttpUrl url) {
    return url.isHttps() && url.port() == 443 && ("www.newsmth.net".equals(url.host())
        || "www2.newsmth.net".equals(url.host()) || "newsmth.net".equals(url.host())
        || "m.newsmth.net".equals(url.host()));
  }

  // HttpEngine 已解压响应，不能用压缩前的长度截断正文。未压缩附件保留下载进度。
  static long responseLength(String encoding, String length) {
    if (length == null || (encoding != null && !"identity".equalsIgnoreCase(encoding))) return -1;
    try {
      return Math.max(-1, Long.parseLong(length));
    } catch (NumberFormatException badLength) {
      return -1;
    }
  }

  @Override public Response intercept(Chain chain) throws IOException {
    Request request = chain.request();
    if (!accepts(request.url()) || Build.VERSION.SDK_INT < 31
        || SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) < 7) return chain.proceed(request);
    // 只在建立引擎前决定使用哪个客户端。发送后发生异常时不重放请求。
    try {
      Platform.engine();
    } catch (LinkageError | RuntimeException unavailable) {
      return chain.proceed(request);
    }
    for (int i = 0; i <= 5; i++) {
      if (chain.call().isCanceled()) throw new IOException("Canceled");
      Response response = Platform.execute(request, cookies, chain);
      String location = response.header("Location");
      if (!response.isRedirect() || location == null || !"GET".equals(request.method())) return response;
      HttpUrl target = request.url().resolve(location);
      if (target == null || !accepts(target)) return response;
      response.close();
      request = request.newBuilder().url(target).removeHeader("Cookie").removeHeader("Authorization").build();
    }
    throw new IOException("Too many redirects");
  }

  @RequiresExtension(extension = Build.VERSION_CODES.S, version = 7)
  private static final class Platform {
    private static HttpEngine engine;

    private static synchronized HttpEngine engine() {
      if (engine == null) {
        engine = new HttpEngine.Builder(SMTHApplication.getAppContext()).setEnableQuic(false).build();
      }
      return engine;
    }

    static Response execute(Request request, CookieJar cookies, Chain chain) throws IOException {
      try {
        return exchange(request, cookies, chain);
      } catch (RuntimeException failure) {
        throw new IOException("系统网络组件请求失败", failure);
      }
    }

    private static Response exchange(Request request, CookieJar cookies, Chain chain) throws IOException {
      HttpURLConnection connection = (HttpURLConnection) engine().openConnection(request.url().url());
      boolean handedOff = false;
      try {
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(chain.connectTimeoutMillis());
        connection.setReadTimeout(chain.readTimeoutMillis());
        connection.setRequestMethod(request.method());
        for (String name : request.headers().names()) {
          if (!"Accept-Encoding".equalsIgnoreCase(name) && !"Content-Length".equalsIgnoreCase(name))
            connection.setRequestProperty(name, request.header(name));
        }
        StringBuilder cookieHeader = new StringBuilder();
        for (Cookie cookie : cookies.loadForRequest(request.url())) {
          if (cookie == null) continue;
          if (cookieHeader.length() > 0) cookieHeader.append("; ");
          cookieHeader.append(cookie.name()).append('=').append(cookie.value());
        }
        if (cookieHeader.length() != 0) connection.setRequestProperty("Cookie", cookieHeader.toString());
        RequestBody body = request.body();
        if (body != null) {
          connection.setDoOutput(true);
          if (body.contentType() != null) connection.setRequestProperty("Content-Type", body.contentType().toString());
          long length = body.contentLength();
          if (length >= 0 && length <= Integer.MAX_VALUE) connection.setFixedLengthStreamingMode((int) length);
          try (BufferedSink sink = Okio.buffer(Okio.sink(connection.getOutputStream()))) {
            body.writeTo(sink);
          }
        }
        int code = connection.getResponseCode();
        long contentLength = responseLength(connection.getHeaderField("Content-Encoding"),
            connection.getHeaderField("Content-Length"));
        Headers.Builder headers = new Headers.Builder();
        for (Map.Entry<String, List<String>> entry : connection.getHeaderFields().entrySet()) {
          String name = entry.getKey();
          if (name == null || name.equalsIgnoreCase("Content-Encoding") || name.equalsIgnoreCase("Content-Length")) continue;
          for (String value : entry.getValue()) headers.addUnsafeNonAscii(name, value);
        }
        if (contentLength >= 0) headers.set("Content-Length", Long.toString(contentLength));
        Headers received = headers.build();
        List<Cookie> incoming = Cookie.parseAll(request.url(), received);
        if (!incoming.isEmpty()) cookies.saveFromResponse(request.url(), incoming);
        if (chain.call().isCanceled()) throw new IOException("Canceled");
        InputStream stream = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
        BufferedSource source = stream == null ? new Buffer() : Okio.buffer(new ForwardingSource(Okio.source(stream)) {
          @Override public void close() throws IOException {
            try { super.close(); } finally { connection.disconnect(); }
          }
        });
        String type = received.get("Content-Type");
        String message = connection.getResponseMessage();
        Response result = new Response.Builder().code(code).message(message == null ? "" : message)
            .protocol(Protocol.HTTP_1_1).request(request).headers(received)
            .body(ResponseBody.create(type == null ? null : MediaType.parse(type), contentLength, source)).build();
        handedOff = stream != null;
        return result;
      } finally {
        if (!handedOff) connection.disconnect();
      }
    }
  }
}
