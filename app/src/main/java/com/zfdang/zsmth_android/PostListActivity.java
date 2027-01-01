package com.zfdang.zsmth_android;

import android.Manifest;
import android.app.ProgressDialog;
import android.content.ClipData;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Parcelable;
import android.text.TextUtils;
import android.util.Log;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.View.OnTouchListener;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListAdapter;
import android.widget.TextView;
import android.widget.SeekBar;
import android.widget.Toast;

import androidx.appcompat.app.ActionBar;
import androidx.core.content.FileProvider;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.jude.swipbackhelper.SwipeBackHelper;
import com.scwang.smart.refresh.footer.ClassicsFooter;
import com.scwang.smart.refresh.header.ClassicsHeader;
import com.scwang.smart.refresh.layout.SmartRefreshLayout;
import com.scwang.smart.refresh.layout.api.RefreshLayout;
import com.scwang.smart.refresh.layout.listener.OnLoadMoreListener;
import com.scwang.smart.refresh.layout.listener.OnRefreshListener;
import com.zfdang.SMTHApplication;
import com.zfdang.zsmth_android.helpers.AttachmentDownloadHelper;
import com.zfdang.zsmth_android.helpers.BlockListManager;
import com.zfdang.zsmth_android.helpers.ReadProgressManager;
import com.zfdang.zsmth_android.helpers.ShareImageHelper;
import com.zfdang.zsmth_android.helpers.SilentLoginHelper;
import com.zfdang.zsmth_android.helpers.TextBombDialog;
import com.zfdang.zsmth_android.models.Attachment;
import com.zfdang.zsmth_android.models.Board;
import com.zfdang.zsmth_android.models.ComposePostContext;
import com.zfdang.zsmth_android.models.Post;
import com.zfdang.zsmth_android.models.PostActionAlertDialogItem;
import com.zfdang.zsmth_android.models.PostListContent;
import com.zfdang.zsmth_android.models.Topic;
import com.zfdang.zsmth_android.newsmth.AjaxResponse;
import com.zfdang.zsmth_android.newsmth.SMTHHelper;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import io.reactivex.Observable;
import io.reactivex.Observer;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.annotations.NonNull;
import io.reactivex.disposables.Disposable;
import io.reactivex.functions.Function;
import io.reactivex.schedulers.Schedulers;
import okhttp3.ResponseBody;
import pub.devrel.easypermissions.AfterPermissionGranted;
import pub.devrel.easypermissions.EasyPermissions;

/**
 * An activity representing a single Topic detail screen. This
 * activity is only used narrow width devices. On tablet-size devices,
 * item details are presented side-by-side with a list of items
 * in a {@link BoardTopicActivity}.
 */
