package com.robining.games.diaglog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * [DiagLogPanel] 与 [DiagLogDialog] 的全量可定制文案集合，便于国际化或按应用定制。
 */
public data class DiagLogPanelStrings(
    public val title: String = "诊断日志采集",
    public val switchTitleInDialog: String = "开启日志采集",
    public val idleSubtitle: String = "未开启 · 仅在排查问题时手动打开，默认不写盘",
    public val activeSubtitle: (bytesText: String, remainingText: String) -> String = { bytes, remaining ->
        "采集中 · 已占用 $bytes · 剩余 $remaining 自动关闭"
    },
    public val cachedSubtitle: (bytesText: String) -> String = { bytes ->
        "未开启 · 本地保留 $bytes 日志可导出"
    },
    public val userNoteLabel: String = "问题简述（可选，将随邮件正文发送）",
    public val userNotePlaceholder: String = "例如：定位偏移 / 某页面点击无响应",
    public val sendEmailButton: String = "邮件发送日志",
    public val shareButton: String = "分享",
    public val clearButton: String = "清空",
    public val closeButton: String = "关闭",
    public val privacyDialogTitle: String = "开启诊断日志？",
    public val privacyDialogBody: (durationText: String) -> String = { duration ->
        "诊断日志仅保存在本机私有目录并自动脱敏，不会在后台自动上传；仅在您主动点击导出或分享时作为附件发送，${duration}后自动关闭。"
    },
    public val privacyDialogConfirm: String = "确认开启",
    public val cancelButton: String = "取消",
    public val clearDialogTitle: String = "清空本地诊断日志？",
    public val clearDialogBody: String = "将删除本地已采集的日志与崩溃记录，操作不可恢复。",
    public val clearDialogConfirm: String = "确认清空",
    public val feedbackEnabled: String = "已开启诊断日志采集",
    public val feedbackDisabled: String = "已停止诊断日志采集",
    public val feedbackEmailLaunched: String = "已打开邮件客户端并附带日志压缩包",
    public val feedbackShareFallback: String = "未找到邮箱客户端，已打开系统分享",
    public val feedbackShareLaunched: String = "已打开系统分享",
    public val feedbackCleared: String = "已清空本地诊断日志",
    public val feedbackExportFailed: (reason: String) -> String = { reason -> "导出失败：$reason" },
    public val feedbackShareFailed: (reason: String) -> String = { reason -> "分享失败：$reason" },
)

/**
 * Ready-to-use Compose diagnostic log panel for Settings / About screens.
 *
 * Allows users to:
 * - Toggle local diagnostic log capture (with privacy disclosure before enabling).
 * - Inspect live captured size and auto-expiry countdown.
 * - Enter an optional issue description and send the sanitized ZIP via email (with share fallback).
 * - Clear local logs (with confirmation).
 */
