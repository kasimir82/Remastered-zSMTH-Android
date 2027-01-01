package com.zfdang.zsmth_android;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Parcelable;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.method.LinkMovementMethod;
import android.text.util.Linkify;
import android.util.Log;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.Window;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.ActionBarDrawerToggle;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.appcompat.widget.Toolbar;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.WorkRequest;

import com.google.android.material.badge.BadgeDrawable;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.navigation.NavigationView;
import com.mikepenz.aboutlibraries.LibsBuilder;
import com.zfdang.SMTHApplication;
import com.zfdang.zsmth_android.fresco.WrapContentDraweeView;
import com.zfdang.zsmth_android.helpers.AjaxErrorHelper;
import com.zfdang.zsmth_android.helpers.DiagLogger;
import com.zfdang.zsmth_android.listeners.OnBoardFragmentInteractionListener;
import com.zfdang.zsmth_android.listeners.OnMailInteractionListener;
import com.zfdang.zsmth_android.listeners.OnTopicFragmentInteractionListener;
import com.zfdang.zsmth_android.listeners.OnVolumeUpDownListener;
import com.zfdang.zsmth_android.models.Board;
import com.zfdang.zsmth_android.models.Mail;
import com.zfdang.zsmth_android.models.Topic;
import com.zfdang.zsmth_android.newsmth.AjaxResponse;
import com.zfdang.zsmth_android.newsmth.SMTHHelper;
import com.zfdang.zsmth_android.services.KeepAliveService;
import com.zfdang.zsmth_android.services.MaintainUserStatusWorker;
import com.zfdang.zsmth_android.services.UserStatusReceiver;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.concurrent.TimeUnit;

import io.reactivex.Observer;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.annotations.NonNull;
import io.reactivex.disposables.Disposable;
import io.reactivex.schedulers.Schedulers;

