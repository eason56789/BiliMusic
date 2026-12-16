package com.bilimusic.ui.screens.player

import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import com.bilimusic.ui.theme.expressiveDefaultEffects
import com.bilimusic.ui.theme.expressiveFastEffects
import com.bilimusic.ui.theme.expressiveFastSpatial
import androidx.compose.runtime.*
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bilimusic.data.api.BilibiliApiClient
import com.bilimusic.data.api.netease.NeteaseApiClient
import com.bilimusic.data.api.netease.parseComments
import com.bilimusic.data.model.CommentItem
import com.bilimusic.data.model.Music
import com.bilimusic.ui.components.BiliAsyncImage
import com.bilimusic.ui.theme.neri.LocalNeriDesign
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CommentsSheet(
    song: Music?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var comments by remember { mutableStateOf<List<CommentItem>>(emptyList()) }
    var totalCount by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var biliCursor by remember { mutableStateOf("") }
    var biliEnd by remember { mutableStateOf(false) }
    var neteaseOffset by remember { mutableIntStateOf(0) }
    var resolvedAid by remember { mutableLongStateOf(0L) }
    var showPostDialog by remember { mutableStateOf(false) }
    var postText by remember { mutableStateOf("") }
    var isPosting by remember { mutableStateOf(false) }
    var postError by remember { mutableStateOf<String?>(null) }

    // 回复功能：replyingTo 为空表示发表根评论，否则为回复该评论
    var replyingTo by remember { mutableStateOf<CommentItem?>(null) }
    var expandedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val replyMap = remember { mutableStateMapOf<String, ReplyBundle>() }

    val isBili = song?.source == "BILIBILI"
    val canPost = if (isBili) BilibiliApiClient.userCookie.isNotBlank() else NeteaseApiClient.hasLogin()

    fun formatCommentTime(timeMs: Long): String {
        val diff = System.currentTimeMillis() - timeMs
        return when {
            diff < 60_000 -> "刚刚"
            diff < 3_600_000 -> "${diff / 60_000}分钟前"
            diff < 86_400_000 -> "${diff / 3_600_000}小时前"
            diff < 604_800_000 -> "${diff / 86_400_000}天前"
            else -> java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault()).format(java.util.Date(timeMs))
        }
    }

    fun loadComments(isRefresh: Boolean = true) {
        val s = song ?: return
        scope.launch {
            if (isRefresh) {
                isLoading = true; error = null; comments = emptyList()
                biliCursor = ""; biliEnd = false; neteaseOffset = 0
            } else isLoadingMore = true

            try {
                when (s.source) {
                    "BILIBILI" -> {
                        var aid = resolvedAid
                        if (aid <= 0L && s.bvid != null) {
                            val detail = withContext(Dispatchers.IO) { BilibiliApiClient.getVideoDetail(s.bvid) }
                            aid = detail?.aid ?: 0L
                            resolvedAid = aid
                        }
                        if (aid <= 0L) { error = "无法获取视频ID"; isLoading = false; return@launch }
                        val cursor = if (isRefresh) "" else biliCursor
                        val data = withContext(Dispatchers.IO) { BilibiliApiClient.getVideoComments(aid, cursor) }
                        if (data == null) { error = "评论加载失败"; isLoading = false; isLoadingMore = false; return@launch }
                        val newItems = data.replies.orEmpty().map { r ->
                            CommentItem(id = "bilibili_${r.rpid}", userName = r.member?.uname ?: "未知",
                                avatarUrl = r.member?.avatar ?: "", content = r.content?.message ?: "",
                                likeCount = r.like, replyCount = r.rcount, timeStr = formatCommentTime(r.ctime * 1000),
                                rootId = r.rpid)
                        }
                        val next = data.cursor?.paginationReply?.nextOffset ?: ""
                        comments = if (isRefresh) newItems else {
                            val existing = comments.map { it.id }.toSet()
                            comments + newItems.filterNot { it.id in existing }
                        }
                        biliCursor = next
                        biliEnd = (data.cursor?.isEnd ?: false) || next.isBlank()
                        if (data.cursor?.allCount ?: 0L > 0) totalCount = data.cursor!!.allCount.toInt()
                    }
                    "NETEASE" -> {
                        val offset = if (isRefresh) 0 else neteaseOffset
                        val resp = withContext(Dispatchers.IO) {
                            NeteaseApiClient.getMusicComments(s.neteaseId, offset)
                        }
                        val page = parseComments(resp, offset)
                        comments = if (isRefresh) page.items else comments + page.items
                        totalCount = page.totalCount
                        neteaseOffset = offset + 10
                        // 没有更多评论时停止继续加载
                        if (page.hasMore == false) biliEnd = true
                    }
                    else -> { error = "本地歌曲不支持评论"; isLoading = false }
                }
            } catch (e: Exception) { error = e.message ?: "加载失败" }
            isLoading = false; isLoadingMore = false
        }
    }

    fun toggleLike(comment: CommentItem) {
        val s = song ?: return
        if (!canPost) { Toast.makeText(context, "请先登录 (｡ŏ﹏ŏ)", Toast.LENGTH_SHORT).show(); return }
        val newLiked = !comment.isLiked
        comments = comments.map { if (it.id == comment.id) it.copy(isLiked = newLiked, likeCount = if (newLiked) it.likeCount + 1 else (it.likeCount - 1).coerceAtLeast(0)) else it }
        scope.launch {
            try {
                val ok = when (s.source) {
                    "BILIBILI" -> {
                        val rpid = comment.id.removePrefix("bilibili_").toLongOrNull() ?: return@launch
                        val aid = resolvedAid; if (aid <= 0) return@launch
                        BilibiliApiClient.likeComment(aid, rpid, if (newLiked) 1 else 0)
                    }
                    "NETEASE" -> {
                        val cid = comment.id.removePrefix("netease_").toLongOrNull() ?: return@launch
                        org.json.JSONObject(NeteaseApiClient.likeComment(s.neteaseId, cid, newLiked)).optInt("code") == 200
                    }
                    else -> false
                }
                if (!ok) comments = comments.map { if (it.id == comment.id) comment else it } // rollback
            } catch (_: Exception) { comments = comments.map { if (it.id == comment.id) comment else it } }
        }
    }

    // 加载某条一级评论的楼中楼回复
    fun loadReplies(comment: CommentItem, _unused: Int) {
        val s = song ?: return
        val key = comment.id
        val bundle = replyMap[key] ?: ReplyBundle()
        if (bundle.loading) return
        val nextPage = bundle.page + 1
        replyMap[key] = bundle.copy(loading = true)
        scope.launch {
            var newItems: List<CommentItem> = emptyList()
            var end = false
            try {
                when (s.source) {
                    "BILIBILI" -> {
                        val aid = resolvedAid
                        val rootId = comment.rootId
                        if (aid > 0 && rootId > 0) {
                            val list = withContext(Dispatchers.IO) { BilibiliApiClient.getCommentReplies(aid, rootId, nextPage, 10) }
                            newItems = list.map { r ->
                                CommentItem(id = "bilibili_${r.rpid}", userName = r.member?.uname ?: "未知",
                                    avatarUrl = r.member?.avatar ?: "", content = r.content?.message ?: "",
                                    likeCount = r.like, replyCount = r.rcount,
                                    timeStr = formatCommentTime(r.ctime * 1000), rootId = rootId)
                            }
                            end = list.size < 10
                        } else end = true
                    }
                    "NETEASE" -> {
                        val cid = comment.id.removePrefix("netease_").toLongOrNull()
                        if (cid != null) {
                            val raw = withContext(Dispatchers.IO) { NeteaseApiClient.getCommentReplies(s.neteaseId, cid, nextPage, 20) }
                            val parsed = parseNeteaseReplies(raw, s.neteaseId)
                            newItems = parsed.first
                            end = parsed.second || newItems.size < 20
                        } else end = true
                    }
                    else -> end = true
                }
            } catch (_: Exception) { end = true }
            val base = replyMap[key] ?: ReplyBundle()
            replyMap[key] = ReplyBundle(
                items = (base.items + newItems).distinctBy { it.id },
                page = nextPage,
                loading = false,
                end = end
            )
        }
    }

    fun submitPost() {
        val s = song ?: return
        val txt = postText.trim(); if (txt.isEmpty()) return
        isPosting = true; postError = null
        scope.launch {
            try {
                val target = replyingTo
                val ok = when (s.source) {
                    "BILIBILI" -> {
                        val aid = resolvedAid
                        if (target == null) {
                            if (aid <= 0) { postError = "无法获取视频ID"; isPosting = false; return@launch }
                            BilibiliApiClient.postComment(aid, txt)
                        } else {
                            if (aid <= 0) { postError = "无法获取视频ID"; isPosting = false; return@launch }
                            val pid = target.id.removePrefix("bilibili_").toLongOrNull() ?: return@launch
                            val root = if (target.rootId != 0L) target.rootId else pid
                            BilibiliApiClient.replyToComment(aid, root, pid, txt)
                        }
                    }
                    "NETEASE" -> {
                        if (target == null) {
                            org.json.JSONObject(NeteaseApiClient.postComment(s.neteaseId, txt)).optInt("code") == 200
                        } else {
                            val cid = target.id.removePrefix("netease_").toLongOrNull() ?: return@launch
                            org.json.JSONObject(NeteaseApiClient.replyToComment(s.neteaseId, cid, txt)).optInt("code") == 200
                        }
                    }
                    else -> false
                }
                if (ok) {
                    val repliedTarget = target
                    showPostDialog = false; postText = ""; replyingTo = null
                    // 重新加载评论，并保留已展开的楼中楼
                    loadComments(true)
                    if (repliedTarget != null) {
                        val expandedBefore = expandedIds
                        val toRefresh = repliedTarget.id
                        // 刷新该评论（或其根评论）的楼中楼
                        val rootKey = if (isBili && repliedTarget.rootId != 0L)
                            "bilibili_${repliedTarget.rootId}" else toRefresh
                        if (rootKey in expandedBefore) {
                            replyMap.remove(rootKey)
                            val rootComment = comments.firstOrNull { it.id == rootKey }
                            if (rootComment != null) loadReplies(rootComment, 0)
                        }
                    }
                }
                else postError = "回复/发表失败"
            } catch (e: Exception) { postError = e.message ?: "回复/发表失败" }
            isPosting = false
        }
    }

    // 打开回复对话框
    fun openReply(comment: CommentItem) {
        if (!canPost) { Toast.makeText(context, "请先登录 (｡ŏ﹏ŏ)", Toast.LENGTH_SHORT).show(); return }
        replyingTo = comment
        postText = ""
        postError = null
        showPostDialog = true
    }

    // 展开/收起某条一级评论的楼中楼
    fun toggleReplies(comment: CommentItem) {
        if (comment.id in expandedIds) {
            expandedIds = expandedIds - comment.id
        } else {
            expandedIds = expandedIds + comment.id
            loadReplies(comment, 0)
        }
    }

    // 楼中楼回复点赞（更新 replyMap 中对应条目）
    fun toggleReplyLike(reply: CommentItem) {
        val s = song ?: return
        if (!canPost) { Toast.makeText(context, "请先登录 (｡ŏ﹏ŏ)", Toast.LENGTH_SHORT).show(); return }
        val newLiked = !reply.isLiked
        val rootKey = if (isBili) "bilibili_${reply.rootId}" else reply.id
        val old = replyMap[rootKey]
        if (old != null) {
            replyMap[rootKey] = old.copy(
                items = old.items.map { if (it.id == reply.id) it.copy(isLiked = newLiked, likeCount = if (newLiked) it.likeCount + 1 else (it.likeCount - 1).coerceAtLeast(0)) else it }
            )
        }
        scope.launch {
            try {
                val ok = when (s.source) {
                    "BILIBILI" -> {
                        val aid = resolvedAid; if (aid <= 0) return@launch
                        val pid = reply.id.removePrefix("bilibili_").toLongOrNull() ?: return@launch
                        BilibiliApiClient.likeComment(aid, pid, if (newLiked) 1 else 0)
                    }
                    "NETEASE" -> {
                        val cid = reply.id.removePrefix("netease_").toLongOrNull() ?: return@launch
                        org.json.JSONObject(NeteaseApiClient.likeComment(s.neteaseId, cid, newLiked)).optInt("code") == 200
                    }
                    else -> false
                }
                if (!ok) { // 回滚
                    replyMap[rootKey]?.let { b ->
                        replyMap[rootKey] = b.copy(items = b.items.map { if (it.id == reply.id) reply else it })
                    }
                }
            } catch (_: Exception) {
                replyMap[rootKey]?.let { b ->
                    replyMap[rootKey] = b.copy(items = b.items.map { if (it.id == reply.id) reply else it })
                }
            }
        }
    }

    LaunchedEffect(song?.id) { loadComments(true) }

    val shouldLoadMore = remember {
        derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            lastVisible >= listState.layoutInfo.totalItemsCount - 3 && comments.isNotEmpty() && !isLoadingMore && !isLoading && !biliEnd
        }
    }
    LaunchedEffect(shouldLoadMore.value) { if (shouldLoadMore.value) loadComments(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.fillMaxHeight(0.95f),
        shape = LocalNeriDesign.current.sheetShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("评论 (${if (totalCount > 0) totalCount else comments.size})", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (canPost) IconButton(onClick = { replyingTo = null; postText = ""; showPostDialog = true }) { Icon(Icons.Filled.Edit, "写评论", tint = MaterialTheme.colorScheme.primary) }
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "关闭") }
                }
            }
            HorizontalDivider()

            if (isLoading && comments.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
            } else if (error != null && comments.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(error!!, color = MaterialTheme.colorScheme.error); Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = { loadComments(true) }) { Text("重试") }
                    }
                }
            } else {
                PullToRefreshBox(isRefreshing = isLoading && comments.isNotEmpty(), onRefresh = { loadComments(true) }, modifier = Modifier.fillMaxSize()) {
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                        if (comments.isEmpty() && !isLoading) {
                            item {
                                // Expressive 空状态：MaterialShapes.Ghostish 个性插画容器
                                Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Box(
                                            modifier = Modifier
                                                .size(96.dp)
                                                .clip(MaterialShapes.Ghostish.toShape())
                                                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                Icons.Outlined.ThumbUp,
                                                contentDescription = null,
                                                modifier = Modifier.size(36.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Spacer(Modifier.height(16.dp))
                                        Text("暂无评论", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                        items(comments, key = { it.id }) { comment ->
                            CommentRow(
                                comment = comment,
                                canLike = canPost,
                                onLike = { toggleLike(comment) },
                                onReply = { openReply(comment) },
                                canExpand = if (song?.source == "NETEASE") true else comment.replyCount > 0,
                                expanded = comment.id in expandedIds,
                                bundle = replyMap[comment.id],
                                onToggle = { toggleReplies(comment) },
                                onLoadMore = { loadReplies(comment, 0) },
                                onReplyLike = { reply -> toggleReplyLike(reply) },
                                onReplyItem = { item -> openReply(item) },
                                canReply = song?.source == "BILIBILI"
                            )
                        }
                        if (isLoadingMore) item { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(24.dp)) } }
                    }
                }
            }
        }
    }

    if (showPostDialog) {
        AlertDialog(
            onDismissRequest = { showPostDialog = false; postText = ""; replyingTo = null },
            shape = LocalNeriDesign.current.dialogShape,
            title = { Text(if (replyingTo != null) "回复 @${replyingTo!!.userName}" else "发表评论") },
            text = {
                OutlinedTextField(value = postText, onValueChange = { postText = it }, placeholder = { Text("说点什么吧…") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp), maxLines = 5,
                    supportingText = postError?.let { { Text(it, color = MaterialTheme.colorScheme.error) } })
            },
            confirmButton = {
                TextButton(onClick = { submitPost() }, enabled = postText.isNotBlank() && !isPosting) {
                    if (isPosting) LoadingIndicator(Modifier.size(16.dp)) else Text("发表")
                }
            },
            dismissButton = { TextButton(onClick = { showPostDialog = false; postText = "" }) { Text("取消") } }
        )
    }
}

