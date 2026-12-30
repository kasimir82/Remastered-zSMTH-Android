package com.zfdang.zsmth_android;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.util.Log;
import com.zfdang.SMTHApplication;
import com.zfdang.devicemodeltomarketingname.DeviceMarketingName;

/**
 * Usage:
 * String username = Settings.getInstance().getUsername();
 * Settings.getInstance().setUsername("mozilla");
 */

/*
how to add a new setting:
1. create private String setting_key
2. create private local variable
3. init the variable in initSetting()
4. implement get and set methods to access the setting
*/
public class Settings {

  private static final String USERNAME_KEY = "username";
  private String mUsername;

  public String getUsername() {
    return mUsername;
  }

  public void setUsername(String mUsername) {
    if (this.mUsername == null || !this.mUsername.equals(mUsername)) {
      this.mUsername = mUsername;
      mEditor.putString(USERNAME_KEY, this.mUsername);
      mEditor.commit();
    }
  }

  private static final String PASSWORD_KEY = "password";
  private String mPassword;

  public String getPassword() {
    return mPassword;
  }

  public void setPassword(String mPassword) {
    if (this.mPassword == null || !this.mPassword.equals(mPassword)) {
      this.mPassword = mPassword;
      mEditor.putString(PASSWORD_KEY, this.mPassword);
      mEditor.commit();
    }
  }

  // save login information
  private static final String SAVE_INFO = "save_info";
  private boolean bSaveInfo;

  public boolean isSaveInfo() {
    return bSaveInfo;
  }

  public void setSaveInfo(boolean mSaveInfo) {
    if (this.bSaveInfo != mSaveInfo) {
      this.bSaveInfo = mSaveInfo;
      mEditor.putBoolean(SAVE_INFO, this.bSaveInfo);
      mEditor.commit();
    }
  }


  // last login success
  private static final String LAST_LOGIN_SUCCESS = "last_login_success";
  private boolean bLastLoginSuccess;

  public boolean isLastLoginSuccess() {
    return bLastLoginSuccess;
  }

  public void setLastLoginSuccess(boolean bLastLoginSuccess) {
    if (this.bLastLoginSuccess != bLastLoginSuccess) {
      this.bLastLoginSuccess = bLastLoginSuccess;
      mEditor.putBoolean(LAST_LOGIN_SUCCESS, this.bLastLoginSuccess);
      mEditor.commit();
    }
  }

  /**
   * 上次成功登录的时间戳(毫秒)。cookie 由 WebView CookieManager 持久化，登录成功后
   * 一段时间内不应再次自动登录——水木对频繁登录有限制(会返回"账号过多/请勿频繁登录")。
   */
  private static final String LAST_LOGIN_TIME = "last_login_time";
  private long lastLoginTime;

  public long getLastLoginTime() {
    return lastLoginTime;
  }

  public void setLastLoginTime(long time) {
    if (this.lastLoginTime != time) {
      this.lastLoginTime = time;
      mEditor.putLong(LAST_LOGIN_TIME, this.lastLoginTime);
      mEditor.commit();
    }
  }

  /**
   * 被水木判定"登录过于频繁"后的冷却截止时间(毫秒)，在此之前不再自动登录。
   */
  private static final String LOGIN_COOLDOWN_UNTIL = "login_cooldown_until";
  private long loginCooldownUntil;

  public long getLoginCooldownUntil() {
    return loginCooldownUntil;
  }

  public void setLoginCooldownUntil(long time) {
    if (this.loginCooldownUntil != time) {
      this.loginCooldownUntil = time;
      mEditor.putLong(LOGIN_COOLDOWN_UNTIL, this.loginCooldownUntil);
      mEditor.commit();
    }
  }

  // 静默登录成功后锁闭自动登录的截止时间（2分钟）。期间只做cookie检查，不再登录。
  private static final String AUTO_LOGIN_LOCKED_UNTIL = "auto_login_locked_until";
  private long autoLoginLockedUntil;

  public long getAutoLoginLockedUntil() {
    return autoLoginLockedUntil;
  }

  public void setAutoLoginLockedUntil(long time) {
    if (this.autoLoginLockedUntil != time) {
      this.autoLoginLockedUntil = time;
      mEditor.putLong(AUTO_LOGIN_LOCKED_UNTIL, this.autoLoginLockedUntil);
      mEditor.commit();
    }
  }

