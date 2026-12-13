package com.zfdang.zsmth_android.models;

import com.zfdang.zsmth_android.newsmth.SMTHHelper;

/**
 * Created by zfdang on 2016-3-16.
 */
public class Attachment {
  public static int ATTACHMENT_TYPE_IMAGE = 1;
  public static int ATTACHMENT_TYPE_DOWNLOADABLE = 2;
  private String mOriginalImageSource;
  private String mResizedImageSource;
  private int type = ATTACHMENT_TYPE_IMAGE;
  /** 下载附件的文件名与显示大小，如 4153912704028656302.mp4 / 787.8KB */
  private String fileName;
  private String sizeText;
  /** 已下载到本地的文件路径；null 表示还没下载 */
  private String localPath;

  public Attachment(String originalImgSrc, String resizedImageSrc) {
    this.mOriginalImageSource = SMTHHelper.preprocessSMTHImageURL(originalImgSrc);
    this.mResizedImageSource = SMTHHelper.preprocessSMTHImageURL(resizedImageSrc);
  }

  public String getOriginalImageSource() {
    return mOriginalImageSource;
  }

  public String getResizedImageSource() {
    return mResizedImageSource;
  }

  public int getType() {
    return type;
  }

  public void setType(int type) {
    this.type = type;
  }

  public boolean isDownloadable() {
    return type == ATTACHMENT_TYPE_DOWNLOADABLE;
  }

  public String getFileName() {
    return fileName;
  }

  public void setFileName(String fileName) {
    this.fileName = fileName;
  }

  public String getSizeText() {
    return sizeText;
  }

  public void setSizeText(String sizeText) {
    this.sizeText = sizeText;
  }

  public String getLocalPath() {
    return localPath;
  }

  public void setLocalPath(String localPath) {
    this.localPath = localPath;
  }
}
