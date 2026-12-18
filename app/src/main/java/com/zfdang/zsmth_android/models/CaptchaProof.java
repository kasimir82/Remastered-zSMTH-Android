package com.zfdang.zsmth_android.models;

import android.os.Parcel;
import android.os.Parcelable;

/**
 * 发帖/回帖验证码凭证。
 * 水木 2026-12 新版发帖表单 captcha="true", 提交时弹腾讯滑块验证码(TCaptcha, appid=2068091125),
 * 验证成功回调给 {ticket, randstr}, 发帖请求 ajax_post.json 必须带这两个字段,
 * 否则 ajax_code:1103 验证码错误。
 */
public class CaptchaProof implements Parcelable {
    public String ticket;
    public String randstr;

    public CaptchaProof() {}

    protected CaptchaProof(Parcel in) {
        ticket = in.readString();
        randstr = in.readString();
    }

    public static final Creator<CaptchaProof> CREATOR = new Creator<CaptchaProof>() {
        @Override public CaptchaProof createFromParcel(Parcel in) { return new CaptchaProof(in); }
        @Override public CaptchaProof[] newArray(int size) { return new CaptchaProof[size]; }
    };

    @Override public int describeContents() { return 0; }

    @Override public void writeToParcel(Parcel dest, int flags) {
        dest.writeString(ticket);
        dest.writeString(randstr);
    }

    public boolean isValid() {
        return ticket != null && !ticket.isEmpty() && randstr != null && !randstr.isEmpty();
    }

    @Override public String toString() {
        return "ticket=" + ticket + " randstr=" + randstr;
    }
}
