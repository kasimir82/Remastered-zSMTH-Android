package com.zfdang.zsmth_android;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.ItemTouchHelper;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.Toast;
import com.zfdang.SMTHApplication;
import com.zfdang.zsmth_android.listeners.EndlessRecyclerOnScrollListener;
import com.zfdang.zsmth_android.listeners.OnMailInteractionListener;
import com.zfdang.zsmth_android.models.ComposePostContext;
import com.zfdang.zsmth_android.models.Mail;
import com.zfdang.zsmth_android.models.MailListContent;
import com.zfdang.zsmth_android.newsmth.AjaxResponse;
import com.zfdang.zsmth_android.newsmth.SMTHHelper;
import io.reactivex.annotations.NonNull;
import io.reactivex.disposables.Disposable;
import io.reactivex.disposables.CompositeDisposable;
import java.util.HashMap;
import java.util.Map;
import okhttp3.ResponseBody;
import io.reactivex.Observable;
import io.reactivex.Observer;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.schedulers.Schedulers;

/**
 * A fragment representing a list of Items.
 * <p/>
 * Activities containing this fragment MUST implement the {@link OnMailInteractionListener}
 * interface.
 */
public class MailListFragment extends Fragment implements View.OnClickListener {

  private static final String TAG = "MailListFragment";
  public static final String INBOX_LABEL = "inbox";
  private static final String OUTBOX_LABEL = "outbox";
  private static final String DELETED_LABEL = "deleted";
  public static final String AT_LABEL = "at";
  public static final String REPLY_LABEL = "reply";
  public static final String LIKE_LABEL = "like";

  private OnMailInteractionListener mListener;
  private RecyclerView recyclerView;
  private EndlessRecyclerOnScrollListener mScrollListener = null;

  private Button btInbox;
  private Button btOutbox;
  private Button btTrashbox;
  private Button btAt;
  private Button btReply;
  private Button btLike;

  private int colorNormal;
  private int colorBlue;

  // 右滑返回「我的」：邮件列表是 MainActivity 里的 Fragment，不走 Activity 的 SwipeBackHelper
  private float mSwipeDownX = -1;
  private float mSwipeDownY = -1;

  private String currentFolder = INBOX_LABEL;
  private int currentPage;
  private final MailListContent inbox = new MailListContent();
  private final CompositeDisposable requests = new CompositeDisposable();
  private boolean loading;

  /**
   * Mandatory empty constructor for the fragment manager to instantiate the
   * fragment (e.g. upon screen orientation changes).
   */
  public MailListFragment() {
  }

