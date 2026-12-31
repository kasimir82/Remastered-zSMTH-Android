package com.zfdang.zsmth_android;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.jude.swipbackhelper.SwipeBackHelper;
import com.klinker.android.link_builder.LinkConsumableTextView;
import com.zfdang.SMTHApplication;
import com.zfdang.zsmth_android.fresco.WrapContentDraweeView;
import com.zfdang.zsmth_android.helpers.QuoteTextHelper;
import com.zfdang.zsmth_android.models.ComposePostContext;
import com.zfdang.zsmth_android.models.ContentSegment;
import com.zfdang.zsmth_android.models.Mail;
import com.zfdang.zsmth_android.models.Post;
import com.zfdang.zsmth_android.models.Topic;
import com.zfdang.zsmth_android.newsmth.AjaxResponse;
import com.zfdang.zsmth_android.newsmth.SMTHHelper;

import java.util.List;

import io.reactivex.Observer;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.annotations.NonNull;
import io.reactivex.disposables.Disposable;
import io.reactivex.functions.Function;
import io.reactivex.schedulers.Schedulers;

public class MailContentActivity extends SMTHBaseActivity {

  private static final String TAG = "MailContent";
  private Mail mMail;
  private int mPostGroupId;
  private Post mPost;

  public TextView mMailTitle;
  public TextView mPostAuthor;
  public TextView mPostIndex;
  public TextView mPostPublishDate;
  private LinearLayout mViewGroup;
  public LinkConsumableTextView mPostContent;

  @Override protected void onDestroy() {
    super.onDestroy();
    SwipeBackHelper.onDestroy(this);
  }

  @Override protected void onPostCreate(Bundle savedInstanceState) {
    super.onPostCreate(savedInstanceState);
    SwipeBackHelper.onPostCreate(this);
  }

  @Override protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    SwipeBackHelper.onCreate(this);

    setContentView(R.layout.activity_mail_content);
    setupBottomNavigation();

    mMailTitle = (TextView) findViewById(R.id.mail_content_title);
    // init post widget
    mPostAuthor = (TextView) findViewById(R.id.post_author);
    mPostIndex = (TextView) findViewById(R.id.post_index);
    mPostIndex.setVisibility(View.GONE);
    mPostPublishDate = (TextView) findViewById(R.id.post_publish_date);
    mViewGroup = (LinearLayout) findViewById(R.id.post_content_holder);
    mPostContent = (LinkConsumableTextView) findViewById(R.id.post_content);

    // 布局复用了 post_item.xml, 里面有红色"回"字按钮, 但这里不是 RecyclerView,
    // 没有 PostRecyclerViewAdapter 的 touch 处理, 所以之前点了没反应。
    // 直接绑定点击 -> 复用右上角回复菜单的逻辑。
    TextView replyBtn = (TextView) findViewById(R.id.post_reply_btn);
    if (replyBtn != null) {
      replyBtn.setOnClickListener(v -> doReply());
    }

    // 引文三角点击：内容区用 ScrollView，子 TextView 的单点事件会被吞，
    // 在容器层统一判断点击是否落在三角上（与帖子页共用 QuoteTextHelper 的逻辑）。
    mViewGroup.setOnTouchListener(new View.OnTouchListener() {
      @Override public boolean onTouch(View v, MotionEvent event) {
        if (event.getAction() != MotionEvent.ACTION_UP) return false;
        return QuoteTextHelper.handleTapQuote(mViewGroup, event.getRawX(), event.getRawY());
      }
    });

    Toolbar toolbar = (Toolbar) findViewById(R.id.toolbar);
    setSupportActionBar(toolbar);

    // Show the Up button in the action bar.
    ActionBar actionBar = getSupportActionBar();
    if (actionBar != null) {
      actionBar.setDisplayHomeAsUpEnabled(true);
    }