  /**
   * 最近一次登录受限的原因文案(如「登录窗口过多，服务器拒绝了本次登录」)，
   * 供「我的」页账号卡片在未登录时展示。登录成功后清空。
   */
  private static final String LOGIN_RESTRICTION_REASON = "login_restriction_reason";
  private String loginRestrictionReason;

  public String getLoginRestrictionReason() {
    return loginRestrictionReason;
  }

  public void setLoginRestrictionReason(String reason) {
    String value = reason == null ? "" : reason;
    if (!value.equals(this.loginRestrictionReason)) {
      this.loginRestrictionReason = value;
      mEditor.putString(LOGIN_RESTRICTION_REASON, value);
      mEditor.commit();
    }
  }

  // 登录状态机三态(LOGGED_IN/USER_LOGGED_OUT/SESSION_LOST)，唯一状态来源。
  private static final String LOGIN_STATE = "login_state";
  private String loginState;

  public String getLoginState() { return loginState; }
  public void setLoginState(String state) {
    String value = state == null ? "SESSION_LOST" : state;
    if (!value.equals(this.loginState)) {
      this.loginState = value;
      mEditor.putString(LOGIN_STATE, value);
      mEditor.commit();
    }
  }

  // after user init login action, set online = true;
  // after user init logout action, set online = false;
  // this value will impact autoLogin behaviour of service
  private static final String USER_ONLINE = "user_online";
  private boolean bUserOnline;

  public boolean isUserOnline() {
    return bUserOnline;
  }

  public void setUserOnline(boolean bUserOnline) {
    if (this.bUserOnline != bUserOnline) {
      this.bUserOnline = bUserOnline;
      mEditor.putBoolean(USER_ONLINE, this.bUserOnline);
      mEditor.commit();
    }
  }


  // use device signature or not
  private static final String USE_DEVICE_SIGNATURE = "use_device_signature";
  private boolean bUseSignature;

  public boolean bUseSignature() {
    return bUseSignature;
  }

  public void setUseSignature(boolean bUseSignature) {
    if (this.bUseSignature != bUseSignature) {
      this.bUseSignature = bUseSignature;
      mEditor.putBoolean(USE_DEVICE_SIGNATURE, this.bUseSignature);
      mEditor.commit();
    }
  }

  // customized device signature
  private static final String DEVICE_SIGNATURE = "device_signature";
  private String mSignature;

  public String getSignature() {
    if (mSignature != null && mSignature.length() > 0) {
      return mSignature;
    } else {
      return "Android";
    }
  }

  public void setSignature(String signature) {
    if (this.mSignature == null || !this.mSignature.equals(signature)) {
      this.mSignature = signature;
      mEditor.putString(DEVICE_SIGNATURE, this.mSignature);
      mEditor.commit();
    }
  }

  // 隐藏所有0回复帖子(信息流+版面列表)，默认关闭
  private static final String HIDE_ZERO_REPLY = "hide_zero_reply";
  private boolean mHideZeroReply;

  public boolean isHideZeroReply() {
    return mHideZeroReply;
  }

  public void setHideZeroReply(boolean value) {
    if (this.mHideZeroReply != value) {
      this.mHideZeroReply = value;
      mEditor.putBoolean(HIDE_ZERO_REPLY, value);
      mEditor.commit();
    }
  }

  // show sticky topics or not
  private static final String SHOW_STICKY_TOPIC = "show_sticky_topic";
  private boolean mShowSticky;

  public boolean isShowSticky() {
    return mShowSticky;
  }

  public void setShowSticky(boolean mShowSticky) {
    if (this.mShowSticky != mShowSticky) {
      this.mShowSticky = mShowSticky;
      mEditor.putBoolean(SHOW_STICKY_TOPIC, this.mShowSticky);
      mEditor.commit();
    }
  }

  public void toggleShowSticky() {
    this.mShowSticky = !this.mShowSticky;
    mEditor.putBoolean(SHOW_STICKY_TOPIC, this.mShowSticky);
    mEditor.commit();
  }

  // save forward target
  private static final String FORWARD_TAEGET = "forward_target";
  private String mTarget;

  public String getTarget() {
    return mTarget;
  }

  public void setTarget(String target) {
    if (this.mTarget == null || !this.mTarget.equals(target)) {
      this.mTarget = target;
      mEditor.putString(FORWARD_TAEGET, this.mTarget);
      mEditor.commit();
    }
  }

