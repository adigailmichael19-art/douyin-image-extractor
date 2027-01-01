package com.douyin.extractor;

import java.util.ArrayList;
import java.util.List;

/** 账号分页返回：统一内容列表 + 下一页游标 + 是否还有更多。 */
final class AccountPage {
    final List<ContentItem> items = new ArrayList<>();
    String nextCursor = "";
    boolean hasMore = false;
}