@Composable
private fun CommentRow(
    comment: CommentItem,
    canLike: Boolean,
    onLike: () -> Unit,
    onReply: () -> Unit,
    canExpand: Boolean,
    expanded: Boolean,
    bundle: ReplyBundle?,
    onToggle: () -> Unit,
    onLoadMore: () -> Unit,
    onReplyLike: (CommentItem) -> Unit,
    onReplyItem: (CommentItem) -> Unit,
    canReply: Boolean
) {
    val context = LocalContext.current
    val tokens = LocalNeriDesign.current
    // Clean：评论卡片（cardShape 20dp），按压 spring 缩放，展开楼中楼时尺寸过渡
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = expressiveFastSpatial()
    )
    Column(
        Modifier.fillMaxWidth()
            .padding(vertical = 4.dp)
            .scale(pressScale)
            .clip(tokens.cardShape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(interactionSource = interactionSource, indication = null) { }
            .animateContentSize(expressiveFastSpatial())
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Avatar
            if (comment.avatarUrl != null) {
                BiliAsyncImage(
                    model = comment.avatarUrl,
                    contentDescription = null,
                    modifier = Modifier.size(36.dp).clip(CircleShape),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(Modifier.size(36.dp).clip(CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Person, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        comment.userName,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        comment.timeStr,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    comment.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Expressive：点赞状态切换用 fastEffectsSpec 弹性缩放 + 颜色过渡
                    val likeScale by animateFloatAsState(
                        targetValue = if (comment.isLiked) 1.2f else 1f,
                        animationSpec = expressiveFastEffects()
                    )
                    val likeColor by animateColorAsState(
                        targetValue = if (comment.isLiked) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = expressiveFastEffects()
                    )
                    IconButton(
                        onClick = {
                            if (canLike) onLike()
                            else Toast.makeText(context, "请先登录 (｡ŏ﹏ŏ)", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            if (comment.isLiked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                            contentDescription = if (comment.isLiked) "已赞" else "点赞",
                            modifier = Modifier.size(16.dp).scale(likeScale),
                            tint = likeColor
                        )
                    }
                    if (comment.likeCount > 0) {
                        Text(
                            "${comment.likeCount}",
                            style = MaterialTheme.typography.labelSmall,
                            color = likeColor
                        )
                    }
                    if (comment.replyCount > 0) {
                        Spacer(Modifier.width(12.dp))
                        Text("${comment.replyCount}", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    // 回复按钮
                    if (canReply) {
                        Spacer(Modifier.width(12.dp))
                        TextButton(onClick = onReply, contentPadding = PaddingValues(4.dp), modifier = Modifier.size(28.dp)) {
                            Text("回复", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    // 查看/收起回复
                    if (canExpand) {
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = onToggle, contentPadding = PaddingValues(4.dp)) {
                            Text(if (expanded) "收起" else "查看回复",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }

        // 楼中楼回复
        if (expanded) {
            Column(Modifier.fillMaxWidth().padding(start = 46.dp)) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                val items = bundle?.items.orEmpty()
                if (bundle == null || bundle.loading) {
                    Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        LoadingIndicator(Modifier.size(14.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("加载中…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else if (items.isEmpty()) {
                    Text("暂无回复", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 4.dp))
                } else {
                    items.forEach { reply ->
                        ReplyRow(reply = reply, canLike = canLike, onLike = { onReplyLike(reply) }, onReply = { onReplyItem(reply) }, canReply = canReply)
                    }
                    if (!(bundle?.end ?: true)) {
                        TextButton(onClick = onLoadMore, modifier = Modifier.align(Alignment.Start)) {
                            Text("加载更多回复", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReplyRow(
    reply: CommentItem,
    canLike: Boolean,
    onLike: () -> Unit,
    onReply: () -> Unit,
    canReply: Boolean
) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (reply.avatarUrl != null) {
            BiliAsyncImage(
                model = reply.avatarUrl,
                contentDescription = null,
                modifier = Modifier.size(28.dp).clip(CircleShape),
                contentScale = ContentScale.Crop
            )
        } else {
            Box(Modifier.size(28.dp).clip(CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Person, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(reply.userName, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(6.dp))
                Text(reply.timeStr, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(2.dp))
            Text(reply.content, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Expressive：楼中楼点赞动效（fastEffectsSpec）
                val likeScale by animateFloatAsState(
                    targetValue = if (reply.isLiked) 1.2f else 1f,
                    animationSpec = expressiveFastEffects()
                )
                val likeColor by animateColorAsState(
                    targetValue = if (reply.isLiked) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = expressiveFastEffects()
                )
                IconButton(onClick = { if (canLike) onLike() else Toast.makeText(context, "请先登录 (｡ŏ﹏ŏ)", Toast.LENGTH_SHORT).show() },
                    modifier = Modifier.size(28.dp)) {
                    Icon(if (reply.isLiked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                        if (reply.isLiked) "已赞" else "点赞", Modifier.size(14.dp).scale(likeScale),
                        tint = likeColor)
                }
                if (reply.likeCount > 0) {
                    Text("${reply.likeCount}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (canReply) {
                    TextButton(onClick = onReply, contentPadding = PaddingValues(4.dp), modifier = Modifier.size(28.dp)) {
                        Text("回复", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

// 楼中楼回复分页占位
data class ReplyBundle(
    val items: List<CommentItem> = emptyList(),
    val page: Int = 0,
    val loading: Boolean = false,
    val end: Boolean = false
)

// 解析网易云楼中楼回复
private fun parseNeteaseReplies(raw: String, songId: Long): Pair<List<CommentItem>, Boolean> {
    return try {
        val root = org.json.JSONObject(raw)
        if (root.optInt("code", -1) != 200) return emptyList<CommentItem>() to true
        val data = root.optJSONObject("data") ?: return emptyList<CommentItem>() to true
        val arr = data.optJSONArray("data") ?: return emptyList<CommentItem>() to true
        val list = mutableListOf<CommentItem>()
        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            val user = item.optJSONObject("user")
            val cid = item.optLong("commentId", 0L).takeIf { it != 0L } ?: item.optLong("beReplied_commentId", 0L)
            if (cid == 0L) continue
            list.add(CommentItem(
                id = "netease_$cid",
                userName = user?.optString("nickname") ?: "未知",
                avatarUrl = user?.optString("avatarUrl"),
                content = item.optString("content", ""),
                likeCount = item.optInt("likedCount", 0),
                timeStr = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
                    .format(java.util.Date(item.optLong("time", 0L))),
                replyCount = item.optInt("replyCount", 0)
            ))
        }
        val total = data.optInt("totalCount", arr.length())
        list to (list.size < 20 || total <= list.size)
    } catch (e: Exception) {
        emptyList<CommentItem>() to true
    }
}
