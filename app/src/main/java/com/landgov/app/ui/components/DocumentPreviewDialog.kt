package com.landgov.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NavigateBefore
import androidx.compose.material.icons.automirrored.filled.NavigateNext
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.landgov.app.data.device.DeviceHelpers
import com.landgov.app.data.model.DocumentFileContent
import com.landgov.app.data.model.LandDocument
import com.landgov.app.ui.theme.AlertRed
import com.landgov.app.ui.theme.EmeraldGov
import com.landgov.app.ui.theme.EmeraldLight
import com.landgov.app.ui.viewmodel.DocumentPreviewState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun DocumentPreviewDialog(
    state: DocumentPreviewState,
    onDismiss: () -> Unit
) {
    if (state is DocumentPreviewState.Idle) return

    val context = LocalContext.current
    var actionError by remember(state) { mutableStateOf<String?>(null) }

    val doc: LandDocument = when (state) {
        is DocumentPreviewState.Loading -> state.document
        is DocumentPreviewState.Ready -> state.content.document
        is DocumentPreviewState.Error -> state.document
        DocumentPreviewState.Idle -> return
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.88f),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (doc.mimeType == "application/pdf") Icons.Filled.PictureAsPdf else Icons.Filled.Image,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = doc.title.ifBlank { doc.originalFileName },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${doc.originalFileName} · ${(doc.fileSizeBytes / 1024L).coerceAtLeast(1L)} KB · ${doc.uploadedByName.ifBlank { "Citizen" }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("doc_preview_close_button")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close preview")
                    }
                }

                HorizontalDivider()

                // Body
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    contentAlignment = Alignment.Center
                ) {
                    when (state) {
                        is DocumentPreviewState.Loading -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(24.dp)
                            ) {
                                CircularProgressIndicator()
                                Text(
                                    text = "Loading uploaded file from Firestore…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        is DocumentPreviewState.Error -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(24.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ErrorOutline,
                                    contentDescription = null,
                                    tint = AlertRed,
                                    modifier = Modifier.size(40.dp)
                                )
                                Text(
                                    text = "Unable to preview file",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = state.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        is DocumentPreviewState.Ready -> {
                            val content = state.content
                            if (content.document.mimeType == "application/pdf") {
                                PdfPreviewPane(content = content)
                            } else {
                                ImagePreviewPane(content = content)
                            }
                        }

                        DocumentPreviewState.Idle -> Unit
                    }
                }

                actionError?.let { err ->
                    Text(
                        text = err,
                        color = AlertRed,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }

                // Footer actions
                if (state is DocumentPreviewState.Ready) {
                    val content = state.content
                    HorizontalDivider()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                color = if (content.integrityVerified) EmeraldLight else MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (content.integrityVerified) Icons.Filled.Verified else Icons.Filled.Warning,
                                        contentDescription = null,
                                        tint = if (content.integrityVerified) EmeraldGov else AlertRed,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = if (content.integrityVerified) "SHA-256 Verified" else "Hash Mismatch",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (content.integrityVerified) EmeraldGov else AlertRed,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Text(
                                text = content.sha256Hex.take(18) + "…",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    DeviceHelpers.shareDocumentFile(
                                        context = context,
                                        docId = content.document.id,
                                        fileName = content.document.originalFileName,
                                        mimeType = content.document.mimeType,
                                        bytes = content.bytes
                                    ).onFailure { actionError = it.localizedMessage ?: "Share failed." }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("doc_preview_share_button")
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Share")
                            }
                            Button(
                                onClick = {
                                    DeviceHelpers.openDocumentExternally(
                                        context = context,
                                        docId = content.document.id,
                                        fileName = content.document.originalFileName,
                                        mimeType = content.document.mimeType,
                                        bytes = content.bytes
                                    ).onFailure { actionError = "No viewer app found for ${content.document.mimeType}." }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("doc_preview_open_button")
                            ) {
                                Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Open")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ImagePreviewPane(content: DocumentFileContent) {
    val bitmap by produceState<Bitmap?>(initialValue = null, content.bytes) {
        value = withContext(Dispatchers.IO) {
            BitmapFactory.decodeByteArray(content.bytes, 0, content.bytes.size)
        }
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    val bmp = bitmap
    if (bmp == null) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CircularProgressIndicator()
            Text("Decoding image…", style = MaterialTheme.typography.bodySmall)
        }
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
            .clip(RoundedCornerShape(12.dp))
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val newScale = (scale * zoom).coerceIn(1f, 4f)
                    scale = newScale
                    if (newScale > 1f) {
                        offsetX += pan.x
                        offsetY += pan.y
                    } else {
                        offsetX = 0f
                        offsetY = 0f
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = content.document.title,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offsetX,
                    translationY = offsetY
                )
        )
        if (scale > 1.05f) {
            FilledTonalIconButton(
                onClick = {
                    scale = 1f
                    offsetX = 0f
                    offsetY = 0f
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
            ) {
                Icon(Icons.Filled.ZoomOutMap, contentDescription = "Reset zoom")
            }
        }
    }
}

@Composable
private fun PdfPreviewPane(content: DocumentFileContent) {
    val context = LocalContext.current
    var pageIndex by remember(content.document.id) { mutableIntStateOf(0) }
    var pageCount by remember(content.document.id) { mutableIntStateOf(0) }
    var renderedPage by remember(content.document.id) { mutableStateOf<Bitmap?>(null) }
    var renderError by remember(content.document.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(content.document.id, pageIndex) {
        withContext(Dispatchers.IO) {
            var pfd: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            try {
                val file = DeviceHelpers.writeDocumentPreviewFile(
                    context = context,
                    docId = content.document.id,
                    fileName = content.document.originalFileName,
                    mimeType = content.document.mimeType,
                    bytes = content.bytes
                )
                pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                renderer = PdfRenderer(pfd)
                val count = renderer.pageCount
                pageCount = count
                if (count <= 0) {
                    renderError = "PDF has no pages to display."
                    renderedPage = null
                } else {
                    val safeIdx = pageIndex.coerceIn(0, count - 1)
                    renderer.openPage(safeIdx).use { page ->
                        val maxWidth = 1080
                        val ratio = maxWidth.toFloat() / page.width.coerceAtLeast(1).toFloat()
                        val w = (page.width * ratio).toInt().coerceIn(200, 1400)
                        val h = (page.height * ratio).toInt().coerceIn(200, 2000)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(AndroidColor.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        renderedPage = bmp
                        renderError = null
                    }
                }
            } catch (e: Exception) {
                renderError = e.localizedMessage ?: "Failed to render PDF page."
                renderedPage = null
            } finally {
                runCatching { renderer?.close() }
                runCatching { pfd?.close() }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White),
            contentAlignment = Alignment.Center
        ) {
            val bmp = renderedPage
            when {
                renderError != null -> {
                    Text(
                        text = "$renderError\nTap Open below to view externally.",
                        color = AlertRed,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(16.dp)
                    )
                }
                bmp == null -> CircularProgressIndicator()
                else -> {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "${content.document.title} page ${pageIndex + 1}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        if (pageCount > 1) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FilledTonalIconButton(
                    onClick = { if (pageIndex > 0) pageIndex -= 1 },
                    enabled = pageIndex > 0
                ) {
                    Icon(Icons.AutoMirrored.Filled.NavigateBefore, contentDescription = "Previous page")
                }
                Text(
                    text = "Page ${pageIndex + 1} of $pageCount",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                FilledTonalIconButton(
                    onClick = { if (pageIndex < pageCount - 1) pageIndex += 1 },
                    enabled = pageIndex < pageCount - 1
                ) {
                    Icon(Icons.AutoMirrored.Filled.NavigateNext, contentDescription = "Next page")
                }
            }
        } else if (pageCount == 1) {
            Text(
                text = "Page 1 of 1",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