public class MainActivity extends SMTHBaseActivity
    implements NavigationView.OnNavigationItemSelectedListener, View.OnClickListener, OnTopicFragmentInteractionListener,
    OnBoardFragmentInteractionListener, OnMailInteractionListener {
  // used by startActivityForResult
  static final int LOGIN_ACTIVITY_REQUEST_CODE = 9527;  // The request code
  private static final String TAG = "MainActivity";

  // guidance fragment: display hot topics
  // this fragment is using RecyclerView to show all hot topics
  HotTopicFragment hotTopicFragment = null;
  FeedFragment feedFragment = null;
  FavoriteBoardFragment favoriteBoardFragment = null;
  AllBoardFragment allBoardFragment = null;
  MailListFragment mailListFragment = null;
  MineFragment mineFragment = null;
  MyPreferenceFragment preferenceFragment = null;
  Fragment aboutFragment = null;
  private WrapContentDraweeView mAvatar = null;
  private TextView mUsername = null;

  private DrawerLayout mDrawer = null;
  private ActionBarDrawerToggle mToggle = null;

  private UserStatusReceiver mReceiver;
  // press BACK in 2 seconds, app will quit
  private boolean mDoubleBackToExit = false;
  private Handler mHandler = null;
  private NavigationView mNavigationView;
  private BottomNavigationView mBottomNav;

  /** 双击信息流标签刷新：记录上一次点击的时间戳 */
  private long mLastFeedTabTap = 0;
  private static final long FEED_DOUBLE_TAP_INTERVAL = 500L;

  private static final int notificationID = 273;

  @Override protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
      @Override public void handleOnBackPressed() { handleBackAction(); }
    });
    setContentView(R.layout.activity_main);
    Toolbar toolbar = findViewById(R.id.toolbar);
    setSupportActionBar(toolbar);

    // how to adjust the height of toolbar
    // http://stackoverflow.com/questions/17439683/how-to-change-action-bar-size
    // zsmth_actionbar_size @ dimen ==> ThemeOverlay.ActionBar @ styles ==> theme @ app_bar_main.xml

    // init bottom navigation bar (replaces the old floating action menu)
    mBottomNav = findViewById(R.id.bottom_nav);
    setupBottomNavigation();
    applyTargetTabFromIntent(getIntent());
    // 恢复上次停留的标签高亮，建 Activity 时底栏默认会选中第一个
    MenuItem currentTab = mBottomNav.getMenu().findItem(SMTHApplication.currentTabId);
    if (currentTab != null) {
      currentTab.setChecked(true);
    }

    mDrawer = findViewById(R.id.drawer_layout);
    mToggle = new ActionBarDrawerToggle(this, mDrawer, toolbar, R.string.navigation_drawer_open, R.string.navigation_drawer_close);
    mDrawer.addDrawerListener(mToggle);
    mToggle.syncState();

    mNavigationView = findViewById(R.id.nav_view);
    mNavigationView.setNavigationItemSelectedListener(this);
    mNavigationView.setCheckedItem(R.id.nav_guidance);

    // http://stackoverflow.com/questions/33161345/android-support-v23-1-0-update-breaks-navigationview-get-find-header
    View headerView = mNavigationView.getHeaderView(0);
    mAvatar = headerView.findViewById(R.id.nav_user_avatar);
    mAvatar.setOnClickListener(this);

    mUsername = headerView.findViewById(R.id.nav_user_name);
    mUsername.setOnClickListener(this);

    // http://stackoverflow.com/questions/27097126/marquee-title-in-toolbar-actionbar-in-android-with-lollipop-sdk
    TextView titleTextView;
    try {
      Field f = toolbar.getClass().getDeclaredField("mTitleTextView");
      f.setAccessible(true);
      titleTextView = (TextView) f.get(toolbar);
      assert titleTextView != null;
      titleTextView.setEllipsize(TextUtils.TruncateAt.START);
    } catch (NoSuchFieldException e) {
    } catch (IllegalAccessException e) {
    }

    // init all fragments
    initFragments();

    FragmentManager fm = getSupportFragmentManager();
    // 字体大小调节等操作会 recreate 当前 Activity，这里恢复上次停留的标签，避免总是跳回首页
    int initialTab = SMTHApplication.currentTabId;
    if (initialTab == R.id.nav_mine || initialTab == R.id.nav_all_boards) {
      onNavigationItemID(initialTab);
    } else if (Settings.getInstance().isLaunchHotTopic()) {
      Fragment initialFragment = FeedConfig.getInstance().isEnabled() ? feedFragment : hotTopicFragment;
      fm.beginTransaction().replace(R.id.content_frame, initialFragment).commit();
      setTitle(SMTHApplication.App_Title_Prefix + "信息流");
      SMTHApplication.currentTabId = R.id.nav_guidance;
      syncBottomNavChecked(R.id.nav_guidance);
    } else {
      fm.beginTransaction().replace(R.id.content_frame, favoriteBoardFragment).commit();
      setTitle(SMTHApplication.App_Title_Prefix + "收藏夹");
      SMTHApplication.currentTabId = R.id.nav_favorite;
      syncBottomNavChecked(R.id.nav_favorite);
    }

    getSupportFragmentManager().addOnBackStackChangedListener(new FragmentManager.OnBackStackChangedListener() {
      public void onBackStackChanged() {
        //Enable Up button only  if there are entries in the back stack
        boolean canback = getSupportFragmentManager().getBackStackEntryCount() > 0;
        if (canback) {
          mToggle.setDrawerIndicatorEnabled(false);
          ActionBar bar = getSupportActionBar();
          if (bar != null) {
            bar.setDisplayShowHomeEnabled(true);
            bar.setHomeButtonEnabled(true);
            bar.setDisplayHomeAsUpEnabled(true);
          }
        } else {
          ActionBar bar = getSupportActionBar();
          if (bar != null) {
            bar.setDisplayHomeAsUpEnabled(false);
          }
          mToggle.setDrawerIndicatorEnabled(true);
          mDrawer.addDrawerListener(mToggle);
        }
      }
    });

    // setup receiver to receive user status update from periodical background service
    setupUserStatusReceiver();

    // 冷启动验证保留用户主动退出状态。
    com.zfdang.zsmth_android.helpers.LoginStateManager.reconcileOnColdStart();

    // schedule the periodical background service
    Data.Builder inputData = new Data.Builder();
    inputData.putBoolean(MaintainUserStatusWorker.REPEAT, true);
    OneTimeWorkRequest userStatusWorkRequest =
            new OneTimeWorkRequest.Builder(MaintainUserStatusWorker.class)
                    .setInitialDelay(SMTHApplication.INTERVAL_TO_CHECK_MESSAGE, TimeUnit.MINUTES)
                    .setInputData(inputData.build())
                    .build();
    WorkManager.getInstance(getApplicationContext())
            .enqueueUniqueWork(MaintainUserStatusWorker.WORKER_ID, ExistingWorkPolicy.KEEP,userStatusWorkRequest);

    // 登录态检查统一放在 onResume（冷启动后必然走到，且覆盖从后台切回/休眠唤醒）
    UpdateNavigationViewHeader();

    if (Settings.getInstance().isFirstRun()) {
      // show info dialog after 5 seconds for the first run
      final Handler handler = new Handler();
      handler.postDelayed(new Runnable() {
        @Override public void run() {
          // 延迟1秒后 Activity 可能已 finish/销毁(或正在切换)，此时弹 Dialog
          // 会抛 BadTokenException 导致崩溃。加状态检查并兜底捕获。
          if (isFinishing() || isDestroyed()) {
            return;
          }
          try {
            showInfoDialog();
          } catch (android.view.WindowManager.BadTokenException e) {
            // Activity 窗口令牌失效，忽略即可，不影响主体功能
          }
        }
      }, 1000);
    }

  }

  // 立即检查一次登录态（冷启动 / 每次回到前台都会调）。
  // 用独立的 unique work 名 + REPLACE：多次调用只保留最新一个，避免切前台时堆积多个请求；
  // 且与周期 Worker 的 WORKER_ID 不同，不会冲掉后台周期链。
  private static final String USER_STATUS_CHECK_NOW = "user_status_check_now";

  private void updateUserStatusNow() {
    android.util.Log.d(com.zfdang.zsmth_android.helpers.LoginThrottle.TAG_DBG, "MainActivity.updateUserStatusNow (触发实时登录态检查)");
    com.zfdang.zsmth_android.helpers.LoginThrottle.dumpState("MainActivity.updateUserStatusNow");
    OneTimeWorkRequest check =
            new OneTimeWorkRequest.Builder(MaintainUserStatusWorker.class).build();
    WorkManager.getInstance(getApplicationContext())
            .enqueueUniqueWork(USER_STATUS_CHECK_NOW, ExistingWorkPolicy.REPLACE, check);
  }

  private void setupUserStatusReceiver() {
    mReceiver = new UserStatusReceiver(new Handler());
    mReceiver.setReceiver(new UserStatusReceiver.Receiver() {
      @Override public void onReceiveResult(int resultCode, Bundle resultData) {
        if (resultCode == RESULT_OK) {
          //Log.d(TAG, "onReceiveResult: " + "to update navigationview" + SMTHApplication.activeUser.toString());
          UpdateNavigationViewHeader();

          // show notification if necessary
          String message = resultData.getString(SMTHApplication.SERVICE_NOTIFICATION_MESSAGE);
          //Log.d(TAG, "OnReceiveResult" + message);
          if (message != null && message.contains(SMTHApplication.NOTIFICATION_LOGIN_CAPTCHA)) {
            // 后台静默登录遇到验证码：直接弹可见 WebView 让用户处理，不走通知栏
            launchCaptchaLoginPage();
          } else if (message != null && message.contains(SMTHApplication.NOTIFICATION_LOGIN_LOST)) {
            // 后台静默重登失败：app在前台时直接弹对话框引导手动登录。
            // 以前只发通知栏，Android13+ 未授权通知权限时 showNotification 直接 return，
            // 用户完全看不到「登录已失效」→ 表现为「弹了正在登录却没有任何结果反馈」。
            if (sIsForeground && !isFinishing() && !isDestroyed()) {
              showLoginLostDialog();
            } else {
              showNotification(message); // 后台才走通知栏
            }
          } else if (message != null) {
            showNotification(message);
          }
        }
      }

      @Override
      public void onServerFailed() {
        KeepAliveService.stop(MainActivity.this);
        SMTHApplication.activeUser = null;
        SMTHApplication.displayedUserId = "guest";
        runOnUiThread(() -> {
          mUsername.setText(getString(R.string.nav_header_click_to_login));
          mAvatar.setImageResource(R.drawable.ic_person_black_48dp);
          // 登出/登录失效时同步刷新「我的」页顶端账号区域
          if (mineFragment != null) mineFragment.refreshUserInfo();
        });
      }
    });
    SMTHApplication.mUserStatusReceiver = mReceiver;
  }

  private void init_keep_alive_service() {
    KeepAliveService.start(this);
  }

  /** 后台重登失败且app在前台时，走统一恢复：自动填表并停在极验处（注销态才手动填） */
  private static long sLastLoginLostDialog = 0;
  private void showLoginLostDialog() {
    // 30秒内不重复：后台检查周期短，避免连续拉起登录页
    long now = System.currentTimeMillis();
    if (now - sLastLoginLostDialog < 30_000L) return;
    sLastLoginLostDialog = now;
    com.zfdang.zsmth_android.helpers.LoginRecoveryHelper.handleGuestError(
        MainActivity.this, "worker", null);
  }

  private void showNotification(String text) {
    if (Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(
        this, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
      return;
    }
    // http://stackoverflow.com/questions/13602190/java-lang-securityexception-requires-vibrate-permission-on-jelly-bean-4-2
    try {
      Intent notificationIntent = new Intent(MainActivity.this, MainActivity.class);
      notificationIntent.putExtra(SMTHApplication.SERVICE_NOTIFICATION_MESSAGE, text);
      // http://stackoverflow.com/questions/26608627/how-to-open-fragment-page-when-pressed-a-notification-in-android
      notificationIntent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
      // notification will be handled by MainActivity.onNewIntent
      PendingIntent resultPendingIntent =
          PendingIntent.getActivity(MainActivity.this, 0, notificationIntent, PendingIntent.FLAG_UPDATE_CURRENT);

      Notification.Builder mBuilder = new Notification.Builder(this).setSmallIcon(R.drawable.ic_launcher)
          .setContentTitle("zSMTH提醒")
          .setWhen(System.currentTimeMillis())
          .setAutoCancel(true)
          .setOnlyAlertOnce(true)
          .setDefaults(Notification.DEFAULT_VIBRATE)
          .setContentText(text)
          .setContentIntent(resultPendingIntent);

      NotificationManager mNotifyMgr = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);

      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        mBuilder.setChannelId(getPackageName()); //必须添加（Android 8.0） 【唯一标识】
        NotificationChannel channel = new NotificationChannel(
                getPackageName(),
                "zSMTH通知消息",
                NotificationManager.IMPORTANCE_DEFAULT
        );
        mNotifyMgr.createNotificationChannel(channel);
      }

      Notification notification = mBuilder.build();
      mNotifyMgr.notify(notificationID, notification);
    } catch (Exception se) {
      Log.e(TAG, "showNotification: " + se);
    }
  }

  @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
    if (Settings.getInstance().isVolumeKeyScroll() && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
      Fragment fragment = getSupportFragmentManager().findFragmentById(R.id.content_frame);
      if (fragment instanceof OnVolumeUpDownListener) {
        OnVolumeUpDownListener frag = (OnVolumeUpDownListener) fragment;
        return frag.onVolumeUpDown(keyCode);
      }
      return false;
    }

    return super.onKeyDown(keyCode, event);
  }

  // http://stackoverflow.com/questions/4500354/control-volume-keys
  @Override public boolean onKeyUp(int keyCode, KeyEvent event) {
    // disable the beep sound when volume up/down is pressed
    if (Settings.getInstance().isVolumeKeyScroll() && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
      return true;
    }
    return super.onKeyUp(keyCode, event);
  }

  /** MainActivity 是否在前台：后台重登失败时决定用对话框还是通知栏提示用户 */
  private static boolean sIsForeground = false;

  /** 供 Worker 判断 app 是否在前台：决定是否弹"正在重新登录"等 Toast */
  public static boolean isAppInForeground() {
    return sIsForeground;
  }

  @Override protected void onPause() {
    super.onPause();
    AnalyticsPrivacy.onPause(this);
    sIsForeground = false;
  }

  /** 从其他页面的底栏跳转回来时，切到指定的标签 */
  private void applyTargetTabFromIntent(Intent intent) {
    if (intent == null || mNavigationView == null) {
      return;
    }
    int targetTab = intent.getIntExtra(EXTRA_TARGET_TAB, 0);
    if (targetTab != 0) {
      onNavigationItemID(targetTab);
      mNavigationView.setCheckedItem(targetTab);
      if (mBottomNav != null) {
        mBottomNav.setSelectedItemId(targetTab);
      }
      intent.removeExtra(EXTRA_TARGET_TAB);
    }
  }

  @Override protected void onBottomNavItemSelected(int itemId) {
    onNavigationItemID(itemId);
    mNavigationView.setCheckedItem(itemId);
  }

  /**
   * 重复点击已选中的标签。双击「信息流」时刷新当前页——信息流开着就重新抓取所选版面，
   * 关着（显示十大导读）就刷新导读。单击不处理，避免误触。
   */
  @Override protected void onBottomNavItemReselected(int itemId) {
    if (itemId != R.id.nav_guidance || mNavigationView == null) {
      return;
    }
    long now = System.currentTimeMillis();
    if (now - mLastFeedTabTap < FEED_DOUBLE_TAP_INTERVAL) {
      mLastFeedTabTap = 0;
      refreshCurrentPage();
    } else {
      mLastFeedTabTap = now;
    }
  }

  @Override protected void onNewIntent(Intent intent) {
    // this method will be triggered by showNotification(message);
    super.onNewIntent(intent);
    applyTargetTabFromIntent(intent);
    FragmentManager fm = getSupportFragmentManager();
    Bundle bundle = intent.getExtras();
    if (bundle != null) {
      // this activity is launched by notification, show mail fragment now
      // http://www.androiddesignpatterns.com/2013/08/fragment-transaction-commit-state-loss.html
      // http://stackoverflow.com/questions/7575921/illegalstateexception-can-not-perform-this-action-after-onsaveinstancestate-wit
      // java.lang.IllegalStateException: Can not perform this action after onSaveInstanceState
      String message = bundle.getString(SMTHApplication.SERVICE_NOTIFICATION_MESSAGE);
      if (message != null) {
        if (message.contains(SMTHApplication.NOTIFICATION_LOGIN_CAPTCHA)) {
          // 验证码场景：点通知栏进来时也直接拉可见 WebView
          launchCaptchaLoginPage();
        } else if (message.contains(SMTHApplication.NOTIFICATION_LOGIN_LOST)) {
          // login status lost, show login menu
          onLogin();
        } else {
          // find the actual folder for the new message
          if (message.contains(SMTHApplication.NOTIFICATION_NEW_MAIL)) {
            mailListFragment.setCurrentFolder(MailListFragment.INBOX_LABEL);
          } else if (message.contains(SMTHApplication.NOTIFICATION_NEW_LIKE)) {
            mailListFragment.setCurrentFolder(MailListFragment.LIKE_LABEL);
          } else if (message.contains(SMTHApplication.NOTIFICATION_NEW_AT)) {
            mailListFragment.setCurrentFolder(MailListFragment.AT_LABEL);
          } else if (message.contains(SMTHApplication.NOTIFICATION_NEW_REPLY)) {
            mailListFragment.setCurrentFolder(MailListFragment.REPLY_LABEL);
          }
          // force mail fragment to reload

          fm.beginTransaction().replace(R.id.content_frame, mailListFragment).commitAllowingStateLoss();
          // switch title of mainActivity
          setTitle(SMTHApplication.App_Title_Prefix + "邮件");
          // 收到新消息通知，同步刷新「我的」tab 红点
          updateReplyBadge();
        }
      }
    }
  }

  @Override protected void onResume() {
    super.onResume();
    AnalyticsPrivacy.onResume(this);
    sIsForeground = true;
    syncGuidanceFragment();
    updateReplyBadge();
    // 回到前台（含冷启动、从后台切回、休眠唤醒）都检查一次登录态：
    // cookie 可能已失效，及时发现并静默重登。Worker 内部用 unique+REPLACE 防堆积。
    updateUserStatusNow();
  }

  /** 只同步底部导航的高亮状态，不触发选中回调(避免重复切换 fragment) */
  private void syncBottomNavChecked(int tabId) {
    if (mBottomNav == null) return;
    MenuItem item = mBottomNav.getMenu().findItem(tabId);
    if (item != null) item.setChecked(true);
  }

  /**
   * 底部「我的」tab 红点：服务端 new_reply 有未读回复时显示纯红点（不显示数字）。
   * 用户点了「回复我的」里的「全部已读」后会调 clearReplyBadge() 立即清掉。
   */
  public void updateReplyBadge() {
    if (mBottomNav == null) return;
    boolean hasUnread = SMTHApplication.isValidUser()
        && SMTHApplication.activeUser != null
        && SMTHApplication.activeUser.hasNewReply();
    // getOrCreateBadge 要求 MaterialComponents 主题，本项目是 AppCompat 主题，
    // 调用会抛 IllegalArgumentException。这里兜底捕获：主题不兼容时跳过红点，
    // 绝不能让它崩掉主流程（登录成功后刷新 UI 会走到这里）。
    try {
      if (hasUnread) {
        BadgeDrawable badge = mBottomNav.getOrCreateBadge(R.id.nav_mine);
        badge.clearNumber(); // 不显示数字，只显示纯红点
        badge.setVisible(true);
      } else {
        BadgeDrawable badge = mBottomNav.getBadge(R.id.nav_mine);
        if (badge != null) badge.setVisible(false);
      }
    } catch (Throwable t) {
      android.util.Log.w(TAG, "updateReplyBadge skipped (theme incompatible): " + t.getMessage());
    }
  }

  /**
   * 逐条看完回复后调用：本地把未读回复数减 1，减到 0 就清掉红点。
   * 这样看完所有消息后红点立即消失，不必等 2 分钟轮询或点「全部已读」。
   * 服务端 new_reply 可能是数字或 "true"：数字则递减，"true" 等非数字直接清 0。
   */
  public void onOneReplyMarkedRead() {
    if (!SMTHApplication.isValidUser() || SMTHApplication.activeUser == null) return;
    String raw = SMTHApplication.activeUser.getNew_reply();
    int count = 0;
    if (raw != null) {
      try {
        count = Integer.parseInt(raw.trim());
      } catch (NumberFormatException e) {
        count = 1; // "true" 等非数字：视为有 1 条，减后清 0
      }
    }
    int left = Math.max(0, count - 1);
    SMTHApplication.activeUser.setNew_reply(String.valueOf(left));
    updateReplyBadge();
    if (mineFragment != null) mineFragment.refreshUserInfo(); // 同步「我的」页回复角标
  }

  /** 全部已读后本地清掉未读标记并隐藏红点（不必等服务端的 2 分钟轮询） */
  public void clearReplyBadge() {
    if (SMTHApplication.isValidUser() && SMTHApplication.activeUser != null) {
      SMTHApplication.activeUser.setNew_reply("0");
    }
    updateReplyBadge();
    if (mineFragment != null) mineFragment.refreshUserInfo(); // 同步「我的」页回复角标
  }

  /** 信息流开关可能刚从设置页改过，回到该标签时切到对应的页面 */
  private void syncGuidanceFragment() {
    if (SMTHApplication.currentTabId != R.id.nav_guidance || hotTopicFragment == null || feedFragment == null) {
      return;
    }
    Fragment current = getSupportFragmentManager().findFragmentById(R.id.content_frame);
    // 用户可能正停在设置/关于等抽屉页面，这时不要抢着换掉
    if (current != hotTopicFragment && current != feedFragment) {
      return;
    }
    if (current != feedFragment) {
      getSupportFragmentManager().beginTransaction()
          .replace(R.id.content_frame, feedFragment)
          .commitAllowingStateLoss();
      setTitle(SMTHApplication.App_Title_Prefix + "信息流");
    }
  }

  protected void initFragments() {
    hotTopicFragment = new HotTopicFragment();
    feedFragment = new FeedFragment();

    // following initilization can be delayed
    favoriteBoardFragment = new FavoriteBoardFragment();
    allBoardFragment = new AllBoardFragment();
    mailListFragment = new MailListFragment();
    mineFragment = new MineFragment();

    preferenceFragment = new MyPreferenceFragment();
    aboutFragment = new LibsBuilder().supportFragment();
  }

  @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
    super.onActivityResult(requestCode, resultCode, data);
