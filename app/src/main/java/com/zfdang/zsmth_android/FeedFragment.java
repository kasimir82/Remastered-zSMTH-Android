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
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import com.zfdang.SMTHApplication;
import com.zfdang.zsmth_android.helpers.BlockListManager;
import com.zfdang.zsmth_android.helpers.ReadProgressManager;
import com.zfdang.zsmth_android.helpers.StringUtils;
import com.zfdang.zsmth_android.models.Board;
import com.zfdang.zsmth_android.models.Topic;
import com.zfdang.zsmth_android.newsmth.SMTHHelper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import io.reactivex.Observable;
import io.reactivex.ObservableSource;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.functions.Consumer;
import io.reactivex.functions.Function;
import io.reactivex.schedulers.Schedulers;
import okhttp3.ResponseBody;

/**
 * 信息流：把若干个收藏版面第一页的帖子合并到一起，按发布时间倒序展示。
 *
 * 抓取结果放在内存里，切页面回来不会重复请求；只有下拉刷新、改了来源版面、
 * 或超过 {@link #CACHE_TTL} 才会重新抓。
 */
public class FeedFragment extends Fragment {
  private static final String TAG = "FeedFragment";

  /** 内存缓存：切换标签页时不重复请求 */
  private static final List<Topic> FEED_TOPICS = new ArrayList<>();
  /** 刷新进度Toast(仅"按发帖时间"排序时显示)，复用实例避免多次show排队 */
  private Toast mProgressToast = null;
  private static long sLastLoadTime = 0L;
  private static String sCachedSignature = "";
  private static final long CACHE_TTL = 10 * 60 * 1000L;
  /** 信息流并发抓取的版数：4路并发 + 期间UTMP写保护(见WebviewCookieHandler) */
  private static final int MAX_CONCURRENCY = 2; // 降到2路并发，避免频繁请求被站方封IP
  /** 单个版面智能预读的页数上限 */
  private static final int FEED_SMART_LOAD_MAX_PAGES = 50;
  /** 智能预读的时间范围：最近 N 天（今天=0），超出即停止加载 */
  private static final int FEED_SMART_LOAD_DAYS = 2;

  private SwipeRefreshLayout mRefreshLayout;
  private RecyclerView mRecyclerView;
  private TextView mEmptyHint;
  private FeedAdapter mAdapter;
  private boolean mLoading = false;
  /** 排序切换时若正在加载，排队等当前加载完成后补一次强制刷新 */
  private boolean mPendingForceRefresh = false;
  private String mDisplayedSignature = "";
  /** 当前列表实际使用的排序方式，用于判断缓存是否还能直接复用 */
  private int mAppliedSortMode = -1;

  /** 登录成功后待补刷标记：冷启动刷新期间重登时，旧刷新会写入不完整数据，需补刷一次 */
  private static boolean sPendingReLoginRefresh = false;