    // load mMail content
    Bundle bundle = getIntent().getExtras();
    mMail = (Mail) bundle.getParcelable(SMTHApplication.MAIL_OBJECT);
    loadMailContent();
  }

  public void loadMailContent() {
    SMTHHelper helper = SMTHHelper.getInstance();
    // 水木 2026-12-17 改版 404 修复:
    // 1) @Path 默认会把路径里的 / 编码成 %2F → SMTHWWWService 已加 encoded=true
    // 2) mail.url 带前导 /, 拼到 baseUrl 后变 //nForum (双斜杠) → 这里去掉前导斜杠
    // 3) 千万不要加 query 参数! @Path(encoded=true) 会把 ? 编码成 %3F → 404
    //    实测: 干净URL → 200, 加 ?_t=xxx → 变成 %3F_t=xxx → 404
    // 4) 保留服务端给的原版名(Test/NewExpress/Universal), 不要替换
    String mailUrl = mMail.url;
    if (mailUrl != null && mailUrl.startsWith("/")) mailUrl = mailUrl.substring(1);
    com.zfdang.zsmth_android.helpers.DiagLogger.log("MailContent", "LOAD",
        com.zfdang.zsmth_android.helpers.DiagLogger.PASS,
        "url=" + mMail.url + " -> " + mailUrl);
    helper.wService.getMailContent(mailUrl).map(new Function<AjaxResponse, Post>() {
      @Override public Post apply(@NonNull AjaxResponse ajaxResponse) throws Exception {
        // 2026-12-18: 新版邮件详情接口 /nForum/mail/inbox/{id}.json 只返回
        // {"ajax_st":1,"num":..,"type":..,"content":"..."}, 没有 ajax_msg 字段。
        // 旧代码判断 ajax_msg=="操作成功" → msg=null → 抛 Exception(null) → 内容显示 null。
        // 改用 ajax_st 判断成功(与新版其它接口一致)。
        if (ajaxResponse == null || ajaxResponse.getAjax_st() != AjaxResponse.AJAX_RESULT_OK) {
          String msg = ajaxResponse == null ? "" : ajaxResponse.getAjax_msg();
          throw new Exception(TextUtils.isEmpty(msg) ? "读取邮件内容失败" : msg);
        }
        mPostGroupId = ajaxResponse.getGroup_id();
        return SMTHHelper.ParseMailContentFromWWW(ajaxResponse.getContent());
      }
    }).subscribeOn(Schedulers.computation()).observeOn(AndroidSchedulers.mainThread()).subscribe(new Observer<Post>() {
      @Override public void onSubscribe(@NonNull Disposable disposable) {

      }

      @Override public void onNext(@NonNull Post post) {
        mPost = post;

        // copy some attr from mail to post
        mPost.setAuthor(mMail.getFrom());
        mPost.setTitle(mMail.title);
        mPost.setPostID(mMail.getMailIDFromURL());

        mPostAuthor.setText(mPost.getRawAuthor());
        mPostPublishDate.setText(mPost.getFormatedDate());
        mMailTitle.setText(mPost.getTitle());
        inflateContentViewGroup(mViewGroup, mPostContent, mPost);
      }

      @Override public void onError(@NonNull Throwable e) {
        String err = String.valueOf(e);
        com.zfdang.zsmth_android.helpers.DiagLogger.log("MailContent", "FAIL",
            com.zfdang.zsmth_android.helpers.DiagLogger.FAIL,
            "url=" + mMail.url + " err=" + err);
        mPostContent.setText("读取内容失败: \n" + e.getMessage());
      }

      @Override public void onComplete() {

      }
    });
  }

  //    copied from PostRecyclerViewAdapter.inflateContentViewGroup, almost the same code
  public void inflateContentViewGroup(ViewGroup viewGroup, TextView contentView, final Post post) {
    // remove all child view in viewgroup
    viewGroup.removeAllViews();

    List<ContentSegment> contents = post.getContentSegments();
    if (contents == null) return;

    final LayoutInflater inflater = getLayoutInflater();

    if (contents.size() > 0) {
      // there are multiple segments, add the first contentView first
      // contentView is always available, we don't have to inflate it again
      ContentSegment content = contents.get(0);
      if (content.getType() == ContentSegment.SEGMENT_TEXT && content.isQuote()) {
        // 引文段换成普通 TextView：LinkConsumableTextView 的 onTouchEvent 对非链接点击
        // 固定返回 false，控件不会成为触摸目标，OnClickListener 永远不触发。
        TextView quoteView =
            (TextView) inflater.inflate(R.layout.post_item_content_plain, viewGroup, false);
        QuoteTextHelper.bind(quoteView, content, MailContentActivity.this, false);
        QuoteTextHelper.makeQuoteClickable(quoteView);
        viewGroup.addView(quoteView);
        mPostContent.setVisibility(View.GONE);
      } else {
        QuoteTextHelper.bind(contentView, content, MailContentActivity.this, false);
        viewGroup.addView(contentView);
      }
    }

    // http://stackoverflow.com/questions/13438473/clicking-html-link-in-textview-fires-weird-androidruntimeexception
    for (int i = 1; i < contents.size(); i++) {
      ContentSegment content = contents.get(i);

      if (content.getType() == ContentSegment.SEGMENT_IMAGE) {
        // Log.d("CreateView", "Image: " + content.getUrl());

        // Add the text layout to the parent layout
        WrapContentDraweeView image = (WrapContentDraweeView) inflater.inflate(R.layout.post_item_imageview, viewGroup, false);
        image.setImageFromStringURL(content.getUrl());

        // set onclicklistener
        image.setTag(R.id.image_tag, content.getImgIndex());

        // Add the text view to the parent layout
        viewGroup.addView(image);
      } else if (content.getType() == ContentSegment.SEGMENT_TEXT) {
        // Log.d("CreateView", "Text: " + content.getSpanned().toString());
        if (content.isQuote()) {
          // 引文段用普通 TextView，才能收到点击（原因同上）
          TextView quoteView =
              (TextView) inflater.inflate(R.layout.post_item_content_plain, viewGroup, false);
          QuoteTextHelper.bind(quoteView, content, MailContentActivity.this, false);
          QuoteTextHelper.makeQuoteClickable(quoteView);
          viewGroup.addView(quoteView);
        } else {
          // Add the links and make the links clickable
          LinkConsumableTextView tv = (LinkConsumableTextView) inflater.inflate(R.layout.post_item_content, viewGroup, false);
          QuoteTextHelper.bind(tv, content, MailContentActivity.this, true);

          // Add the text view to the parent layout
          viewGroup.addView(tv);
        }
      }
    }
  }

  /** 回复当前邮件/帖子: 右上角菜单与正文红色"回"字共用 */
  private void doReply() {
    if (mPost == null) {
      Toast.makeText(MailContentActivity.this, "帖子内容错误，无法回复！", Toast.LENGTH_LONG).show();
      return;
    }
    ComposePostContext postContext = new ComposePostContext();
    postContext.setPostId(mPost.getPostID());
    postContext.setPostTitle(mPost.getTitle());
    postContext.setPostAuthor(mPost.getRawAuthor());
    postContext.setPostContent(mPost.getRawContent());

    if (mMail != null && mMail.isRefferedPost()) {
      postContext.setBoardEngName(mMail.fromBoard);
      if (mPostGroupId > 0) postContext.setTopicId(Integer.toString(mPostGroupId));
      postContext.setComposingMode(ComposePostContext.MODE_REPLY_POST);
    } else {
      postContext.setComposingMode(ComposePostContext.MODE_REPLY_MAIL);
    }

    Intent intent = new Intent(this, ComposePostActivity.class);
    intent.putExtra(SMTHApplication.COMPOSE_POST_CONTEXT, postContext);
    startActivity(intent);
  }

  @Override public boolean onOptionsItemSelected(MenuItem item) {
    int id = item.getItemId();
    if (id == android.R.id.home) {
      onBackPressed();
      return true;
    } else if (id == R.id.mail_content_reply) {
      doReply();
    } else if (id == R.id.mail_content_open_post) {
      if (mPost != null && mMail.isRefferedPost()) {
        Topic topic = new Topic();
        topic.setTopicID(Integer.toString(mPostGroupId));
        topic.setAuthor(mPost.getRawAuthor());
        topic.setTitle(mPost.getTitle());

        Intent intent = new Intent(this, PostListActivity.class);
        topic.setBoardEngName(mMail.fromBoard);
        topic.setBoardChsName(mMail.fromBoard);
        intent.putExtra(SMTHApplication.TOPIC_OBJECT, topic);
        intent.putExtra(SMTHApplication.FROM_BOARD, SMTHApplication.FROM_BOARD_BOARD);
        startActivity(intent);
      } else {
        Toast.makeText(MailContentActivity.this, "普通邮件，无法打开原贴!", Toast.LENGTH_LONG).show();
      }
    }
    return super.onOptionsItemSelected(item);
  }

  @Override public boolean onCreateOptionsMenu(Menu menu) {
    // Inflate the menu; this adds items to the action bar if it is present.
    getMenuInflater().inflate(R.menu.mail_content_menu, menu);
    return true;
  }
}
