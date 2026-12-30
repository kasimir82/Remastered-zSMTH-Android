package com.zfdang.zsmth_android.models;

import com.zfdang.zsmth_android.helpers.BlockListManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 *
 */
public class PostListContent {

  public final List<Post> POSTS = new ArrayList<Post>();

  public final Map<String, Post> POST_MAP = new HashMap<String, Post>();

  /**
   * @return true 表示已加入列表; false 表示命中屏蔽规则被丢弃
   */
  public boolean addItem(Post item) {
    if (item == null) return false;
    // 用 getRawAuthor()（纯用户ID）匹配黑名单：getAuthor() 在有昵称时返回 "ID(昵称)"，
    // 会导致黑名单里存的纯ID匹配不上，回帖列表里仍显示被屏蔽用户。
    if (BlockListManager.getInstance().isBlocked(item.getRawAuthor(), item.getTitle())) {
      return false;
    }
    String id = item.getPostID();
    if (id != null && !id.isEmpty() && POST_MAP.containsKey(id)) return false;
    POSTS.add(item);
    if (item.getPostID() != null) POST_MAP.put(item.getPostID(), item);
    return true;
  }

  /** 向上加载上一页：插到列表头部。返回true表示实际插入，已存在的postID跳过(分页边界去重) */
  public boolean addItemAtFront(Post item) {
    if (item == null || item.getPostID() == null) return false;
    if (POST_MAP.containsKey(item.getPostID())) return false; // 已加载过，跳过
    if (BlockListManager.getInstance().isBlocked(item.getRawAuthor(), item.getTitle())) {
      return false;
    }
    POSTS.add(0, item);
    if (item.getPostID() != null) POST_MAP.put(item.getPostID(), item);
    return true;
  }

  /** 向上加载整页：按给定顺序插到列表头部，保持原序(调用方传已排好序的列表)，返回实际插入条数 */
  public int addAllAtFront(java.util.List<Post> items) {
    if (items == null || items.isEmpty()) return 0;
    java.util.List<Post> toAdd = new java.util.ArrayList<Post>();
    java.util.Set<String> seen = new java.util.HashSet<>();
    for (Post item : items) {
      if (item == null || item.getPostID() == null) continue;
      if (POST_MAP.containsKey(item.getPostID()) || !seen.add(item.getPostID())) continue; // 去重
      if (BlockListManager.getInstance().isBlocked(item.getRawAuthor(), item.getTitle())) continue;
      toAdd.add(item);
    }
    if (toAdd.isEmpty()) return 0;
    POSTS.addAll(0, toAdd); // 保持传入顺序，整页按原序插头部
    for (Post item : toAdd) POST_MAP.put(item.getPostID(), item);
    return toAdd.size();
  }

  public void clear() {
    POSTS.clear();
    POST_MAP.clear();
  }
}