public class PostListActivity extends SMTHBaseActivity
    implements View.OnClickListener, OnTouchListener, RecyclerViewGestureListener.OnItemLongClickListener,
    PopupLikeWindow.OnLikeInterface,
    PopupForwardWindow.OnForwardInterface, PopupBanWindow.OnBanIDInterface {
  private static final int LOGIN_REQUEST_CODE = 130;

  // 长按菜单操作标识（代替脆弱的下标）
  private static final int ACT_REPLY_POST = 1;
  private static final int ACT_LIKE = 2;
  private static final int ACT_QUERY_AUTHOR = 3;
  private static final int ACT_FILTER_AUTHOR = 4;
  private static final int ACT_COPY_CONTENT = 5;
  private static final int ACT_FORWARD = 6;
  private static final int ACT_VIEW_IN_BROWSER = 7;
  private static final int ACT_DELETE_POST = 9;
  private static final int ACT_EDIT_POST = 10;
  private static final int ACT_BLOCK_AUTHOR = 11;
  private static final int ACT_TOPIC_DELETE = 12;
  private static final int ACT_BAN_ID = 13;
  private static final int ACT_MARK_M = 14;
  private static final int ACT_TOPIC_READONLY = 15;
  private static final int ACT_OPEN_POST_LINKS = 16;
  /** 当前帖子提取出的链接（供选择菜单点击时取完整 URL） */
  private java.util.List<String> mPostLinks = new java.util.ArrayList<String>();

  private static final String TAG = "PostListActivity";
  public RecyclerView mRecyclerView = null;
  private PostRecyclerViewAdapter mAdapter = null;
  private TextView mTitle = null;

  public int mCurrentPageNo = 1;
  /** 已加载页范围边界：向上prepend改first，向下append改last。
   *  双向加载不能只用mCurrentPageNo判断"还有没有上一页/下一页"，否则边界错位导致乱序/崩溃 */
  private final PostListContent postList = new PostListContent();
  private final ReadingRestore restore = new ReadingRestore();
  private final io.reactivex.disposables.SerialDisposable pageRequest =
      new io.reactivex.disposables.SerialDisposable();
  private boolean pageInFlight;
  private int mFirstLoadedPage = 1;
  private int mLastLoadedPage = 1;
  private String mFilterUser = null;
  /** 结束标记高度校准的防重入标记（滚动停止时校准，避免改高度触发布局循环） */
  private boolean mEndMarkerAdjusting = false;

  /** 自动加载下一页时防止重复触发 */
  private boolean mLoadingMore = false;
  /** 向上加载上一页进行中 */
  private boolean mLoadingPrev = false;
  /** 本次加载是向上prepend(插头部)还是普通追加 */
  private boolean mLoadPrependMode = false;
  /** prepend时记录的原顶部帖子postID，加载完滚回它保持视线 */
  private String mPrevAnchorPostID = null;
  /** 锚点在插入前的屏幕像素偏移：插入后按原偏移还原，避免整屏往下搓 */
  private int mPrevAnchorOffset = 0;
  /** prepend模式收集本页帖子(保持解析顺序)，onComplete时整批插头部 */
  private java.util.List<Post> mPrependBatch = new java.util.ArrayList<Post>();
  /** 跳转页面后：目标页加载完自动补上一页，方便立刻往上浏览 */
  private boolean mPreloadPrevAfterJump = false;

  private Topic mTopic = null;

  // 阅读进度恢复：目标楼层 > 1 时，加载完对应页后滚动过去
  private int mRestoreFloor = 0;
  private boolean mRestoreDone = false;  // 本次进帖是否已处理过恢复，避免翻页重复滚动

  static {
    ClassicsHeader.REFRESH_HEADER_PULLING = "下拉可以刷新";
    ClassicsHeader.REFRESH_HEADER_REFRESHING = "正在刷新...";
    ClassicsHeader.REFRESH_HEADER_LOADING = "正在加载...";
    ClassicsHeader.REFRESH_HEADER_RELEASE = "释放立即刷新";
    ClassicsHeader.REFRESH_HEADER_FINISH = "刷新完成";
    ClassicsHeader.REFRESH_HEADER_FAILED = "刷新失败";
    ClassicsHeader.REFRESH_HEADER_UPDATE = "上次更新 M-d HH:mm";

    ClassicsFooter.REFRESH_FOOTER_PULLING = "上拉可以翻页";
    ClassicsFooter.REFRESH_FOOTER_RELEASE = "释放立即翻页";
    ClassicsFooter.REFRESH_FOOTER_LOADING = "正在加载下一页...";
    ClassicsFooter.REFRESH_FOOTER_REFRESHING = "正在刷新...";
    ClassicsFooter.REFRESH_FOOTER_FINISH = "";
    ClassicsFooter.REFRESH_FOOTER_FAILED = "";
    ClassicsFooter.REFRESH_FOOTER_NOTHING = "";
  }

  private SmartRefreshLayout mRefreshLayout;
  private String mFrom;

  private GestureDetector mGestureDetector;
  private RecyclerViewGestureListener mGestureListener;
  private LinearLayoutManager linearLayoutManager;

  // 长按触发延时：长按帖子菜单与长按图片菜单共用这一个值。
  // 系统 GestureDetector 自带的长按(~500ms)已在 RecyclerViewGestureListener 里屏蔽，
  // 实际计时由下面的计时器控制，因此这个值可以随意调整。
  private static final long LONG_PRESS_TIMEOUT_MS = 800L;
  private final android.os.Handler mLongPressHandler =
      new android.os.Handler(android.os.Looper.getMainLooper());
  private MotionEvent mLongPressDownEvent = null;
  private boolean mLongPressFired = false;
  private float mLongPressDownX = 0f;
  private float mLongPressDownY = 0f;
  private final Runnable mLongPressRunnable = new Runnable() {
    @Override public void run() {
      if (mLongPressFired || mLongPressDownEvent == null) {
        return;
      }
      mLongPressFired = true;
      MotionEvent down = mLongPressDownEvent;
      mLongPressDownEvent = null;
      if (mGestureListener != null) {
        mGestureListener.dispatchLongPress(down);
      }
      down.recycle();
    }
  };

  // used for captureViewInternal
  View capView1;
  View capView2;
  String capPostID;
  private final static int RC_READ_WRITE_STORAGE = 1245;

  @Override
  protected void onPause() {
    super.onPause();
    saveReadingProgress();
  }

  @Override
  protected void onDestroy() {
    pageRequest.dispose();
    dismissAttachmentProgress();
    super.onDestroy();
    SwipeBackHelper.onDestroy(this);
  }

  @Override
  public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
    super.onRequestPermissionsResult(requestCode, permissions, grantResults);

    // Forward results to EasyPermissions
    EasyPermissions.onRequestPermissionsResult(requestCode, permissions, grantResults, this);
  }

  @Override
  protected void onPostCreate(Bundle savedInstanceState) {
    super.onPostCreate(savedInstanceState);
    SwipeBackHelper.onPostCreate(this);
  }

  @Override
  protected void onActivityResult(int requestCode, int resultCode, Intent data) {
    if ((requestCode == LOGIN_REQUEST_CODE
        || requestCode == com.zfdang.zsmth_android.helpers.LoginRecoveryHelper.LOGIN_REQUEST_CODE)
        && resultCode == RESULT_OK) {
      reloadPostList();
    }
    if (requestCode == ComposePostActivity.COMPOSE_ACTIVITY_REQUEST_CODE) {
      // returned from Compose activity, refresh current post
      // TODO: check resultCode
      reloadPostList();
    }
    super.onActivityResult(requestCode, resultCode, data);
  }

  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    SwipeBackHelper.onCreate(this);

    setContentView(R.layout.activity_post_list);
    setupBottomNavigation();
    Toolbar toolbar = (Toolbar) findViewById(R.id.post_list_toolbar);
    setSupportActionBar(toolbar);

    // Show the Up button in the action bar.
    ActionBar actionBar = getSupportActionBar();
    if (actionBar != null) {
      actionBar.setDisplayHomeAsUpEnabled(true);
    }

    mTitle = (TextView) findViewById(R.id.post_list_title);
    assert mTitle != null;

    // define swipe refresh function
    mRefreshLayout = (SmartRefreshLayout) findViewById(R.id.post_list_swipe_refresh_layout);
    mRefreshLayout.setEnableAutoLoadMore(false);
    mRefreshLayout.setEnableScrollContentWhenLoaded(false);
    mRefreshLayout.setEnableOverScrollBounce(false);
    mRefreshLayout.setOnRefreshListener(new OnRefreshListener() {
      @Override
      public void onRefresh(RefreshLayout refreshLayout) {
        // 只有第1页才是真正的下拉刷新；其它页下拉=向上补全上一页楼层
        if (mFirstLoadedPage > 1) {
          if (!loadPrevPagePrepend()) {
            // 已在加载中/无更多上一页：结束刷新动画，不空转
            refreshLayout.finishRefresh(100);
          }
          return;
        }
        // 已回到开头，下拉应重读第一页，不能误用后台预加载的最后一页。
        mCurrentPageNo = 1;
        mRestoreDone = true;
        reloadPostListWithoutAlert();
      }
    });
    mRefreshLayout.setOnLoadMoreListener(new OnLoadMoreListener() {
      @Override
      public void onLoadMore(RefreshLayout refreshLayout) {
        // 上拉加载更多与自动加载一样，采用追加模式
        if (pageInFlight || mLoadingMore || mLoadingPrev) {
          mRefreshLayout.finishLoadMore(100);
          return;
        }
        if (mTopic != null && mLastLoadedPage >= mTopic.getTotalPageNo()) {
          mRefreshLayout.finishLoadMore(100);
          return;
        }
        loadNextPageAppend();
      }
    });

    mRecyclerView = (RecyclerView) findViewById(R.id.post_list);
    assert mRecyclerView != null;
    mRecyclerView.addItemDecoration(
        new DividerItemDecoration(this, LinearLayoutManager.VERTICAL, R.drawable.recyclerview_divider));
    linearLayoutManager = new WrapContentLinearLayoutManager(this);
    mRecyclerView.setLayoutManager(linearLayoutManager);
    // 向上加载上一页是"头部插入"，默认 ItemAnimator 会把屏幕上已有 item 判为位移并播放平移动画，
    // 视觉上整屏帖子往下搓一下。关掉 move/change 动画（保留 add 淡入，向下追加不受影响）。
    androidx.recyclerview.widget.DefaultItemAnimator postAnimator =
        new androidx.recyclerview.widget.DefaultItemAnimator();
    postAnimator.setMoveDuration(0);
    postAnimator.setChangeDuration(0);
    postAnimator.setSupportsChangeAnimations(false);
    mRecyclerView.setItemAnimator(postAnimator);
    mAdapter = new PostRecyclerViewAdapter(postList.POSTS, this);
    mRecyclerView.setAdapter(mAdapter);

    // 滚动到距末尾约 5 帖时，自动追加下一页（末页则不处理）
    mRecyclerView.addOnScrollListener(new RecyclerView.OnScrollListener() {
      @Override public void onScrolled(RecyclerView rv, int dx, int dy) {
        // 点按翻页用 scrollToPositionWithOffset 瞬间跳转，产生的 onScrolled dy=0；
        // 若只认 dy>0 会导致翻到页尾不自动加载下一页。这里只排除真正的向上滚动(dy<0)，
        // 允许 dy==0：向上滚时 last 变小、remaining 变大，不会误触发。
        // 向上滚动到顶部：加载上一页并插到头部（与向下自动追加对称）
        if (dy < 0 && !mLoadingPrev && !mLoadingMore && mTopic != null
            && mFirstLoadedPage > 1 && !postList.POSTS.isEmpty()
            && mRefreshLayout != null && !mRefreshLayout.isRefreshing()) {
          int first = linearLayoutManager.findFirstVisibleItemPosition();
          // 距列表顶部不足5帖时提前预加载上一页(与向下"剩5帖追加"对称)，
          // 避免滚到顶才加载造成卡顿
          if (first <= 5) {
            loadPrevPagePrepend();
          }
        }
        if (dy < 0 || mLoadingMore || mLoadingPrev || mTopic == null || postList.POSTS.isEmpty()) {
          return;
        }
        // 用真实帖子数算剩余，不含末尾的「本贴结束」标记
        int postCount = postList.POSTS.size();
        int last = linearLayoutManager.findLastVisibleItemPosition();
        int remaining = postCount - 1 - last;
        if (remaining <= 5 && mLastLoadedPage < mTopic.getTotalPageNo()) {
          loadNextPageAppend();
        }
      }

      @Override public void onScrollStateChanged(RecyclerView rv, int newState) {
        // 滚动停止后再校准一次结束标记高度：图片加载完成后末楼高度会变，
        // 只在插入时算一次会导致末楼顶不到标题。IDLE 时校准 + 防重入标记，避免布局循环。
        if (newState == RecyclerView.SCROLL_STATE_IDLE && mAdapter != null
            && mAdapter.isShowingEndMarker() && !mEndMarkerAdjusting) {
          mEndMarkerAdjusting = true;
          rv.post(() -> {
            mAdapter.adjustEndMarkerHeightNow();
            mEndMarkerAdjusting = false;
          });
        }
      }
    });

    // 手势监听挂在 RecyclerView 本身，覆盖 item 之间的灰色分割线区域：
    // 之前挂在单个 item view 上，点在分割线上不会触发翻页。
    // 长按定位仍由 RecyclerViewGestureListener 用 findChildViewUnder 完成，不受影响。
    mGestureListener = new RecyclerViewGestureListener(this, mRecyclerView);
    mGestureDetector = new GestureDetector(SMTHApplication.getAppContext(), mGestureListener);
    if (mRecyclerView != null) {
      mRecyclerView.setOnTouchListener(this);
    }

    // get Board information from launcher
    Intent intent = getIntent();
    Topic topic = intent.getParcelableExtra(SMTHApplication.TOPIC_OBJECT);
    assert topic != null;
    mFrom = intent.getStringExtra(SMTHApplication.FROM_BOARD);
    // now onCreateOptionsMenu(...) is called again
    // invalidateOptionsMenu();
    // Log.d(TAG, String.format("Load post list for topic = %s, source = %s",
    // topic.toString(), mFrom));

    // set onClick Lisetner for page navigator buttons
    findViewById(R.id.post_list_first_page).setOnClickListener(this);
    findViewById(R.id.post_list_last_page).setOnClickListener(this);
    findViewById(R.id.post_list_jump_page).setOnClickListener(this);

    // 翻页栏按底栏实测高度留边距（右侧快速导航箭头已移除）
    applyBottomNavSpacing();

    if (mTopic == null || !mTopic.getTopicID().equals(topic.getTopicID()) || postList.POSTS.size() == 0) {
      // new topic, different topic, or no post loaded
      mTopic = topic;
      mFilterUser = null;

      // 读取上次阅读进度：若有记录，直接从目标楼层所在页开始加载，加载完滚动过去
      mRestoreFloor = 0;
      mRestoreDone = false;
      ReadProgressManager.Progress progress = ReadProgressManager.getInstance()
          .get(mTopic.getBoardEngName(), mTopic.getTopicID());
      // 注意：此时 totalPageNo 还没从帖子内容解析出来（为0），不能拿它校验 page，
      // page 是否越界放到加载完成后的 onComplete 里判断。
      if (progress != null && progress.floor > 1 && progress.page > 0) {
        mRestoreFloor = progress.floor;
        mCurrentPageNo = progress.page;
      } else {
        mCurrentPageNo = 1;
      }
      reloadPostList();

      setTitle(mTopic.getBoardChsName() + " - 阅读文章");
    }
  }

  /** 让翻页栏底边距等于底栏实测高度，兼容各厂商字体度量 */
  private void applyBottomNavSpacing() {
    final View bottomNav = findViewById(R.id.bottom_nav);
    final View pageNav = findViewById(R.id.post_list_page_nav);
    if (bottomNav == null) {
      return;
    }
    bottomNav.post(() -> {
      int navHeight = bottomNav.getHeight();
      if (navHeight <= 0) {
        return;
      }
      if (pageNav != null && pageNav.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) pageNav.getLayoutParams();
        lp.bottomMargin = navHeight;
        pageNav.setLayoutParams(lp);
      }
    });
  }

  public void clearLoadingHints() {
    dismissProgress();

    if (mRefreshLayout.isRefreshing()) {
      mRefreshLayout.finishRefresh(100);
    }
    if (mRefreshLayout.isLoading()) {
      mRefreshLayout.finishLoadMore(100);
    }
  }

  public void reloadPostListWithoutAlert() {
    postList.clear();
    mLoadingMore = false;
    mLoadingPrev = false;
    mLoadPrependMode = false;
    mPrevAnchorPostID = null;
    mPrevAnchorOffset = 0;
    mPrependBatch.clear();
    mFirstLoadedPage = mCurrentPageNo;
    mLastLoadedPage = mCurrentPageNo;
    if (mAdapter != null) {
      mAdapter.setShowEndMarker(false);
    }
    mRecyclerView.getAdapter().notifyDataSetChanged();

    loadPostListByPages(mCurrentPageNo);
  }

  /** 向上加载上一页：插到列表头部，保持当前视线不掉到旧楼上 */
  private boolean loadPrevPagePrepend() {
    if (pageInFlight || mLoadingPrev || mLoadingMore || mTopic == null || mFirstLoadedPage <= 1
        || postList.POSTS.isEmpty()) {
      return false;
    }
    // 锚点不在发请求时记：网络往返期间用户还在滑，回来时原锚点已不是当前视线。
    // 改为 onComplete 插入前一刻再取（连同像素偏移），见下方 prepend 分支。
    mPrevAnchorPostID = null;
    mPrevAnchorOffset = 0;
    mLoadingPrev = true;
    mLoadPrependMode = true;
    loadPostListByPages(mFirstLoadedPage - 1);
    return true;
  }

  /** 自动加载下一页：直接追加，不清空已有帖子 */
  private void loadNextPageAppend() {
    if (pageInFlight || mLoadingPrev || mLoadingMore || mTopic == null || mLastLoadedPage >= mTopic.getTotalPageNo()) {
      return;
    }
    mLoadingMore = true;
    loadPostListByPages(mLastLoadedPage + 1);
  }

  public void reloadPostList() {
    showProgress("加载文章中, 请稍候...");

    reloadPostListWithoutAlert();
  }

  private void loadPostListByPages(final int page) {
    pageInFlight = true;
    final SMTHHelper helper = SMTHHelper.getInstance();
    helper.wService.getPostListByPage(mTopic.getTopicURL(), mTopic.getTopicID(), page, mFilterUser)
        .flatMap(new Function<ResponseBody, Observable<Post>>() {
          @Override
          public Observable<Post> apply(@NonNull ResponseBody responseBody) throws Exception {
            String response = responseBody.string();
            List<Post> posts = SMTHHelper.ParsePostListFromWWW(response, mTopic);
            return Observable.fromIterable(posts);
          }
        })
        .subscribeOn(Schedulers.io())
        .observeOn(AndroidSchedulers.mainThread())
        .subscribe(new Observer<Post>() {
          @Override
          public void onSubscribe(@NonNull Disposable disposable) {
            pageRequest.set(disposable);

          }

          @Override
          public void onNext(@NonNull Post post) {
            // Log.d(TAG, post.toString());
            if (mLoadPrependMode) {
              // 向上加载：先收集到batch保持解析顺序，onComplete整批插头部(逐个add(0)会逆序)
              mPrependBatch.add(post);
            } else if (postList.addItem(post)) {
              mRecyclerView.getAdapter().notifyItemInserted(postList.POSTS.size() - 1);
            }
          }

          @Override
          public void onError(@NonNull Throwable e) {
            pageInFlight = false;
            mLoadingMore = false;
            mLoadingPrev = false;
            mLoadPrependMode = false;
            mPrevAnchorPostID = null;
            mPrevAnchorOffset = 0;
            mPrependBatch.clear();
            clearLoadingHints();
            if (e instanceof com.zfdang.zsmth_android.newsmth.GuestReadVerificationException) {
              // 统一走 LoginRecoveryHelper：方案C(user_online=false直接弹框，true先静默重登)
              com.zfdang.zsmth_android.helpers.LoginRecoveryHelper.handleGuestError(
                  PostListActivity.this, "post", PostListActivity.this::reloadPostList);
              return;
            }
            Toast.makeText(SMTHApplication.getAppContext(), "加载失败！\n" + e.toString(), Toast.LENGTH_LONG).show();
          }

          @Override
          public void onComplete() {
            pageInFlight = false;
            // 仅成功后提交边界，失败时重试同一页。
            mCurrentPageNo = page;
            if (mLoadPrependMode) mFirstLoadedPage = page;
            if (mLoadingMore) mLastLoadedPage = page;
            mLoadingMore = false;
            if (mLoadPrependMode) {
              mLoadingPrev = false;
              mLoadPrependMode = false;
              // 插入前一刻才取锚点：发请求时记的锚点在网络往返期间已经不是当前视线了
              int anchorIndex = linearLayoutManager.findFirstVisibleItemPosition();
              if (anchorIndex >= 0 && anchorIndex < postList.POSTS.size()) {
                mPrevAnchorPostID = postList.POSTS.get(anchorIndex).getPostID();
                View anchorView = linearLayoutManager.findViewByPosition(anchorIndex);
                mPrevAnchorOffset = anchorView != null ? anchorView.getTop() : 0;
              } else {
                mPrevAnchorPostID = null;
                mPrevAnchorOffset = 0;
              }
              // 整页按原序插头部，一次通知范围插入
              int inserted = postList.addAllAtFront(mPrependBatch);
              if (inserted > 0) {
                mRecyclerView.getAdapter().notifyItemRangeInserted(0, inserted);
              }
              mPrependBatch.clear();
              // 按插入前的像素偏移还原锚点，屏幕内容一个像素都不动
              if (mPrevAnchorPostID != null) {
                for (int i = 0; i < postList.POSTS.size(); i++) {
                  if (mPrevAnchorPostID.equals(postList.POSTS.get(i).getPostID())) {
                    linearLayoutManager.scrollToPositionWithOffset(i, mPrevAnchorOffset);
                    break;
                  }
                }
              }
              mPrevAnchorPostID = null;
              mPrevAnchorOffset = 0;
            }
            // 恢复时若记录的页码已超出实际页数导致本页为空，回退到第 1 页重新加载
            if (mRestoreFloor > 0 && !mRestoreDone && postList.POSTS.isEmpty() && mFirstLoadedPage > 1) {
              mCurrentPageNo = 1;
              mRestoreFloor = 0; // 放弃恢复，正常从头加载
              reloadPostListWithoutAlert();
              return;
            }
            String title = String.format("[%d/%d] %s", mCurrentPageNo, mTopic.getTotalPageNo(), mTopic.getTitle());
            mTitle.setText(title);

            // 已加载到最后一页 → 列表末尾显示「本贴结束」
            if (mAdapter != null) {
              mAdapter.setShowEndMarker(mLastLoadedPage >= mTopic.getTotalPageNo());
            }

            // 阅读进度恢复：目标页加载完成后滚动到上次离开的楼层
            if (mRestoreFloor > 0 && !mRestoreDone && !postList.POSTS.isEmpty()) {
              int targetIndex = findFloorIndex(mRestoreFloor);
              if (targetIndex >= 0) {
                linearLayoutManager.scrollToPositionWithOffset(targetIndex, 0);
                mRestoreDone = true;
              } else {
                // 楼层不在本页：优先按 floor 算出它真正所在的页(每页10楼)。
                // 兼容旧版本存错的 page(如 floor=2 却存了 page=2)，直接跳到正确页重载。
                int correctPage = (mRestoreFloor + 9) / 10;
                ReadingRestore.Action action = restore.missing(
                    mCurrentPageNo, mLastLoadedPage, mTopic.getTotalPageNo(), correctPage);
                if (action == ReadingRestore.Action.CORRECT) {
                  mCurrentPageNo = correctPage;
                  reloadPostListWithoutAlert();
                  return;
                }
                if (action == ReadingRestore.Action.APPEND) {
                  loadNextPageAppend();
                  return;
                }
                mRestoreDone = true;
              }
            }

            // 点进帖子即算看过：第一次加载完成就落一条进度，列表 reply 数随之变蓝
            markAsReadOnEnter();

            // 跳转页面后：目标页已加载完，自动补上一页(如跳第5页40楼→补35-39楼)
            if (mPreloadPrevAfterJump) {
              mPreloadPrevAfterJump = false;
              if (mCurrentPageNo > 1) {
                loadPrevPagePrepend();
              }
            }

            clearLoadingHints();
          }
        });
  }

  @Override
  public boolean onCreateOptionsMenu(Menu menu) {
    // http://stackoverflow.com/questions/10692755/how-do-i-hide-a-menu-item-in-the-actionbar
    getMenuInflater().inflate(R.menu.post_list_menu, menu);

    MenuItem item = menu.findItem(R.id.post_list_action_enter_board);
    if (SMTHApplication.FROM_BOARD_BOARD.equals(mFrom)) {
      // from BoardTopicActivity
      item.setVisible(false);
    } else if (SMTHApplication.FROM_BOARD_HOT.equals(mFrom)) {
      // from HotTopicFragment
      item.setVisible(true);
    }
    return true;
  }

  @Override
  public boolean onOptionsItemSelected(MenuItem item) {
    int id = item.getItemId();
    if (id == android.R.id.home) {
      // This ID represents the Home or Up button. In the case of this
      // activity, the Up button is shown. Use NavUtils to allow users
      // to navigate up one level in the application structure. For
      // more details, see the Navigation pattern on Android Design:
      //
      // http://developer.android.com/design/patterns/navigation.html#up-vs-back
      //
      onBackPressed();
      return true;
    } else if (id == R.id.post_list_action_refresh) {
      reloadPostList();
    } else if (id == R.id.post_list_action_enter_board) {
      Board board = new Board();
      board.initAsBoard(mTopic.getBoardEngName(), mTopic.getBoardChsName(), "", "");
      Intent intent = new Intent(this, BoardTopicActivity.class);
      intent.putExtra(SMTHApplication.BOARD_OBJECT, (Parcelable) board);
      startActivity(intent);
    }
    return super.onOptionsItemSelected(item);
  }

  @Override
  public void onClick(View v) {
    // page navigation buttons
    switch (v.getId()) {
      case R.id.post_list_first_page:
        if (mCurrentPageNo == 1) {
          Toast.makeText(PostListActivity.this, "已在首页！", Toast.LENGTH_SHORT).show();
        } else {
          mCurrentPageNo = 1;
          reloadPostList();
        }
        break;
      case R.id.post_list_last_page:
        if (mCurrentPageNo == mTopic.getTotalPageNo()) {
          Toast.makeText(PostListActivity.this, "已在末页！", Toast.LENGTH_SHORT).show();
        } else {
          mCurrentPageNo = mTopic.getTotalPageNo();
          reloadPostList();
        }
        break;
      case R.id.post_list_jump_page:
        showJumpPageDialog();
        break;
    }
  }

  public void goToNextPage() {
    if (mTopic != null && mLastLoadedPage >= mTopic.getTotalPageNo()) {
      Toast.makeText(PostListActivity.this, "已在末页！", Toast.LENGTH_SHORT).show();
      clearLoadingHints();
    } else {
      loadNextPageAppend();
    }
  }

  @Override
  public boolean onKeyDown(int keyCode, KeyEvent event) {
    if (Settings.getInstance().isVolumeKeyScroll()
        && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
      // 音量键翻页与点击翻页统一走楼层对齐逻辑（短帖对齐下一楼，长帖滚一屏）
      if (mGestureListener != null) {
        mGestureListener.scrollToAdjacentPost(keyCode == KeyEvent.KEYCODE_VOLUME_DOWN);
      }
      return true;
    }
    return super.onKeyDown(keyCode, event);
  }

  // http://stackoverflow.com/questions/4500354/control-volume-keys
  @Override
  public boolean onKeyUp(int keyCode, KeyEvent event) {
    // disable the beep sound when volume up/down is pressed
    if (Settings.getInstance().isVolumeKeyScroll()
        && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
      return true;
    }
    return super.onKeyUp(keyCode, event);
  }

  private ProgressDialog attachmentProgress;

  @Override public boolean onAttachmentClicked(Attachment attachment) {
    return prepareAttachment(attachment, false);
  }

  void shareAttachment(Attachment attachment) {
    prepareAttachment(attachment, true);
  }

  private void dismissAttachmentProgress() {
    if (attachmentProgress != null) {
      attachmentProgress.dismiss();
      attachmentProgress = null;
    }
  }

  private boolean prepareAttachment(Attachment attachment, boolean share) {
    if (attachment == null) return false;
    if (attachmentProgress != null || isFinishing() || isDestroyed()) return true;
    File cached = AttachmentDownloadHelper.getLocalFile(this, attachment);
    if (cached.isFile() && cached.length() > 0) {
      openLocalAttachment(cached, attachment, share);
      return true;
    }

    ProgressDialog progress = new ProgressDialog(this);
    attachmentProgress = progress;
    progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
    progress.setTitle(share ? "正在准备分享" : "下载附件");
    progress.setMessage(AttachmentDownloadHelper.displayName(attachment));
    progress.setMax(100);
    progress.setCancelable(false);
    progress.show();
    new Thread(() -> {
      try {
        File file = AttachmentDownloadHelper.ensureDownloaded(getApplicationContext(), attachment,
            percent -> runOnUiThread(() -> {
              if (progress.isShowing()) progress.setProgress(percent);
            }));
        runOnUiThread(() -> {
          if (isFinishing() || isDestroyed()) return;
          dismissAttachmentProgress();
          openLocalAttachment(file, attachment, share);
        });
      } catch (Exception error) {
        runOnUiThread(() -> {
          if (isFinishing() || isDestroyed()) return;
          dismissAttachmentProgress();
          Toast.makeText(this, "附件下载失败：" + error.getMessage(), Toast.LENGTH_LONG).show();
        });
      }
    }, "PostAttachment").start();
    return true;
  }

  private void openLocalAttachment(File file, Attachment attachment, boolean share) {
    try {
      attachment.setLocalPath(file.getAbsolutePath());
      String name = AttachmentDownloadHelper.displayName(attachment);
      Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".attachments", file, name);
      String mime = AttachmentDownloadHelper.mimeType(file);
      Intent intent = new Intent(share ? Intent.ACTION_SEND : Intent.ACTION_VIEW);
      intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
      if (share) {
        intent.setType(mime);
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.setClipData(ClipData.newUri(getContentResolver(), name, uri));
        startActivity(Intent.createChooser(intent, "分享附件"));
      } else {
        intent.setDataAndType(uri, mime);
        startActivity(intent);
      }
    } catch (RuntimeException error) {
      Toast.makeText(this, share ? "无法打开系统分享菜单" : "没有可打开该附件的播放器",
          Toast.LENGTH_LONG).show();
    }
  }

  /**
   * 长按落在帖内图片上：弹「查看大图 / 分享图片」菜单。
   * 图片短按不拦截事件，交给楼层手势层做翻页。
   */
  @Override public boolean onImageLongClicked(final int position, final int imageIndex) {
    if (position == RecyclerView.NO_POSITION || position >= postList.POSTS.size()) {
      return false;
    }
    final Post post = postList.POSTS.get(position);
    // 与长按帖子菜单统一为底部样式：同样的行布局、图标、圆角描边背景、底部 48dp 留白
    PostActionAlertDialogItem[] menuItems = new PostActionAlertDialogItem[] {
        new PostActionAlertDialogItem("查看大图", R.drawable.ic_view_large_black_24dp, 0),
        new PostActionAlertDialogItem("分享图片", R.drawable.ic_share_black_24dp, 1)
    };
    showBottomSheetMenu("图片操作", createMenuAdapter(menuItems), (dlg, which) -> {
      if (which == 0) {
        Intent intent = new Intent(this, FSImageViewerActivity.class);
        ArrayList<String> urls = new ArrayList<>();
        List<Attachment> attaches = post.getAttachFiles();
        if (attaches != null) {
          for (Attachment attach : attaches) {
            urls.add(attach.getOriginalImageSource());
          }
        }
        if (urls.isEmpty()) {
          return;
        }
        int idx = imageIndex;
        if (idx < 0 || idx >= urls.size()) {
          idx = 0;
        }
        intent.putStringArrayListExtra(SMTHApplication.ATTACHMENT_URLS, urls);
        intent.putExtra(SMTHApplication.ATTACHMENT_CURRENT_POS, idx);
        startActivity(intent);
      } else {
        List<Attachment> attaches = post.getAttachFiles();
        if (imageIndex >= 0 && attaches != null && imageIndex < attaches.size()) {
          ShareImageHelper.shareImage(this, attaches.get(imageIndex).getOriginalImageSource());
        }
      }
    });
    return true;
  }

  @Override
  public boolean onEndMarkerClicked() {
    // 点「本贴结束」空白区域 → 返回进帖子前的界面（信息流或版面帖子列表）
    onBackPressed();
    return true;
  }

  public boolean onItemLongClicked(final int position, View v) {
    if (position == RecyclerView.NO_POSITION || position >= postList.POSTS.size())
      return false;
    // Log.d(TAG, String.format("Post by %s is long clicked",
    // postList.POSTS.get(position).getAuthor()));
    List<PostActionAlertDialogItem> menuItemsArray = new ArrayList<PostActionAlertDialogItem>();
    // 其余项保持原相对顺序；底部四项从下往上=回复/like/黑名单/复制(见下方注释)
    menuItemsArray.add(new PostActionAlertDialogItem(
        getString(R.string.post_query_author), R.drawable.ic_person_black_48dp, ACT_QUERY_AUTHOR));
    menuItemsArray.add(new PostActionAlertDialogItem(
        getString(R.string.post_filter_author), R.drawable.ic_find_in_page_black_48dp, ACT_FILTER_AUTHOR));
    menuItemsArray.add(new PostActionAlertDialogItem(
        getString(R.string.post_foward), R.drawable.ic_send_black_48dp, ACT_FORWARD));
    menuItemsArray.add(new PostActionAlertDialogItem(
        getString(R.string.post_view_in_browser), R.drawable.ic_open_in_browser_black_48dp, ACT_VIEW_IN_BROWSER));
    menuItemsArray.add(new PostActionAlertDialogItem(
        getString(R.string.post_open_links), R.drawable.ic_link_black_48dp, ACT_OPEN_POST_LINKS));
    menuItemsArray.add(new PostActionAlertDialogItem(
        getString(R.string.post_delete_post), R.drawable.ic_delete_black_48dp, ACT_DELETE_POST));
    menuItemsArray.add(new PostActionAlertDialogItem(
        getString(R.string.post_edit_post), R.drawable.ic_edit_black_48dp, ACT_EDIT_POST));

    if (Settings.getInstance().isBoardMasterOnly()) {
      menuItemsArray.add(new PostActionAlertDialogItem(getString(R.string.post_topic_delete),
          R.drawable.baseline_admin_panel_settings_black_48, ACT_TOPIC_DELETE));
      menuItemsArray.add(new PostActionAlertDialogItem(getString(R.string.post_ban_id),
          R.drawable.baseline_admin_panel_settings_black_48, ACT_BAN_ID));
      menuItemsArray.add(new PostActionAlertDialogItem(getString(R.string.post_mark_m),
          R.drawable.baseline_admin_panel_settings_black_48, ACT_MARK_M));
      menuItemsArray.add(new PostActionAlertDialogItem(getString(R.string.post_topic_readonly),
          R.drawable.baseline_admin_panel_settings_black_48, ACT_TOPIC_READONLY));
    }

    // 底部四项(从上往下:复制/黑名单/like/回复 → 从下往上:回复/like/黑名单/复制)
    menuItemsArray.add(new PostActionAlertDialogItem(
        getString(R.string.post_copy_content), R.drawable.ic_content_copy_black_48dp, ACT_COPY_CONTENT));
    menuItemsArray.add(new PostActionAlertDialogItem(
        getString(R.string.post_block_author), R.drawable.ic_mine_block, ACT_BLOCK_AUTHOR));
    menuItemsArray.add(new PostActionAlertDialogItem(
        getString(R.string.post_like_post), R.drawable.like_black, ACT_LIKE));

    PostActionAlertDialogItem[] menuItems = new PostActionAlertDialogItem[menuItemsArray.size()];
    menuItemsArray.toArray(menuItems);

    showBottomSheetMenu(getString(R.string.post_alert_title), createMenuAdapter(menuItems),
        (dlg, which) -> onPostPopupMenuItem(position, menuItems[which].action));
    return true;
  }

  /** 菜单行适配器：图标 + 文字，长按帖子菜单和长按图片菜单共用同一套外观 */
  private ListAdapter createMenuAdapter(final PostActionAlertDialogItem[] menuItems) {
    return new ArrayAdapter<PostActionAlertDialogItem>(getApplicationContext(),
        R.layout.post_popup_menu_item, menuItems) {
      class Holder {
        ImageView mIcon;
        TextView mTitle;
      }

      @Override public View getView(int position, View convertView, ViewGroup parent) {
        Holder holder;
        if (convertView == null) {
          final LayoutInflater inflater = (LayoutInflater) getApplicationContext()
              .getSystemService(Context.LAYOUT_INFLATER_SERVICE);
          convertView = inflater.inflate(R.layout.post_popup_menu_item, null);
          holder = new Holder();
          holder.mIcon = convertView.findViewById(R.id.post_popupmenu_icon);
          holder.mTitle = convertView.findViewById(R.id.post_popupmenu_title);
          convertView.setTag(holder);
        } else {
          holder = (Holder) convertView.getTag();
        }
        holder.mTitle.setText(menuItems[position].text);
        holder.mIcon.setImageResource(menuItems[position].icon);
        return convertView;
      }
    };
  }

  /** 跳转页面对话框：底部弹出，SeekBar 选 1~totalPageNo，点跳转直接翻页 */
  private void showJumpPageDialog() {
    if (mTopic == null) {
      Toast.makeText(this, "帖子信息未加载", Toast.LENGTH_SHORT).show();
      return;
    }
    final int total = mTopic.getTotalPageNo();
    if (total <= 1) {
      Toast.makeText(this, "本贴只有1页", Toast.LENGTH_SHORT).show();
      return;
    }
    View view = getLayoutInflater().inflate(R.layout.dialog_jump_page, null);
    final TextView label = view.findViewById(R.id.jump_page_label);
    SeekBar seekBar = view.findViewById(R.id.jump_page_seekbar);
    seekBar.setMax(total);         // 1~total(从0起，选0视为1)
    seekBar.setProgress(mCurrentPageNo);
    label.setText(String.format("第 %d 页 / 共 %d 页", mCurrentPageNo, total));
    seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
        int p = Math.max(1, progress);
        label.setText(String.format("第 %d 页 / 共 %d 页", p, total));
      }
      @Override public void onStartTrackingTouch(SeekBar sb) {}
      @Override public void onStopTrackingTouch(SeekBar sb) {}
    });

    AlertDialog dialog = new AlertDialog.Builder(this, R.style.AppTheme_PopupOverlay)
        .setView(view)
        .create();
    if (dialog.getWindow() != null) {
      dialog.getWindow().setBackgroundDrawableResource(R.drawable.dialog_bottom_sheet_bg);
      dialog.getWindow().setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
          android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
      dialog.getWindow().setGravity(android.view.Gravity.BOTTOM);
    }
    dialog.setCanceledOnTouchOutside(true);
    dialog.setCancelable(true);
    view.findViewById(R.id.jump_page_go).setOnClickListener(v -> {
      int pageNo = Math.max(1, Math.min(total, seekBar.getProgress()));
      dialog.dismiss();
      if (pageNo == mCurrentPageNo) {
        Toast.makeText(this, String.format("已在第%d页！", pageNo), Toast.LENGTH_SHORT).show();
      } else {
        mCurrentPageNo = pageNo;
        mPreloadPrevAfterJump = true; // 加载完自动补上一页
        reloadPostList();
      }
    });
    dialog.show();
  }

  /**
   * 统一的底部弹窗菜单：底部全宽、圆角描边背景（白天/夜间自动适配）、底部 48dp 留白。
   * 长按帖子与长按图片都走这里，保证两处样式完全一致。
   */
  private AlertDialog showBottomSheetMenu(String title, ListAdapter adapter,
      DialogInterface.OnClickListener onClick) {
    AlertDialog dialog = new AlertDialog.Builder(this, R.style.AppTheme_PopupOverlay)
        .setTitle(title)
        .setAdapter(adapter, onClick)
        .create();
    if (dialog.getWindow() != null) {
      dialog.getWindow().setBackgroundDrawableResource(R.drawable.dialog_bottom_sheet_bg);
      dialog.getWindow().setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
          android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
      dialog.getWindow().setGravity(android.view.Gravity.BOTTOM);
    }
    dialog.setCanceledOnTouchOutside(true);
    dialog.setCancelable(true);
    dialog.show();
    // 底部留白：给ListView加padding把菜单内容往上顶（addFooterView此时已太晚）
    android.widget.ListView lv = dialog.getListView();
    if (lv != null) {
      int padPx = (int) (48 * getResources().getDisplayMetrics().density);
      lv.setPadding(lv.getPaddingLeft(), lv.getPaddingTop(), lv.getPaddingRight(), padPx);
    }
    return dialog;
  }

  /** 直接对指定楼层发起回帖（供长按菜单和楼层"回"字按钮共用） */
  public void startReplyToPost(Post post) {
    if (post == null || mTopic == null) return;
    ComposePostContext postContext = new ComposePostContext();
    postContext.setBoardEngName(mTopic.getBoardEngName());
    postContext.setPostId(post.getPostID());
    postContext.setPostTitle(mTopic.getTitle());
    postContext.setPostAuthor(post.getRawAuthor());
    postContext.setPostContent(post.getRawContent());
    postContext.setTopicId(mTopic.getTopicID());
    postContext.setBoardLabel(mTopic.getBoardChsName());
    postContext.setComposingMode(ComposePostContext.MODE_REPLY_POST);
    Intent intent = new Intent(this, ComposePostActivity.class);
    intent.putExtra(SMTHApplication.COMPOSE_POST_CONTEXT, postContext);
    startActivityForResult(intent, ComposePostActivity.COMPOSE_ACTIVITY_REQUEST_CODE);
  }

  /** 从帖子纯文本提取 http(s) 链接；源码里被换行拆开的长链接会尝试拼接回来 */
  private static java.util.List<String> extractPostLinks(String raw) {
    java.util.List<String> result = new java.util.ArrayList<String>();
    if (TextUtils.isEmpty(raw)) return result;
    // 只认 http/https 开头；中文标点、空白和常见引号都作为终止符
    java.util.regex.Pattern pattern = java.util.regex.Pattern.compile(
        "https?://[^\\s<>\"'“”‘’，。；！？、）】》]+",
        java.util.regex.Pattern.CASE_INSENSITIVE);
    String[] lines = raw.split("\\r?\\n");
    for (int i = 0; i < lines.length; i++) {
      java.util.regex.Matcher m = pattern.matcher(lines[i]);
      while (m.find()) {
        String url = trimTrailingUrlPunct(m.group());
        // 匹配延伸到行尾：若下一行是纯 URL 续行，拼上，避免显示/源码折行把网址截断
        if (url.length() > 0 && m.end() >= lines[i].length()) {
          for (int j = i + 1; j < lines.length; j++) {
            String next = lines[j].trim();
            if (!isUrlContinuation(url, next)) break;
            url = trimTrailingUrlPunct(url + next);
          }
        }
        if (url.length() > 0 && !result.contains(url)) result.add(url);
      }
    }
    return result;
  }

  /** 去掉行尾常见的句子标点，防止把"链接。"里的句号算进网址 */
  private static String trimTrailingUrlPunct(String url) {
    String s = url;
    while (s.length() > 12) {
      char c = s.charAt(s.length() - 1);
      if (c == '.' || c == ',' || c == ';' || c == ':' || c == '!' || c == '?'
          || c == ')' || c == ']' || c == '}' || c == '>' || c == '"' || c == '\'' || c == '&') {
        s = s.substring(0, s.length() - 1);
      } else {
        break;
      }
    }
    return s;
  }

  /** 判断下一行是否是上一条 URL 被换行拆开的后半段（纯 URL 字符，且不含句子特征） */
  private static boolean isUrlContinuation(String current, String next) {
    if (next.isEmpty() || next.length() > 512) return false;
    if (next.startsWith("--") || next.startsWith("※")
        || next.regionMatches(true, 0, "http", 0, 4)) return false;
    for (int k = 0; k < next.length(); k++) {
      char c = next.charAt(k);
      boolean urlChar = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
          || (c >= '0' && c <= '9') || "/?:&=#._~%+@!$,;'()[]-".indexOf(c) >= 0;
      if (!urlChar) return false;
    }
    char last = current.charAt(current.length() - 1);
    char first = next.charAt(0);
    return first == '/' || first == '?' || first == '&' || first == '#' || first == '='
        || last == '/' || last == '?' || last == '=' || last == '&' || last == '.' || last == '-'
        || next.contains("/") || next.contains(".") || next.contains("?") || next.contains("=");
  }

  /** 长按菜单「打开帖子中超链接」：列出本帖全部链接让用户选，打开的是完整 URL */
  private void showPostLinksMenu(Post post) {
    mPostLinks = extractPostLinks(post == null ? null : post.getRawContent());
    com.zfdang.zsmth_android.helpers.DiagLogger.log("PostLinks", "FOUND",
        com.zfdang.zsmth_android.helpers.DiagLogger.PASS,
        "count=" + mPostLinks.size() + " urls=" + mPostLinks);
    if (mPostLinks.isEmpty()) {
      Toast.makeText(this, "本帖未找到 http/https 链接", Toast.LENGTH_SHORT).show();
      return;
    }
    PostActionAlertDialogItem[] items = new PostActionAlertDialogItem[mPostLinks.size()];
    for (int i = 0; i < mPostLinks.size(); i++) {
      String full = mPostLinks.get(i);
      String label = full;
      if (label.length() > 78) {
        label = label.substring(0, 42) + "…" + label.substring(label.length() - 30);
      }
      items[i] = new PostActionAlertDialogItem((i + 1) + ". " + label,
          R.drawable.ic_open_in_browser_black_48dp, i);
    }
    showBottomSheetMenu("打开帖子中的超链接", createMenuAdapter(items), (dlg, which) -> {
      if (which < 0 || which >= mPostLinks.size()) return;
      String url = mPostLinks.get(which);
      Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
      try {
        startActivity(Intent.createChooser(intent, "打开链接"));
      } catch (Throwable t) {
        Toast.makeText(this, "无法打开链接：" + t.getMessage(), Toast.LENGTH_LONG).show();
      }
    });
  }

  private void onPostPopupMenuItem(int position, int action) {
    if (position < 0 || position >= postList.POSTS.size()) {
      Log.e(TAG, "onPostPopupMenuItem: " + "Invalid Post index" + position);
      return;
    }

    Post post = postList.POSTS.get(position);
    if (action == ACT_REPLY_POST) {
      startReplyToPost(post);
    } else if (action == ACT_LIKE) {
      PopupLikeWindow popup = new PopupLikeWindow();
      popup.initPopupWindow(this);
      popup.showAtLocation(mRecyclerView, Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL, 0, 100);
    } else if (action == ACT_QUERY_AUTHOR) {
      Intent intent = new Intent(this, QueryUserActivity.class);
      intent.putExtra(SMTHApplication.QUERY_USER_INFO, post.getRawAuthor());
      startActivity(intent);
    } else if (action == ACT_FILTER_AUTHOR) {
      if (mFilterUser == null) {
        Toast.makeText(PostListActivity.this, "只看此ID! 再次选择将查看所有文章.", Toast.LENGTH_SHORT).show();
        mFilterUser = post.getRawAuthor();
      } else {
        Toast.makeText(PostListActivity.this, "查看所有文章!", Toast.LENGTH_SHORT).show();
        mFilterUser = null;
      }
      mCurrentPageNo = 1;
      reloadPostList();
    } else if (action == ACT_COPY_CONTENT) {
      // 展示标题+完整正文，用户长按用系统文字选择器自由复制
      if (post == null || TextUtils.isEmpty(post.getRawContent())) {
        Toast.makeText(PostListActivity.this, "复制失败！", Toast.LENGTH_SHORT).show();
        return;
      }
      // 去掉内部富文本标记(###ZSMTH_QUOTE###/###ZSMTH_SMALL###)，不暴露给用户
      String body = post.getRawContent()
          .replace("###ZSMTH_QUOTE###", "")
          .replace("###ZSMTH_SMALL###", "");
      // 过滤掉「※ 来源:」「※ 修改:」行（兼容全角冒号），并去掉行内首尾空白
      StringBuilder filtered = new StringBuilder();
      for (String line : body.split("\\r?\\n")) {
        String trimmed = line.trim();
        if (trimmed.startsWith("※ 来源:") || trimmed.startsWith("※ 来源：")
            || trimmed.startsWith("※ 修改:") || trimmed.startsWith("※ 修改：")) {
          continue;
        }
        if (trimmed.isEmpty() && filtered.length() == 0) continue;
        if (filtered.length() > 0) filtered.append('\n');
        filtered.append(trimmed);
      }
      // 连续换行压缩为最多一个，避免复制出大量空行
      body = filtered.toString().replaceAll("[\\r\\n]+", "\n").trim();
      // 只有楼主(第1楼)带标题，其余楼层只复制正文
      int floor = com.zfdang.zsmth_android.helpers.ReadProgressManager.firstNumber(post.getPosition());
      String fullText;
      if (floor <= 1) {
        String title = post.getTitle();
        if (TextUtils.isEmpty(title) && mTopic != null) title = mTopic.getTitle();
        if (!TextUtils.isEmpty(title)) {
          fullText = title + "\n" + body;
        } else {
          fullText = body;
        }
      } else {
        fullText = body;
      }
      try {
        new com.zfdang.zsmth_android.helpers.CopyTextDialog(PostListActivity.this, fullText).show();
      } catch (Throwable t) {
        // 兜底：选择框起不来就整段复制到剪贴板
        copyTextToClipboard(fullText);
        Toast.makeText(PostListActivity.this, "帖子内容已复制到剪贴板", Toast.LENGTH_SHORT).show();
      }
    } else if (action == ACT_FORWARD) {
      PopupForwardWindow popup = new PopupForwardWindow();
      popup.initPopupWindow(this, post);
      popup.showAtLocation(mRecyclerView, Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL, 0, 100);
    } else if (action == ACT_VIEW_IN_BROWSER) {
      // 「查询本帖IP」：从帖子正文的 FROM 行提取 IP(水木隐藏最后一位)，末位补1后用 ip138 查询
      String raw = post.getRawContent();
      java.util.regex.Matcher m = java.util.regex.Pattern
          .compile("(\\d{1,3}\\.\\d{1,3}\\.\\d{1,3})\\.(\\d{1,3}|\\*)")
          .matcher(raw == null ? "" : raw);
      String ip = null;
      if (m.find()) {
        ip = m.group(1) + ".1"; // 末位隐藏，补1
      }
      if (ip != null) {
        String url = "https://www.ip138.com/iplookup.asp?ip=" + ip + "&action=2";
        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
      } else {
        Toast.makeText(this, "本帖未找到 IP 信息（可能不是本站发表的帖子）", Toast.LENGTH_SHORT).show();
      }
    } else if (action == ACT_OPEN_POST_LINKS) {
      showPostLinksMenu(post);
    } else if (action == ACT_DELETE_POST) {
      deletePost(post);
    } else if (action == ACT_EDIT_POST) {
      ComposePostContext postContext = new ComposePostContext();
      postContext.setBoardEngName(mTopic.getBoardEngName());
      postContext.setPostId(post.getPostID());
      postContext.setPostTitle(mTopic.getTitle());
      postContext.setPostAuthor(post.getRawAuthor());
      postContext.setPostContent(post.getRawContent());
      postContext.setComposingMode(ComposePostContext.MODE_EDIT_POST);
      Intent intent = new Intent(this, ComposePostActivity.class);
      intent.putExtra(SMTHApplication.COMPOSE_POST_CONTEXT, postContext);
      startActivity(intent);
    } else if (action == ACT_BLOCK_AUTHOR) {
      String author = post.getRawAuthor();
      if (TextUtils.isEmpty(author)) {
        Toast.makeText(this, "无法获取发帖人", Toast.LENGTH_SHORT).show();
        return;
      }
      showBlockAuthorDialog(author);
    } else if (action == ACT_TOPIC_DELETE) {
      deleteTopic(post);
    } else if (action == ACT_BAN_ID) {
      PopupBanWindow popup = new PopupBanWindow();
      popup.initPopupWindow(this, post);
      popup.showAtLocation(mRecyclerView, Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL, 0, 100);
    } else if (action == ACT_MARK_M) {
      markPost(post);
    } else if (action == ACT_TOPIC_READONLY) {
      readonlyTopic(post);
    }
  }

  /** 长按「加入黑名单」: 先让用户输入备注(可留空), 再写入屏蔽列表 */
  private void showBlockAuthorDialog(final String author) {
    EditText input = new EditText(this);
    input.setHint("备注（可留空）");
    input.setMaxLines(3);

    new AlertDialog.Builder(this)
        .setTitle("加入黑名单 · " + author)
        .setMessage("可以填个备注，方便以后认出这个用户")
        .setView(input)
        .setPositiveButton("加入", (dialog, which) -> {
          String note = input.getText().toString();
          BlockListManager block = BlockListManager.getInstance();
          boolean added = block.add(BlockListManager.TYPE_USER, author, note);
          if (added) {
            Toast.makeText(this, "已把 " + author + " 加入黑名单", Toast.LENGTH_SHORT).show();
          } else if (!TextUtils.isEmpty(note)) {
            block.setUserNote(author, note);
            Toast.makeText(this, "已更新 " + author + " 的备注", Toast.LENGTH_SHORT).show();
          } else {
            Toast.makeText(this, author + " 已在黑名单中", Toast.LENGTH_SHORT).show();
          }
        })
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  /**
   * 根据楼层号找它在 POSTS 里的 index。
   * 用 Post.position("第N楼")精确匹配，避免黑名单过滤导致列表 index 与楼层号错位。
   */
  private int findFloorIndex(int floor) {
    for (int i = 0; i < postList.POSTS.size(); i++) {
      Post p = postList.POSTS.get(i);
      if (p != null && ReadProgressManager.firstNumber(p.getPosition()) == floor) {
        return i;
      }
    }
    return -1;
  }

  /** 当前屏幕顶部可见的楼层号（0 表示取不到） */
  private int currentVisibleFloor() {
    if (linearLayoutManager == null) return 0;
    int first = linearLayoutManager.findFirstVisibleItemPosition();
    if (first < 0 || first >= postList.POSTS.size()) return 0;
    return ReadProgressManager.firstNumber(postList.POSTS.get(first).getPosition());
  }

  /**
   * 首次加载完成时调用：只要点进帖子就算"看过"。
   * 若该帖还没有进度记录，立即记一条（楼层兜底 1=楼主层，快照=当前回帖数），
   * 这样即使只看楼主层就返回，列表里也会变蓝。已有记录（恢复场景）不覆盖。
   */
  private void markAsReadOnEnter() {
    if (mTopic == null) return;
    ReadProgressManager manager = ReadProgressManager.getInstance();
    if (manager.get(mTopic.getBoardEngName(), mTopic.getTopicID()) != null) {
      return; // 已看过/有恢复进度，不动
    }
    int replyCount = ReadProgressManager.replyCountOf(mTopic);
    manager.save(mTopic.getBoardEngName(), mTopic.getTopicID(), 1, replyCount, 1);
  }

  /** 退出时保存阅读进度：楼层 + 当前回帖数快照 + 所在页 */
  private void saveReadingProgress() {
    if (mTopic == null || mCurrentPageNo <= 0) return;
    int floor = currentVisibleFloor();
    if (postList.POSTS.isEmpty() || (mRestoreFloor > 0 && !mRestoreDone)
        || linearLayoutManager == null || linearLayoutManager.findFirstVisibleItemPosition() < 0) return;
    if (floor <= 0) floor = 1;
    int replyCount = ReadProgressManager.replyCountOf(mTopic);
    // page 必须按楼层号推导（每页10楼），不能用 mCurrentPageNo：
    // 自动加载下一页后 mCurrentPageNo 会+1，但用户可能还在看上一页的楼层，
    // 存成 mCurrentPageNo 会导致恢复时按错误的页加载、找不到目标楼层。
    int page = (floor + 9) / 10;
    ReadProgressManager.getInstance().save(mTopic.getBoardEngName(), mTopic.getTopicID(),
        floor, replyCount, page);
  }

  /** 整段文字复制到剪贴板（大爆炸选择框的兜底路径） */
  private void copyTextToClipboard(String content) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.HONEYCOMB) {
      android.content.ClipboardManager cm =
          (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
      cm.setPrimaryClip(android.content.ClipData.newPlainText("PostContent", content));
    } else {
      android.text.ClipboardManager cm =
          (android.text.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
      cm.setText(content);
    }
  }

  void captureView(View v1, View v2, String postID) {
    capView1 = v1;
    capView2 = v2;
    capPostID = postID;
    captureViewInternal();
  }

  // @AfterPermissionGranted(RC_READ_WRITE_STORAGE)
  void captureViewInternal() {
    // String[] perms = {Manifest.permission.READ_EXTERNAL_STORAGE,
    // Manifest.permission.WRITE_EXTERNAL_STORAGE};
    // if (EasyPermissions.hasPermissions(this, perms)) {
    // Already have permission, do the thing
    // Create a Bitmap with the same dimensions
    Bitmap image = Bitmap.createBitmap(capView1.getWidth(), capView1.getHeight() + capView2.getHeight(),
        Bitmap.Config.RGB_565);
    // Draw the view inside the Bitmap
    Canvas canvas = new Canvas(image);

    if (Settings.getInstance().isNightMode()) {
      canvas.drawColor(Color.BLACK);
    } else {
      canvas.drawColor(Color.WHITE);
    }
    capView1.draw(canvas);
    canvas.translate(0, capView1.getHeight());
    capView2.draw(canvas);
    canvas.save();

    String IMAGE_FILE_PREFIX = "post-";
    String IMAGE_FILE_SUFFIX = ".jpg";
    String fileName = IMAGE_FILE_PREFIX + capPostID + IMAGE_FILE_SUFFIX;

    com.zfdang.zsmth_android.helpers.FileSaveUtils.saveBitmapToGallery(this, image, fileName);

    // } else {
    // // Do not have permissions, request them now
    // EasyPermissions.requestPermissions(this,
    // getString(R.string.read_write_storage_rationale),
    // RC_READ_WRITE_STORAGE, perms);
    // }
  }

  public void deletePost(Post post) {
    SMTHHelper helper = SMTHHelper.getInstance();

    // 2026-12 新版: 老 bbsdel.php 已 404, 改用 POST ajax_delete, 返回 AjaxResponse 看 ajax_st。
    helper.wService.deletePost(mTopic.getBoardEngName(), post.getPostID())
        .subscribeOn(Schedulers.io()).observeOn(AndroidSchedulers.mainThread())
        .subscribe(new Observer<AjaxResponse>() {
          @Override public void onSubscribe(@NonNull Disposable disposable) {}

          @Override public void onNext(@NonNull AjaxResponse ajaxResponse) {
            if (ajaxResponse.getAjax_st() == AjaxResponse.AJAX_RESULT_OK) {
              Toast.makeText(PostListActivity.this, ajaxResponse.getAjax_msg(), Toast.LENGTH_SHORT).show();
            } else {
              Toast.makeText(PostListActivity.this, "删除失败: " + ajaxResponse.getAjax_msg(), Toast.LENGTH_LONG).show();
            }
          }

          @Override public void onError(@NonNull Throwable e) {
            Toast.makeText(PostListActivity.this, "删除帖子失败！\n" + e.toString(), Toast.LENGTH_LONG).show();
          }

          @Override public void onComplete() {}
        });
  }

  public void deleteTopic(Post post) {
    SMTHHelper helper = SMTHHelper.getInstance();

    helper.wService.deleteTopic(mTopic.getBoardEngName(), post.getPostID(), mTopic.getTopicID(), "d")
        .subscribeOn(Schedulers.io())
        .observeOn(AndroidSchedulers.mainThread())
        .subscribe(new Observer<AjaxResponse>() {
          @Override
          public void onSubscribe(@NonNull Disposable disposable) {

          }

          @Override
          public void onNext(@NonNull AjaxResponse ajaxResponse) {
            if (ajaxResponse.getAjax_st() == AjaxResponse.AJAX_RESULT_OK) {
              Toast.makeText(PostListActivity.this, ajaxResponse.getAjax_msg(), Toast.LENGTH_SHORT).show();
            } else {
              Toast.makeText(PostListActivity.this, ajaxResponse.toString(), Toast.LENGTH_LONG).show();
            }
          }

          @Override
          public void onError(@NonNull Throwable e) {
            Toast.makeText(PostListActivity.this, "删除主题失败！\n" + e.toString(), Toast.LENGTH_LONG).show();

          }

          @Override
          public void onComplete() {

          }
        });
  }

  public void OnBanIDAction(Post post, String banReason, Integer day) {
    SMTHHelper helper = SMTHHelper.getInstance();

    helper.wService.banID(mTopic.getBoardEngName(), post.getPostID(), banReason, day)
        .subscribeOn(Schedulers.io())
        .observeOn(AndroidSchedulers.mainThread())
        .subscribe(new Observer<AjaxResponse>() {
          @Override
          public void onSubscribe(@NonNull Disposable disposable) {

          }

          @Override
          public void onNext(@NonNull AjaxResponse ajaxResponse) {
            if (ajaxResponse.getAjax_st() == AjaxResponse.AJAX_RESULT_OK) {
              Toast.makeText(PostListActivity.this, ajaxResponse.getAjax_msg(), Toast.LENGTH_SHORT).show();
            } else {
              Toast.makeText(PostListActivity.this, ajaxResponse.toString(), Toast.LENGTH_LONG).show();
            }
          }

          @Override
          public void onError(@NonNull Throwable e) {
            Toast.makeText(PostListActivity.this, "封禁ID失败！\n" + e.toString(), Toast.LENGTH_LONG).show();

          }

          @Override
          public void onComplete() {

          }
        });
  }

  public void sharePost(Post post) {
    String title = String.format("[%s] %s @ 水木社区", mTopic.getBoardChsName(), mTopic.getTitle());
    String postURL = String.format(SMTHHelper.SMTH_MOBILE_URL + "/article/%s/%s?p=%d",
        mTopic.getBoardEngName(), mTopic.getTopicID(), mCurrentPageNo);
    String content = String.format("[%s]在大作中写到: %s", post.getAuthor(), post.getRawContent());
    if (content.length() > 110) {
      content = content.substring(0, 110) + "…";
    }
    final String summary = content;
    final String text = title + "\n" + summary + "\n" + postURL;
    new AlertDialog.Builder(this)
        .setTitle("分享帖子")
        .setItems(new String[]{"微信好友", "微信朋友圈", "短信", "邮件"}, (dialog, which) -> {
          if (which < 2) {
            WeChatShare.share(this, title, summary, postURL, which == 1);
            return;
          }
          Intent intent;
          if (which == 2) {
            intent = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"));
            intent.putExtra("sms_body", text);
          } else {
            intent = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:?subject="
                + Uri.encode(title) + "&body=" + Uri.encode(text)));
            intent.putExtra(Intent.EXTRA_SUBJECT, title);
            intent.putExtra(Intent.EXTRA_TEXT, text);
          }
          try {
            startActivity(intent);
          } catch (android.content.ActivityNotFoundException | SecurityException error) {
            Toast.makeText(this, which == 2 ? "未找到可用的短信应用" : "未找到可用的邮件应用",
                Toast.LENGTH_LONG).show();
          }
        }).show();
  }

  @Override
  public boolean onTouch(View v, MotionEvent event) {
    switch (event.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        cancelPendingLongPress();
        mLongPressFired = false;
        mLongPressDownX = event.getRawX();
        mLongPressDownY = event.getRawY();
        mLongPressDownEvent = MotionEvent.obtain(event);
        mLongPressHandler.postDelayed(mLongPressRunnable, LONG_PRESS_TIMEOUT_MS);
        break;
      case MotionEvent.ACTION_MOVE:
        // 手指移动超过触摸阈值 → 用户是在滑动翻页，取消长按
        if (!mLongPressFired) {
          int slop = android.view.ViewConfiguration.get(v.getContext()).getScaledTouchSlop();
          if (Math.abs(event.getRawX() - mLongPressDownX) > slop
              || Math.abs(event.getRawY() - mLongPressDownY) > slop) {
            cancelPendingLongPress();
          }
        }
        break;
      case MotionEvent.ACTION_UP:
      case MotionEvent.ACTION_CANCEL:
        cancelPendingLongPress();
        break;
      default:
        break;
    }
    mGestureDetector.onTouchEvent(event);
    return false;
  }

  /** 取消尚未触发的长按计时（抬手/滑动时调用），并回收缓存的按下事件 */
  private void cancelPendingLongPress() {
    mLongPressHandler.removeCallbacks(mLongPressRunnable);
    if (mLongPressDownEvent != null) {
      mLongPressDownEvent.recycle();
      mLongPressDownEvent = null;
    }
  }

  @Override
  public void OnLikeAction(String score, String msg) {
    // Log.d(TAG, "OnLikeAction: " + score + msg);

    SMTHHelper helper = SMTHHelper.getInstance();
    helper.wService.addLike(mTopic.getBoardEngName(), mTopic.getTopicID(), score, msg, "")
        .subscribeOn(Schedulers.io())
        .observeOn(AndroidSchedulers.mainThread())
        .subscribe(new Observer<AjaxResponse>() {
          @Override
          public void onSubscribe(@NonNull Disposable disposable) {

          }

          @Override
          public void onNext(@NonNull AjaxResponse ajaxResponse) {
            // Log.d(TAG, "onNext: " + ajaxResponse.toString());
            if (ajaxResponse.getAjax_st() == AjaxResponse.AJAX_RESULT_OK) {
              Toast.makeText(PostListActivity.this, ajaxResponse.getAjax_msg(), Toast.LENGTH_SHORT).show();
              reloadPostList();
            } else {
              Toast.makeText(PostListActivity.this, ajaxResponse.toString(), Toast.LENGTH_LONG).show();
            }
          }

          @Override
          public void onError(@NonNull Throwable e) {
            Toast.makeText(PostListActivity.this, "增加Like失败!\n" + e.toString(), Toast.LENGTH_LONG).show();
          }

          @Override
          public void onComplete() {

          }
        });
  }

  @Override
  public void OnForwardAction(Post post, String target, boolean threads, boolean noref, boolean noatt) {
    // Log.d(TAG, "OnForwardAction: ");

    String strThreads = null;
    if (threads)
      strThreads = "on";
    String strNoref = null;
    if (noref)
      strNoref = "on";
    String strNoatt = null;
    if (noatt)
      strNoatt = "on";
    String strNoansi = null;
    if (target != null && target.contains("@"))
      strNoansi = "on";

    SMTHHelper helper = SMTHHelper.getInstance();
    helper.wService
        .forwardPost(mTopic.getBoardEngName(), post.getPostID(), target, strThreads, strNoref, strNoatt, strNoansi)
        .subscribeOn(Schedulers.io())
        .observeOn(AndroidSchedulers.mainThread())
        .subscribe(new Observer<AjaxResponse>() {
          @Override
          public void onSubscribe(@NonNull Disposable disposable) {

          }

          @Override
          public void onNext(@NonNull AjaxResponse ajaxResponse) {
            // Log.d(TAG, "onNext: " + ajaxResponse.toString());
            if (ajaxResponse.getAjax_st() == AjaxResponse.AJAX_RESULT_OK) {
              Toast.makeText(PostListActivity.this, ajaxResponse.getAjax_msg(), Toast.LENGTH_SHORT).show();
            } else {
              Toast.makeText(PostListActivity.this, ajaxResponse.toString(), Toast.LENGTH_LONG).show();
            }
          }

          @Override
          public void onError(@NonNull Throwable e) {
            Toast.makeText(PostListActivity.this, "转寄失败！\n" + e.toString(), Toast.LENGTH_LONG).show();
          }

          @Override
          public void onComplete() {

          }
        });
  }

  @Override
  public void OnRePostAction(Post post, String target, String outgo) {
    SMTHHelper helper = SMTHHelper.getInstance();
    helper.wService.repostPost(mTopic.getBoardEngName(), post.getPostID(), target, outgo)
        .map(new Function<ResponseBody, String>() {
          @Override
          public String apply(@NonNull ResponseBody responseBody) throws Exception {
            try {
              String response = SMTHHelper.DecodeResponseFromWWW(responseBody.bytes());
              return SMTHHelper.parseRepostResponse(response);
            } catch (Exception e) {
              Log.e(TAG, "call: " + Log.getStackTraceString(e));
            }
            return null;
          }
        }).subscribeOn(Schedulers.io()).observeOn(AndroidSchedulers.mainThread()).subscribe(new Observer<String>() {
          @Override
          public void onSubscribe(@NonNull Disposable disposable) {

          }

          @Override
          public void onNext(@NonNull String s) {
            Toast.makeText(SMTHApplication.getAppContext(), s, Toast.LENGTH_SHORT).show();
          }

          @Override
          public void onError(@NonNull Throwable e) {
            Toast.makeText(SMTHApplication.getAppContext(), e.toString(), Toast.LENGTH_LONG).show();
          }

          @Override
          public void onComplete() {

          }
        });
  }

  public void markPost(Post post) {
    SMTHHelper helper = SMTHHelper.getInstance();

    helper.wService.markPost(mTopic.getBoardEngName(), post.getPostID(), mTopic.getTopicID(), "m")
        .subscribeOn(Schedulers.io())
        .observeOn(AndroidSchedulers.mainThread())
        .subscribe(new Observer<AjaxResponse>() {
          @Override
          public void onSubscribe(@NonNull Disposable disposable) {

          }

          @Override
          public void onNext(@NonNull AjaxResponse ajaxResponse) {
            if (ajaxResponse.getAjax_st() == AjaxResponse.AJAX_RESULT_OK) {
              Toast.makeText(PostListActivity.this, ajaxResponse.getAjax_msg(), Toast.LENGTH_SHORT).show();
            } else {
              Toast.makeText(PostListActivity.this, ajaxResponse.toString(), Toast.LENGTH_LONG).show();
            }
          }

          @Override
          public void onError(@NonNull Throwable e) {
            Toast.makeText(PostListActivity.this, "设置/取消m标记！\n" + e.toString(), Toast.LENGTH_LONG).show();

          }

          @Override
          public void onComplete() {

          }
        });
  }

  public void readonlyTopic(Post post) {
    SMTHHelper helper = SMTHHelper.getInstance();

    helper.wService.readonlyTopic(mTopic.getBoardEngName(), post.getPostID(), mTopic.getTopicID(), ";")
        .subscribeOn(Schedulers.io())
        .observeOn(AndroidSchedulers.mainThread())
        .subscribe(new Observer<AjaxResponse>() {
          @Override
          public void onSubscribe(@NonNull Disposable disposable) {

          }

          @Override
          public void onNext(@NonNull AjaxResponse ajaxResponse) {
            if (ajaxResponse.getAjax_st() == AjaxResponse.AJAX_RESULT_OK) {
              Toast.makeText(PostListActivity.this, ajaxResponse.getAjax_msg(), Toast.LENGTH_SHORT).show();
            } else {
              Toast.makeText(PostListActivity.this, ajaxResponse.toString(), Toast.LENGTH_LONG).show();
            }
          }

          @Override
          public void onError(@NonNull Throwable e) {
            Toast.makeText(PostListActivity.this, "设置同主题不可回复！\n" + e.toString(), Toast.LENGTH_LONG).show();

          }

          @Override
          public void onComplete() {

          }
        });
  }
}