  // load original image in post list, or load resized image
  // FS image viewer will always load original image
  private static final String LOAD_ORIGINAL_IMAGE = "LOAD_ORIGINAL_IMAGE";
  private boolean bLoadOriginalImage;

  public boolean isLoadOriginalImage() {
    return bLoadOriginalImage;
  }

  public void setLoadOriginalImage(boolean bLoadOriginalImage) {
    if (this.bLoadOriginalImage != bLoadOriginalImage) {
      this.bLoadOriginalImage = bLoadOriginalImage;
      mEditor.putBoolean(LOAD_ORIGINAL_IMAGE, this.bLoadOriginalImage);
      mEditor.commit();
    }
  }

  // render image in grid mode
  private static final String IMAGE_GRID_MODE = "IMAGE_GRID_MODE";
  private boolean bImageGridMode;

  public boolean isImageGridMode() {
    return bImageGridMode;
  }

  public void setImageGridMode(boolean bImageGridMode) {
    if (this.bImageGridMode != bImageGridMode) {
      this.bImageGridMode = bImageGridMode;
      mEditor.putBoolean(IMAGE_GRID_MODE, this.bImageGridMode);
      mEditor.commit();
    }
  }

  // use normal login, or with verification
  private static final String LOGIN_WITH_VERIFICATION = "LOGIN_WITH_VERIFICATION";
  private boolean bLoginWithVerification;

  public boolean isLoginWithVerification() {
    return bLoginWithVerification;
  }

  public void setLoginWithVerification(boolean value) {
    if (this.bLoginWithVerification != value) {
      this.bLoginWithVerification = value;
      mEditor.putBoolean(LOGIN_WITH_VERIFICATION, this.bLoginWithVerification);
      mEditor.commit();
    }
  }

  // load image from cdn, or from smth website directly
  // https://www.mysmth.net/nForum/#!article/PocketLife/3100239
  // https://static.mysmth.net/nForum/#!article/PocketLife/3100239
  private static final String IMAGE_SOURCE_CDN = "IMAGE_SOURCE_CDN";
  private boolean bImageSourceCDN;

  public boolean isImageSourceCDN() {
    return bImageSourceCDN;
  }

  public void setImageSourceCDN(boolean value) {
    if (this.bImageSourceCDN != value) {
      this.bImageSourceCDN = value;
      mEditor.putBoolean(IMAGE_SOURCE_CDN, this.bImageSourceCDN);
      mEditor.commit();
    }
  }

  // show board master only items in postlist actions
  private static final String BOARD_MASTER_ONLY = "BOARD_MASTER_ONLY";
  private boolean bBoardMasterOnly;

  public boolean isBoardMasterOnly() {
    return bBoardMasterOnly;
  }

  public void setBoardMasterOnly(boolean bBoardMasterOnly) {
    if (this.bBoardMasterOnly != bBoardMasterOnly) {
      this.bBoardMasterOnly = bBoardMasterOnly;
      mEditor.putBoolean(BOARD_MASTER_ONLY, this.bBoardMasterOnly);
      mEditor.commit();
    }
  }

  // night mode
  private static final String NIGHT_MODE = "NIGHT_MODE";
  private boolean bNightMode;

  public boolean isNightMode() {
    return bNightMode;
  }

  public void setNightMode(boolean bNightMode) {
    if (this.bNightMode != bNightMode) {
      this.bNightMode = bNightMode;
      mEditor.putBoolean(NIGHT_MODE, this.bNightMode);
      mEditor.commit();
    }
  }

  private static final String LAST_LAUNCH_VERSION = "LAST_LAUNCH_VERSION";
  private int iLastVersion;

  public boolean isFirstRun() {
    PackageManager pm = SMTHApplication.getAppContext().getPackageManager();
    int currentVersion = 0;
    try {
      PackageInfo pi = pm.getPackageInfo(SMTHApplication.getAppContext().getPackageName(), 0);
      currentVersion = pi.versionCode;
    } catch (PackageManager.NameNotFoundException e) {
      Log.e("Setting", "isFirstRun: " + Log.getStackTraceString(e));
    }

    if (currentVersion == iLastVersion) {
      return false;
    } else {
      this.iLastVersion = currentVersion;
      mEditor.putInt(LAST_LAUNCH_VERSION, this.iLastVersion);
      mEditor.commit();
      return true;
    }
  }

