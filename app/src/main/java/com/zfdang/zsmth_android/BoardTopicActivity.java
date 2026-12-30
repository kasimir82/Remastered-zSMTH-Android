package com.zfdang.zsmth_android;

import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;

import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.appcompat.widget.Toolbar;

import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.Toast;

import com.jude.swipbackhelper.SwipeBackHelper;
import com.zfdang.SMTHApplication;
import com.zfdang.zsmth_android.helpers.AjaxErrorHelper;
import com.zfdang.zsmth_android.helpers.DiagLogger;
import com.zfdang.zsmth_android.helpers.RecyclerViewUtil;
import com.zfdang.zsmth_android.listeners.EndlessRecyclerOnScrollListener;
import com.zfdang.zsmth_android.listeners.OnTopicFragmentInteractionListener;
import com.zfdang.zsmth_android.models.Board;
import com.zfdang.zsmth_android.models.ComposePostContext;
import com.zfdang.zsmth_android.models.Topic;
import com.zfdang.zsmth_android.models.TopicListContent;
import com.zfdang.zsmth_android.newsmth.AjaxResponse;
import com.zfdang.zsmth_android.newsmth.SMTHHelper;

import io.reactivex.ObservableSource;
import io.reactivex.annotations.NonNull;
import io.reactivex.disposables.Disposable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import okhttp3.ResponseBody;
import io.reactivex.Observable;
import io.reactivex.Observer;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.functions.Function;
import io.reactivex.schedulers.Schedulers;

/**
 * An activity representing a list of Topics. This activity
 * has different presentations for handset and tablet-size devices. On
 * handsets, the activity presents a list of items, which when touched,
 * lead to a {@link PostListActivity} representing
 * item details. On tablets, the activity presents the list of items and
 * item details side-by-side using two vertical panes.
 */
