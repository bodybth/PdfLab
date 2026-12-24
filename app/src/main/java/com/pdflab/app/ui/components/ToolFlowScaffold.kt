package com.pdflab.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pdflab.app.R
import com.pdflab.app.core.WorkWorkspace
import com.pdflab.app.ui.theme.PdfLabSpacing
import kotlinx.coroutines.launch
import java.io.File

enum class ToolStep(val index: Int) {
    PICK(0),
    OPTIONS(1),
    RUNNING(2),
    RESULT(3)
}

data class ToolOutput(
    val file: File,
    val displayName: String,
    val mimeType: String,
    val summary: String? = null,
    val textPreview: String? = null
)

sealed interface ToolFlowState {
    data object Pick : ToolFlowState
    data object Options : ToolFlowState
    data class Running(
        val progress: Float? = null,
        val statusMessage: String = ""
    ) : ToolFlowState

    data class Result(val output: ToolOutput) : ToolFlowState
    data class Error(val message: String) : ToolFlowState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolFlowScaffold(
    title: String,
    state: ToolFlowState,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onBack: () -> Unit,
    onCancelRun: () -> Unit,
    onOpenResult: (ToolOutput) -> Unit,
    onOpenExternal: ((ToolOutput) -> Unit)? = null,
    onShareResult: (ToolOutput) -> Unit,
    onSaveResult: (ToolOutput) -> Unit,
    onRunAgain: () -> Unit,
    snackbarHostState: SnackbarHostState,
    scrollableOptions: Boolean = true,
    pickContent: @Composable ColumnScope.() -> Unit,
    optionsContent: @Composable ColumnScope.() -> Unit
) {
    val activeStep = when (state) {
        ToolFlowState.Pick -> ToolStep.PICK
        ToolFlowState.Options, is ToolFlowState.Error -> ToolStep.OPTIONS
        is ToolFlowState.Running -> ToolStep.RUNNING
        is ToolFlowState.Result -> ToolStep.RESULT
    }

    val context = LocalContext.current
    val copyScope = rememberCoroutineScope()
    val copiedMessage = stringResource(R.string.status_copied)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                title = {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.back_cd)
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onToggleFavorite) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                            contentDescription = stringResource(
                                if (isFavorite) R.string.favorite_remove_cd else R.string.favorite_add_cd
                            ),
                            tint = if (isFavorite) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .padding(horizontal = PdfLabSpacing.ScreenHorizontal)
        ) {
            StepIndicatorRow(activeStep = activeStep)
            Spacer(modifier = Modifier.height(PdfLabSpacing.SectionGap))

            AnimatedContent(
                targetState = state,
                transitionSpec = {
                    fadeIn(animationSpec = tween(200)) togetherWith fadeOut(animationSpec = tween(160))
                },
                label = "tool_flow_step",
                modifier = Modifier.weight(1f)
            ) { current ->
                if (!scrollableOptions && current == ToolFlowState.Options) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        optionsContent()
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(PdfLabSpacing.ItemGap)
                    ) {
                        when (current) {
                            ToolFlowState.Pick -> {
                                pickContent()
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = stringResource(R.string.originals_safe_note),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            ToolFlowState.Options -> {
                                optionsContent()
                            }

                            is ToolFlowState.Running -> {
                                RunningCard(
                                    progress = current.progress,
                                    statusMessage = current.statusMessage.ifBlank {
                                        stringResource(R.string.status_processing)
                                    },
                                    onCancel = onCancelRun
                                )
                            }

                            is ToolFlowState.Result -> {
                                ResultCard(
                                    output = current.output,
                                    onOpen = { onOpenResult(current.output) },
                                    onOpenExternal = onOpenExternal?.let { ext -> { ext(current.output) } },
                                    onShare = { onShareResult(current.output) },
                                    onSave = { onSaveResult(current.output) },
                                    onCopyText = { text ->
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("PdfLab", text))
                                        copyScope.launch { snackbarHostState.showSnackbar(copiedMessage) }
                                    },
                                    onRunAgain = onRunAgain
                                )
                            }

                            is ToolFlowState.Error -> {
                                ErrorCard(
                                    message = current.message,
                                    onRetry = onRunAgain
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(PdfLabSpacing.SectionGap))
                    }
                }
            }
        }
    }
}

@Composable
private fun StepIndicatorRow(activeStep: ToolStep) {
    val labels = listOf(
        ToolStep.PICK to stringResource(R.string.step_pick),
        ToolStep.OPTIONS to stringResource(R.string.step_options),
        ToolStep.RUNNING to stringResource(R.string.step_run),
        ToolStep.RESULT to stringResource(R.string.step_result)
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        labels.forEach { (step, label) ->
            val isCurrent = step == activeStep
            val isDone = step.index < activeStep.index
            Surface(
                modifier = Modifier.weight(1f),
                shape = MaterialTheme.shapes.small,
                color = when {
                    isCurrent -> MaterialTheme.colorScheme.primaryContainer
                    isDone -> MaterialTheme.colorScheme.surfaceVariant
                    else -> MaterialTheme.colorScheme.surface
                },
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isCurrent) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    }
                )
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isCurrent) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun RunningCard(
    progress: Float?,
    statusMessage: String,
    onCancel: () -> Unit
) {
    CalmCard {
        Text(
            text = statusMessage,
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(modifier = Modifier.height(16.dp))
        if (progress != null) {
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "${(progress.coerceIn(0f, 1f) * 100).toInt()}%",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        Spacer(modifier = Modifier.height(20.dp))
        OutlinedButton(
            onClick = onCancel,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.action_cancel))
        }
    }
}

@Composable
private fun ResultCard(
    output: ToolOutput,
    onOpen: () -> Unit,
    onOpenExternal: (() -> Unit)?,
    onShare: () -> Unit,
    onSave: () -> Unit,
    onCopyText: (String) -> Unit,
    onRunAgain: () -> Unit
) {
    val isPdfWithPreview = onOpenExternal != null &&
        output.mimeType.equals("application/pdf", ignoreCase = true)

    CalmCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.CheckCircleOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = output.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = WorkWorkspace.formatBytes(output.file.length()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (!output.summary.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = output.summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (!output.textPreview.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(12.dp))
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = output.textPreview.take(1500),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = { onCopyText(output.textPreview) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.action_copy_text))
            }
        }

        Spacer(modifier = Modifier.height(20.dp))
        Button(
            onClick = onSave,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.action_save))
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FilledTonalButton(
                onClick = onOpen,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(if (isPdfWithPreview) R.string.action_open_preview else R.string.action_open))
            }
            OutlinedButton(
                onClick = onShare,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.action_share))
            }
        }
        if (isPdfWithPreview) {
            Spacer(modifier = Modifier.height(4.dp))
            TextButton(
                onClick = { onOpenExternal?.invoke() },
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) {
                Text(stringResource(R.string.action_open_external))
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        TextButton(
            onClick = onRunAgain,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        ) {
            Text(stringResource(R.string.action_run_again))
        }
    }
}

@Composable
private fun ErrorCard(
    message: String,
    onRetry: () -> Unit
) {
    CalmCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = message.ifBlank { stringResource(R.string.error_generic) },
                style = MaterialTheme.typography.bodyLarge
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        OutlinedButton(
            onClick = onRetry,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.action_retry))
        }
    }
}

@Composable
fun CalmCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(PdfLabSpacing.CardPadding),
            content = content
        )
    }
}
