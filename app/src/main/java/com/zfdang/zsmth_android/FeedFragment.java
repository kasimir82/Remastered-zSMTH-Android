package com.zfdang.zsmth_android;

import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import com.google.android.material.appbar.AppBarLayout;
import com.zfdang.SMTHApplication;
import com.zfdang.zsmth_android.FeedSnapshot.BoardPages;
import com.zfdang.zsmth_android.helpers.LoginStateManager;
import com.zfdang.zsmth_android.helpers.BlockListManager;
import com.zfdang.zsmth_android.helpers.ReadProgressManager;
import com.zfdang.zsmth_android.helpers.StringUtils;
import com.zfdang.zsmth_android.models.Board;
import com.zfdang.zsmth_android.models.Topic;
import com.zfdang.zsmth_android.newsmth.SMTHHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import io.reactivex.Observable;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.Disposable;
import io.reactivex.schedulers.Schedulers;

/**
 * 信息流：先展示各版首页，再在后台合并后续页面。
 *
 * 抓取结果放在内存里，切页面回来不会重复请求；只有下拉刷新、改了来源版面、
 * 或超过 {@link FeedRefreshPolicy#TTL_MS} 才会重新抓。
 */
public class FeedFragment extends Fragment {
  private static final String TAG = "FeedFragment";

  /** 界面显示过滤后的列表，缓存保存未过滤的快照。 */
  private final List<Topic> displayed = new ArrayList<>();
  private static volatile FeedSnapshot cached;
  private static final AtomicLong session = new AtomicLong();
  private Disposable request;
  private String activeSignature;
  private FeedSnapshot visibleSnapshot;
  private String displayedOwner = "";
  private static String cachedOwner = "";
  private ImageView refreshIcon;
  private View pinnedToolbar;
  private int savedScrollFlags;
  private android.view.ViewTreeObserver.OnGlobalLayoutListener insetListener;
  private static long cachedRequestStart = -1;
  private long activeRequestStart = -1;
  private boolean waitingForSession;
  private static String sCachedSignature = "";
  /** 信息流并发抓取的版数：4路并发 + 期间UTMP写保护(见WebviewCookieHandler) */
  private static final int MAX_CONCURRENCY = 4; // 恢复4路并发（刷新期由 WebviewCookieHandler 拦 guest UTMP 防写乱）

  private SwipeRefreshLayout mRefreshLayout;
  private RecyclerView mRecyclerView;
  private TextView mEmptyHint;
  private FeedAdapter mAdapter;
  private boolean mLoading = false;
  private boolean firstRendered;

  public static void invalidateCache() {
    session.incrementAndGet();
    cached = null;
  }

