package com.zfdang.zsmth_android;

import android.app.Activity;
import android.content.Context;
import androidx.viewpager.widget.PagerAdapter;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import com.github.chrisbanes.photoview.OnPhotoTapListener;
import com.zfdang.SMTHApplication;
import com.zfdang.zsmth_android.fresco.ImageViewerPageView;
import java.util.List;

/**
 * Created by zfdang on 2016-3-31.
 */
public class FSImagePagerAdapter extends PagerAdapter {

  private List<String> mURLs;
  private Activity mListener;

  // http://stackoverflow.com/questions/6807262/get-focused-view-from-viewpager
  public View mCurrentView;

  public FSImagePagerAdapter(List<String> URLs, Activity listener) {
    mURLs = URLs;
    mListener = listener;
  }

  @Override public int getCount() {
    return mURLs.size();
  }

  @Override public Object instantiateItem(ViewGroup container, int position) {
    final LayoutInflater inflater = (LayoutInflater) SMTHApplication.getAppContext().getSystemService(Context.LAYOUT_INFLATER_SERVICE);
    ImageViewerPageView page = (ImageViewerPageView) inflater.inflate(R.layout.image_viewer_pager, container, false);

    page.setTag(R.id.fsview_image_index, position);
    OnPhotoTapListener tapListener = mListener instanceof OnPhotoTapListener
        ? (OnPhotoTapListener) mListener : null;
    page.setImageUri(mURLs.get(position), tapListener);

    container.addView(page, 0);
    return page;
  }

  @Override public void destroyItem(ViewGroup container, int position, Object object) {
    if (object instanceof ImageViewerPageView) {
      ((ImageViewerPageView) object).recycle();
    }
    container.removeView((View) object);
  }

  @Override public void setPrimaryItem(ViewGroup container, int position, Object object) {
    mCurrentView = (View) object;
    super.setPrimaryItem(container, position, object);
  }

  @Override public boolean isViewFromObject(View view, Object object) {
    return (object == view);
  }

  /** 当前页是否为动图（保存时决定 .gif / .jpg 后缀）。 */
  public boolean isCurrentImageAnimation() {
    return mCurrentView instanceof ImageViewerPageView
        && ((ImageViewerPageView) mCurrentView).isAnimation();
  }

  /** 当前静态图是否处于放大状态（放大后禁止 ViewPager 抢走平移手势）。 */
  public boolean isCurrentImageZoomed() {
    return mCurrentView instanceof ImageViewerPageView
        && ((ImageViewerPageView) mCurrentView).isImageZoomed();
  }
}
