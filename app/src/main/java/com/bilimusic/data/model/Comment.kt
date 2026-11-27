package com.bilimusic.data.model

data class CommentItem(
    val id: String,
    val userName: String,
    val avatarUrl: String?,
    val content: String,
    val likeCount: Int,
    val replyCount: Int = 0,
    val timeStr: String,
    val isLiked: Boolean = false,
    // Bilibili 一级评论 rpid（自身是一级评论时等于自己；楼中楼回复时指向一级评论），用于回复；网易云为 0
    val rootId: Long = 0
)

data class CommentPage(
    val items: List<CommentItem>,
    val totalCount: Int,
    val hasMore: Boolean,
    val nextCursor: String? = null  // Bilibili pagination cursor
)