//    Log.d(TAG, "receive login result, requestCode = " + requestCode);
    if (requestCode == LOGIN_ACTIVITY_REQUEST_CODE) {
//      Log.d(TAG, "receive login result, resultCode = " + resultCode);
      updateUserStatusNow();
    }
    // 重登结果可能先于收藏夹首次创建。只立即刷新当前页，避免启动隐藏页面的请求。
    if (com.zfdang.zsmth_android.helpers.LoginRecoveryHelper.isLoginResult(requestCode)
        && resultCode == RESULT_OK) {
      FeedFragment.invalidateCache();
      Fragment current = getSupportFragmentManager().findFragmentById(R.id.content_frame);
      if (current instanceof FavoriteBoardFragment) {
        ((FavoriteBoardFragment) current).RefreshFavoriteBoardsWithCache();
      } else {
        if (favoriteBoardFragment != null) favoriteBoardFragment.reloadOnNextOpen();
        if (current instanceof FeedFragment) ((FeedFragment) current).refreshFromMenu();
      }
    }
  }

  @Override public boolean onPrepareOptionsMenu(Menu menu) {
    MenuItem login = menu.findItem(R.id.main_action_login);
    MenuItem logout = menu.findItem(R.id.main_action_logout);
    if (SMTHApplication.isValidUser()) {
      login.setVisible(false);
      logout.setVisible(true);
    } else {
      login.setVisible(true);
      logout.setVisible(false);
    }
    return super.onPrepareOptionsMenu(menu);
  }

  // update header view in navigation header
  public void UpdateNavigationViewHeader() {
    // update optionMenu
    getWindow().invalidatePanelMenu(Window.FEATURE_OPTIONS_PANEL);

    if (SMTHApplication.isValidUser()) {
      // update user to logined user
      mUsername.setText(SMTHApplication.activeUser.getId());
      String faceURL = SMTHApplication.activeUser.getFace_url();
      if (faceURL != null) {
        mAvatar.setImageFromStringURL(faceURL);
      }
      SMTHApplication.displayedUserId = SMTHApplication.activeUser.getId();
      init_keep_alive_service();
    } else {
      // when user is invalid, set notice to login
      mUsername.setText(getString(R.string.nav_header_click_to_login));
      mAvatar.setImageResource(R.drawable.ic_person_black_48dp);
      SMTHApplication.displayedUserId = "guest";
      KeepAliveService.stop(this);
    }

    // 「我的」页面也在展示用户信息，同步刷新
    if (mineFragment != null) {
      mineFragment.refreshUserInfo();
    }
    updateReplyBadge();
  }

  /** 子页面(邮件列表等)右滑返回时调用：回到当前 tab 根页面 */
  public void onChildPageSwipeBack() {
    handleBackAction();
  }

  /**
   * 子页面显示期间禁用抽屉边缘手势：避免"从左边右滑返回"被 DrawerLayout 拦截成打开抽屉。
   * 子页面有自己的底部导航，禁用抽屉边缘不影响切换。
   */
  public void setDrawerEdgeEnabledForChild(boolean enabled) {
    if (mDrawer == null) return;
    mDrawer.setDrawerLockMode(enabled
        ? androidx.drawerlayout.widget.DrawerLayout.LOCK_MODE_UNLOCKED
        : androidx.drawerlayout.widget.DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
  }

  private void handleBackAction() {
    if (mDrawer.isDrawerOpen(GravityCompat.START)) {
      mDrawer.closeDrawer(GravityCompat.START);
      return;
    }

    // handle back button for all fragment
    Fragment fragment = getSupportFragmentManager().findFragmentById(R.id.content_frame);
    if (fragment instanceof FavoriteBoardFragment) {
      if (!favoriteBoardFragment.isAtRoot()) {
        favoriteBoardFragment.popPath();
        favoriteBoardFragment.RefreshFavoriteBoards();
        return;
      }
    }

    // 信息流 tab 的根页面有两个：新版 feedFragment 和旧版 hotTopicFragment，
    // 由设置开关决定显示哪个。当前停在任一根页面时按返回键应直接双击退出，
    // 不能硬编码跳回 hotTopicFragment（否则从新版信息流返回会冒出旧版十大页面）。
    if (fragment != hotTopicFragment && fragment != feedFragment) {
      int tab = SMTHApplication.currentTabId;
      // 已经在当前底栏标签的根页面: 直接双击退出, 不要再 replace 到别的 tab。
      // (修复: 原来从「我的」按返回会落入默认分支跳到版面页面)
      boolean atRoot = (tab == R.id.nav_mine && fragment == mineFragment)
          || (tab == R.id.nav_all_boards && fragment == hotTopicFragment)
          || (tab == R.id.nav_favorite && fragment == favoriteBoardFragment)
          || (tab == R.id.nav_guidance && (fragment == feedFragment || fragment == hotTopicFragment));
      if (atRoot) {
        DoubleBackToExit();
        return;
      }

      // 从当前 tab 进入了子页面(站内信/关于/所有版面等): 返回到当前 tab 的根页面
      Fragment target = hotTopicFragment;
      String title = "首页导读";
      if (tab == R.id.nav_mine) {
        target = mineFragment;
        title = "我的";
      } else if (tab == R.id.nav_all_boards) {
        target = hotTopicFragment;
        title = "版面";
      } else if (tab == R.id.nav_favorite) {
        target = favoriteBoardFragment;
        title = "收藏夹";
      } else if (tab == R.id.nav_guidance) {
        target = feedFragment;
        title = "信息流";
      }

      FragmentManager fm = getSupportFragmentManager();
      fm.beginTransaction().replace(R.id.content_frame, target).commit();
      setTitle(SMTHApplication.App_Title_Prefix + title);
      return;
    }

    // for other cases, double back to exit app
    DoubleBackToExit();
  }

  private void DoubleBackToExit() {
    if (mDoubleBackToExit) {
      // if mDoubleBackToExit is true, exit now
      quitNow();
    } else {
      // set mDoubleBackToExit = true, and set delayed task to
      // reset it to false
      mDoubleBackToExit = true;
      if (mHandler == null) {
        mHandler = new Handler();
      }
      // reset will be run after 2000 ms
      mHandler.postDelayed(new PendingDoubleBackToExit(), 2000);
      Toast.makeText(this, "再按一次退出zSMTH", Toast.LENGTH_SHORT).show();
    }
  }

  private void quitNow() {
    // stop keep alive service
    KeepAliveService.stop(this);

    // quit
    finish();
    android.os.Process.killProcess(android.os.Process.myPid());
    System.exit(0);
  }

  // show information dialog, called by first run
  private void showInfoDialog() {
    // read version info from androidmanifest.xml
    String versionName = "unknown";
    int versionCode = 0;
    PackageManager pm = getPackageManager();
    try {
      PackageInfo pi = pm.getPackageInfo(getPackageName(), 0);
      versionName = pi.versionName;
      versionCode = pi.versionCode;
    } catch (PackageManager.NameNotFoundException e) {
      Log.e(TAG, "showInfoDialog: " + Log.getStackTraceString(e));
    }

    // generate about_content with version from manifest
    String content_with_version = getString(R.string.about_content, versionName, versionCode);

    // linkify
    final SpannableString msg = new SpannableString(content_with_version);
    Linkify.addLinks(msg, Linkify.WEB_URLS);

    final AlertDialog dlg =
        new AlertDialog.Builder(this).setIcon(R.drawable.ic_launcher).setTitle(R.string.about_title).setMessage(msg).create();

    dlg.setButton(AlertDialog.BUTTON_POSITIVE, getString(R.string.about_close), new DialogInterface.OnClickListener() {

      @Override public void onClick(DialogInterface dialog, int which) {
        // do nothing here
      }
    });

    dlg.show();

    // Make the textview clickable. Must be called after show()
    ((TextView) dlg.findViewById(android.R.id.message)).setMovementMethod(LinkMovementMethod.getInstance());

    // 10 秒后自动关闭：用 dialog 窗口的 decor view 发延迟任务，用户提前关闭时移除，
    // 避免误操作或泄漏。Activity/窗口销毁后 view 的 handler 也随之失效，不会崩溃。
    final Runnable autoDismiss = new Runnable() {
      @Override public void run() {
        if (dlg.isShowing()) {
          dlg.dismiss();
        }
      }
    };
    final View decorView = dlg.getWindow() == null ? null : dlg.getWindow().getDecorView();
    if (decorView != null) {
      decorView.postDelayed(autoDismiss, 10000);
      dlg.setOnDismissListener(new DialogInterface.OnDismissListener() {
        @Override public void onDismiss(DialogInterface dialog) {
          decorView.removeCallbacks(autoDismiss);
        }
      });
    }
  }

  @Override public boolean onCreateOptionsMenu(Menu menu) {
    // Inflate the menu; this adds items to the action bar if it is present.
    getMenuInflater().inflate(R.menu.main_menu, menu);
    return true;
  }

  @Override public boolean onOptionsItemSelected(MenuItem item) {
    // Handle action bar item clicks here. The action bar will
    // automatically handle clicks on the Home/Up button, so long
    // as you specify a parent activity in AndroidManifest.xml.
    int id = item.getItemId();
    if (id == R.id.main_action_refresh) {
      refreshCurrentPage();
      return true;
    } else if (id == R.id.main_action_notifications) {
      if (Build.VERSION.SDK_INT >= 33) {
        androidx.core.app.ActivityCompat.requestPermissions(this,
            new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 1028);
      } else {
        Toast.makeText(this, "请在系统应用设置中管理消息通知", Toast.LENGTH_SHORT).show();
      }
      return true;
    } else if (id == R.id.main_action_child_safety) {
      startActivity(new Intent(this, ChildSafetyActivity.class));
      return true;
    } else if (id == R.id.main_action_login) {
      onLogin();
      return true;
    } else if (id == R.id.main_action_logout) {
      onLogout();
      return true;
    } else if (id == android.R.id.home) {
      this.handleBackAction();
      return true;
    }

    return super.onOptionsItemSelected(item);
  }

  /** 标题栏的刷新按钮：按当前停留的页面分别刷新 */
  private void refreshCurrentPage() {
    Fragment current = getSupportFragmentManager().findFragmentById(R.id.content_frame);
    if (current == null) {
      return;
    }
    if (current == feedFragment) {
      feedFragment.refreshFromMenu();
    } else if (current == hotTopicFragment) {
      hotTopicFragment.RefreshGuidanceFromWWW();
    } else if (current == favoriteBoardFragment) {
      favoriteBoardFragment.RefreshFavoriteBoardsWithCache();
    } else if (current == allBoardFragment) {
      allBoardFragment.LoadAllBoardsWithoutCache();
    } else if (current == mineFragment) {
      mineFragment.refreshUserInfo();
    }
  }

  public void onLogin() {
    // still use the previous login method
    Intent intent = new Intent(this, LoginActivity.class);
    startActivityForResult(intent, LOGIN_ACTIVITY_REQUEST_CODE);
  }

  /**
   * 后台静默登录遇到验证码时调用：直接用已保存的账号密码拉起可见的 WebView 登录页，
   * 页面会自动填表，用户只需过验证码。登录成功后回到本页刷新状态。
   */
  private void launchCaptchaLoginPage() {
    String username = Settings.getInstance().getUsername();
    String password = Settings.getInstance().getPassword();
    if (username == null || username.isEmpty() || password == null || password.isEmpty()) {
      // 没有保存的账号，退回普通登录页让用户输入
      onLogin();
      return;
    }
    try {
      Intent intent = new Intent(this, WebviewLoginActivity.class);
      intent.putExtra(LoginActivity.USERNAME, username);
      intent.putExtra(LoginActivity.PASSWORD, password);
      // 自动恢复必须绕过"cookie 已有用户名就短路"，真正提交表单停到极验
      intent.putExtra(LoginActivity.FORCE_LOGIN, true);
      startActivityForResult(intent, LOGIN_ACTIVITY_REQUEST_CODE);
    } catch (Throwable t) {
      android.util.Log.e(TAG, "launch captcha login page failed", t);
      onLogin();
    }
  }

  public void onLogout() {
    onLogout(null);
  }

  /**
   * 注销登录。onDone 可为 null；无论成功失败都会在结束时回调一次（最多一次），
   * 供「批量清理历史 UTMP 会话」这类需要串行等待的流程使用。
   */
  public void onLogout(final Runnable onDone) {
    // 状态机：用户主动注销 → USER_LOGGED_OUT（禁止自动登录）
    com.zfdang.zsmth_android.helpers.LoginStateManager.onUserLogout();
    if (mailListFragment != null) mailListFragment.clearMailbox();
    UpdateNavigationViewHeader();

    // 兜底：网络卡住时最多等 5 秒也要继续下一步，避免批量流程停滞
    final android.os.Handler handler = new android.os.Handler(getMainLooper());
    final boolean[] done = {false};
    final Runnable finish = () -> {
      if (done[0]) return;
      done[0] = true;
      handler.removeCallbacksAndMessages(null);
      // 服务端注销请求已结束(成功/失败/超时), 此时才清本地三件套 cookie。
      // 不能提前清: POST ajax_logout.json 需要带当前 cookie 才能让服务端终止会话,
      // 否则服务端看到未登录请求返回405 → 会话残留 → "账号过多"。
      com.zfdang.zsmth_android.WebviewCookieHandler.clearUtmpTriple("user logout finished");
      if (onDone != null) onDone.run();
    };
    if (onDone != null) {
      handler.postDelayed(finish, 5000);
    }

    SMTHHelper helper = SMTHHelper.getInstance();
    helper.wService.logout()
        .observeOn(AndroidSchedulers.mainThread())
        .subscribeOn(Schedulers.io())
        .subscribe(new Observer<AjaxResponse>() {
          @Override public void onSubscribe(@NonNull Disposable disposable) {

          }

          @Override public void onNext(@NonNull AjaxResponse ajaxResponse) {
            // 2026-12-18: POST 注销返回 ajax_st=1 即服务端已终止会话。
            // 再查一次 ajax_session 确认(id=guest / is_login=false), 写日志便于核实"真的注销了"。
            boolean apiOk = ajaxResponse != null && ajaxResponse.getAjax_st() == AjaxResponse.AJAX_RESULT_OK;
            com.zfdang.zsmth_android.helpers.DiagLogger.log("Logout", "SERVER_RESULT",
                com.zfdang.zsmth_android.helpers.DiagLogger.PASS,
                "ajax_st=" + (ajaxResponse == null ? "null" : ajaxResponse.getAjax_st())
                    + " msg=" + (ajaxResponse == null ? "" : ajaxResponse.getAjax_msg()));
            if (apiOk) {
              SMTHHelper.getInstance().wService.queryActiveUserStatus()
                  .subscribeOn(Schedulers.io())
                  .observeOn(AndroidSchedulers.mainThread())
                  .subscribe(status -> {
                    boolean loggedOut = status == null || !status.is_login()
                        || "guest".equalsIgnoreCase(status.getId());
                    com.zfdang.zsmth_android.helpers.DiagLogger.log("Logout",
                        loggedOut ? "VERIFY_OK" : "VERIFY_FAIL",
                        loggedOut ? com.zfdang.zsmth_android.helpers.DiagLogger.PASS
                                  : com.zfdang.zsmth_android.helpers.DiagLogger.FAIL,
                        "after logout: id=" + (status == null ? "null" : status.getId())
                            + " is_login=" + (status == null ? "null" : status.is_login()));
                  }, verifyErr -> com.zfdang.zsmth_android.helpers.DiagLogger.log("Logout",
                      "VERIFY_ERR", com.zfdang.zsmth_android.helpers.DiagLogger.FAIL,
                      String.valueOf(verifyErr)));
            }
            Toast.makeText(MainActivity.this, "已退出登录", Toast.LENGTH_SHORT).show();
            finish.run();
          }

          @Override public void onError(@NonNull Throwable e) {
            // 服务端注销失败(网络/接口异常): 本地注销(onUserLogout 清cookie+状态)已完成。
            // 记录日志供排查, 不弹"失败"误导用户(本地已退出), 但要提醒可能需要在网页端确认会话。
            com.zfdang.zsmth_android.helpers.DiagLogger.log("Logout", "SERVER_FAIL",
                com.zfdang.zsmth_android.helpers.DiagLogger.FAIL, "server logout error: " + e);
            Toast.makeText(MainActivity.this, "已退出登录", Toast.LENGTH_SHORT).show();
            finish.run();
          }

          @Override public void onComplete() {
            finish.run();
          }
        });
  }

  @SuppressWarnings("StatementWithEmptyBody") @Override public boolean onNavigationItemSelected(MenuItem item) {
    int id = item.getItemId();
    return onNavigationItemID(id);
  }

  /** 从"版面"tab的搜索横条跳到"所有版面"页，并带关键词过滤 */
  public void openAllBoardsWithSearch(String query) {
    if (allBoardFragment == null) return;
    allBoardFragment.setPendingQuery(query);
    FragmentManager fm = getSupportFragmentManager();
    fm.beginTransaction().replace(R.id.content_frame, allBoardFragment).commit();
    setTitle(SMTHApplication.App_Title_Prefix + "所有版面");
    SMTHApplication.currentTabId = R.id.nav_all_boards;
  }

  public boolean onNavigationItemID(int menuID) {
    // Handle navigation view item clicks here.
    Fragment fragment = null;
    String title = "";

    if (menuID == R.id.nav_guidance) {
      // 信息流写死常开：此tab永远显示feedFragment，不再切回十大
      fragment = feedFragment;
      title = "信息流";
    } else if (menuID == R.id.nav_favorite) {
      fragment = favoriteBoardFragment;
      title = "收藏夹";
    } else if (menuID == R.id.nav_all_boards) {
      // 版面tab = 搜索版面横条 + 水木十大
      fragment = hotTopicFragment;
      title = "版面";
    } else if (menuID == R.id.nav_mail) {
      fragment = mailListFragment;
      title = "邮件";
    } else if (menuID == R.id.nav_mine) {
      fragment = mineFragment;
      title = "我的";
    } else if (menuID == R.id.nav_setting) {
      //            fragment = settingFragment;
      fragment = preferenceFragment;
      title = "设置";
    } else if (menuID == R.id.nav_block) {
      // 屏蔽设置是独立页面, 不切换 fragment
      startActivity(new Intent(this, BlockSettingsActivity.class));
    } else if (menuID == R.id.nav_about) {
      fragment = aboutFragment;
      title = "关于";
    } else if(menuID == R.id.nav_night_mode) {
      boolean bNightMode = Settings.getInstance().isNightMode();
      Settings.getInstance().setNightMode(!bNightMode);
      setApplicationNightMode();
    }

    // switch fragment
    if (fragment != null) {
      FragmentManager fm = getSupportFragmentManager();
      fm.beginTransaction().replace(R.id.content_frame, fragment).commit();

      // favorite board will manage the title by itself. its title will vary depending on folder path
      if (fragment != favoriteBoardFragment) {
        setTitle(SMTHApplication.App_Title_Prefix + title);
      }
    }

    // 底栏上的四个主标签，切换时同步高亮，避免抽屉和底栏状态不一致
    // 注意：站内信(nav_mail)已经从底栏移到「我的」页面里，不再作为底栏标签
    boolean isBottomTab = menuID == R.id.nav_guidance || menuID == R.id.nav_all_boards
        || menuID == R.id.nav_favorite || menuID == R.id.nav_mine;
    if (isBottomTab) {
      SMTHApplication.currentTabId = menuID;
    }
    if (mBottomNav != null && isBottomTab) {
      Menu bottomMenu = mBottomNav.getMenu();
      MenuItem target = bottomMenu.findItem(menuID);
      if (target != null && !target.isChecked()) {
        target.setChecked(true);
      }
    }

    mDrawer.closeDrawer(GravityCompat.START);
    return true;
  }

  public void setApplicationNightMode() {
    boolean bNightMode = Settings.getInstance().isNightMode();
    if (bNightMode) {
      AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
    } else {
      AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
    }

    Activity activity = this;
    Intent intent = new Intent(activity.getApplicationContext(), MainActivity.class);
    intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
    startActivity(intent);
    activity.finish();
  }

  public void testCodes() {
  }

  @Override public void onClick(View v) {
    int id = v.getId();
    if (id == R.id.nav_user_avatar || id == R.id.nav_user_name) {
      // 点击图标或者文字，都弹出登录对话框或者profiel对话框
      mDrawer.closeDrawer(GravityCompat.START);
      if (SMTHApplication.activeUser != null && !SMTHApplication.activeUser.getId().equals("guest")) {
        Intent intent = new Intent(this, QueryUserActivity.class);
        intent.putExtra(SMTHApplication.QUERY_USER_INFO, SMTHApplication.activeUser.getId());
        startActivity(intent);
      } else {
        onLogin();
      }
    }
  }

  @Override public void onTopicFragmentInteraction(Topic item) {
    // will be triggered in HotTopicFragment
    Fragment fragment = getSupportFragmentManager().findFragmentById(R.id.content_frame);
    if (fragment == hotTopicFragment) {
      if (item.isCategory) return;
      Intent intent = new Intent(this, PostListActivity.class);
      intent.putExtra(SMTHApplication.TOPIC_OBJECT, item);
      intent.putExtra(SMTHApplication.FROM_BOARD, SMTHApplication.FROM_BOARD_HOT);
      startActivity(intent);
    }
  }

  @Override public void onMailInteraction(Mail item, int position) {
    if (item.isCategory) return;

    // mark item as readed
    mailListFragment.markMailAsReaded(position);
    // MailListFragment
    Intent intent = new Intent(this, MailContentActivity.class);
    intent.putExtra(SMTHApplication.MAIL_OBJECT, item);
    startActivity(intent);
  }

  @Override public void onBoardFragmentInteraction(Board item) {
    // shared by FavoriteBoard & AllBoard fragment
    Fragment fragment = getSupportFragmentManager().findFragmentById(R.id.content_frame);
    Log.d(TAG, item.toString());
    if (fragment == favoriteBoardFragment) {
      // favorite fragment, we might enter a folder or section
      if (item.isFolder() || item.isSection()) {
          favoriteBoardFragment.pushPath(item);
          favoriteBoardFragment.RefreshFavoriteBoards();
          return;
      }
    }

    // if it's a normal board, show postlist in the board
    if(item.isBoard()) {
      startBoardTopicActivity(item);
    }
  }

  @Override public void onBoardLongClick(final Board board) {
    // shared by FavoriteBoard & AllBoard fragment
    // long click to remove board from favorite
    Fragment fragment = getSupportFragmentManager().findFragmentById(R.id.content_frame);
    if (fragment == favoriteBoardFragment) {
      // favorite fragment, remove the board
      if (board.isBoard()) {
        // confirm dialog
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        String title = String.format("将版面\"%s\"从收藏夹中删除么？", board.getBoardName());
        builder.setTitle("收藏夹操作").setMessage(title);

        builder.setPositiveButton("删除", new DialogInterface.OnClickListener() {
          @Override public void onClick(DialogInterface dialog, int which) {
            dialog.dismiss();

            String favid = favoriteBoardFragment.getCurrentPathInString();
            // 收藏夹根目录 getCurrentPathInString() 返回空串，会拼成 /nForum/fav/op/.json（405）；
            // 新版接口根目录 id 必须显式传 "0"（与网页 JS favorites(0, {ac:'db',v:board}) 一致）。
            if (TextUtils.isEmpty(favid)) favid = "0";
            final String finalFavid = favid;
            SMTHHelper helper = SMTHHelper.getInstance();
            helper.wService.manageFavoriteBoard(finalFavid, "db", board.getBoardEngName())
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(new Observer<AjaxResponse>() {
                  @Override public void onSubscribe(@NonNull Disposable disposable) {
                  }

                  @Override public void onNext(@NonNull AjaxResponse ajaxResponse) {
                    Log.d(TAG, "onNext: " + ajaxResponse.toString());
                    DiagLogger.log("Favorite",
                        ajaxResponse.getAjax_st() == AjaxResponse.AJAX_RESULT_OK ? "DEL_OK" : "DEL_FAIL",
                        ajaxResponse.getAjax_st() == AjaxResponse.AJAX_RESULT_OK ? DiagLogger.PASS : DiagLogger.FAIL,
                        "favid=" + finalFavid + " board=" + board.getBoardEngName() + " " + ajaxResponse.getAjax_code() + " " + ajaxResponse.getAjax_msg());
                    if (ajaxResponse.getAjax_st() == AjaxResponse.AJAX_RESULT_OK) {
                      Toast.makeText(MainActivity.this, ajaxResponse.getAjax_msg(), Toast.LENGTH_SHORT).show();
                      // 删除成功后自动刷新收藏夹：清缓存并从服务端重新加载(会保留本地拖拽顺序)
                      if (favoriteBoardFragment != null) {
                        favoriteBoardFragment.RefreshFavoriteBoardsWithCache();
                      }
                    } else {
                      Toast.makeText(MainActivity.this,
                          TextUtils.isEmpty(ajaxResponse.getAjax_msg()) ? "删除收藏版面失败！" : ajaxResponse.getAjax_msg(),
                          Toast.LENGTH_LONG).show();
                    }
                  }

                  @Override public void onError(@NonNull Throwable e) {
                    DiagLogger.log("Favorite", "DEL_ERROR", DiagLogger.FAIL,
                        "favid=" + finalFavid + " board=" + board.getBoardEngName() + " " + e);
                    // 非 2xx 也可能带标准 AjaxResponse body，取出服务端消息再提示。
                    AjaxResponse errorResponse = AjaxErrorHelper.parse(e);
                    String msg = errorResponse != null ? errorResponse.getAjax_msg() : AjaxErrorHelper.message(e, null);
                    Toast.makeText(MainActivity.this,
                        TextUtils.isEmpty(msg) ? "删除收藏版面失败！" : "删除收藏版面失败！\n" + msg,
                        Toast.LENGTH_LONG).show();
                  }

                  @Override public void onComplete() {
                  }
                });
          }
        });
        builder.setNegativeButton("取消", new DialogInterface.OnClickListener() {
          @Override public void onClick(DialogInterface dialog, int which) {
            dialog.dismiss();
          }
        });
        AlertDialog noticeDialog = builder.create();
        noticeDialog.show();
      }
    }
  }

  public void startBoardTopicActivity(Board board) {
    Intent intent = new Intent(this, BoardTopicActivity.class);
    intent.putExtra(SMTHApplication.BOARD_OBJECT, (Parcelable) board);
    startActivity(intent);
  }

  class PendingDoubleBackToExit implements Runnable {
    public void run() {
      mDoubleBackToExit = false;
    }
  }

  @Override protected void onDestroy() {
    if (mReceiver != null) {
      mReceiver.setReceiver(null);
      if (SMTHApplication.mUserStatusReceiver == mReceiver) SMTHApplication.mUserStatusReceiver = null;
    }
    super.onDestroy();
  }
}
