package com.douyin.extractor;

/** 评论区统一模型：主评论与楼中楼共用，parentId 非空表示回复。 */
final class CommentItem {
    String author = "";
    String text = "";
    int likes;
    long timeSeconds;
    String location = "";
    int replyCount;
    String id = "";
    String parentId = "";
    String platform = "";

    boolean isReply() {
        return parentId != null && !parentId.isEmpty();
    }
}
