package com.zfdang.zsmth_android.fresco;

import android.content.Context;
import android.net.Uri;
import android.util.AttributeSet;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import com.davemorrissey.labs.subscaleview.ImageSource;
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView;
import com.facebook.common.executors.UiThreadImmediateExecutorService;
import com.facebook.datasource.BaseDataSubscriber;
import com.facebook.datasource.DataSource;
import com.facebook.drawee.backends.pipeline.Fresco;
import com.facebook.imagepipeline.request.ImageRequest;
import com.facebook.imagepipeline.request.ImageRequestBuilder;
import com.github.chrisbanes.photoview.OnPhotoTapListener;
import com.zfdang.zsmth_android.R;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * 大图查看器单页容器：静态图走 SubsamplingScaleImageView(视口瓦片按需解码)，
 * 动图(GIF / 动图 WebP)或加载失败回退到 MyPhotoView(Fresco + PhotoView)。
 *
 * 先经 Fresco prefetchToEncodedCache 下载到磁盘缓存（复用 OkHttp Cookie/UA），
 * 全程不做全分辨率解码；拿到原文件后读文件头区分动图。
 */
public class ImageViewerPageView extends FrameLayout {

  private SubsamplingScaleImageView mSubsamplingView;
  private MyPhotoView mGifView;
  private ProgressBar mProgress;
  private boolean mUseGifView;
  private OnPhotoTapListener mTapListener;
  private String mUrl;

  public ImageViewerPageView(Context context) {
    this(context, null);
  }

  public ImageViewerPageView(Context context, AttributeSet attrs) {
    this(context, attrs, 0);
  }

  public ImageViewerPageView(Context context, AttributeSet attrs, int defStyle) {
    super(context, attrs, defStyle);
  }

  @Override protected void onFinishInflate() {
    super.onFinishInflate();
    mSubsamplingView = findViewById(R.id.page_subsampling_view);
    mGifView = findViewById(R.id.page_gif_view);
    mProgress = findViewById(R.id.page_progress);

    mSubsamplingView.setMaxScale(12.0f);
    mSubsamplingView.setOrientation(SubsamplingScaleImageView.ORIENTATION_USE_EXIF);
    mSubsamplingView.setMinimumTileDpi(160);
    mSubsamplingView.setOnClickListener(v -> dispatchTap());
    mSubsamplingView.setOnImageEventListener(new SubsamplingScaleImageView.OnImageEventListener() {
      @Override public void onReady() {}
      @Override public void onImageLoaded() { hideProgress(); }
      @Override public void onPreviewLoadError(Exception e) {}
      @Override public void onImageLoadError(Exception e) {
        // 某些静态图 RegionDecoder 不支持(如部分 WebP/超大尺寸) → 回退 Fresco+PhotoView
        fallbackToGifView();
      }
      @Override public void onTileLoadError(Exception e) {}
      @Override public void onPreviewReleased() {}
    });

    mGifView.setOnPhotoTapListener((view, x, y) -> dispatchTap());
    mGifView.setOnOutsidePhotoTapListener(view -> dispatchTap());
    mGifView.setVisibility(GONE);
    mSubsamplingView.setVisibility(VISIBLE);
    if (mProgress != null) mProgress.setVisibility(VISIBLE);
  }

  private void dispatchTap() {
    if (mTapListener != null) {
      mTapListener.onPhotoTap(mGifView, 0f, 0f);
    }
  }

  /** URL 或文件头判断是否动图；动图交给 Fresco(animated-gif / animated-webp) 渲染。 */
  private static boolean isAnimated(File file, String url) {
    String path = url == null ? "" : Uri.parse(url).getPath();
    if (path != null) {
      String lower = path.toLowerCase(Locale.US);
      if (lower.endsWith(".gif") || lower.endsWith(".webp")) return true;
    }
    byte[] head = new byte[256];
    try (FileInputStream fis = new FileInputStream(file)) {
      int n = fis.read(head);
      if (n >= 6) {
        String sig = new String(head, 0, 6, StandardCharsets.US_ASCII);
        if ("GIF87a".equals(sig) || "GIF89a".equals(sig)) return true;
      }
      if (n >= 12 && "RIFF".equals(new String(head, 0, 4, StandardCharsets.US_ASCII))
          && "WEBP".equals(new String(head, 8, 4, StandardCharsets.US_ASCII))) {
        String chunk = new String(head, 0, n, StandardCharsets.ISO_8859_1);
        if (chunk.contains("ANIM") || chunk.contains("ANMF")) return true;
      }
    } catch (IOException ignored) {
    }
    return false;
  }

  public void setImageUri(String url, OnPhotoTapListener tapListener) {
    mUrl = url;
    mTapListener = tapListener;
    mUseGifView = false;
    mGifView.setVisibility(GONE);
    mSubsamplingView.setVisibility(VISIBLE);
    mSubsamplingView.recycle();
    if (mProgress != null) mProgress.setVisibility(VISIBLE);

    ImageRequest request = ImageRequestBuilder.newBuilderWithSource(Uri.parse(url)).build();
    DataSource<Void> dataSource = Fresco.getImagePipeline().prefetchToEncodedCache(request, this);
    dataSource.subscribe(new BaseDataSubscriber<Void>() {
      @Override protected void onNewResultImpl(DataSource<Void> ds) {
        if (!ds.isFinished()) return;
        File file = FrescoUtils.getCachedImageOnDisk(Uri.parse(mUrl));
        if (file == null || !file.exists()) {
          fallbackToGifView();
          return;
        }
        if (isAnimated(file, mUrl)) {
          fallbackToGifView();
          return;
        }
        try {
          mSubsamplingView.setImage(ImageSource.uri(Uri.fromFile(file)));
        } catch (Exception e) {
          fallbackToGifView();
        }
      }

      @Override protected void onFailureImpl(DataSource<Void> ds) {
        fallbackToGifView();
      }
    }, UiThreadImmediateExecutorService.getInstance());
  }

  private void fallbackToGifView() {
    hideProgress();
    mUseGifView = true;
    mSubsamplingView.setVisibility(GONE);
    mGifView.setVisibility(VISIBLE);
    if (mUrl != null) {
      mGifView.setImageUri(mUrl);
    }
  }

  private void hideProgress() {
    if (mProgress != null) mProgress.setVisibility(GONE);
  }

  /** 当前是否正在显示动图（供保存时决定 .gif / .jpg 后缀）。 */
  public boolean isAnimation() {
    return mUseGifView && mGifView.isAnimation();
  }

  /** 静态图放大后才交给本页做平移，缩回原尺寸仍由 ViewPager 左右翻页。 */
  public boolean isImageZoomed() {
    return !mUseGifView && mSubsamplingView.getVisibility() == VISIBLE
        && mSubsamplingView.getScale() > 1.01f;
  }

  public void recycle() {
    mSubsamplingView.recycle();
  }
}