  private static final String NOTIFICATION_MAIL = "NOTIFICATION_MAIL";
  private boolean bNotificationMail;

  public boolean isNotificationMail() {
    return bNotificationMail;
  }

  public void setNotificationMail(boolean bNotificationMail) {
    if (this.bNotificationMail != bNotificationMail) {
      this.bNotificationMail = bNotificationMail;
      mEditor.putBoolean(NOTIFICATION_MAIL, this.bNotificationMail);
      mEditor.commit();
    }
  }

  private static final String NOTIFICATION_AT = "NOTIFICATION_AT";
  private boolean bNotificationAt;

  public boolean isNotificationAt() {
    return bNotificationAt;
  }

  public void setNotificationAt(boolean bNotificationAt) {
    if (this.bNotificationAt != bNotificationAt) {
      this.bNotificationAt = bNotificationAt;
      mEditor.putBoolean(NOTIFICATION_AT, this.bNotificationAt);
      mEditor.commit();
    }
  }

  private static final String NOTIFICATION_LIKE = "NOTIFICATION_LIKE";
  private boolean bNotificationLike;

  public boolean isNotificationLike() {
    return bNotificationLike;
  }

  public void setNotificationLike(boolean bNotificationLike) {
    if (this.bNotificationLike != bNotificationLike) {
      this.bNotificationLike = bNotificationLike;
      mEditor.putBoolean(NOTIFICATION_LIKE, this.bNotificationLike);
      mEditor.commit();
    }
  }

  private static final String NOTIFICATION_REPLY = "NOTIFICATION_REPLY";
  private boolean bNotificationReply;

  public boolean isNotificationReply() {
    return bNotificationReply;
  }

  public void setNotificationReply(boolean bNotificationReply) {
    if (this.bNotificationReply != bNotificationReply) {
      this.bNotificationReply = bNotificationReply;
      mEditor.putBoolean(NOTIFICATION_REPLY, this.bNotificationReply);
      mEditor.commit();
    }
  }

  private static final String LAUNCH_HOTTOPIC_AS_ENTRY = "LAUNCH_HOTTOPIC_AS_ENTRY";
  private boolean bLaunchHotTopic;

  public boolean isLaunchHotTopic() {
    return bLaunchHotTopic;
  }

  public void setLaunchHotTopic(boolean bLaunchHotTopic) {
    if (this.bLaunchHotTopic != bLaunchHotTopic) {
      this.bLaunchHotTopic = bLaunchHotTopic;
      mEditor.putBoolean(LAUNCH_HOTTOPIC_AS_ENTRY, this.bLaunchHotTopic);
      mEditor.commit();
    }
  }

  private static final String VOLUME_KEY_SCROLL = "VOLUME_KEY_SCROLL";
  private boolean bVolumeKeyScroll;

  public boolean isVolumeKeyScroll() {
    return bVolumeKeyScroll;
  }

  public void setVolumeKeyScroll(boolean bVolumeKeyScroll) {
    if (this.bVolumeKeyScroll != bVolumeKeyScroll) {
      this.bVolumeKeyScroll = bVolumeKeyScroll;
      mEditor.putBoolean(VOLUME_KEY_SCROLL, this.bVolumeKeyScroll);
      mEditor.commit();
    }
  }

  // 翻页震动：开关 + 时长(毫秒)
  private static final String PAGE_TURN_VIBRATE = "PAGE_TURN_VIBRATE";
  private static final String PAGE_TURN_VIBRATE_MS = "PAGE_TURN_VIBRATE_MS";
  private boolean bPageTurnVibrate;
  private int iPageTurnVibrateMs;

  public boolean isPageTurnVibrate() { return bPageTurnVibrate; }
  public void setPageTurnVibrate(boolean value) {
    if (this.bPageTurnVibrate != value) {
      this.bPageTurnVibrate = value;
      mEditor.putBoolean(PAGE_TURN_VIBRATE, value);
      mEditor.commit();
    }
  }
  public int getPageTurnVibrateMs() { return iPageTurnVibrateMs; }
  public void setPageTurnVibrateMs(int ms) {
    if (this.iPageTurnVibrateMs != ms) {
      this.iPageTurnVibrateMs = ms;
      mEditor.putInt(PAGE_TURN_VIBRATE_MS, ms);
      mEditor.commit();
    }
  }