  /** 登录成功时调用：丢弃旧会话下抓取的缓存，避免重登后仍显示空/脏数据 */
  public static void invalidateCache() {
    FEED_TOPICS.clear();
    sLastLoadTime = 0L;
    sCachedSignature = "";
    sPendingReLoginRefresh = true; // 标记需在新会话下补刷一次信息流
    Log.d(TAG, "invalidateCache: feed cache cleared after login, pending re-login refresh");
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
            sortTopics(FEED_TOPICS);
            mAppliedSortMode = which;
            if (mAdapter != null) {
              mAdapter.notifyDataSetChanged();
            }
            if (mRecyclerView != null) {
              mRecyclerView.scrollToPosition(0);
            }
            // 切换排序后强制自刷新一次：本地重排只基于旧数据，
            // 重新抓取各版面第一页拿到最新帖子/时间后再按新排序展示
            loadFeed(true);
          }
        })
        .setNegativeButton("取消", null)
        .show();
  }

  /** 按当前选择的排序方式重排，最后回复用回复时间，发表时间用发布时间 */
  private void sortTopics(List<Topic> topics) {
    final int mode = Settings.getInstance().getFeedSortMode();
    Collections.sort(topics, new Comparator<Topic>() {
      @Override public int compare(Topic lhs, Topic rhs) {
        if (mode == Settings.SORT_BY_LAST_REPLY) {
          return Long.compare(rhs.getReplySortKey(), lhs.getReplySortKey());
        }
        return Long.compare(rhs.getPublishSortKeyCached(), lhs.getPublishSortKeyCached());
      }
    });
    mAppliedSortMode = mode;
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

    return rootView;
  }

  @Override public void onResume() {
    super.onResume();
    if (!FeedConfig.getInstance().isEnabled()) {
      return;
    }
    // 冷启动门禁：等登录态确认(必要时重登成功)后才刷信息流，
    // 避免会话过期时服务端下发guest被刷新期拦截、cookie卡在假登录态导致死循环。
    com.zfdang.zsmth_android.helpers.LoginStateManager.waitForFeedRefresh(
        () -> loadFeed(false));
  }

  /** 标题栏的刷新按钮调用 */
  public void refreshFromMenu() {
    // 主动显示转圈，和手动下拉的反馈一致。
    // SwipeRefreshLayout.setRefreshing 不回调 OnRefreshListener，需显式 loadFeed。
    if (mRefreshLayout != null && !mRefreshLayout.isRefreshing()) {
      mRefreshLayout.setRefreshing(true);
    }
    loadFeed(true);
  }

  private String signatureOf(List<Board> boards) {
    StringBuilder builder = new StringBuilder();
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

  private void loadFeed(boolean force) {
    if (mLoading) {
      // 主动刷新(force=true)被进行中的自动加载挡住 → 排队，加载完成后补刷一次
      if (force) mPendingForceRefresh = true;
      finishRefresh();
      return;
    }
    // 登录成功后进来(如冷启动门禁放行)：消费补刷标记，本次就当强制刷新，重新抓新会话数据
    if (sPendingReLoginRefresh) {
      sPendingReLoginRefresh = false;
      force = true;
      Log.d(TAG, "loadFeed: consuming pending re-login refresh -> force=true");
    }

    final List<Board> boards = FeedConfig.getInstance().getBoards();
    final String signature = signatureOf(boards);

    if (boards.isEmpty()) {
      FEED_TOPICS.clear();
      sCachedSignature = signature;
      mDisplayedSignature = signature;
      if (mAdapter != null) {
        mAdapter.notifyDataSetChanged();
      }
      showEmpty("还没有选择信息来源\n请到「我的 → 设置 → 信息流设置」里勾选要汇总的版面");
      finishRefresh();
      return;
    }

    boolean cacheValid = !force && signature.equals(sCachedSignature) && !FEED_TOPICS.isEmpty()
        && System.currentTimeMillis() - sLastLoadTime < CACHE_TTL;
    if (cacheValid) {
      // 排序方式可能刚改过，缓存里的顺序要跟着变
      if (mAppliedSortMode != Settings.getInstance().getFeedSortMode()) {
        sortTopics(FEED_TOPICS);
      }
      mDisplayedSignature = signature;
      mAdapter.notifyDataSetChanged();
      // 缓存分支主要是从帖子返回时的 onResume 自动加载：
      // 这里不能滚到顶，要保留用户之前的浏览位置（只有双击刷新才归零）。
      hideEmpty();
      finishRefresh();
      return;
    }

    mLoading = true;
    mGuestErrorInBoard = false; // 每次刷新重置"某版面未登录"标记
    if (mEmptyHint != null) {
      mEmptyHint.setVisibility(View.GONE);
    }

    // 刷新进度Toast：仅"按发帖时间"排序时显示(该模式要多页预读+本地重排，耗时更久)
    final boolean showProgress = Settings.getInstance().getFeedSortMode()
        == Settings.SORT_BY_PUBLISH_TIME;
    final AtomicInteger doneBoards = new AtomicInteger(0);
    final int totalBoards = boards.size();
    if (showProgress && getActivity() != null) {
      mProgressToast = Toast.makeText(getActivity(),
          "正在刷新 0/" + totalBoards + " 版面...", Toast.LENGTH_SHORT);
      mProgressToast.show();
    }

    // 2路并发抓取(降低请求频率防封IP)：仅刷新期间拦服务端guest cookie，结束后放行
    com.zfdang.zsmth_android.WebviewCookieHandler.setBlockGuestDuringFeed(true);
    Observable.fromIterable(boards)
        .flatMap(new Function<Board, ObservableSource<List<Topic>>>() {
          @Override public ObservableSource<List<Topic>> apply(Board board) {
            return fetchBoardTopics(board)
                // 每个版面抓完(IO线程完成)后切主线程更新进度Toast
                .doOnNext(topics -> {
                  if (showProgress) {
                    final int done = doneBoards.incrementAndGet();
                    if (getActivity() != null) {
                      getActivity().runOnUiThread(() -> {
                        if (mProgressToast != null) {
                          mProgressToast.setText("正在刷新 " + done + "/" + totalBoards + " 版面...");
                          mProgressToast.show();
                        }
                      });
                    }
                  }
                });
          }
        }, MAX_CONCURRENCY)
        .toList()
        .subscribeOn(Schedulers.io())
        .observeOn(AndroidSchedulers.mainThread())
        .subscribe(new Consumer<List<List<Topic>>>() {
          @Override public void accept(List<List<Topic>> parts) {
            mLoading = false;
            com.zfdang.zsmth_android.WebviewCookieHandler.setBlockGuestDuringFeed(false);
            if (showProgress && mProgressToast != null && getActivity() != null) {
              mProgressToast.setText("刷新完成，共 " + mergedTopicCount(parts) + " 帖");
              mProgressToast.show();
            }

            List<Topic> merged = new ArrayList<>();
            for (List<Topic> part : parts) {
              if (part != null && part.size() > 0) {
                for (Topic topic : part) {
                  // 信息流直接合并了抓取结果，没走 TopicListContent.addBoardTopic，
                  // 所以要在这里手动套用同一套作者/关键词屏蔽规则
                  if (topic != null && !BlockListManager.getInstance()
                      .isBlocked(topic.getAuthor(), topic.getTitle())) {
                    // 隐藏0回复帖子开关(默认关闭)，与排序方式无关
                    if (Settings.getInstance().isHideZeroReply()
                        && com.zfdang.zsmth_android.helpers.ReadProgressManager.replyCountOf(topic) <= 0) {
                      continue;
                    }
                    merged.add(topic);
                  }
                }
              }
            }
            // 按当前选择的排序方式合并，最新的在最上面
            sortTopics(merged);

            FEED_TOPICS.clear();
            FEED_TOPICS.addAll(merged);
            sLastLoadTime = System.currentTimeMillis();
            sCachedSignature = signature;
            mDisplayedSignature = signature;

            if (mAdapter != null) {
              mAdapter.notifyDataSetChanged();
            }
            // 网络分支是整表重抓+重排(FEED_TOPICS.clear+addAll)，旧滚动位置已失效，
            // 无论 force 与否都必须滚回顶部(缓存分支才保留浏览位置)。
            // scrollToPositionWithOffset(0,0) 比 scrollToPosition(0) 更可靠地严格对齐视口顶部。
            // post 到下一帧，等 notifyDataSetChanged 的布局完成后再滚，确保位置生效。
            if (mRecyclerView != null && mRecyclerView.getLayoutManager()
                instanceof androidx.recyclerview.widget.LinearLayoutManager) {
              mRecyclerView.post(() -> ((androidx.recyclerview.widget.LinearLayoutManager)
                  mRecyclerView.getLayoutManager()).scrollToPositionWithOffset(0, 0));
            }
            if (merged.isEmpty()) {
              showEmpty("所选版面暂时没有取到内容，下拉可以重试");
            } else {
              hideEmpty();
            }
            finishRefresh();
            // 某版面(如 NewExpress)403 未登录但其它版面成功：也触发自动登录
            if (mGuestErrorInBoard) {
              mGuestErrorInBoard = false;
              com.zfdang.zsmth_android.helpers.LoginRecoveryHelper.handleGuestError(
                  getActivity(), "feed-board", () -> loadFeed(true));
              return;
            }
            // 排序切换等主动刷新曾被挡住：当前加载已完成，补做一次强制刷新
            if (mPendingForceRefresh) {
              mPendingForceRefresh = false;
              loadFeed(true);
            } else if (sPendingReLoginRefresh) {
              // 本次刷新期间发生了重新登录：刚写入的缓存来自旧会话，立即用新会话补刷
              sPendingReLoginRefresh = false;
              Log.d(TAG, "loadFeed: re-login happened during refresh -> reload with new session");
              loadFeed(true);
            }
          }
        }, new Consumer<Throwable>() {
          @Override public void accept(Throwable throwable) {
            mLoading = false;
            com.zfdang.zsmth_android.WebviewCookieHandler.setBlockGuestDuringFeed(false);
            // 未登录/需验证：统一自动恢复登录（自动填表+停在极验处）
            if (com.zfdang.zsmth_android.helpers.LoginRecoveryHelper.isGuestError(throwable)) {
              com.zfdang.zsmth_android.helpers.LoginRecoveryHelper.handleGuestError(
                  getActivity(), "feed", () -> loadFeed(true));
              finishRefresh();
              return;
            }
            if (showProgress && mProgressToast != null && getActivity() != null) {
              mProgressToast.setText("刷新失败，下拉可重试");
              mProgressToast.show();
            }
            Log.e(TAG, "loadFeed: " + Log.getStackTraceString(throwable));
            showEmpty("信息流加载失败，下拉可以重试");
            finishRefresh();
            if (mPendingForceRefresh) {
              mPendingForceRefresh = false;
              loadFeed(true);
            } else if (sPendingReLoginRefresh) {
              sPendingReLoginRefresh = false;
              Log.d(TAG, "loadFeed: re-login happened during failed refresh -> reload");
              loadFeed(true);
            }
          }
        });
  }

  /** 统计各版面抓取结果的帖子总数(用于完成提示) */
  private int mergedTopicCount(List<List<Topic>> parts) {
    int n = 0;
    if (parts != null) {
      for (List<Topic> part : parts) {
        if (part != null) n += part.size();
      }
    }
    return n;
  }

  /** 本次刷新期间是否有版面因"未登录/需验证"失败（如 NewExpress 403） */
  private volatile boolean mGuestErrorInBoard = false;

  /** 单个版面：按智能预读策略串行加载多页（含当天就继续，到上限或无当天就停） */
  private Observable<List<Topic>> fetchBoardTopics(final Board board) {
    final boolean byReply = Settings.getInstance().getFeedSortMode() == Settings.SORT_BY_LAST_REPLY;
    // 按回复排序：服务端已按最后回复倒序，每个版面只读第一页即可，不预读多页
    // 按发帖排序：服务端是按回复排的，才需要预读多页后本地重排
    final boolean preload = !byReply;
    return fetchBoardPagesRecursive(board, 1, new ArrayList<Topic>(), byReply, preload)
        .onErrorReturn(new Function<Throwable, List<Topic>>() {
          @Override public List<Topic> apply(Throwable throwable) {
            Log.e(TAG, "fetch " + board.getBoardEngName() + ": " + throwable.getMessage());
            // 某版面(如 NewExpress)返回 403 未登录：即使其它版面成功，也要触发自动登录
            if (com.zfdang.zsmth_android.helpers.LoginRecoveryHelper.isGuestError(throwable)) {
              Log.w(TAG, "fetch " + board.getBoardEngName() + ": guest error -> need auto login");
              mGuestErrorInBoard = true;
            }
            return new ArrayList<>();
          }
        });
  }

  /** 串行加载第 page 页，累积到 accumulated；preload=false 时只读这一页 */
  private Observable<List<Topic>> fetchBoardPagesRecursive(final Board board, final int page,
      final List<Topic> accumulated, final boolean byReply, final boolean preload) {
    return SMTHHelper.getInstance().wService.getBoardTopicsByPage(board.getBoardEngName(), String.valueOf(page))
        .subscribeOn(Schedulers.io())
        .flatMap(new Function<ResponseBody, ObservableSource<List<Topic>>>() {
          @Override public ObservableSource<List<Topic>> apply(ResponseBody responseBody) throws Exception {
            List<Topic> pageTopics = SMTHHelper.ParseBoardTopicsFromWWW(responseBody.string());
            boolean hasToday = false;
            int added = 0;
            for (Topic topic : pageTopics) {
              if (topic.isCategory || topic.isSticky) continue; // 舍弃分页符与置顶
              topic.setBoardEngName(board.getBoardEngName());
              topic.setBoardChsName(board.getBoardChsName());
              accumulated.add(topic);
              added++;
              if (topic.isWithinLastDays(FEED_SMART_LOAD_DAYS, byReply)) hasToday = true;
            }
            Log.d(TAG, "fetch " + board.getBoardEngName() + " page " + page
                + ": added=" + added + " hasToday=" + hasToday + " byReply=" + byReply
                + " preload=" + preload);
            if (preload && page < FEED_SMART_LOAD_MAX_PAGES && hasToday) {
              return fetchBoardPagesRecursive(board, page + 1, accumulated, byReply, preload);
            }
            Log.d(TAG, "fetch " + board.getBoardEngName() + " stop at page " + page
                + " total=" + accumulated.size());
            return Observable.just(accumulated);
          }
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
      holder.bind(FEED_TOPICS.get(position));
    }

    @Override public int getItemCount() {
      return FEED_TOPICS.size();
    }
  }
}