  @Override public void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    setHasOptionsMenu(true);
  }

  @Override public void onCreateOptionsMenu(@NonNull Menu menu, @NonNull MenuInflater inflater) {
    super.onCreateOptionsMenu(menu, inflater);
    inflater.inflate(R.menu.feed_menu, menu);
  }

  @Override public boolean onOptionsItemSelected(@NonNull MenuItem item) {
    if (item.getItemId() == R.id.feed_action_sort) {
      showSortDialog();
      return true;
    }
    return super.onOptionsItemSelected(item);
  }

  private void showSortDialog() {
    final String[] modes = { "最后回复", "发表时间" };
    int checked = Settings.getInstance().getFeedSortMode();
    if (checked < 0 || checked >= modes.length) {
      checked = Settings.SORT_BY_PUBLISH_TIME;
    }

    new AlertDialog.Builder(getActivity())
        .setTitle("排序方式")
        .setSingleChoiceItems(modes, checked, new DialogInterface.OnClickListener() {
          @Override public void onClick(DialogInterface dialog, int which) {
            dialog.dismiss();
            if (which == Settings.getInstance().getFeedSortMode()) {
              return;
            }
            Settings.getInstance().setFeedSortMode(which);
            loadFeed(true);
          }
        })
        .setNegativeButton("取消", null)
        .show();
  }

  @Override public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
    View rootView = inflater.inflate(R.layout.fragment_feed, container, false);

    mRefreshLayout = rootView.findViewById(R.id.feed_refresh_layout);
    mRefreshLayout.setOnRefreshListener(new SwipeRefreshLayout.OnRefreshListener() {
      @Override public void onRefresh() {
        loadFeed(true);
      }
    });

    mEmptyHint = rootView.findViewById(R.id.feed_topic_empty);
    mRecyclerView = rootView.findViewById(R.id.feed_recycler_view);
    mRecyclerView.addItemDecoration(new DividerItemDecoration(getActivity(), LinearLayoutManager.VERTICAL, 0));
    mRecyclerView.setLayoutManager(new WrapContentLinearLayoutManager(getActivity()));
    mAdapter = new FeedAdapter();
    mRecyclerView.setAdapter(mAdapter);

    pinToolbar(rootView);
    return rootView;
  }

  @Override public void onViewCreated(@NonNull View view, Bundle state) {
    super.onViewCreated(view, state);
    LoginStateManager.feedSessionReady().observe(getViewLifecycleOwner(), generation -> {
      if (waitingForSession && isResumed() && generation != null
          && generation == LoginStateManager.currentGeneration() && LoginStateManager.isFeedSessionReady()) {
        Log.d(TAG, "auto refresh: session ready");
        loadFeed(false);
      }
    });
  }

  @Override public void onResume() {
    super.onResume();
    if (FeedConfig.getInstance().isEnabled()) loadFeed(false);
  }

  @Override public void onPause() {
    waitingForSession = false;
    super.onPause();
  }

  public void refreshFromMenu() {
    loadFeed(true);
  }

  private void showRefreshIcon() {
    if (refreshIcon != null || getActivity() == null || getView() == null) return;
    androidx.appcompat.widget.Toolbar bar = getActivity().findViewById(R.id.toolbar);
    if (bar == null) return;
    refreshIcon = new ImageView(bar.getContext());
    refreshIcon.setImageResource(R.drawable.ic_refresh_white_24dp);
    refreshIcon.setContentDescription("正在刷新信息流");
    float density = bar.getResources().getDisplayMetrics().density;
    int size = Math.round(20 * density);
    androidx.appcompat.widget.Toolbar.LayoutParams lp = new androidx.appcompat.widget.Toolbar.LayoutParams(
        size, size, android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
    lp.leftMargin = Math.round(6 * density);
    bar.addView(refreshIcon, lp);
    android.view.animation.RotateAnimation spin = new android.view.animation.RotateAnimation(
        0, 360, 1, .5f, 1, .5f);
    spin.setDuration(900);
    spin.setInterpolator(new android.view.animation.LinearInterpolator());
    spin.setRepeatCount(android.view.animation.Animation.INFINITE);
    refreshIcon.startAnimation(spin);
  }

  private void hideRefreshIcon() {
    if (refreshIcon == null) return;
    refreshIcon.clearAnimation();
    if (refreshIcon.getParent() instanceof ViewGroup) {
      ((ViewGroup) refreshIcon.getParent()).removeView(refreshIcon);
    }
    refreshIcon = null;
  }

  // 主标题栏由所有标签共用，只在信息流视图存活期间禁止折叠。
  private void pinToolbar(View root) {
    View toolbar = requireActivity().findViewById(R.id.toolbar);
    if (toolbar == null || !(toolbar.getLayoutParams() instanceof AppBarLayout.LayoutParams)) return;
    pinnedToolbar = toolbar;
    AppBarLayout.LayoutParams params = (AppBarLayout.LayoutParams) toolbar.getLayoutParams();
    savedScrollFlags = params.getScrollFlags();
    params.setScrollFlags(0);
    toolbar.setLayoutParams(params);
    ((AppBarLayout) toolbar.getParent()).setExpanded(true, false);

    // 原滚动行为按可折叠高度计算留白。固定后按实际遮挡量给列表末尾留空间。
    View nav = requireActivity().findViewById(R.id.bottom_nav);
    if (nav == null) return;
    final int base = mRecyclerView.getPaddingBottom();
    final int[] listPos = new int[2], navPos = new int[2];
    insetListener = () -> {
      mRecyclerView.getLocationInWindow(listPos);
      nav.getLocationInWindow(navPos);
      int overlap = nav.isShown() ? Math.max(0, listPos[1] + mRecyclerView.getHeight() - navPos[1]) : 0;
      if (mRecyclerView.getPaddingBottom() != base + overlap) {
        mRecyclerView.setPadding(mRecyclerView.getPaddingLeft(), mRecyclerView.getPaddingTop(),
            mRecyclerView.getPaddingRight(), base + overlap);
      }
    };
    root.getViewTreeObserver().addOnGlobalLayoutListener(insetListener);
  }

  @Override public void onDestroyView() {
    if (insetListener != null) {
      requireView().getViewTreeObserver().removeOnGlobalLayoutListener(insetListener);
      insetListener = null;
    }
    if (pinnedToolbar != null) {
      AppBarLayout.LayoutParams params = (AppBarLayout.LayoutParams) pinnedToolbar.getLayoutParams();
      params.setScrollFlags(savedScrollFlags);
      pinnedToolbar.setLayoutParams(params);
      pinnedToolbar = null;
    }
    cancelRequest();
    mRecyclerView.setAdapter(null);
    super.onDestroyView();
  }

  private String owner() {
    return session.get() + ":" + Settings.getInstance().getUsername();
  }

  private String signatureOf(List<Board> boards) {
    StringBuilder builder = new StringBuilder(owner()).append(':')
        .append(Settings.getInstance().getFeedSortMode()).append(':');
    for (Board board : boards) {
      builder.append(board.getBoardEngName()).append(',');
    }
    return builder.toString();
  }

  private void finishRefresh() {
    if (mRefreshLayout != null && mRefreshLayout.isRefreshing()) {
      mRefreshLayout.setRefreshing(false);
    }
  }

  private void clearDisplayed() {
    visibleSnapshot = null;
    displayed.clear();
    if (mAdapter != null) mAdapter.notifyDataSetChanged();
  }

  private void cancelRequest() {
    if (request != null) request.dispose();
    request = null;
    if (mLoading) endLoading();
  }

  private boolean current(String signature) {
    return getView() != null && !LoginStateManager.isUserLoggedOut()
        && signature.equals(signatureOf(FeedConfig.getInstance().getBoards()));
  }

  private void loadFeed(boolean force) {
    if (getView() == null) return;
    waitingForSession = false;
    finishRefresh();
    if (LoginStateManager.isUserLoggedOut()) {
      cancelRequest();
      clearDisplayed();
      return;
    }
    final List<Board> boards = FeedConfig.getInstance().getBoards();
    final String signature = signatureOf(boards);
    final String account = owner();
    final FeedSnapshot previous = account.equals(cachedOwner) ? cached : null;
    final long start = android.os.SystemClock.elapsedRealtime();
    if (!displayedOwner.equals(account)) clearDisplayed();
    if (boards.isEmpty()) {
      cancelRequest();
      clearDisplayed();
      cached = null;
      showEmpty("还没有选择信息来源\n请到「我的 → 设置 → 信息流设置」里勾选要汇总的版面");
      return;
    }

    long active = mLoading && signature.equals(activeSignature) ? activeRequestStart : -1;
    long saved = previous != null && signature.equals(sCachedSignature) ? cachedRequestStart : -1;
    boolean hasRows = (previous != null && !previous.sorted.isEmpty())
        || (visibleSnapshot != null && !visibleSnapshot.sorted.isEmpty());
    FeedRefreshPolicy.Action action = FeedRefreshPolicy.decide(start, active, saved, force,
        LoginStateManager.isFeedSessionReady(), hasRows);
    Log.d(TAG, (force ? "manual" : "auto") + " refresh: " + action
        + " cacheAgeMs=" + (saved < 0 ? -1 : start - saved)
        + " activeAgeMs=" + (active < 0 ? -1 : start - active));
    if (action == FeedRefreshPolicy.Action.JOIN) {
      showRefreshIcon();
      if (!force && visibleSnapshot != null) renderFeed(visibleSnapshot, false);
      return;
    }

    // 来源、账号变化或旧请求在后台挂起超时，均不能让旧回调覆盖新列表。
    cancelRequest();
    if (action == FeedRefreshPolicy.Action.WAIT_FOR_LOGIN) {
      waitingForSession = true;
      return;
    }
    if (action == FeedRefreshPolicy.Action.CACHE) {
      renderFeed(previous, false);
      return;
    }
    activeRequestStart = start;
    final boolean preload = Settings.getInstance().getFeedSortMode() == Settings.SORT_BY_PUBLISH_TIME;
    firstRendered = false;
    activeSignature = signature;
    mLoading = true;
    cachedRequestStart = -1; // 未完成、取消或失败都不能重置十分钟有效期
    hideEmpty();
    showRefreshIcon();
    WebviewCookieHandler.setBlockGuestDuringFeed(true);
    FeedSnapshot.FirstPages firstPages = new FeedSnapshot.FirstPages(boards);
    request = Observable.fromIterable(boards)
        .flatMap(board -> fetchPage(new BoardPages(board), 1, preload), MAX_CONCURRENCY)
        .subscribeOn(Schedulers.io())
        .observeOn(Schedulers.computation())
        .filter(part -> firstPages.accept(part, android.os.SystemClock.elapsedRealtime()))
        .map(part -> new FeedSnapshot(firstPages.parts(), previous, preload))
        .observeOn(AndroidSchedulers.mainThread())
        .doOnNext(snapshot -> {
          if (!current(signature) || !snapshot.more) return;
          renderFeed(snapshot, !firstRendered);
          if (!firstRendered && !displayed.isEmpty()) {
            firstRendered = true;
            Log.d(TAG, "first screen ms=" + (android.os.SystemClock.elapsedRealtime() - start)
                + " topics=" + displayed.size());
          }
        })
        .lastOrError()
        .flatMap(snapshot -> {
          if (!current(signature) || !snapshot.more) return io.reactivex.Single.just(snapshot);
          // 首页全部完成后才启动后续请求。前面的快照不共享可变的分页列表。
          List<BoardPages> parts = firstPages.parts();
          return Observable.fromIterable(parts)
              .filter(part -> part.more)
              .flatMap(part -> fetchPage(part, 2, true), MAX_CONCURRENCY)
              .toList()
              .observeOn(Schedulers.computation())
              .map(done -> new FeedSnapshot(parts, previous, preload));
        })
        .observeOn(AndroidSchedulers.mainThread())
        .subscribe(snapshot -> {
          endLoading();
          if (!current(signature)) {
            if (isResumed()) loadFeed(true);
            return;
          }
          renderFeed(snapshot, !firstRendered);
          cachedOwner = account;
          cached = snapshot;
          sCachedSignature = signature;
          if (!snapshot.failed && !snapshot.sorted.isEmpty()) {
            // 后台冻结的回调可能在唤醒时才执行，不能把旧数据算作刚刷新。
            cachedRequestStart = start;
          }
          Log.d(TAG, "refresh complete ms=" + (android.os.SystemClock.elapsedRealtime() - start)
              + " topics=" + displayed.size() + " partial=" + snapshot.failed);
          if (snapshot.guestError) {
            com.zfdang.zsmth_android.helpers.LoginRecoveryHelper.handleGuestError(
                getActivity(), "feed-board", () -> loadFeed(true));
          }
        }, error -> {
          endLoading();
          Log.e(TAG, "loadFeed failed", error);
          if (displayed.isEmpty()) showEmpty("信息流加载失败，下拉可以重试");
        });
  }

  private void endLoading() {
    activeRequestStart = -1;
    mLoading = false;
    WebviewCookieHandler.setBlockGuestDuringFeed(false);
    hideRefreshIcon();
    finishRefresh();
  }

  private void renderFeed(FeedSnapshot snapshot, boolean first) {
    displayedOwner = owner();
    visibleSnapshot = snapshot;
    LinearLayoutManager layout = (LinearLayoutManager) mRecyclerView.getLayoutManager();
    int pos = layout == null ? -1 : layout.findFirstVisibleItemPosition();
    View row = pos < 0 ? null : layout.findViewByPosition(pos);
    // 已经向下滚动时，后台重排按同一条帖子恢复视口。
    int offset = row == null ? 0 : layout.getDecoratedTop(row) - layout.getPaddingTop();
    Topic anchor = !first && row != null && (pos > 0 || offset < 0) && pos < displayed.size()
        ? displayed.get(pos) : null;
    displayed.clear();
    BlockListManager blocks = BlockListManager.getInstance();
    boolean hideZero = Settings.getInstance().isHideZeroReply();
    int index = -1;
    String anchorId = anchor == null ? null : FeedSnapshot.id(anchor);
    for (Topic t : snapshot.sorted) {
      if (blocks.isBlocked(t.getAuthor(), t.getTitle())) continue;
      if (hideZero && ReadProgressManager.replyCountOf(t) <= 0) continue;
      if (anchorId != null && anchorId.equals(FeedSnapshot.id(t))) index = displayed.size();
      displayed.add(t);
    }
    mAdapter.notifyDataSetChanged();
    if (layout != null && !displayed.isEmpty()) {
      if (first || index >= 0) layout.scrollToPositionWithOffset(Math.max(index, 0), index < 0 ? 0 : offset);
    }
    if (displayed.isEmpty() && !snapshot.more) {
      showEmpty(snapshot.failed ? "信息流加载失败，下拉可以重试" : "当前没有可显示的帖子");
    } else {
      hideEmpty();
    }
  }

  private Observable<BoardPages> fetchPage(BoardPages part, int page, boolean preload) {
    Board board = part.board;
    return SMTHHelper.getInstance().wService
        .getBoardTopicsByPage(board.getBoardEngName(), String.valueOf(page))
        .subscribeOn(Schedulers.io())
        .flatMap(body -> {
          List<Topic> topics = SMTHHelper.ParseBoardTopicsFromWWW(body.string(), board.getBoardEngName());
          boolean crossed = false;
          long now = System.currentTimeMillis();
          int added = 0;
          for (Topic topic : topics) {
            if (topic.isCategory || topic.isSticky) continue;
            topic.setBoardEngName(board.getBoardEngName());
            topic.setBoardChsName(board.getBoardChsName());
            part.topics.add(topic);
            added++;
            if (preload && !crossed) crossed = FeedWindow.olderThanFourHours(topic.getReplyDate(), now);
          }
          part.more = preload && FeedWindow.needsNext(page, added, crossed);
          Log.d(TAG, "fetch " + board.getBoardEngName() + " page " + page
              + ": added=" + added + " crossed4h=" + crossed + " more=" + part.more);
          if (page > 1 && part.more) return fetchPage(part, page + 1, true);
          return Observable.just(part);
        })
        .onErrorReturn(error -> {
          // 翻页失败仍保留已加载内容。
          part.more = false;
          part.failed = true;
          Log.e(TAG, "fetch " + board.getBoardEngName() + " page " + page + " failed", error);
          if (com.zfdang.zsmth_android.helpers.LoginRecoveryHelper.isGuestError(error)) {
            part.guestError = true;
          }
          return part;
        });
  }

  private void showEmpty(String message) {
    if (mEmptyHint == null) {
      return;
    }
    mEmptyHint.setText(message);
    mEmptyHint.setVisibility(View.VISIBLE);
  }

  private void hideEmpty() {
    if (mEmptyHint != null) {
      mEmptyHint.setVisibility(View.GONE);
    }
  }

  private class FeedAdapter extends RecyclerView.Adapter<FeedAdapter.Holder> {

    class Holder extends RecyclerView.ViewHolder {
      final TextView title;
      final TextView board;
      final TextView author;
      final TextView reply;
      final TextView date;
      final ImageView attach;

      Holder(View itemView) {
        super(itemView);
        title = itemView.findViewById(R.id.feed_topic_title);
        board = itemView.findViewById(R.id.feed_topic_board);
        author = itemView.findViewById(R.id.feed_topic_author);
        reply = itemView.findViewById(R.id.feed_topic_reply);
        date = itemView.findViewById(R.id.feed_topic_date);
        attach = itemView.findViewById(R.id.feed_topic_attach);
      }

      void bind(final Topic topic) {
        title.setText(topic.getTitle());
        // 带附件（图片等）的帖子在标题右侧显示曲别针，与版面列表保持一致
        attach.setVisibility(topic.hasAttach() ? View.VISIBLE : View.GONE);

        String boardName = topic.getBoardChsName();
        if (TextUtils.isEmpty(boardName)) {
          boardName = topic.getBoardEngName();
        }
        board.setText(boardName);

        author.setText(topic.getAuthor());

        reply.setText(ReadProgressManager.replySpannable(topic, "回复 "));

        // 按什么排序就显示哪个时间，否则看起来像乱序
        if (Settings.getInstance().getFeedSortMode() == Settings.SORT_BY_LAST_REPLY
            && !TextUtils.isEmpty(topic.getReplyDate())) {
          date.setText(StringUtils.formatTopicDate(topic.getReplyDate()));
        } else {
          date.setText(StringUtils.formatTopicDate(topic.getPublishDate()));
        }

        itemView.setOnClickListener(new View.OnClickListener() {
          @Override public void onClick(View v) {
            if (getActivity() == null) {
              return;
            }
            Intent intent = new Intent(getActivity(), PostListActivity.class);
            intent.putExtra(SMTHApplication.TOPIC_OBJECT, topic);
            intent.putExtra(SMTHApplication.FROM_BOARD, SMTHApplication.FROM_BOARD_BOARD);
            startActivity(intent);
          }
        });
      }
    }

    @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
      View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_feed_topic, parent, false);
      return new Holder(view);
    }

    @Override public void onBindViewHolder(@NonNull Holder holder, int position) {
      holder.bind(displayed.get(position));
    }

    @Override public int getItemCount() {
      return displayed.size();
    }
  }
}