@Composable
public fun DiagLogPanel(
    modifier: Modifier = Modifier,
    title: String? = null,
    recipientEmails: List<String>? = null,
    showUserNoteInput: Boolean = true,
    showContainer: Boolean = true,
    strings: DiagLogPanelStrings = DiagLogPanelStrings(),
    onFeedback: (String) -> Unit = {},
) {
    val headerTitle = title ?: if (showContainer) strings.title else strings.switchTitleInDialog
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by DiagLog.status.collectAsState()
    var userNote by remember { mutableStateOf("") }
    var exporting by remember { mutableStateOf(false) }
    var showPrivacyConfirm by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var inlineFeedback by remember { mutableStateOf<String?>(null) }

    fun emitFeedback(msg: String) {
        inlineFeedback = msg
        onFeedback(msg)
    }

    LaunchedEffect(context) {
        withContext(Dispatchers.IO) {
            DiagLog.ensureInitialized(context)
            DiagLog.refreshStatus()
        }
    }

    LaunchedEffect(status.enabled) {
        if (!status.enabled) return@LaunchedEffect
        while (true) {
            delay(5_000L)
            val latest = withContext(Dispatchers.IO) { DiagLog.refreshStatus() }
            if (!latest.enabled) break
        }
    }

    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (showContainer) Modifier.padding(16.dp) else Modifier),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = headerTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    val subtitle = when {
                        status.enabled -> strings.activeSubtitle(
                            DiagLog.formatBytes(status.totalBytes),
                            DiagLog.formatRemainingDuration(status.remainingMillis),
                        )
                        status.totalBytes > 0L || status.hasCrashLog -> strings.cachedSubtitle(
                            DiagLog.formatBytes(status.totalBytes),
                        )
                        else -> strings.idleSubtitle
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = status.enabled,
                    onCheckedChange = { checked ->
                        if (checked) {
                            showPrivacyConfirm = true
                        } else {
                            DiagLog.disable()
                            emitFeedback(strings.feedbackDisabled)
                        }
                    },
                )
            }

            if (showUserNoteInput) {
                OutlinedTextField(
                    value = userNote,
                    onValueChange = { userNote = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(strings.userNoteLabel) },
                    placeholder = { Text(strings.userNotePlaceholder) },
                    maxLines = 3,
                    singleLine = false,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    modifier = Modifier.weight(1f),
                    enabled = !exporting,
                    onClick = {
                        scope.launch {
                            exporting = true
                            val sendRes = if (recipientEmails != null) {
                                DiagLog.exportAndSendEmail(
                                    context = context,
                                    userNote = userNote,
                                    recipientEmails = recipientEmails,
                                )
                            } else {
                                DiagLog.exportAndSendEmail(
                                    context = context,
                                    userNote = userNote,
                                )
                            }
                            exporting = false
                            when (sendRes) {
                                is DiagLogExportResult.EmailLaunched -> emitFeedback(strings.feedbackEmailLaunched)
                                is DiagLogExportResult.ShareFallbackLaunched -> emitFeedback(strings.feedbackShareFallback)
                                is DiagLogExportResult.Failed -> emitFeedback(strings.feedbackExportFailed(sendRes.reason))
                            }
                        }
                    },
                ) {
                    if (exporting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(strings.sendEmailButton)
                }

                OutlinedButton(
                    enabled = !exporting,
                    onClick = {
                        scope.launch {
                            exporting = true
                            val res = DiagLog.exportAndShare(context = context, userNote = userNote)
                            exporting = false
                            when (res) {
                                is DiagLogExportResult.ShareFallbackLaunched,
                                is DiagLogExportResult.EmailLaunched,
                                -> emitFeedback(strings.feedbackShareLaunched)

                                is DiagLogExportResult.Failed -> emitFeedback(strings.feedbackShareFailed(res.reason))
                            }
                        }
                    },
                ) {
                    Text(strings.shareButton)
                }

                TextButton(
                    enabled = !exporting && (status.totalBytes > 0L || status.hasCrashLog),
                    onClick = { showClearConfirm = true },
                ) {
                    Text(strings.clearButton)
                }
            }

            inlineFeedback?.let { feedback ->
                Text(
                    text = feedback,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }

    if (showContainer) {
        Card(
            modifier = modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
        ) {
            content()
        }
    } else {
        Column(modifier = modifier.fillMaxWidth()) {
            content()
        }
    }

    if (showPrivacyConfirm) {
        val durationLabel = DiagLog.formatRemainingDuration(DiagLog.currentConfig.defaultDurationMillis)
        AlertDialog(
            onDismissRequest = { showPrivacyConfirm = false },
            title = { Text(strings.privacyDialogTitle) },
            text = { Text(strings.privacyDialogBody(durationLabel)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPrivacyConfirm = false
                        DiagLog.enable(context)
                        emitFeedback(strings.feedbackEnabled)
                    },
                ) {
                    Text(strings.privacyDialogConfirm)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPrivacyConfirm = false }) {
                    Text(strings.cancelButton)
                }
            },
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(strings.clearDialogTitle) },
            text = { Text(strings.clearDialogBody) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        scope.launch {
                            DiagLog.clearAsync()
                            emitFeedback(strings.feedbackCleared)
                        }
                    },
                ) {
                    Text(strings.clearDialogConfirm)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(strings.cancelButton)
                }
            },
        )
    }
}

@Composable
public fun DiagLogDialog(
    onDismissRequest: () -> Unit,
    title: String? = null,
    recipientEmails: List<String>? = null,
    showUserNoteInput: Boolean = true,
    strings: DiagLogPanelStrings = DiagLogPanelStrings(),
    onFeedback: (String) -> Unit = {},
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(title ?: strings.title) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                DiagLogPanel(
                    recipientEmails = recipientEmails,
                    showUserNoteInput = showUserNoteInput,
                    showContainer = false,
                    strings = strings,
                    onFeedback = onFeedback,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismissRequest) {
                Text(strings.closeButton)
            }
        },
    )
}
