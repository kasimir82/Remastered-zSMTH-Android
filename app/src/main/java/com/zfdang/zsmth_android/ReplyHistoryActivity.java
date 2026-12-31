package com.zfdang.zsmth_android;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.DividerItemDecoration;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.zfdang.SMTHApplication;
import com.zfdang.zsmth_android.helpers.LoginStateManager;
import com.zfdang.zsmth_android.models.Topic;

import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import io.reactivex.Single;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.Disposable;
import io.reactivex.schedulers.Schedulers;

public class ReplyHistoryActivity extends SMTHBaseActivity {
  private final ReplyAdapter adapter = new ReplyAdapter();
  private TextView empty;
  private Disposable query;
  private String visibleOwner = "";

  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    setContentView(R.layout.activity_reply_history);
    Toolbar toolbar = findViewById(R.id.toolbar);
    setSupportActionBar(toolbar);
    if (getSupportActionBar() != null) {
      getSupportActionBar().setDisplayHomeAsUpEnabled(true);
      getSupportActionBar().setTitle("我发出的回复");
    }
    toolbar.setNavigationOnClickListener(v -> finish());
    setupBottomNavigation();
    empty = findViewById(R.id.sent_empty);
    RecyclerView list = findViewById(R.id.sent_list);
    list.setLayoutManager(new LinearLayoutManager(this));
    list.addItemDecoration(new DividerItemDecoration(this, DividerItemDecoration.VERTICAL));
    list.setAdapter(adapter);
  }

  private String currentOwner() {
    return LoginStateManager.isLoggedIn() ? ReplyHistory.account() : "";
  }

  @Override protected void onResume() {
    super.onResume();
    String owner = currentOwner();
    if (!owner.equals(visibleOwner)) {
      visibleOwner = owner;
      adapter.show(Collections.emptyList());
    }
    if (owner.isEmpty()) {
      showHint("登录后可查看本机的回复记录");
      return;
    }
    empty.setVisibility(View.GONE);
    query = Single.fromCallable(() -> ReplyHistory.get().load(owner))
        .subscribeOn(Schedulers.io())
        .observeOn(AndroidSchedulers.mainThread())
        .subscribe(rows -> {
          if (!owner.equals(currentOwner())) {
            showHint("账号已切换，请重新打开回复记录");
          } else if (rows.isEmpty()) {
            showHint("还没有回复记录\n从本版起，在本机成功回复过的帖子会显示在这里");
          } else {
            adapter.show(rows);
          }
        }, error -> showHint("无法读取本机的回复记录，请稍后重试"));
  }

  private void showHint(String text) {
    adapter.show(Collections.emptyList());
    empty.setText(text);
    empty.setVisibility(View.VISIBLE);
  }

  @Override protected void onPause() {
    if (query != null) query.dispose();
    super.onPause();
  }

  private void openTopic(ReplyHistory.Row row) {
    if (!visibleOwner.equals(currentOwner())) {
      showHint("账号已切换，请重新打开回复记录");
      return;
    }
    Topic topic = new Topic();
    topic.setTopicID(row.topic);
    topic.setBoardEngName(row.board);
    topic.setBoardChsName(row.label);
    topic.setTitle(row.title);
    Intent intent = new Intent(this, PostListActivity.class);
    intent.putExtra(SMTHApplication.TOPIC_OBJECT, topic);
    intent.putExtra(SMTHApplication.FROM_BOARD, SMTHApplication.FROM_BOARD_BOARD);
    startActivity(intent);
  }

  private static class Holder extends RecyclerView.ViewHolder {
    final TextView title, board, count, date;

    Holder(View view) {
      super(view);
      title = view.findViewById(R.id.feed_topic_title);
      board = view.findViewById(R.id.feed_topic_board);
      board.setMaxWidth(view.getResources().getDisplayMetrics().widthPixels / 3);
      count = view.findViewById(R.id.feed_topic_reply);
      date = view.findViewById(R.id.feed_topic_date);
      view.findViewById(R.id.feed_topic_author).setVisibility(View.GONE);
    }
  }

  private class ReplyAdapter extends RecyclerView.Adapter<Holder> {
    private final SimpleDateFormat time = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA);
    private List<ReplyHistory.Row> rows = Collections.emptyList();

    void show(List<ReplyHistory.Row> items) {
      rows = items;
      notifyDataSetChanged();
    }

    @Override public int getItemCount() { return rows.size(); }

    @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
      return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_feed_topic, parent, false));
    }

    @Override public void onBindViewHolder(@NonNull Holder holder, int position) {
      ReplyHistory.Row row = rows.get(position);
      holder.title.setText(row.title);
      holder.board.setText(row.label);
      holder.count.setText("回复 " + row.count + " 次");
      holder.date.setText(time.format(new Date(row.repliedAt)));
      holder.itemView.setOnClickListener(v -> openTopic(row));
    }
  }
}