  // 版面主题排序方式: 0 = 最后回复(服务端默认顺序), 1 = 发表时间(按本页发布时间倒序)
  public static final int SORT_BY_LAST_REPLY = 0;
  public static final int SORT_BY_PUBLISH_TIME = 1;

  private static final String TOPIC_SORT_MODE = "TOPIC_SORT_MODE";
  private int iTopicSortMode;

  // 信息流排序：0 = 最后回复, 1 = 发表时间（默认）
  private static final String FEED_SORT_MODE = "FEED_SORT_MODE";
  private int iFeedSortMode = SORT_BY_PUBLISH_TIME;

  public int getFeedSortMode() {
    return iFeedSortMode;
  }

  public void setFeedSortMode(int mode) {
    if (this.iFeedSortMode != mode) {
      this.iFeedSortMode = mode;
      mEditor.putInt(FEED_SORT_MODE, this.iFeedSortMode);
      mEditor.commit();
    }
  }

  public int getTopicSortMode() {
    return iTopicSortMode;
  }

  public void setTopicSortMode(int mode) {
    if (this.iTopicSortMode != mode) {
      this.iTopicSortMode = mode;
      mEditor.putInt(TOPIC_SORT_MODE, this.iTopicSortMode);
      mEditor.commit();
    }
  }

  // defined in arrays.xml
  // 0: large font; 1: normal font; 2: small, 3: extra small 4: extra large 5: extremely large
  // defaut: 1 - normal font
  private static final String ZSMTH_FONT_INDEX = "ZSMTH_FONT_INDEX";  private int iFontIndex;

  public int getFontIndex() {
    return iFontIndex;
  }

  public float getFontSizeFloatValue() {
    if (iFontIndex == 1) {
      return 1.0f;
    } else if (iFontIndex == 2) {
      return 0.85f;
    } else if (iFontIndex == 0) {
      return 1.15f;
    } else if (iFontIndex == 3) {
      return 0.65f;
    } else if (iFontIndex == 4) {
      return 1.20f;
    } else if (iFontIndex == 5) {
      return 1.35f;
    }
    return 1.0f;
  }

  public void setFontIndex(int iFontIndex) {
    System.out.println(iFontIndex);
    if (this.iFontIndex != iFontIndex) {
      this.iFontIndex = iFontIndex;
      mEditor.putInt(ZSMTH_FONT_INDEX, this.iFontIndex);
      mEditor.commit();
    }
  }

  // we will cache contents in compose post activity, so that user can restore contents
  private static final String COMPOSE_POST_CACHE = "COMPOSE_POST_CACHE";
  private String mPostCache;

  public String getPostCache() {
    return mPostCache;
  }

  public void setPostCache(String mPostCache) {
    if (this.mPostCache == null || !this.mPostCache.equals(mPostCache)) {
      this.mPostCache = mPostCache;
      mEditor.putString(COMPOSE_POST_CACHE, this.mPostCache);
      mEditor.commit();
    }
  }

  private final String Preference_Name = "ZSMTH_Config";

  private SharedPreferences mPreference;
  private SharedPreferences.Editor mEditor;

  // Singleton
  private static Settings ourInstance = new Settings();

  public static Settings getInstance() {
    return ourInstance;
  }

  /** 导入设置后重新从 SharedPreferences 加载全部值到内存 */
  public void reload() {
    initSettings();
  }

  private Settings() {
    initSettings();
  }

  // load all settings from SharedPreference
  /**
   * 安全读取 long：若该键被错误地存成 Integer(如旧版导入所致)，
   * SharedPreferences.getLong 会抛 ClassCastException 导致 app 启动崩溃。
   * 这里容错读取并顺手纠正类型，避免坏数据让 app 变砖。
   */
  private long getLongSafe(String key, long def) {
    try {
      return mPreference.getLong(key, def);
    } catch (ClassCastException e) {
      try {
        int v = mPreference.getInt(key, (int) def);
        mEditor.putLong(key, (long) v).apply(); // 纠正为 long
        return v;
      } catch (ClassCastException e2) {
        return def;
      }
    }
  }

  private int getIntSafe(String key, int fallback) {
    try {
      return mPreference.getInt(key, fallback);
    } catch (ClassCastException error) {
      Object stored = mPreference.getAll().get(key);
      long n = stored instanceof Number ? ((Number) stored).longValue() : -1;
      int corrected = n >= 0 && n <= Integer.MAX_VALUE ? (int) n : fallback;
      mPreference.edit().putInt(key, corrected).apply();
      return corrected;
    }
  }