  @Override public void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);

    // http://stackoverflow.com/questions/8308695/android-options-menu-in-fragment
    setHasOptionsMenu(true);
  }

  @Override public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
    View view = inflater.inflate(R.layout.fragment_mail_list, container, false);

    recyclerView = (RecyclerView) view.findViewById(R.id.recyclerview_mail_contents);

    // 右滑返回「我的」：邮件列表是 MainActivity 里的 Fragment，不走 Activity 的 SwipeBackHelper。
    // 用 OnItemTouchListener 跟踪按下/抬起位置，不依赖 fling 速度（慢滑也能返回），
    // 只要明显向右(dx>70 且水平为主)就返回；不消费事件，保留点击/上下滚动/左滑删除。
    recyclerView.addOnItemTouchListener(new RecyclerView.OnItemTouchListener() {
      @Override public boolean onInterceptTouchEvent(RecyclerView rv, MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
          mSwipeDownX = e.getX();
          mSwipeDownY = e.getY();
        } else if (action == MotionEvent.ACTION_UP && mSwipeDownX >= 0) {
          float dx = e.getX() - mSwipeDownX;
          float dy = e.getY() - mSwipeDownY;
          mSwipeDownX = -1;
          mSwipeDownY = -1;
          if (dx > 70 && Math.abs(dx) > Math.abs(dy) * 1.5f) {
            android.app.Activity a = getActivity();
            if (a instanceof MainActivity) {
              // 与帖子页右滑返回一致的轻震动反馈
              com.zfdang.zsmth_android.helpers.HapticFeedback.vibrate(a);
              ((MainActivity) a).onChildPageSwipeBack();
              return true; // 消费抬起事件，避免触发条目点击
            }
          }
        } else if (action == MotionEvent.ACTION_CANCEL) {
          mSwipeDownX = -1;
          mSwipeDownY = -1;
        }
        return false;
      }

      @Override public void onTouchEvent(RecyclerView rv, MotionEvent e) {
      }

      @Override public void onRequestDisallowInterceptTouchEvent(boolean disallow) {
      }
    });
    Context context = view.getContext();
    LinearLayoutManager linearLayoutManager = new WrapContentLinearLayoutManager(context);
    recyclerView.setLayoutManager(linearLayoutManager);
    recyclerView.setItemAnimator(new DefaultItemAnimator());
    recyclerView.addItemDecoration(new DividerItemDecoration(getActivity(), LinearLayoutManager.VERTICAL, 0));
    recyclerView.setAdapter(new MailRecyclerViewAdapter(inbox.MAILS, mListener));

    // enable endless loading
    mScrollListener = new EndlessRecyclerOnScrollListener(linearLayoutManager) {
      @Override public void onLoadMore(int current_page) {
        // do something...
        LoadMoreMails();
      }
    };
    recyclerView.addOnScrollListener(mScrollListener);

    // enable swipe to delete mail
    initItemHelper();

    btInbox = (Button) view.findViewById(R.id.mail_button_inbox);
    btInbox.setOnClickListener(this);
    btOutbox = (Button) view.findViewById(R.id.mail_button_outbox);
    btOutbox.setOnClickListener(this);
    btTrashbox = (Button) view.findViewById(R.id.mail_button_trashbox);
    btTrashbox.setOnClickListener(this);
    btAt = (Button) view.findViewById(R.id.mail_button_at);
    btAt.setOnClickListener(this);
    btReply = (Button) view.findViewById(R.id.mail_button_reply);
    btReply.setOnClickListener(this);
    btLike = (Button) view.findViewById(R.id.mail_button_like);
    btLike.setOnClickListener(this);

    colorNormal = getResources().getColor(R.color.status_text_night);
    colorBlue = getResources().getColor(R.color.blue_text_night);

    if (inbox.MAILS.size() == 0) {
      LoadMailsFromBeginning();
    }

    // highlight the current folder
    highlightCurrentFolder();

    return view;
  }

  public void initItemHelper() {
    //0则不执行拖动或者滑动
    ItemTouchHelper.Callback mCallback = new ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT) {

      @Override public boolean onMove(RecyclerView recyclerView, RecyclerView.ViewHolder viewHolder, RecyclerView.ViewHolder target) {
        return false;
      }

      @Override public void onSwiped(final RecyclerView.ViewHolder viewHolder, int direction) {
        int position = viewHolder.getAdapterPosition();
        if (position == RecyclerView.NO_POSITION || position >= inbox.MAILS.size()) return;
        final Mail mail = inbox.MAILS.get(position);
        if (mail.isCategory) {
          recyclerView.getAdapter().notifyItemChanged(position);
        } else {
          String type = "mail";
          String mailId = mail.getMailIDFromURL();
          if (mail.referIndex != null && mail.referIndex.length() > 0) {
            type = "refer";
            mailId = mail.referIndex;
          }

          if (TextUtils.isEmpty(mailId)) {
            recyclerView.getAdapter().notifyItemChanged(position);
            return;
          }
          Map<String, String> mails = new HashMap<String, String>();
          String mailKey = String.format("m_%s", mailId);
          mails.put(mailKey, "on");

          SMTHHelper helper = SMTHHelper.getInstance();
          helper.wService.deleteMailOrReferPost(type, currentFolder, mails)
              .subscribeOn(Schedulers.io())
              .observeOn(AndroidSchedulers.mainThread())
              .subscribe(new Observer<AjaxResponse>() {
                @Override public void onSubscribe(@NonNull Disposable disposable) { requests.add(disposable); }

                @Override public void onNext(@NonNull AjaxResponse ajaxResponse) {
                  // Log.d(TAG, "onNext: " + ajaxResponse.toString());
                  int index = inbox.MAILS.indexOf(mail);
                  if (index < 0) return;
                  if (ajaxResponse.getAjax_st() == AjaxResponse.AJAX_RESULT_OK) {
                    inbox.MAILS.remove(index);
                    recyclerView.getAdapter().notifyItemRemoved(index);
                  } else {
                    recyclerView.getAdapter().notifyItemChanged(index);
                  }
                  Toast.makeText(getActivity(), ajaxResponse.getAjax_msg(), Toast.LENGTH_SHORT).show();
                }

                @Override public void onError(@NonNull Throwable e) {
                  int index = inbox.MAILS.indexOf(mail);
                  if (index >= 0) recyclerView.getAdapter().notifyItemChanged(index);
                  Toast.makeText(SMTHApplication.getAppContext(), "删除邮件失败!\n" + e.toString(), Toast.LENGTH_LONG).show();
                }

                @Override public void onComplete() {

                }
              });
        }
      }
    };
    ItemTouchHelper itemTouchHelper = new ItemTouchHelper(mCallback);
    itemTouchHelper.attachToRecyclerView(recyclerView);
  }

  public void setCurrentFolder(String folder) {
    if (TextUtils.equals(folder, INBOX_LABEL)) {
      currentFolder = INBOX_LABEL;
    } else if (TextUtils.equals(folder, AT_LABEL)) {
      currentFolder = AT_LABEL;
    } else if (TextUtils.equals(folder, REPLY_LABEL)) {
      currentFolder = REPLY_LABEL;
    } else if (TextUtils.equals(folder, LIKE_LABEL)) {
      currentFolder = LIKE_LABEL;
    }
    // 外部(如「我的」页面入口/通知)设置 folder 后同步菜单显示状态
    if (getActivity() != null) getActivity().invalidateOptionsMenu();
    if (getView() != null) {
      highlightCurrentFolder();
      LoadMailsFromBeginning();
    } else {
      inbox.clear();
    }
  }

  public void highlightCurrentFolder() {
    if (TextUtils.equals(currentFolder, INBOX_LABEL)) {
      btInbox.setTextColor(colorBlue);
      btOutbox.setTextColor(colorNormal);
      btTrashbox.setTextColor(colorNormal);
      btAt.setTextColor(colorNormal);
      btReply.setTextColor(colorNormal);
      btLike.setTextColor(colorNormal);
    } else if (TextUtils.equals(currentFolder, OUTBOX_LABEL)) {
      btInbox.setTextColor(colorNormal);
      btOutbox.setTextColor(colorBlue);
      btTrashbox.setTextColor(colorNormal);
      btAt.setTextColor(colorNormal);
      btReply.setTextColor(colorNormal);
      btLike.setTextColor(colorNormal);
    } else if (TextUtils.equals(currentFolder, DELETED_LABEL)) {
      btInbox.setTextColor(colorNormal);
      btOutbox.setTextColor(colorNormal);
      btTrashbox.setTextColor(colorBlue);
      btAt.setTextColor(colorNormal);
      btReply.setTextColor(colorNormal);
      btLike.setTextColor(colorNormal);
    } else if (TextUtils.equals(currentFolder, AT_LABEL)) {
      btInbox.setTextColor(colorNormal);
      btOutbox.setTextColor(colorNormal);
      btTrashbox.setTextColor(colorNormal);
      btAt.setTextColor(colorBlue);
      btReply.setTextColor(colorNormal);
      btLike.setTextColor(colorNormal);
    } else if (TextUtils.equals(currentFolder, REPLY_LABEL)) {
      btInbox.setTextColor(colorNormal);
      btOutbox.setTextColor(colorNormal);
      btTrashbox.setTextColor(colorNormal);
      btAt.setTextColor(colorNormal);
      btReply.setTextColor(colorBlue);
      btLike.setTextColor(colorNormal);
    } else if (TextUtils.equals(currentFolder, LIKE_LABEL)) {
      btInbox.setTextColor(colorNormal);
      btOutbox.setTextColor(colorNormal);
      btTrashbox.setTextColor(colorNormal);
      btAt.setTextColor(colorNormal);
      btReply.setTextColor(colorNormal);
      btLike.setTextColor(colorBlue);
    }
  }

  public void LoadMoreMails() {
    if (loading || currentPage >= inbox.totalPages) return;
    requestPage(currentPage + 1);
  }

  void clearMailbox() {
    requests.clear();
    currentPage = 0;
    inbox.clear();
    if (loading) clearLoadingHints();
    if (recyclerView != null) recyclerView.getAdapter().notifyDataSetChanged();
  }

  public void LoadMailsFromBeginning() {
    clearMailbox();
    showLoadingHints();
    requestPage(1);
  }

  private void requestPage(int page) {
    loading = true;
    SMTHHelper helper = SMTHHelper.getInstance();
    Observable<ResponseBody> source = isReferFolder()
        ? helper.wService.getReferPosts(currentFolder, Integer.toString(page))
        : helper.wService.getUserMails(currentFolder, Integer.toString(page));
    requests.add(source.subscribeOn(Schedulers.io()).map(body -> {
      MailListContent result = new MailListContent();
      result.MAILS.addAll(SMTHHelper.ParseMailsFromWWW(body.string(), result));
      return result;
    }).observeOn(AndroidSchedulers.mainThread()).subscribe(result -> {
      int start = inbox.MAILS.size();
      currentPage = page;
      inbox.totalPages = result.totalPages;
      inbox.MAILS.addAll(result.MAILS);
      if (!result.MAILS.isEmpty()) {
        recyclerView.getAdapter().notifyItemRangeInserted(start, result.MAILS.size());
        if (page == 1) recyclerView.scrollToPosition(0);
      }
      clearLoadingHints();
    }, error -> {
      clearLoadingHints();
      Toast.makeText(getActivity(), "加载列表失败，请重试", Toast.LENGTH_LONG).show();
    }));
  }

  @Override public void onDestroyView() {
    requests.clear();
    if (loading) clearLoadingHints();
    recyclerView.setAdapter(null);
    recyclerView = null;
    mScrollListener = null;
    super.onDestroyView();
  }

  public void showLoadingHints() {
    MainActivity activity = (MainActivity) getActivity();
    if (activity != null) activity.showProgress("加载信件中...");
  }

  public void clearLoadingHints() {
    loading = false;
    // disable progress bar
    MainActivity activity = (MainActivity) getActivity();
    if (activity != null) {
      activity.dismissProgress();
    }

    // re-enable endless load
    if (mScrollListener != null) {
      mScrollListener.setLoading(false);
    }
  }

  public void markMailAsReaded(final int position) {
    if (position >= 0 && position < inbox.MAILS.size()) {
      final Mail mail = inbox.MAILS.get(position);
      if (!mail.isNew) return;

      // only referred post need explicit marking. for mails, there is no need to mark
      if (TextUtils.equals(currentFolder, INBOX_LABEL) || TextUtils.equals(currentFolder, OUTBOX_LABEL) || TextUtils.equals(currentFolder,
          DELETED_LABEL)) {
        mail.isNew = false;
        recyclerView.getAdapter().notifyItemChanged(position);
        return;
      }

      // mark it as read in remote and local
      SMTHHelper helper = SMTHHelper.getInstance();
      helper.wService.readReferPosts(currentFolder, mail.referIndex)
          .subscribeOn(Schedulers.io())
          .observeOn(AndroidSchedulers.mainThread())
          .subscribe(new Observer<AjaxResponse>() {
            @Override public void onSubscribe(@NonNull Disposable disposable) { requests.add(disposable); }

            @Override public void onNext(@NonNull AjaxResponse ajaxResponse) {
              // Log.d(TAG, "onNext: " + ajaxResponse.toString());
              if (ajaxResponse.getAjax_st() == AjaxResponse.AJAX_RESULT_OK) {
                int index = inbox.MAILS.indexOf(mail);
                if (index < 0 || !mail.isNew) return;
                mail.isNew = false;
                recyclerView.getAdapter().notifyItemChanged(index);
                // 看完一条回复就同步递减未读数，减到 0 自动清红点
                if (TextUtils.equals(currentFolder, REPLY_LABEL)
                    && getActivity() instanceof MainActivity) {
                  ((MainActivity) getActivity()).onOneReplyMarkedRead();
                }
              } else {
                // mark remote failed, show the response message
                Toast.makeText(getActivity(), ajaxResponse.getAjax_msg(), Toast.LENGTH_SHORT).show();
              }
            }

            @Override public void onError(@NonNull Throwable e) {
              Toast.makeText(SMTHApplication.getAppContext(), "设置已读标记失败!\n" + e.toString(), Toast.LENGTH_LONG).show();
            }

            @Override public void onComplete() {

            }
          });
    }
  }

  @Override public void onAttach(Context context) {
    super.onAttach(context);
    if (context instanceof OnMailInteractionListener) {
      mListener = (OnMailInteractionListener) context;
    } else {
      throw new RuntimeException(context.toString() + " must implement OnMailInteractionListener");
    }
  }

  @Override public void onResume() {
    super.onResume();
    // 邮件列表显示期间禁用抽屉边缘手势，避免左边缘右滑被 DrawerLayout 抢去开抽屉
    if (getActivity() instanceof MainActivity) {
      ((MainActivity) getActivity()).setDrawerEdgeEnabledForChild(false);
    }
  }

  @Override public void onPause() {
    super.onPause();
    if (getActivity() instanceof MainActivity) {
      ((MainActivity) getActivity()).setDrawerEdgeEnabledForChild(true);
    }
  }

  @Override public void onDetach() {
    super.onDetach();
    mListener = null;
  }

  @Override public void onCreateOptionsMenu(Menu menu, MenuInflater inflater) {
    MenuItem item = menu.findItem(R.id.mail_list_fragment_newmail);
    item.setVisible(true);
    // 「全部已读」只对 refer 类(reply/at/like)生效，普通邮件夹隐藏
    MenuItem markAllRead = menu.findItem(R.id.mail_list_mark_all_read);
    if (markAllRead != null) {
      markAllRead.setVisible(isReferFolder());
    }
    super.onCreateOptionsMenu(menu, inflater);
  }

  /** 当前是否为 refer 类文件夹（回复我的/@我/Like） */
  private boolean isReferFolder() {
    return TextUtils.equals(currentFolder, AT_LABEL)
        || TextUtils.equals(currentFolder, REPLY_LABEL)
        || TextUtils.equals(currentFolder, LIKE_LABEL);
  }

  @Override public boolean onOptionsItemSelected(MenuItem item) {
    int id = item.getItemId();
    if (id == R.id.mail_list_fragment_newmail) {
      // write new mail
      ComposePostContext postContext = new ComposePostContext();
      postContext.setComposingMode(ComposePostContext.MODE_NEW_MAIL);
      Intent intent = new Intent(getActivity(), ComposePostActivity.class);
      intent.putExtra(SMTHApplication.COMPOSE_POST_CONTEXT, postContext);
      startActivity(intent);
      return true;
    } else if (id == R.id.mail_list_mark_all_read) {
      markAllAsRead();
      return true;
    } else if (id == R.id.main_action_refresh) {
      LoadMailsFromBeginning();
    }

    return super.onOptionsItemSelected(item);
  }

  /** 全部已读：refer/reply/ajax_read.json 传 index=all 一次请求即可 */
  private void markAllAsRead() {
    if (!isReferFolder()) return;
    final String folder = currentFolder;
    SMTHHelper.getInstance().wService.readReferPosts(folder, "all")
        .subscribeOn(Schedulers.io())
        .observeOn(AndroidSchedulers.mainThread())
        .subscribe(new Observer<AjaxResponse>() {
          @Override public void onSubscribe(@NonNull Disposable disposable) { requests.add(disposable); }
          @Override public void onError(@NonNull Throwable e) {
            Toast.makeText(getActivity(), "全部已读失败!\n" + e.toString(), Toast.LENGTH_LONG).show();
          }
          @Override public void onNext(@NonNull AjaxResponse ajaxResponse) {
            if (ajaxResponse.getAjax_st() == AjaxResponse.AJAX_RESULT_OK) {
              // 本地把所有未读标记清掉并刷新列表
              for (Mail mail : inbox.MAILS) {
                mail.isNew = false;
              }
              if (recyclerView.getAdapter() != null) recyclerView.getAdapter().notifyDataSetChanged();
              Toast.makeText(getActivity(), "已全部标记为已读", Toast.LENGTH_SHORT).show();
              // 清掉底部「我的」tab 的红点
              if (REPLY_LABEL.equals(folder) && getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).clearReplyBadge();
              }
            } else {
              Toast.makeText(getActivity(), ajaxResponse.getAjax_msg(), Toast.LENGTH_SHORT).show();
            }
          }
          @Override public void onComplete() {}
        });
  }

  @Override public void onClick(View v) {
    if (v == btInbox) {
      if (TextUtils.equals(currentFolder, INBOX_LABEL)) return;
      currentFolder = INBOX_LABEL;
    } else if (v == btOutbox) {
      if (TextUtils.equals(currentFolder, OUTBOX_LABEL)) return;
      currentFolder = OUTBOX_LABEL;
    } else if (v == btTrashbox) {
      if (TextUtils.equals(currentFolder, DELETED_LABEL)) return;
      currentFolder = DELETED_LABEL;
    } else if (v == btAt) {
      if (TextUtils.equals(currentFolder, AT_LABEL)) return;
      currentFolder = AT_LABEL;
    } else if (v == btReply) {
      if (TextUtils.equals(currentFolder, REPLY_LABEL)) return;
      currentFolder = REPLY_LABEL;
    } else if (v == btLike) {
      if (TextUtils.equals(currentFolder, LIKE_LABEL)) return;
      currentFolder = LIKE_LABEL;
    }

    highlightCurrentFolder();
    LoadMailsFromBeginning();
    // 切换文件夹后刷新菜单，「全部已读」只在 refer 类文件夹显示
    if (getActivity() != null) getActivity().invalidateOptionsMenu();
  }
}