public class BoardTopicActivity extends SMTHBaseActivity
        implements OnTopicFragmentInteractionListener, SwipeRefreshLayout.OnRefreshListener, PopupSearchWindow.SearchInterface {

    /**
     * Whether or not the activity is in two-pane mode, i.e. running on a tablet
     * device.
     */

    private final String TAG = "BoardTopicActivity";

    private Board mBoard = null;
    private final TopicListContent boardContent = new TopicListContent();
    private final io.reactivex.disposables.SerialDisposable listRequest =
        new io.reactivex.disposables.SerialDisposable();
    private boolean loadingPage;

    private int mCurrentPageNo = 1;
    private int LOAD_MORE_THRESHOLD = 1;

    // 全局排序：串行加载页的上限，防止超大版面(如616页)请求过多
    private static final int MAX_PAGES_FOR_GLOBAL_SORT = 50;
    // 智能预读的时间范围：最近 N 天（今天=0），超出即停止加载
    private static final int SMART_LOAD_DAYS = 2;
    private boolean mLoadingAllForSort = false;
    private boolean mTotalPagesReachedLimit = false;

    private SwipeRefreshLayout mSwipeRefreshLayout = null;
    private long mLastFavoriteTabTap = 0; // 双击收藏夹tab刷新的时间窗
    private static final long FAVORITE_DOUBLE_TAP_INTERVAL = 500L;
    private EndlessRecyclerOnScrollListener mScrollListener = null;
    private RecyclerView mRecyclerView = null;

    private Settings mSetting;

    private boolean isSearchMode = false;
    /** 是否进过帖子详情页；从帖子返回时onResume需刷新列表以更新阅读进度(蓝色回复数) */
    private boolean hasEnteredPost = false;

    @Override
    protected void onDestroy() {
        listRequest.dispose();
        super.onDestroy();
        SwipeBackHelper.onDestroy(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 从帖子详情返回时刷新列表：replySpannable 依赖阅读进度，
        // 不重新bind的话回复数不会变成蓝色"已读+新增"。首次进入不刷新(数据由onCreate加载)。
        if (hasEnteredPost && mRecyclerView != null && mRecyclerView.getAdapter() != null) {
            mRecyclerView.getAdapter().notifyDataSetChanged();
            hasEnteredPost = false;
        }
    }

    @Override
    protected void onPostCreate(Bundle savedInstanceState) {
        super.onPostCreate(savedInstanceState);
        SwipeBackHelper.onPostCreate(this);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == ComposePostActivity.COMPOSE_ACTIVITY_REQUEST_CODE) {
            // returned from compose activity
            // ideally, we should also check the resultCode
            refreshBoard();
        } else if (com.zfdang.zsmth_android.helpers.LoginRecoveryHelper.isLoginResult(requestCode)) {
            // 从统一登录恢复页返回(无论成功取消)：重新加载版面
            refreshBoard();
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    private void handleBackAction() {
        if (isSearchMode) {
            onRefresh();
        } else {
            finish();
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { handleBackAction(); }
        });
        SwipeBackHelper.onCreate(this);

        setContentView(R.layout.activity_board_topic);
        setupBottomNavigation();

        Toolbar toolbar = (Toolbar) findViewById(R.id.board_topic_toolbar);
        setSupportActionBar(toolbar);
        assert toolbar != null;
        toolbar.setTitle(getTitle());

        mSetting = Settings.getInstance();

        // enable pull down to refresh（原生转圈 SwipeRefreshLayout，与信息流/热门一致）
        mSwipeRefreshLayout = findViewById(R.id.swipeRefreshLayout);
        if (mSwipeRefreshLayout == null) throw new AssertionError();
        mSwipeRefreshLayout.setOnRefreshListener(this);

        mRecyclerView = (RecyclerView) findViewById(R.id.board_topic_list);
        assert mRecyclerView != null;
        mRecyclerView.setItemAnimator(new DefaultItemAnimator());
        mRecyclerView.addItemDecoration(new DividerItemDecoration(this, LinearLayoutManager.VERTICAL, 0));
        LinearLayoutManager linearLayoutManager = new WrapContentLinearLayoutManager(this);
        mRecyclerView.setLayoutManager(linearLayoutManager);
        mRecyclerView.setAdapter(new BoardTopicRecyclerViewAdapter(boardContent.BOARD_TOPICS, this));

        // enable endless loading
        mScrollListener = new EndlessRecyclerOnScrollListener(linearLayoutManager) {
            @Override
            public void onLoadMore(int current_page) {
                // do something...
                loadMoreItems();
            }
        };
        mRecyclerView.addOnScrollListener(mScrollListener);

        // Show the Up button in the action bar.
        ActionBar actionBar = getSupportActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(true);
        }

        // get Board information from launcher
        Intent intent = getIntent();
        Board board = intent.getParcelableExtra(SMTHApplication.BOARD_OBJECT);
        assert board != null;
        if (mBoard == null || !mBoard.getBoardEngName().equals(board.getBoardEngName())) {
            mBoard = board;
            boardContent.clearBoardTopics();
            mCurrentPageNo = 1;
        }

        updateTitle();

        if (boardContent.BOARD_TOPICS.size() == 0) {
            // only load boards on the first time
            // 按回复排序：服务端已按最后回复倒序，直接普通分页加载即可
            // 按发帖排序：服务端是按回复排的，才需要预读多页后本地全局重排
            if (!isSearchMode && mSetting.getTopicSortMode() == Settings.SORT_BY_PUBLISH_TIME) {
                loadAllPagesAndSortGlobally();
            } else {
                RefreshBoardTopicsWithoutClear();
            }
        }
    }

    public void updateTitle() {
        String title = mBoard.getBoardChsName();
        setTitle(title + " - 主题列表");
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == android.R.id.home) {
            onBackPressed();
            return true;
        } else if (id == R.id.board_topic_action_sticky) {
            mSetting.toggleShowSticky();
            this.refreshBoard();
        } else if (id == R.id.board_topic_action_refresh) {
            this.refreshBoard();
        } else if (id == R.id.board_topic_action_newpost) {
            ComposePostContext postContext = new ComposePostContext();
            postContext.setBoardEngName(mBoard.getBoardEngName());
            postContext.setComposingMode(ComposePostContext.MODE_NEW_POST);

            Intent intent = new Intent(this, ComposePostActivity.class);
            intent.putExtra(SMTHApplication.COMPOSE_POST_CONTEXT, postContext);
            startActivityForResult(intent, ComposePostActivity.COMPOSE_ACTIVITY_REQUEST_CODE);
        } else if (id == R.id.board_topic_action_sort) {
            showSortModeDialog();
        } else if (id == R.id.board_topic_action_search) {
            PopupSearchWindow popup = new PopupSearchWindow();
            popup.initPopupWindow(this);
            popup.showAtLocation(mRecyclerView, Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL, 0, 0);
        } else if (id == R.id.board_topic_action_favorite) {
            final String boardName = this.mBoard.getBoardEngName();
            SMTHHelper helper = SMTHHelper.getInstance();
            helper.wService.manageFavoriteBoard("0", "ab", boardName)
                    .subscribeOn(Schedulers.io())
                    .observeOn(AndroidSchedulers.mainThread())
                    .subscribe(new Observer<AjaxResponse>() {
                        @Override
                        public void onSubscribe(@NonNull Disposable disposable) {

                        }

                        @Override
                        public void onNext(@NonNull AjaxResponse ajaxResponse) {
                            Log.d(TAG, "onNext: " + ajaxResponse.toString());
                            DiagLogger.log("Favorite",
                                    ajaxResponse.getAjax_st() == AjaxResponse.AJAX_RESULT_OK ? "ADD_OK" : "ADD_FAIL",
                                    ajaxResponse.getAjax_st() == AjaxResponse.AJAX_RESULT_OK ? DiagLogger.PASS : DiagLogger.FAIL,
                                    "board=" + boardName + " " + ajaxResponse.getAjax_code() + " " + ajaxResponse.getAjax_msg());
                            if (ajaxResponse.getAjax_st() == AjaxResponse.AJAX_RESULT_OK) {
                                Toast.makeText(BoardTopicActivity.this, ajaxResponse.getAjax_msg() + "\n请手动刷新收藏夹！", Toast.LENGTH_SHORT).show();
                            } else {
                                showFavoriteError(ajaxResponse.getAjax_code(), ajaxResponse.getAjax_msg());
                            }

                        }

                        @Override
                        public void onError(@NonNull Throwable e) {
                            DiagLogger.log("Favorite", "ADD_ERROR", DiagLogger.FAIL,
                                    "board=" + boardName + " " + e);
                            // 新版服务端对"已收藏"等非 2xx 业务失败返回 409 + AjaxResponse JSON；
                            // Retrofit 会直接走 onError，这里要把服务端消息还原出来。
                            AjaxResponse errorResponse = AjaxErrorHelper.parse(e);
                            if (errorResponse != null) {
                                DiagLogger.log("Favorite", "ADD_ERROR_BODY", DiagLogger.FAIL,
                                        "board=" + boardName + " " + errorResponse.getAjax_code() + " " + errorResponse.getAjax_msg());
                                showFavoriteError(errorResponse.getAjax_code(), errorResponse.getAjax_msg());
                            } else {
                                Toast.makeText(BoardTopicActivity.this,
                                        "收藏版面失败！\n" + AjaxErrorHelper.message(e, null), Toast.LENGTH_LONG).show();
                            }
                        }

                        @Override
                        public void onComplete() {

                        }
                    });
        }
        return super.onOptionsItemSelected(item);
    }

    /** 收藏失败提示：0501=服务端判定该版面已在收藏夹中，直接给友好提示，不弹异常堆栈。 */
    private void showFavoriteError(String code, String msg) {
        String text;
        if ("0501".equals(code)) {
            text = "该版面已在收藏夹中";
        } else {
            text = TextUtils.isEmpty(msg) ? "收藏版面失败！" : "收藏版面失败！\n" + msg;
        }
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        // Inflate the menu; this adds items to the action bar if it is present.
        getMenuInflater().inflate(R.menu.board_topic_menu, menu);
        return true;
    }

    /**
     * 双击底栏「收藏夹」tab 刷新当前版面（此处一定是单独版面页，不是所有版面列表）。
     * 与 MainActivity 双击信息流刷新同款 500ms 时间窗。
     */
    @Override protected void onBottomNavItemReselected(int itemId) {
        if (itemId != R.id.nav_favorite) return;
        long now = System.currentTimeMillis();
        if (now - mLastFavoriteTabTap < FAVORITE_DOUBLE_TAP_INTERVAL) {
            mLastFavoriteTabTap = 0;
            // SwipeRefreshLayout.setRefreshing 不回调 OnRefreshListener，需显式调 onRefresh()
            if (mSwipeRefreshLayout != null) mSwipeRefreshLayout.setRefreshing(true);
            onRefresh();
        } else {
            mLastFavoriteTabTap = now;
        }
    }

    public void clearLoadingHints() {
        dismissProgress();

        if (mSwipeRefreshLayout != null && mSwipeRefreshLayout.isRefreshing()) {
            mSwipeRefreshLayout.setRefreshing(false);  // 收起转圈
        }

        if (mScrollListener != null) {
            mScrollListener.setLoading(false);
        }
    }

    // load topics from next page, without alert
    public void loadMoreItems() {
        if (loadingPage || isSearchMode || (mSwipeRefreshLayout != null && mSwipeRefreshLayout.isRefreshing()) || pDialog.isShowing()) {
            return;
        }
        // 按发帖排序是一次性全局排序(无分页符)，禁用分页加载；
        // 按回复排序走普通分页，允许上拉加载下一页
        if (mLoadingAllForSort || mGlobalSortMode) {
            return;
        }

        loadBoardPage(boardContent.BOARD_TOPICS.isEmpty() ? 1 : mCurrentPageNo + 1);
    }

    @Override
    public void onRefresh() {
        if (isSearchMode) {
            boardContent.clearBoardTopics();
            mRecyclerView.getAdapter().notifyDataSetChanged();
        }
        isSearchMode = false;
        if (mSetting.getTopicSortMode() == Settings.SORT_BY_PUBLISH_TIME) {
            loadAllPagesAndSortGlobally();
        } else {
            loadBoardPage(1);
        }
    }

    private void refreshBoard() {
        if (mSetting.getTopicSortMode() == Settings.SORT_BY_PUBLISH_TIME) {
            isSearchMode = false;
            loadAllPagesAndSortGlobally();
        } else {
            RefreshBoardTopicFromPageOne();
        }
    }

    public void RefreshBoardTopicFromPageOne() {
        showProgress("刷新版面文章...");
        loadBoardPage(1);
    }

    public void RefreshBoardTopicsWithoutClear() {
        showProgress("加载版面文章...");
        loadBoardPage(mCurrentPageNo);
    }

    private void loadBoardPage(int page) {
        isSearchMode = false;
        mLoadingAllForSort = false;
        loadingPage = true;
        String board = mBoard.getBoardEngName();
        listRequest.set(SMTHHelper.getInstance().wService.getBoardTopicsByPage(board, Integer.toString(page))
            .subscribeOn(Schedulers.io())
            .map(body -> SMTHHelper.ParseBoardTopicsFromWWW(body.string(), board))
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe(topics -> {
                loadingPage = false;
                mGlobalSortMode = false;
                mCurrentPageNo = page;
                if (page == 1) boardContent.clearBoardTopics();
                int start = boardContent.BOARD_TOPICS.size();
                boardContent.addBoardTopic(new Topic("第 " + page + " 页"), board);
                for (Topic topic : topics) {
                    if (!topic.isSticky || mSetting.isShowSticky()) boardContent.addBoardTopic(topic, board);
                }
                if (page == 1) mRecyclerView.getAdapter().notifyDataSetChanged();
                else mRecyclerView.getAdapter().notifyItemRangeInserted(start, boardContent.BOARD_TOPICS.size() - start);
                clearLoadingHints();
            }, error -> boardLoadFailed(page, error)));
    }

    private void boardLoadFailed(int page, Throwable error) {
        loadingPage = false;
        mLoadingAllForSort = false;
        clearLoadingHints();
        if (com.zfdang.zsmth_android.helpers.LoginRecoveryHelper.isGuestError(error)) {
            com.zfdang.zsmth_android.helpers.LoginRecoveryHelper.handleGuestError(
                this, "board", this::refreshBoard);
        } else {
            Toast.makeText(this, "加载第 " + page + " 页失败，请重试", Toast.LENGTH_LONG).show();
        }
    }

    /**
     * 按发表时间全局排序：串行加载全部页(有上限)，舍弃分页符，全局按发帖时间倒序。
     * 先加载第1页拿到总页数，再逐页追加到临时列表，全部完成后一次性替换列表。
     */
    // 加载全部页全局排序用的状态
    private List<Topic> mSortAllTopics;
    private int mSortTotalPages;
    private boolean mSortByReply; // true=按回复时间, false=按发帖时间
    private final java.util.Set<String> sortedIds = new java.util.HashSet<>();
    private boolean mGlobalSortMode = false; // 当前列表是否为全局排序(无分页符)结果

    /**
     * 全局排序入口：串行加载页（有上限 + 智能停止），舍弃分页符，按当前排序模式全局排序。
     * 智能停止：某一页已不含「当天」的对应时间（发帖排序看发帖时间，回复排序看回复时间）时停止。
     */
    private void loadAllPagesAndSortGlobally() {
        if (mLoadingAllForSort || isSearchMode || mBoard == null) return;
        mLoadingAllForSort = true;
        loadingPage = false;
        sortedIds.clear();
        mTotalPagesReachedLimit = false;
        mSortByReply = mSetting.getTopicSortMode() == Settings.SORT_BY_LAST_REPLY;
        mSortAllTopics = new ArrayList<>();
        mSortTotalPages = 1;
        showProgress("加载帖子 0/1 页...");
        loadSortPage(1);
    }

    /** 解析与时间缓存读写均在 IO 线程完成，每一页只提交一次结果。 */
    private void loadSortPage(final int page) {
        String board = mBoard.getBoardEngName();
        listRequest.set(SMTHHelper.getInstance().wService.getBoardTopicsByPage(board, Integer.toString(page))
            .subscribeOn(Schedulers.io())
            .map(body -> {
                String response = body.string();
                List<Topic> topics = SMTHHelper.ParseBoardTopicsFromWWW(response, board);
                int total = page == 1 ? SMTHHelper.parseBoardTotalPages(response) : 0;
                return new android.util.Pair<>(total, topics);
            })
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe(result -> {
                if (page == 1) {
                    mTotalPagesReachedLimit = result.first > MAX_PAGES_FOR_GLOBAL_SORT;
                    mSortTotalPages = Math.min(result.first, MAX_PAGES_FOR_GLOBAL_SORT);
                }
                boolean recent = false;
                for (Topic t : result.second) {
                    if (t.isCategory) continue;
                    if (!t.isSticky && t.isWithinLastDays(SMART_LOAD_DAYS, mSortByReply)) recent = true;
                    if (TopicListContent.isTopicBlocked(t, board)) continue;
                    if (!android.text.TextUtils.isEmpty(t.getTopicID()) && !sortedIds.add(t.getTopicID())) continue;
                    t.setBoardEngName(board);
                    mSortAllTopics.add(t);
                }
                if (page < mSortTotalPages && recent) {
                    showProgress("加载帖子 " + page + "/" + mSortTotalPages + " 页...");
                    loadSortPage(page + 1);
                } else {
                    mTotalPagesReachedLimit &= page >= mSortTotalPages;
                    finishGlobalSort(mSortAllTopics);
                }
            }, error -> boardLoadFailed(page, error)));
    }

    /** 全局排序完成：置顶帖在前，其余按当前排序模式全局倒序，一次性替换列表 */
    private void finishGlobalSort(List<Topic> allTopics) {
        clearLoadingHints();
        mGlobalSortMode = true;
        mLoadingAllForSort = false;

        List<Topic> sticky = new ArrayList<>();
        List<Topic> normal = new ArrayList<>();
        boolean showSticky = mSetting.isShowSticky();
        for (Topic t : allTopics) {
            if (t.isSticky) {
                if (showSticky) sticky.add(t); // 隐藏置顶时不加入列表
            } else {
                normal.add(t);
            }
        }
        final boolean byReply = mSortByReply;
        Collections.sort(normal, new Comparator<Topic>() {
            @Override public int compare(Topic lhs, Topic rhs) {
                long lk = byReply ? lhs.getReplySortKey() : lhs.getPublishSortKeyCached();
                long rk = byReply ? rhs.getReplySortKey() : rhs.getPublishSortKeyCached();
                return Long.compare(rk, lk);
            }
        });

        List<Topic> finalList = new ArrayList<>();
        finalList.addAll(sticky);
        finalList.addAll(normal);

        boardContent.clearBoardTopics();
        boardContent.BOARD_TOPICS.addAll(finalList);
        if (mRecyclerView.getAdapter() != null) {
            mRecyclerView.getAdapter().notifyDataSetChanged();
        }
        String hint = (mTotalPagesReachedLimit ? "（已达加载上限）" : "");
        String modeName = mSortByReply ? "回复时间" : "发表时间";
        Toast.makeText(this, "已加载 " + finalList.size() + " 帖并按" + modeName + "排序" + hint, Toast.LENGTH_SHORT).show();
    }

    private void sortTopicsRange(List<Topic> topics, int from, int to) {
        if (to - from < 2) {
            return;
        }
        List<Topic> sticky = new ArrayList<>();
        List<Topic> normal = new ArrayList<>();
        for (int i = from; i < to; i++) {
            Topic topic = topics.get(i);
            if (topic.isSticky) {
                sticky.add(topic);
            } else {
                normal.add(topic);
            }
        }
        // Collections.sort 是稳定排序，同一天的帖子保持服务端返回的先后顺序
        Collections.sort(normal, new Comparator<Topic>() {
            @Override public int compare(Topic lhs, Topic rhs) {
                return Long.compare(rhs.getPublishSortKeyCached(), lhs.getPublishSortKeyCached());
            }
        });
        int index = from;
        for (Topic topic : sticky) {
            topics.set(index++, topic);
        }
        for (Topic topic : normal) {
            topics.set(index++, topic);
        }
    }

    private void showSortModeDialog() {
        if (isSearchMode) {
            Toast.makeText(this, "搜索结果本身就是按时间倒序的", Toast.LENGTH_SHORT).show();
            return;
        }
        final String[] modes = { "最后回复", "发表时间" };
        int checked = mSetting.getTopicSortMode();
        if (checked < 0 || checked >= modes.length) {
            checked = Settings.SORT_BY_LAST_REPLY;
        }

        new AlertDialog.Builder(this)
            .setTitle("排序方式")
            .setSingleChoiceItems(modes, checked, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    dialog.dismiss();
                    if (which == mSetting.getTopicSortMode()) {
                        return;
                    }
                    mSetting.setTopicSortMode(which);
                    if (which == Settings.SORT_BY_PUBLISH_TIME) {
                        // 按发帖排序：预读多页后本地全局重排
                        mTotalPagesReachedLimit = false;
                        loadAllPagesAndSortGlobally();
                    } else {
                        // 切回最后回复：服务端已按回复倒序，重新取第一页恢复分页即可
                        RefreshBoardTopicFromPageOne();
                    }
                }
            })
            .setNegativeButton("取消", null)
            .show();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (Settings.getInstance().isVolumeKeyScroll() && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            RecyclerViewUtil.ScrollRecyclerViewByKey(mRecyclerView, keyCode);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    // http://stackoverflow.com/questions/4500354/control-volume-keys
    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        // disable the beep sound when volume up/down is pressed
        if (Settings.getInstance().isVolumeKeyScroll() && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    @Override
    public void onTopicFragmentInteraction(Topic item) {
        if (item.isCategory) return;
        Intent intent = new Intent(this, PostListActivity.class);
        item.setBoardEngName(mBoard.getBoardEngName());
        item.setBoardChsName(mBoard.getBoardChsName());
        intent.putExtra(SMTHApplication.TOPIC_OBJECT, item);
        intent.putExtra(SMTHApplication.FROM_BOARD, SMTHApplication.FROM_BOARD_BOARD);
        hasEnteredPost = true;
        startActivity(intent);
    }

    @Override
    public void OnSearchAction(String keyword, String author, boolean elite, boolean attachment) {

        isSearchMode = true;
        loadingPage = false;
        mLoadingAllForSort = false;
        showProgress("加载搜索结果...");

        boardContent.BOARD_TOPICS.clear();
        mRecyclerView.getAdapter().notifyDataSetChanged();

        String eliteStr = null;
        if (elite) eliteStr = "on";

        String attachmentStr = null;
        if (attachment) attachmentStr = "on";

        String board = mBoard.getBoardEngName();
        listRequest.set(SMTHHelper.getInstance().wService.searchTopicInBoard(keyword, author, eliteStr, attachmentStr, board)
            .subscribeOn(Schedulers.io())
            .map(body -> SMTHHelper.ParseSearchResultFromWWW(body.string()))
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe(topics -> {
                boardContent.addBoardTopic(new Topic("搜索模式 - 下拉或按返回键退出搜索模式"), board);
                for (Topic topic : topics) boardContent.addBoardTopic(topic, board);
                mRecyclerView.getAdapter().notifyDataSetChanged();
                clearLoadingHints();
            }, error -> {
                clearLoadingHints();
                Toast.makeText(this, "加载搜索结果失败，请重试", Toast.LENGTH_LONG).show();
            }));
    }
}