  private void initSettings() {
    // this
    mPreference = SMTHApplication.getAppContext().getSharedPreferences(Preference_Name, Activity.MODE_PRIVATE);
    mEditor = mPreference.edit();

    // load all values from preference to variables
    mHideZeroReply = mPreference.getBoolean(HIDE_ZERO_REPLY, false); // 默认关闭
    mShowSticky = mPreference.getBoolean(SHOW_STICKY_TOPIC, false);
    mUsername = mPreference.getString(USERNAME_KEY, "");
    mPassword = mPreference.getString(PASSWORD_KEY, "");
    bSaveInfo = mPreference.getBoolean(SAVE_INFO, true);
    bLastLoginSuccess = mPreference.getBoolean(LAST_LOGIN_SUCCESS, false);
    lastLoginTime = getLongSafe(LAST_LOGIN_TIME, 0L);
    loginCooldownUntil = getLongSafe(LOGIN_COOLDOWN_UNTIL, 0L);
    autoLoginLockedUntil = getLongSafe(AUTO_LOGIN_LOCKED_UNTIL, 0L);
    loginRestrictionReason = mPreference.getString(LOGIN_RESTRICTION_REASON, "");
    bUserOnline = mPreference.getBoolean(USER_ONLINE, false);
    // 状态机：优先读新字段；没有则按旧字段派生(升级兼容)
    String savedState = mPreference.getString(LOGIN_STATE, null);
    if (savedState == null) {
      // 旧版本升级：由旧标志派生初始状态
      savedState = (bUserOnline && bLastLoginSuccess) ? "LOGGED_IN" : "SESSION_LOST";
      loginState = savedState;
      mEditor.putString(LOGIN_STATE, savedState);
      mEditor.commit();
    } else {
      loginState = savedState;
    }

    bUseSignature = mPreference.getBoolean(USE_DEVICE_SIGNATURE, true);
    mSignature = mPreference.getString(DEVICE_SIGNATURE, "");
    if (mSignature.length() == 0) {
      String marketingName = DeviceMarketingName.getInstance(SMTHApplication.getAppContext()).getDeviceMarketingName(true);
      setSignature(marketingName);
    }

    mTarget = mPreference.getString(FORWARD_TAEGET, "");

    // 总是加载原图已写死为开（兼容旧配置存过 false 的情况）
    bLoadOriginalImage = true;
    bLoginWithVerification = mPreference.getBoolean(LOGIN_WITH_VERIFICATION, true);
    bImageSourceCDN = mPreference.getBoolean(IMAGE_SOURCE_CDN, true);
    // 图片网格模式已移除，写死关闭（兼容旧配置里存过 true 的情况）
    bImageGridMode = false;

    bBoardMasterOnly = mPreference.getBoolean(BOARD_MASTER_ONLY, false);

    bNightMode = mPreference.getBoolean(NIGHT_MODE, true);

    iLastVersion = getIntSafe(LAST_LAUNCH_VERSION, 0);

    bNotificationMail = mPreference.getBoolean(NOTIFICATION_MAIL, true);
    bNotificationAt = mPreference.getBoolean(NOTIFICATION_AT, true);
    bNotificationLike = mPreference.getBoolean(NOTIFICATION_LIKE, true);
    bNotificationReply = mPreference.getBoolean(NOTIFICATION_REPLY, true);

    bLaunchHotTopic = mPreference.getBoolean(LAUNCH_HOTTOPIC_AS_ENTRY, true);

    bVolumeKeyScroll = mPreference.getBoolean(VOLUME_KEY_SCROLL, true);
    bPageTurnVibrate = mPreference.getBoolean(PAGE_TURN_VIBRATE, true);
    iPageTurnVibrateMs = getIntSafe(PAGE_TURN_VIBRATE_MS, 20);
    iFontIndex = getIntSafe(ZSMTH_FONT_INDEX, 1);
    iTopicSortMode = getIntSafe(TOPIC_SORT_MODE, SORT_BY_LAST_REPLY);
    iFeedSortMode = getIntSafe(FEED_SORT_MODE, SORT_BY_PUBLISH_TIME);

    mPostCache = mPreference.getString(COMPOSE_POST_CACHE, "");
  }
}
