package com.zfdang.zsmth_android.helpers;

import android.text.TextUtils;

import com.google.gson.Gson;
import com.zfdang.zsmth_android.newsmth.AjaxResponse;

import java.io.IOException;

import retrofit2.HttpException;

/**
 * 把 Retrofit 非 2xx 的 HttpException 还原成服务端的 AjaxResponse。
 *
 * 水木新版有相当一部分业务失败不是用 200 + ajax_st=0 返回，而是直接给 409/403/404，
 * 但 body 里仍然是标准 AjaxResponse JSON（例如重复收藏版面返回 409 + ajax_code 0501）。
 * Retrofit 默认对非 2xx 直接回调 onError(HttpException)，业务提示就被吞掉了，
 * 这里统一把 body 解析出来供 UI 显示友好文案。
 */
public final class AjaxErrorHelper {
  private AjaxErrorHelper() {}

  /** 解析 HttpException 的 errorBody；不是 HTTP 错误或解析失败时返回 null。 */
  public static AjaxResponse parse(Throwable e) {
    if (!(e instanceof HttpException)) return null;
    HttpException he = (HttpException) e;
    try {
      if (he.response() == null || he.response().errorBody() == null) return null;
      String body = he.response().errorBody().string();
      if (TextUtils.isEmpty(body)) return null;
      AjaxResponse response = new Gson().fromJson(body, AjaxResponse.class);
      return response != null && !TextUtils.isEmpty(response.getAjax_msg()) ? response : null;
    } catch (IOException | RuntimeException ignored) {
      return null;
    }
  }

  /** 取服务端 ajax_msg；没有可读的服务端消息时用 fallback。 */
  public static String message(Throwable e, String fallback) {
    AjaxResponse response = parse(e);
    if (response != null && !TextUtils.isEmpty(response.getAjax_msg())) {
      return response.getAjax_msg();
    }
    if (!TextUtils.isEmpty(fallback)) return fallback;
    return e == null ? "" : e.toString();
  }
}
