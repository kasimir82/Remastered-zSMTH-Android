package com.zfdang.zsmth_android;

import com.zfdang.zsmth_android.newsmth.AjaxResponse;
import io.reactivex.Observable;
import java.io.IOException;

final class PublishSequence {
  private PublishSequence() {}

  static boolean needsReview(AjaxResponse response) {
    String message = response.getAjax_msg();
    return "0405".equals(response.getAjax_code())
        || (message != null && (message.contains("不当内容") || message.contains("需经审核")));
  }

  static Observable<AjaxResponse> submit(Observable<AjaxResponse> uploads, Observable<AjaxResponse> publish) {
    if (publish == null) return Observable.error(new IOException("不能识别发布方式，正文未提交"));
    // HTTP 成功也可能携带上传失败的业务码。必须阻止订阅后面的发布请求。
    return uploads.map(response -> {
      if (response.getAjax_st() != AjaxResponse.AJAX_RESULT_OK) {
        throw new IOException("附件上传失败，正文未提交。" +
            (response.getAjax_msg() == null ? "" : response.getAjax_msg()));
      }
      return response;
    }).concatWith(publish.switchIfEmpty(Observable.error(new IOException("未收到发布确认，请先检查是否已经发出"))));
  }
}
