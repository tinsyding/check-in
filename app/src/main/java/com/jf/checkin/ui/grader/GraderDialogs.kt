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
import com.jf.checkin.data.model.GraderIgnoredHomework
import com.jf.checkin.data.model.GraderWatcherConfig
import com.jf.checkin.data.model.GraderWatcherSnapshot
import com.jf.checkin.data.remote.AiwenClassroomClient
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
import com.jf.checkin.ui.theme.StatusLeaveReplayInk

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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GraderAiwenAuthDialog(
    authStatus: GraderAuthStatus,
    hasLocalCreds: Boolean,
    isSyncing: Boolean,
    onDismiss: () -> Unit,
    onSyncLocal: (deviceType: String) -> Unit,
    onManualLogin: (username: String, password: String, deviceType: String) -> Unit,
    onSwitchDevice: (deviceType: String) -> Unit,
    onLogoutAiwen: () -> Unit
) {
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var selectedDevice by remember(authStatus.deviceType) {
        mutableStateOf(AiwenClassroomClient.profileFor(authStatus.deviceType).id)
    }
    val selectedProfile = AiwenClassroomClient.profileFor(selectedDevice)
    val currentServerDevice = AiwenClassroomClient.profileFor(authStatus.deviceType).id
    val canSwitchDeviceOnly = (authStatus.loggedIn || authStatus.hasSavedCredentials) && selectedDevice != currentServerDevice

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PaperSurface,
        title = { Text("爱问云教师账号与模拟设备", color = InkPrimary) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.Md)
            ) {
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
                            val display = listOf(
                                authStatus.teacherName,
                                authStatus.username,
                                authStatus.deviceShortLabel.ifBlank { AiwenClassroomClient.profileFor(authStatus.deviceType).shortLabel }
                            )
                                .filter { it.isNotBlank() }
                                .joinToString(" · ")
                            Text(
                                text = display.ifBlank { "爱问云账号已在线" },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = InkPrimary
                            )
                            Text(
                                text = "切换账号或模拟设备会更新服务器当前工作台账号绑定的爱问云登录态。",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSecondary
                            )
                        }
                    }
                }

                // 模拟登录设备选择（避免与日常使用的手机/平板/电脑互踢）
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
                            text = "模拟登录设备",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = InkPrimary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(Spacing.Sm),
                            verticalArrangement = Arrangement.spacedBy(Spacing.Xs)
                        ) {
                            AiwenClassroomClient.DEVICE_PROFILES.forEach { prof ->
                                FilterChip(
                                    selected = selectedDevice == prof.id,
                                    onClick = { selectedDevice = prof.id },
                                    label = { Text(prof.shortLabel, style = MaterialTheme.typography.labelMedium) }
                                )
                            }
                        }
                        Text(
                            text = "${selectedProfile.fullLabel} · 平时用安卓手机可选模拟 iPhone 或 iPad 避免互踢。",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                        if (canSwitchDeviceOnly) {
                            OutlinedButton(
                                onClick = {
                                    onSwitchDevice(selectedDevice)
                                    onDismiss()
                                },
                                enabled = !isSyncing,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("仅切换为「${selectedProfile.shortLabel}」（免重填密码）", color = InkPrimary)
                            }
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
                                "本机「爱问云课堂」已保存教师账密，可按上方所选设备直接同步到批改服务器。",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkPrimary
                            )
                            OutlinedButton(
                                onClick = {
                                    onSyncLocal(selectedDevice)
                                    onDismiss()
                                },
                                enabled = !isSyncing,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("以「${selectedProfile.shortLabel}」同步本机账号", color = InkPrimary)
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
                    onManualLogin(user, pass, selectedDevice)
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
    isTestingWebhook: Boolean,
    isBindingTg: Boolean,
    isTestingTg: Boolean,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onSave: (GraderWatcherConfig) -> Unit,
    onRunNow: (dryRun: Boolean) -> Unit,
    onTestWebhook: (String) -> Unit,
    onBindTg: () -> Unit,
    onTestTg: () -> Unit,
    onUnbindTg: () -> Unit
) {
    var enabled by remember(snapshot.config) { mutableStateOf(snapshot.config.enabled) }
    var intervalText by remember(snapshot.config) { mutableStateOf(snapshot.config.intervalMinutes.toString()) }
    var lookbackText by remember(snapshot.config) { mutableStateOf(snapshot.config.lookbackDays.toString()) }
    var dryRun by remember(snapshot.config) { mutableStateOf(snapshot.config.dryRun) }
    var lights by remember(snapshot.config) { mutableStateOf(snapshot.config.autoSubmitLights) }
    var webhookUrl by remember(snapshot.config) { mutableStateOf(snapshot.config.webhookUrl) }
    val tg = snapshot.tgBinding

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

                // 共享 Telegram Bot 快捷通知绑定区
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
                            text = "Telegram 快捷通知（每份作业实时推明细）",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = InkPrimary
                        )
                        val tgDesc = when {
                            !tg.botConfigured -> "管理员尚未配置共享 Telegram Bot，可在下方自定义 Webhook 中填写个人 Bot。"
                            tg.bound -> {
                                val who = listOf(tg.tgDisplayName, tg.tgUsername.takeIf { it.isNotBlank() }?.let { "@$it" })
                                    .filterNotNull()
                                    .filter { it.isNotBlank() }
                                    .joinToString(" ")
                                "已绑定：${who.ifBlank { tg.chatId }}（${tg.boundAtText.ifBlank { "已生效" }}）"
                            }
                            else -> "未绑定。点击下方一键跳转 @${tg.botUsername.ifBlank { "Bot" }} 发送 Start 完成绑定。"
                        }
                        Text(
                            text = tgDesc,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (tg.bound) StatusLeaveReplayInk else InkSecondary
                        )
                        if (tg.botConfigured) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                                if (!tg.bound) {
                                    Button(
                                        onClick = onBindTg,
                                        enabled = !isBindingTg,
                                        colors = ButtonDefaults.buttonColors(containerColor = InkPrimary, contentColor = InkOnDark)
                                    ) {
                                        Text(if (isBindingTg) "获取中…" else "一键绑定 Telegram", style = MaterialTheme.typography.labelMedium)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = onTestTg,
                                        enabled = !isTestingTg
                                    ) {
                                        Text(if (isTestingTg) "测试中…" else "测试 TG 推送", style = MaterialTheme.typography.labelMedium, color = InkPrimary)
                                    }
                                    TextButton(
                                        onClick = onUnbindTg,
                                        enabled = !isBindingTg
                                    ) {
                                        Text("解除绑定", style = MaterialTheme.typography.labelMedium, color = Danger)
                                    }
                                }
                            }
                        }
                    }
                }

                // 自定义多渠道 Webhook
                OutlinedTextField(
                    value = webhookUrl,
                    onValueChange = { webhookUrl = it },
                    label = { Text("自定义 Webhook（选填，多行支持多渠道）") },
                    placeholder = { Text("Server酱 / PushPlus / Telegram Bot / 飞书 / 钉钉") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    OutlinedButton(
                        onClick = { onTestWebhook(webhookUrl) },
                        enabled = !isTestingWebhook && webhookUrl.isNotBlank()
                    ) {
                        Text(if (isTestingWebhook) "测试中…" else "测试 Webhook 推送", style = MaterialTheme.typography.labelMedium, color = InkPrimary)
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
                        autoSubmitLights = lights,
                        webhookUrl = webhookUrl.trim()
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

@Composable
internal fun GraderIgnoreConfirmDialog(
    selectedList: List<GraderHomework>,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val msg = buildString {
        append("将永久忽略以下 ${selectedList.size} 份作业，以后作业列表与自动巡检均不再展示（可随时在底部「已忽略」管理中恢复）：\n\n")
        selectedList.take(8).forEachIndexed { idx, hw ->
            append("${idx + 1}. ${hw.groupName.ifBlank { "未命名班级" }} · ${hw.title}\n")
        }
        if (selectedList.size > 8) {
            append("… 等共 ${selectedList.size} 份\n")
        }
    }
    GraderConfirmDialog(
        title = "确认永久忽略作业",
        message = msg,
        confirmText = "永久忽略 (${selectedList.size})",
        isDanger = true,
        onDismiss = onDismiss,
        onConfirm = onConfirm
    )
}

@Composable
internal fun GraderIgnoredHomeworksDialog(
    items: List<GraderIgnoredHomework>,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onRestoreOne: (String) -> Unit,
    onRestoreAll: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PaperSurface,
        title = { Text("已永久忽略的作业（${items.size}）", color = InkPrimary) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.Sm)
            ) {
                Text(
                    text = "以下作业不会在作业列表和自动巡检中展示。如需重新展示，可在此恢复。",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
                if (isLoading && items.isEmpty()) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = InkPrimary)
                } else if (items.isEmpty()) {
                    Text("当前没有被忽略的作业。", style = MaterialTheme.typography.bodySmall, color = InkTertiary)
                } else {
                    items.forEach { it ->
                        Surface(
                            color = PaperSunken,
                            shape = RoundedCornerShape(Radii.Control),
                            border = BorderStroke(1.dp, Hairline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(Spacing.Sm),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = it.title.ifBlank { it.zuoyeId },
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        color = InkPrimary
                                    )
                                    Text(
                                        text = listOf(it.groupName, it.ignoredText).filter { s -> s.isNotBlank() }.joinToString(" · "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = InkTertiary
                                    )
                                }
                                TextButton(onClick = { onRestoreOne(it.zuoyeId) }) {
                                    Text("恢复", color = InkPrimary, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (items.isNotEmpty()) {
                OutlinedButton(onClick = onRestoreAll) {
                    Text("全部恢复", color = InkPrimary)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭", color = InkSecondary) }
        }
    )
}
