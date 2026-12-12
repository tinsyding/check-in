package com.jf.checkin.ui.aiwen

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InvertColors
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jf.checkin.data.remote.AiwenClassroomClient.CloudItem
import com.jf.checkin.logic.aiwen.AiwenCloudFileHelper.DownloadedCloudFile
import com.jf.checkin.ui.theme.BadgeBackground
import com.jf.checkin.ui.theme.Danger
import com.jf.checkin.ui.theme.Hairline
import com.jf.checkin.ui.theme.InkOnDark
import com.jf.checkin.ui.theme.InkPrimary
import com.jf.checkin.ui.theme.InkSecondary
import com.jf.checkin.ui.theme.InkTertiary
import com.jf.checkin.ui.theme.PaperSunken
import com.jf.checkin.ui.theme.PaperSurface
import com.jf.checkin.ui.theme.Radii
import com.jf.checkin.ui.theme.Spacing
import com.jf.checkin.ui.theme.StatusLeaveReplayBg
import com.jf.checkin.ui.theme.StatusLeaveReplayInk
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val CLOUD_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm")

@Composable
internal fun AiwenDirectoryContent(
    tab: AiwenTab,
    dirState: CloudDirState,
    isBusy: Boolean,
    onQueryChange: (String) -> Unit,
    onNavigateBreadcrumb: (Int) -> Unit,
    onOpenFolder: (CloudItem) -> Unit,
    onPrimaryItemAction: (CloudItem) -> Unit,
    onSecondaryItemAction: ((CloudItem) -> Unit)? = null,
    onRefresh: () -> Unit
) {
    val shown = dirState.shownItems
    val isMini = tab == AiwenTab.MINI

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = Spacing.Lg)
    ) {
        Spacer(modifier = Modifier.height(Spacing.Md))

        // 顶部面包屑 + 搜索栏
        Surface(
            shape = RoundedCornerShape(Radii.Card),
            color = PaperSurface,
            border = BorderStroke(1.dp, Hairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(Spacing.Md),
                verticalArrangement = Arrangement.spacedBy(Spacing.Sm)
            ) {
                if (dirState.breadcrumbs.isNotEmpty()) {
                    LazyRow(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        itemsIndexed(dirState.breadcrumbs) { idx, crumb ->
                            val isCurrent = idx == dirState.breadcrumbs.lastIndex
                            if (idx > 0) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = InkTertiary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(Radii.Chip),
                                color = if (isCurrent) PaperSunken else PaperSurface,
                                modifier = Modifier.clickable(enabled = !isCurrent && !isBusy) {
                                    onNavigateBreadcrumb(idx)
                                }
                            ) {
                                Text(
                                    text = crumb.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isCurrent) InkPrimary else InkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = Spacing.Sm, vertical = Spacing.Xs)
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = dirState.query,
                    onValueChange = onQueryChange,
                    placeholder = {
                        Text(
                            if (isMini) "搜索微课或文件夹名称" else "搜索云盘文件或文件夹名称",
                            color = InkTertiary
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = InkTertiary
                        )
                    },
                    trailingIcon = if (dirState.query.isNotEmpty()) {
                        {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "清除搜索",
                                    tint = InkTertiary
                                )
                            }
                        }
                    } else {
                        null
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(Radii.Control),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // 目录项数量摘要
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = Spacing.Sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val dirCount = shown.count { it.isDir }
            val fileCount = shown.size - dirCount
            Text(
                text = if (isMini) {
                    "文件夹 $dirCount 个  ·  微课 $fileCount 节"
                } else {
                    "文件夹 $dirCount 个  ·  文件 $fileCount 个"
                },
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = InkSecondary
            )
        }

        when {
            dirState.isLoading -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Spacing.Md)
                    ) {
                        CircularProgressIndicator(color = InkPrimary)
                        Text(
                            text = if (isMini) "正在读取个人微课…" else "正在读取个人云盘…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkSecondary
                        )
                    }
                }
            }

            dirState.error != null -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Spacing.Md)
                    ) {
                        Text(
                            text = dirState.error,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Danger,
                            textAlign = TextAlign.Center
                        )
                        OutlinedButton(
                            onClick = onRefresh,
                            shape = RoundedCornerShape(Radii.Control)
                        ) {
                            Text("重新加载")
                        }
                    }
                }
            }

            shown.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = when {
                            dirState.items.isNotEmpty() -> "没有匹配的项"
                            isMini -> "当前目录暂无微课\n可点击底部「上传本地视频」"
                            else -> "当前目录暂无文件\n可点击底部「上传文件」"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkTertiary,
                        textAlign = TextAlign.Center
                    )
                }
            }

            else -> {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = Spacing.Lg),
                    verticalArrangement = Arrangement.spacedBy(Spacing.Sm)
                ) {
                    items(
                        items = shown,
                        key = { "${it.type}_${it.id}" }
                    ) { item ->
                        CloudItemCard(
                            item = item,
                            isMiniTab = isMini,
                            enabled = !isBusy,
                            onClick = {
                                if (item.isDir) {
                                    onOpenFolder(item)
                                } else {
                                    onPrimaryItemAction(item)
                                }
                            },
                            onActionClick = { onPrimaryItemAction(item) },
                            onSecondaryActionClick = onSecondaryItemAction?.let { handler -> { handler(item) } }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CloudItemCard(
    item: CloudItem,
    isMiniTab: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    onActionClick: () -> Unit,
    onSecondaryActionClick: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val metaText = remember(item.size, item.duration, item.createTime, item.updateTime) {
        val parts = ArrayList<String>()
        if (item.duration > 0) {
            val mins = item.duration / 60
            val secs = item.duration % 60
            parts.add(if (mins > 0) "${mins}分${secs}秒" else "${secs}秒")
        }
        if (item.size > 0) {
            parts.add(Formatter.formatShortFileSize(context, item.size))
        }
        val ts = maxOf(item.updateTime, item.createTime)
        if (ts > 0) {
            parts.add(CLOUD_TIME_FMT.format(Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault())))
        }
        parts.joinToString(" · ")
    }

    val icon = when {
        item.isDir -> Icons.Default.Folder
        isMiniTab || item.type in setOf(2, 3, 4, 10, 20) -> Icons.Default.OndemandVideo
        item.isPdf -> Icons.Default.PictureAsPdf
        item.extension in setOf("jpg", "jpeg", "png", "gif", "webp") -> Icons.Default.Image
        item.type == 8 || item.extension in setOf("mp3", "m4a", "wav", "aac") -> Icons.Default.AudioFile
        else -> Icons.Default.Description
    }

    Surface(
        shape = RoundedCornerShape(Radii.Card),
        color = PaperSurface,
        border = BorderStroke(1.dp, Hairline),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onClick() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.Md),
            verticalArrangement = Arrangement.spacedBy(Spacing.Sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.Md)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(Radii.Control))
                        .background(PaperSunken),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (item.isDir) InkPrimary else InkSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(Spacing.Xs)
                ) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = InkPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.Xs)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(Radii.Chip),
                            color = BadgeBackground
                        ) {
                            Text(
                                text = item.typeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = InkSecondary,
                                modifier = Modifier.padding(horizontal = Spacing.Xs, vertical = 1.dp)
                            )
                        }
                        if (metaText.isNotEmpty()) {
                            Text(
                                text = metaText,
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = InkTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (item.isDir) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "打开文件夹",
                        tint = InkTertiary,
                        modifier = Modifier.size(20.dp)
                    )
                } else if (!isMiniTab) {
                    OutlinedButton(
                        onClick = onActionClick,
                        enabled = enabled && item.isDownloadable,
                        shape = RoundedCornerShape(Radii.Control),
                        border = BorderStroke(1.dp, Hairline),
                        contentPadding = PaddingValues(horizontal = Spacing.Sm, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(Spacing.Xs))
                        Text("下载", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            if (isMiniTab && !item.isDir) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.Sm, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (item.canExportMiniMp4 && onSecondaryActionClick != null) {
                        OutlinedButton(
                            onClick = onSecondaryActionClick,
                            enabled = enabled,
                            shape = RoundedCornerShape(Radii.Control),
                            border = BorderStroke(1.dp, Hairline),
                            contentPadding = PaddingValues(horizontal = Spacing.Sm, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(Spacing.Xs))
                            Text(
                                text = if (item.isVideoMini) "下载视频" else "导出 MP4",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onActionClick,
                        enabled = enabled,
                        shape = RoundedCornerShape(Radii.Control),
                        border = BorderStroke(1.dp, Hairline),
                        contentPadding = PaddingValues(horizontal = Spacing.Sm, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Link,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(Spacing.Xs))
                        Text("分享外链", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
internal fun CreateFolderDialog(
    parentLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PaperSurface,
        title = {
            Text(
                text = "新建文件夹",
                style = MaterialTheme.typography.titleMedium,
                color = InkPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                Text(
                    text = "将在「$parentLabel」下创建新文件夹",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = { Text("文件夹名称") },
                    singleLine = true,
                    shape = RoundedCornerShape(Radii.Control),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name) },
                enabled = name.trim().isNotEmpty(),
                shape = RoundedCornerShape(Radii.Control)
            ) {
                Text("创建")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
internal fun UploadMiniVideoDialog(
    state: UploadVideoDialogState,
    targetDirName: String,
    onTitleChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val context = LocalContext.current
    val sizeText = remember(state.pickedFile.size) {
        Formatter.formatShortFileSize(context, state.pickedFile.size)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PaperSurface,
        title = {
            Text(
                text = "上传本地视频为微课",
                style = MaterialTheme.typography.titleMedium,
                color = InkPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.Md)) {
                Surface(
                    shape = RoundedCornerShape(Radii.Control),
                    color = PaperSunken,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(Spacing.Md),
                        verticalArrangement = Arrangement.spacedBy(Spacing.Xs)
                    ) {
                        Text(
                            text = state.pickedFile.displayName,
                            style = MaterialTheme.typography.bodySmall,
                            color = InkPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "大小：$sizeText  ·  目标目录：$targetDirName",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = InkSecondary
                        )
                    }
                }
                OutlinedTextField(
                    value = state.titleInput,
                    onValueChange = onTitleChange,
                    label = { Text("微课名称（1 ~ 40 字）") },
                    singleLine = true,
                    shape = RoundedCornerShape(Radii.Control),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "视频将直传爱问云存储（超过 16 MB 自动启用分片上传），上传后平台可能需要短暂转码审核。",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkTertiary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = state.titleInput.trim().isNotEmpty(),
                shape = RoundedCornerShape(Radii.Control)
            ) {
                Text("开始上传")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
internal fun ShareLinkDialog(
    state: ShareDialogState,
    onUpdate: (title: String, expireDay: Int) -> Unit,
    onGenerate: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val expireOptions = listOf(
        -1 to "永久有效",
        7 to "7 天",
        30 to "30 天"
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PaperSurface,
        title = {
            Text(
                text = "生成微课分享外链",
                style = MaterialTheme.typography.titleMedium,
                color = InkPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.Md)
            ) {
                OutlinedTextField(
                    value = state.titleInput,
                    onValueChange = { onUpdate(it, state.expireDay) },
                    label = { Text("分享标题") },
                    singleLine = true,
                    shape = RoundedCornerShape(Radii.Control),
                    modifier = Modifier.fillMaxWidth()
                )

                Column(verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
                    Text(
                        text = "链接有效期",
                        style = MaterialTheme.typography.labelMedium,
                        color = InkSecondary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                        expireOptions.forEach { (days, label) ->
                            val selected = state.expireDay == days
                            FilterChip(
                                selected = selected,
                                onClick = { onUpdate(state.titleInput, days) },
                                label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                                shape = RoundedCornerShape(Radii.Control),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = InkPrimary,
                                    selectedLabelColor = InkOnDark
                                )
                            )
                        }
                    }
                }

                if (state.error != null) {
                    Text(
                        text = state.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = Danger
                    )
                }

                val url = state.generatedUrl
                if (url != null) {
                    Surface(
                        shape = RoundedCornerShape(Radii.Control),
                        color = PaperSunken,
                        border = BorderStroke(1.dp, Hairline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = url,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = InkPrimary,
                            modifier = Modifier.padding(Spacing.Md)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)
                    ) {
                        OutlinedButton(
                            onClick = {
                                copyTextToClipboard(context, "微课分享链接", url)
                                Toast.makeText(context, "已复制分享链接", Toast.LENGTH_SHORT).show()
                            },
                            shape = RoundedCornerShape(Radii.Control),
                            border = BorderStroke(1.dp, Hairline),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(Spacing.Xs))
                            Text("复制链接")
                        }
                        Button(
                            onClick = {
                                shareTextLink(context, state.titleInput.ifBlank { state.item.name }, url)
                            },
                            shape = RoundedCornerShape(Radii.Control),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(Spacing.Xs))
                            Text("发给好友")
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (state.generatedUrl == null) {
                Button(
                    onClick = onGenerate,
                    enabled = !state.isGenerating,
                    shape = RoundedCornerShape(Radii.Control)
                ) {
                    if (state.isGenerating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = InkOnDark
                        )
                        Spacer(Modifier.width(Spacing.Xs))
                        Text("生成中…")
                    } else {
                        Text("生成外链")
                    }
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text("完成")
                }
            }
        },
        dismissButton = {
            if (state.generatedUrl == null) {
                TextButton(onClick = onDismiss) {
                    Text("取消")
                }
            }
        }
    )
}

@Composable
internal fun CloudDownloadResultDialog(
    state: DownloadResultDialogState,
    onSendPdfToInverter: (DownloadedCloudFile) -> Unit,
    onOpenFile: (DownloadedCloudFile) -> Unit,
    onShareFile: (DownloadedCloudFile) -> Unit,
    onSaveToDownloads: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val downloaded = state.downloaded
    val sizeText = remember(downloaded.file) {
        Formatter.formatShortFileSize(context, downloaded.file.length())
    }
    val detailMeta = remember(downloaded.durationMs, sizeText) {
        val parts = ArrayList<String>(2)
        if (downloaded.durationMs > 0L) {
            val totalSec = downloaded.durationMs / 1000L
            val mins = totalSec / 60L
            val secs = totalSec % 60L
            parts.add(if (mins > 0) "${mins}分${secs}秒" else "${secs}秒")
        }
        parts.add(sizeText)
        parts.joinToString(" · ")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PaperSurface,
        title = {
            Text(
                text = if (downloaded.isVideo) "微课视频已导出" else "文件已下载",
                style = MaterialTheme.typography.titleMedium,
                color = InkPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.Md)) {
                Text(
                    text = if (downloaded.isVideo) {
                        "${downloaded.displayName}（$detailMeta）已生成至临时缓存，可直接播放预览、分享发微信或保存到系统下载目录（Download/${downloaded.subDir}）。"
                    } else {
                        "${downloaded.displayName}（$detailMeta）已下载到临时缓存，可按需分享或保存到系统下载目录。"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )

                if (downloaded.isVideo) {
                    Button(
                        onClick = { onOpenFile(downloaded) },
                        shape = RoundedCornerShape(Radii.Control),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(Spacing.Sm))
                        Text("播放预览")
                    }
                } else if (downloaded.isPdf) {
                    Button(
                        onClick = { onSendPdfToInverter(downloaded) },
                        shape = RoundedCornerShape(Radii.Control),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.InvertColors, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(Spacing.Sm))
                        Text("去黑底反色")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)
                ) {
                    OutlinedButton(
                        onClick = { onShareFile(downloaded) },
                        shape = RoundedCornerShape(Radii.Control),
                        border = BorderStroke(1.dp, Hairline),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(Spacing.Xs))
                        Text(if (downloaded.isVideo) "分享视频" else "分享文件")
                    }
                    OutlinedButton(
                        onClick = onSaveToDownloads,
                        enabled = !state.isSavingToDownloads,
                        shape = RoundedCornerShape(Radii.Control),
                        border = BorderStroke(1.dp, Hairline),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (state.isSavingToDownloads) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 1.5.dp)
                        } else {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(Spacing.Xs))
                            Text("存到下载")
                        }
                    }
                }

                if (!state.savedSummary.isNullOrEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(Radii.Control),
                        color = StatusLeaveReplayBg,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = state.savedSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = StatusLeaveReplayInk,
                            modifier = Modifier.padding(Spacing.Sm)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("完成")
            }
        }
    )
}

private fun copyTextToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}

private fun shareTextLink(context: Context, title: String, url: String) {
    val shareText = "$title\n$url"
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, shareText)
    }
    try {
        context.startActivity(Intent.createChooser(intent, "分享微课链接"))
    } catch (_: Exception) {
        copyTextToClipboard(context, title, url)
        Toast.makeText(context, "未找到分享应用，已复制链接到剪贴板", Toast.LENGTH_LONG).show()
    }
}
