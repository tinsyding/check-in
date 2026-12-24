package com.jf.checkin.ui.grader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.jf.checkin.data.model.GraderAuthStatus
import com.jf.checkin.data.model.GraderHomework
import com.jf.checkin.data.model.GraderWatcherConfig
import com.jf.checkin.data.model.GraderWatcherSnapshot
import com.jf.checkin.ui.theme.Danger
import com.jf.checkin.ui.theme.Hairline
import com.jf.checkin.ui.theme.InkOnDark
import com.jf.checkin.ui.theme.InkPrimary
import com.jf.checkin.ui.theme.InkSecondary
import com.jf.checkin.ui.theme.PaperSunken
import com.jf.checkin.ui.theme.PaperSurface
import com.jf.checkin.ui.theme.Radii
import com.jf.checkin.ui.theme.Spacing

@Composable
internal fun GraderLoginDialog(
    initialServerUrl: String,
    initialUsername: String,
    isLoggingIn: Boolean,
    isConnected: Boolean,
    onDismiss: () -> Unit,
    onLogin: (serverUrl: String, username: String, password: String) -> Unit,
    onLogout: () -> Unit
) {
    var url by remember(initialServerUrl) { mutableStateOf(initialServerUrl) }
    var user by remember(initialUsername) { mutableStateOf(initialUsername) }
    var pass by remember { mutableStateOf("") }
    var showPass by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PaperSurface,
        title = { Text("连接云端批改工作台", color = InkPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                Text(
                    "输入部署在云端的工作台地址与登录账号，账密仅使用本机 AndroidKeyStore 加密保存。",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("服务器地址") },
                    placeholder = { Text("https://你的工作台域名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it },
                    label = { Text("工作台账号") },
                    placeholder = { Text("例如 JF060") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it },
                    label = { Text("登录密码") },
                    singleLine = true,
                    visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { showPass = !showPass }) {
                            Icon(
                                imageVector = if (showPass) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "切换密码显示"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onLogin(url, user, pass) },
                enabled = !isLoggingIn,
                colors = ButtonDefaults.buttonColors(containerColor = InkPrimary, contentColor = InkOnDark)
            ) {
                if (isLoggingIn) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = InkOnDark)
                } else {
                    Text("登录并连接")
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
                if (isConnected) {
                    TextButton(onClick = {
                        onLogout()
                        onDismiss()
                    }) {
                        Text("退出工作台", color = Danger)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("取消", color = InkSecondary)
                }
            }
        }
    )
}

@Composable
internal fun GraderAiwenAuthDialog(
    authStatus: GraderAuthStatus,
    hasLocalCreds: Boolean,
    isSyncing: Boolean,
    onDismiss: () -> Unit,
    onSyncLocal: () -> Unit,
    onManualLogin: (String, String) -> Unit,
    onLogoutAiwen: () -> Unit
) {
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PaperSurface,
        title = { Text("爱问云教师账号", color = InkPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.Md)) {
                if (authStatus.loggedIn) {
                    Surface(
                        color = PaperSunken,
                        shape = RoundedCornerShape(Radii.Control),
                        border = BorderStroke(1.dp, Hairline)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(Spacing.Md),
                            verticalArrangement = Arrangement.spacedBy(Spacing.Xs)
                        ) {
                            Text(
                                text = "当前服务器已登录",
                                style = MaterialTheme.typography.labelMedium,
                                color = InkSecondary
                            )
                            val display = listOf(authStatus.teacherName, authStatus.username, authStatus.deviceShortLabel)
                                .filter { it.isNotBlank() }
                                .joinToString(" · ")
                            Text(
                                text = display.ifBlank { "爱问云账号已在线" },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = InkPrimary
                            )
                            Text(
                                text = "切换账号会更新服务器当前工作台账号绑定的爱问云登录态。",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSecondary
                            )
                        }
                    }
                }

                if (hasLocalCreds) {
                    Surface(
                        color = PaperSunken,
                        shape = RoundedCornerShape(Radii.Control),
                        border = BorderStroke(1.dp, Hairline)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(Spacing.Md),
                            verticalArrangement = Arrangement.spacedBy(Spacing.Sm)
                        ) {
                            Text(
                                "本机「爱问云课堂」已保存教师账密，可直接同步到批改服务器。",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkPrimary
                            )
                            OutlinedButton(
                                onClick = {
                                    onSyncLocal()
                                    onDismiss()
                                },
                                enabled = !isSyncing,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("同步本机爱问云账号", color = InkPrimary)
                            }
                        }
                    }
                }

                Text(
                    if (authStatus.loggedIn) "切换到其他爱问云账号" else "输入爱问云教师账号密码",
                    style = MaterialTheme.typography.labelMedium,
                    color = InkSecondary
                )
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it },
                    label = { Text("爱问云账号") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it },
                    label = { Text("爱问云密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onManualLogin(user, pass)
                    onDismiss()
                },
                enabled = !isSyncing && user.isNotBlank() && pass.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = InkPrimary, contentColor = InkOnDark)
            ) {
                Text(if (authStatus.loggedIn) "切换登录" else "登录")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
                if (authStatus.loggedIn) {
                    TextButton(
                        onClick = {
                            onLogoutAiwen()
                            onDismiss()
                        },
                        enabled = !isSyncing
                    ) {
                        Text("退出账号", color = Danger)
                    }
                }
                TextButton(onClick = onDismiss) { Text("关闭", color = InkSecondary) }
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GraderWatcherDialog(
    snapshot: GraderWatcherSnapshot,
    isUpdating: Boolean,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onSave: (GraderWatcherConfig) -> Unit,
    onRunNow: (dryRun: Boolean) -> Unit
) {
    var enabled by remember(snapshot.config) { mutableStateOf(snapshot.config.enabled) }
    var intervalText by remember(snapshot.config) { mutableStateOf(snapshot.config.intervalMinutes.toString()) }
    var lookbackText by remember(snapshot.config) { mutableStateOf(snapshot.config.lookbackDays.toString()) }
    var dryRun by remember(snapshot.config) { mutableStateOf(snapshot.config.dryRun) }
    var lights by remember(snapshot.config) { mutableStateOf(snapshot.config.autoSubmitLights) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PaperSurface,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("云端自动巡检", color = InkPrimary)
                TextButton(onClick = onRefresh, enabled = !isUpdating) {
                    Text("刷新", color = InkSecondary)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.Sm)
            ) {
                Surface(
                    color = PaperSunken,
                    shape = RoundedCornerShape(Radii.Control),
                    border = BorderStroke(1.dp, Hairline)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(Spacing.Sm),
                        verticalArrangement = Arrangement.spacedBy(Spacing.Xs)
                    ) {
                        Text(
                            text = if (snapshot.running) "状态：正在巡检中…" else "上次结果：${snapshot.lastStatus.ifBlank { "未运行" }}",
                            style = MaterialTheme.typography.labelMedium,
                            color = InkPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (snapshot.lastSummary.isNotBlank()) {
                            Text(snapshot.lastSummary, style = MaterialTheme.typography.bodySmall, color = InkSecondary)
                        }
                        if (snapshot.nextRunText.isNotBlank()) {
                            Text("下次计划：${snapshot.nextRunText}", style = MaterialTheme.typography.bodySmall, color = InkSecondary)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("开启后台定时巡检", color = InkPrimary, style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("仅预演（不正式提交）", color = InkPrimary, style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = dryRun, onCheckedChange = { dryRun = it })
                }

                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                    OutlinedTextField(
                        value = intervalText,
                        onValueChange = { intervalText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("间隔(分钟)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = lookbackText,
                        onValueChange = { lookbackText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("回溯(天)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }

                Text("自动提交灯色", style = MaterialTheme.typography.labelMedium, color = InkSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                    listOf("green" to "绿灯", "yellow" to "黄灯", "red" to "红灯").forEach { (k, label) ->
                        val selected = k in lights
                        FilterChip(
                            selected = selected,
                            onClick = {
                                val next = lights.toMutableList()
                                if (selected && next.size > 1) next.remove(k)
                                else if (!selected) next.add(k)
                                lights = listOf("green", "yellow", "red").filter { it in next }
                            },
                            label = { Text(label) }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Sm), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { onRunNow(true) },
                        enabled = !isUpdating && !snapshot.running,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("立即预演")
                    }
                    Button(
                        onClick = { onRunNow(false) },
                        enabled = !isUpdating && !snapshot.running,
                        colors = ButtonDefaults.buttonColors(containerColor = InkPrimary, contentColor = InkOnDark),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("立即巡检")
                    }
                }

                if (snapshot.logs.isNotEmpty()) {
                    Text("最近日志", style = MaterialTheme.typography.labelMedium, color = InkSecondary)
                    Text(
                        text = snapshot.logs.takeLast(16).joinToString("\n"),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = InkOnDark,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(InkPrimary, RoundedCornerShape(Radii.Control))
                            .padding(Spacing.Sm)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cfg = snapshot.config.copy(
                        enabled = enabled,
                        dryRun = dryRun,
                        intervalMinutes = (intervalText.toIntOrNull() ?: 60).coerceIn(5, 1440),
                        lookbackDays = (lookbackText.toIntOrNull() ?: 14).coerceIn(1, 365),
                        autoSubmitLights = lights
                    )
                    onSave(cfg)
                },
                enabled = !isUpdating,
                colors = ButtonDefaults.buttonColors(containerColor = InkPrimary, contentColor = InkOnDark)
            ) {
                Text("保存配置")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭", color = InkSecondary) }
        }
    )
}

@Composable
internal fun GraderConfirmDialog(
    title: String,
    message: String,
    confirmText: String = "确认",
    isDanger: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PaperSurface,
        title = { Text(title, color = InkPrimary) },
        text = { Text(message, style = MaterialTheme.typography.bodyMedium, color = InkSecondary) },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm()
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isDanger) Danger else InkPrimary,
                    contentColor = InkOnDark
                )
            ) {
                Text(confirmText)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = InkSecondary) }
        }
    )
}

@Composable
internal fun GraderBatchConfirmDialog(
    selectedList: List<GraderHomework>,
    autoCommitEach: Boolean,
    autoCommitLights: List<String>,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val totalPending = selectedList.sumOf { it.ungraded }
    val lightsTxt = autoCommitLights.joinToString("/") {
        when (it) {
            "green" -> "绿灯"
            "yellow" -> "黄灯"
            "red" -> "红灯"
            else -> it
        }
    }
    val preview = buildString {
        append("将按顺序批改以下 ${selectedList.size} 份作业（合计待批约 $totalPending 人）：\n\n")
        selectedList.take(8).forEachIndexed { idx, hw ->
            append("${idx + 1}. ${hw.groupName.ifBlank { "未命名班级" }} · ${hw.title}（待批 ${hw.ungraded} 人）\n")
        }
        if (selectedList.size > 8) {
            append("… 等共 ${selectedList.size} 份\n")
        }
        append("\n")
        if (autoCommitEach) {
            append("已开启「改完自动提交」（范围：$lightsTxt），命中灯色的学生批完后立即写入爱问云。")
        } else {
            append("仅生成云端草稿与红笔预演图，复核确认后再手动提交。")
        }
    }
    GraderConfirmDialog(
        title = if (autoCommitEach) "确认批量批改并自动提交" else "确认批量顺序批改",
        message = preview,
        confirmText = "开始批量批改 (${selectedList.size})",
        onDismiss = onDismiss,
        onConfirm = onConfirm
    )
}
