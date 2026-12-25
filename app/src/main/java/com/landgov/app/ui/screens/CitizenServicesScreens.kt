package com.landgov.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.landgov.app.R
import com.landgov.app.data.auth.CredentialAuthHelper
import com.landgov.app.data.device.DeviceHelpers
import com.landgov.app.data.device.PickedFileInfo
import com.landgov.app.data.model.*
import com.landgov.app.ui.components.DocumentPreviewDialog
import com.landgov.app.ui.components.StatusPill
import com.landgov.app.ui.components.VerificationBadge
import com.landgov.app.ui.components.WorkflowBadge
import com.landgov.app.ui.theme.*
import com.landgov.app.ui.viewmodel.LandGovViewModel
import com.landgov.app.ui.viewmodel.UiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CitizenServicesScreen(
    initialTab: Int,
    initialPropertyId: String? = null,
    viewModel: LandGovViewModel
) {
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 3)) }
    val tabs = listOf("Title Check", "Documents", "Property Tax", "Apps & Issues")

    val landRecordsState by viewModel.landRecordsState.collectAsStateWithLifecycle()
    val parcels = (landRecordsState as? UiState.Success)?.data.orEmpty()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    Column(modifier = Modifier.fillMaxSize()) {
        PrimaryScrollableTabRow(
            selectedTabIndex = selectedTab,
            edgePadding = 12.dp
        ) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = selectedTab == index,
                    onClick = { selectedTab = index },
                    text = { Text(title) },
                    modifier = Modifier.testTag("services_tab_$index")
                )
            }
        }

        if (isBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        when (selectedTab) {
            0 -> TitleVerificationTab(viewModel = viewModel, parcels = parcels, initialQuery = initialPropertyId)
            1 -> DocumentVaultTab(viewModel = viewModel, parcels = parcels, initialPropertyId = initialPropertyId)
            2 -> PropertyTaxTab(viewModel = viewModel, parcels = parcels, initialPropertyId = initialPropertyId)
            3 -> ApplicationsAndComplaintsTab(viewModel = viewModel, parcels = parcels, initialPropertyId = initialPropertyId)
        }
    }
}

@Composable
private fun ParcelQuickPicker(
    parcels: List<LandRecord>,
    selectedPropertyId: String,
    onSelect: (LandRecord) -> Unit
) {
    if (parcels.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "Quick Select Parcel",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(parcels.take(12), key = { it.id }) { p ->
                FilterChip(
                    selected = p.propertyId.equals(selectedPropertyId, ignoreCase = true),
                    onClick = { onSelect(p) },
                    label = { Text("${p.surveyNumber} (${p.propertyId})") },
                    modifier = Modifier.minimumInteractiveComponentSize()
                )
            }
        }
    }
}

@Composable
private fun TitleVerificationTab(
    viewModel: LandGovViewModel,
    parcels: List<LandRecord>,
    initialQuery: String? = null
) {
    var query by remember(initialQuery) {
        mutableStateOf(initialQuery?.takeIf { it.isNotBlank() } ?: parcels.firstOrNull()?.propertyId ?: "LG-KA-BLR-1001")
    }
    val result by viewModel.verificationResult.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Ownership & Encumbrance Verification", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        ParcelQuickPicker(parcels = parcels, selectedPropertyId = query) {
            query = it.propertyId
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            item {
                Text("Sample IDs:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(listOf("LG-KA-BLR-1001", "LG-KA-BLR-1003", "LG-KA-MYS-2001", "UNKNOWN-999")) { sampleId ->
                AssistChip(
                    onClick = { query = sampleId },
                    label = { Text(sampleId, style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily)) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                )
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Survey No or Property ID") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("verify_query_input")
        )
        Button(
            onClick = { viewModel.verifyOwnership(query) },
            enabled = query.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("verify_submit_button")
        ) {
            Icon(Icons.Filled.VerifiedUser, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Run Verification")
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(Icons.Filled.Info, contentDescription = null, tint = CivicNavy, modifier = Modifier.size(18.dp))
                Text(
                    text = "User-entered claimant names or uploaded files never establish legal ownership. Verification results come exclusively from authorized registry records.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        result?.let { res ->
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text("Request ${res.requestId}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${res.surveyNumber} · ${res.propertyId}", style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily), fontWeight = FontWeight.Bold)
                        }
                        VerificationBadge(res.status)
                    }
                    Text(res.message, style = MaterialTheme.typography.bodyMedium)
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text("Source Authority", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(res.sourceAuthority, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("Checked At", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(res.checkedAt.take(19).replace('T', ' '), style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily))
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text("Record Last Updated", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(res.lastUpdatedAt?.take(19)?.replace('T', ' ') ?: "N/A", style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily))
                        }
                        Column(Modifier.weight(1f)) {
                            Text("Ownership Disclosure", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = if (res.authorized) "${res.registeredOwners.size} holder(s) visible" else "Restricted (Official/Owner)",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    if (res.authorized && res.registeredOwners.isNotEmpty()) {
                        HorizontalDivider()
                        Text("Authorized Registered Owners", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        res.registeredOwners.forEach { owner ->
                            Text("• ${owner.ownerName} (${owner.sharePercentage}%) — Deed ${owner.deedReference}")
                        }
                    }

                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(10.dp)) {
                        Text(
                            text = res.legalDisclaimer,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DocumentVaultTab(
    viewModel: LandGovViewModel,
    parcels: List<LandRecord>,
    initialPropertyId: String? = null
) {
    val context = LocalContext.current
    val documents by viewModel.documents.collectAsStateWithLifecycle()
    val previewState by viewModel.documentPreview.collectAsStateWithLifecycle()

    var propertyId by remember(initialPropertyId) {
        mutableStateOf(initialPropertyId?.takeIf { it.isNotBlank() } ?: parcels.firstOrNull()?.propertyId ?: "LG-KA-BLR-1001")
    }
    var docTitle by remember { mutableStateOf("") }
    var docType by remember { mutableStateOf(DocumentType.DEED) }
    var pickedFile by remember { mutableStateOf<PickedFileInfo?>(null) }
    var fileError by remember { mutableStateOf<String?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    val handlePickedUri: (Uri?) -> Unit = { uri ->
        if (uri != null) {
            val info = DeviceHelpers.readUriFileInfo(
                context = context,
                uri = uri,
                includeBase64 = false,
                includeBytes = true
            )
            if (info == null) {
                fileError = "Unable to inspect selected file."
            } else if (info.sizeBytes <= 0 || info.rawBytes == null || info.rawBytes.isEmpty()) {
                fileError = "Selected file is empty (0 bytes)."
            } else if (info.sizeBytes > 4 * 1024 * 1024) {
                fileError = "File exceeds 4 MB Firestore upload limit (${info.sizeBytes / 1024} KB)."
            } else {
                pickedFile = info
                fileError = null
                if (docTitle.isBlank()) {
                    docTitle = info.fileName.substringBeforeLast('.')
                }
            }
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = handlePickedUri
    )

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = handlePickedUri
    )

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        if (success) {
            handlePickedUri(pendingCameraUri)
        }
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val uri = DeviceHelpers.createCameraCaptureUri(context)
            pendingCameraUri = uri
            cameraLauncher.launch(uri)
        } else {
            fileError = "Camera permission is required to scan a physical document."
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Upload Land Document (Image / PDF)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    ParcelQuickPicker(parcels = parcels, selectedPropertyId = propertyId) {
                        propertyId = it.propertyId
                    }
                    OutlinedTextField(
                        value = propertyId,
                        onValueChange = { propertyId = it },
                        label = { Text("Property ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("doc_property_id_input")
                    )
                    OutlinedTextField(
                        value = docTitle,
                        onValueChange = { docTitle = it },
                        label = { Text("Document Title (min 3 chars)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("doc_title_input")
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(DocumentType.entries) { dt ->
                            FilterChip(
                                selected = docType == dt,
                                onClick = { docType = dt },
                                label = { Text(dt.displayName) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            )
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("doc_pick_image_button")
                        ) {
                            Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Gallery")
                        }
                        OutlinedButton(
                            onClick = {
                                docPicker.launch(arrayOf("application/pdf", "image/png", "image/jpeg", "image/webp"))
                            },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("doc_pick_pdf_button")
                        ) {
                            Icon(Icons.Filled.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("PDF/Doc")
                        }
                        OutlinedButton(
                            onClick = {
                                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                                    PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    val uri = DeviceHelpers.createCameraCaptureUri(context)
                                    pendingCameraUri = uri
                                    cameraLauncher.launch(uri)
                                } else {
                                    cameraPermLauncher.launch(Manifest.permission.CAMERA)
                                }
                            },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("doc_camera_button")
                        ) {
                            Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Camera")
                        }
                    }

                    pickedFile?.let { f ->
                        Surface(
                            color = EmeraldLight,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(10.dp)) {
                                Text("Attached: ${f.fileName}", fontWeight = FontWeight.Bold, color = EmeraldGov)
                                Text(
                                    "${f.mimeType} · ${(f.sizeBytes / 1024).coerceAtLeast(1)} KB · SHA-256 ${f.sha256Hex.take(16)}…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = EmeraldGov
                                )
                            }
                        }
                    }

                    fileError?.let {
                        Text(it, color = AlertRed, style = MaterialTheme.typography.bodySmall)
                    }

                    val docReady = docTitle.trim().length >= 3 && propertyId.isNotBlank() && pickedFile != null
                    if (!docReady) {
                        val missing = buildList {
                            if (propertyId.isBlank()) add("Property ID")
                            if (docTitle.trim().length < 3) add("title (min 3 chars)")
                            if (pickedFile == null) add("file attachment")
                        }.joinToString(", ")
                        Text(
                            text = "Required before submitting: $missing",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Button(
                        onClick = {
                            val file = pickedFile
                            if (file == null) {
                                fileError = "Attach an image, PDF, or camera scan first."
                            } else {
                                viewModel.submitDocumentMetadata(
                                    propertyId = propertyId,
                                    title = docTitle.trim(),
                                    documentType = docType,
                                    fileName = file.fileName,
                                    mimeType = file.mimeType,
                                    fileSizeBytes = file.sizeBytes,
                                    fileBytes = file.rawBytes
                                ) {
                                    docTitle = ""
                                    pickedFile = null
                                }
                            }
                        },
                        enabled = docReady,
                        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("doc_submit_button")
                    ) {
                        Icon(Icons.Filled.CloudUpload, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Submit Document for Official Review")
                    }
                }
            }
        }

        item {
            Text(
                text = "Your Document Submissions (${documents.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (documents.isEmpty()) {
            item {
                Text(
                    "No document submissions yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(documents, key = { it.id }) { d ->
                ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(d.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            VerificationBadge(d.verificationStatus)
                        }
                        Text("${d.propertyId} · ${d.documentType.displayName} · ${d.originalFileName}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (!d.reviewNotes.isNullOrBlank()) {
                            Text("Official Note: ${d.reviewNotes}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                        if (d.hasFileContent) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                OutlinedButton(
                                    onClick = { viewModel.openDocumentPreview(d) },
                                    modifier = Modifier.height(48.dp).testTag("citizen_doc_view_${d.id}")
                                ) {
                                    Icon(
                                        imageVector = if (d.mimeType == "application/pdf") Icons.Filled.PictureAsPdf else Icons.Filled.Image,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (d.mimeType == "application/pdf") "View PDF" else "View Image")
                                }
                            }
                        }
                        if (d.history.isNotEmpty()) {
                            HorizontalDivider()
                            d.history.forEach { h ->
                                Text(
                                    text = "• ${h.action} by ${h.actor} (${h.timestamp.take(19).replace('T', ' ')})${if (!h.note.isNullOrBlank()) " — ${h.note}" else ""}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    DocumentPreviewDialog(
        state = previewState,
        onDismiss = { viewModel.closeDocumentPreview() }
    )
}

@Composable
private fun PropertyTaxTab(
    viewModel: LandGovViewModel,
    parcels: List<LandRecord>,
    initialPropertyId: String? = null
) {
    var propertyId by remember(initialPropertyId) {
        mutableStateOf(initialPropertyId?.takeIf { it.isNotBlank() } ?: parcels.firstOrNull()?.propertyId ?: "LG-KA-BLR-1001")
    }
    var taxRecord by remember { mutableStateOf<PropertyTaxRecord?>(null) }

    LaunchedEffect(initialPropertyId) {
        if (!initialPropertyId.isNullOrBlank()) {
            viewModel.lookupTax(initialPropertyId) { taxRecord = it }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Property Tax & Assessment Lookup", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        ParcelQuickPicker(parcels = parcels, selectedPropertyId = propertyId) {
            propertyId = it.propertyId
        }
        OutlinedTextField(
            value = propertyId,
            onValueChange = { propertyId = it },
            label = { Text("Property ID") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("tax_property_id_input")
        )
        Button(
            onClick = { viewModel.lookupTax(propertyId) { taxRecord = it } },
            enabled = propertyId.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("tax_lookup_button")
        ) {
            Icon(Icons.Filled.ReceiptLong, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Fetch Tax Ledger")
        }

        taxRecord?.let { tax ->
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text(tax.propertyId, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("Survey ${tax.surveyNumber} · FY ${tax.assessmentYear}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StatusPill(
                            text = tax.paymentStatus.displayName,
                            containerColor = if (tax.paymentStatus == PaymentStatus.PAID) EmeraldLight else AmberLight,
                            contentColor = if (tax.paymentStatus == PaymentStatus.PAID) EmeraldGov else AmberGov
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("Annual Tax", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("₹${tax.annualTaxAmount.toInt()}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Outstanding Due", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("₹${tax.outstandingAmount.toInt()}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = if (tax.outstandingAmount > 0) AlertRed else EmeraldGov)
                        }
                    }
                    Text("Due Date: ${tax.dueDate}", style = MaterialTheme.typography.bodySmall)
                    if (tax.gatewayNotice.isNotBlank()) {
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(10.dp)) {
                            Text(tax.gatewayNotice, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                        }
                    }
                    if (tax.history.isNotEmpty()) {
                        HorizontalDivider()
                        Text("Receipt History", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        tax.history.forEach { entry ->
                            Text("• ${entry.fiscalYear} | ${entry.receiptNumber} | ₹${entry.amountPaid.toInt()} | ${entry.status}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ApplicationsAndComplaintsTab(
    viewModel: LandGovViewModel,
    parcels: List<LandRecord>,
    initialPropertyId: String? = null
) {
    val applications by viewModel.applications.collectAsStateWithLifecycle()
    val complaints by viewModel.complaints.collectAsStateWithLifecycle()

    var subMode by remember { mutableIntStateOf(0) } // 0 = Applications, 1 = Complaints
    var propertyId by remember(initialPropertyId) {
        mutableStateOf(initialPropertyId?.takeIf { it.isNotBlank() } ?: parcels.firstOrNull()?.propertyId ?: "LG-KA-BLR-1001")
    }
    var appType by remember { mutableStateOf(ApplicationType.RECORD_CORRECTION) }
    var appDesc by remember { mutableStateOf("") }

    var cmpCategory by remember { mutableStateOf(ComplaintCategory.BOUNDARY_DISPUTE) }
    var cmpSubject by remember { mutableStateOf("") }
    var cmpDesc by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = subMode == 0,
                    onClick = { subMode = 0 },
                    label = { Text("Service Applications (${applications.size})") },
                    modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("submode_apps")
                )
                FilterChip(
                    selected = subMode == 1,
                    onClick = { subMode = 1 },
                    label = { Text("Grievances & Fraud (${complaints.size})") },
                    modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("submode_complaints")
                )
            }
        }

        if (subMode == 0) {
            item {
                ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Submit Land Governance Application", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        ParcelQuickPicker(parcels = parcels, selectedPropertyId = propertyId) { propertyId = it.propertyId }
                        OutlinedTextField(
                            value = propertyId,
                            onValueChange = { propertyId = it },
                            label = { Text("Property ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(ApplicationType.entries) { t ->
                                FilterChip(
                                    selected = appType == t,
                                    onClick = { appType = t },
                                    label = { Text(t.displayName) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                )
                            }
                        }
                        OutlinedTextField(
                            value = appDesc,
                            onValueChange = { appDesc = it },
                            label = { Text("Details & Justification (min 10 chars)") },
                            supportingText = {
                                if (appDesc.trim().length < 10) {
                                    Text("${appDesc.trim().length}/10 characters minimum")
                                }
                            },
                            minLines = 3,
                            modifier = Modifier.fillMaxWidth().testTag("app_desc_input")
                        )
                        Button(
                            onClick = {
                                viewModel.submitApplication(propertyId, appType, appDesc) {
                                    appDesc = ""
                                }
                            },
                            enabled = propertyId.isNotBlank() && appDesc.trim().length >= 10,
                            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("app_submit_button")
                        ) {
                            Text("Submit Application")
                        }
                    }
                }
            }
            items(applications, key = { it.id }) { app ->
                ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(app.applicationType.displayName, fontWeight = FontWeight.Bold)
                            WorkflowBadge(app.status)
                        }
                        Text("${app.id} · ${app.propertyId}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(app.description, style = MaterialTheme.typography.bodySmall)
                        if (!app.officialRemarks.isNullOrBlank()) {
                            Text("Official Remarks: ${app.officialRemarks}", style = MaterialTheme.typography.bodySmall, color = EmeraldGov)
                        }
                        if (app.timeline.isNotEmpty()) {
                            HorizontalDivider()
                            app.timeline.forEach { entry ->
                                Text(
                                    text = "• ${entry.status.displayName} · ${entry.note} (${entry.timestamp.take(19).replace('T', ' ')})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        } else {
            item {
                ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("File Grievance / Fraud Report", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        ParcelQuickPicker(parcels = parcels, selectedPropertyId = propertyId) { propertyId = it.propertyId }
                        OutlinedTextField(
                            value = propertyId,
                            onValueChange = { propertyId = it },
                            label = { Text("Property ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(ComplaintCategory.entries) { c ->
                                FilterChip(
                                    selected = cmpCategory == c,
                                    onClick = { cmpCategory = c },
                                    label = { Text(c.displayName) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                )
                            }
                        }
                        OutlinedTextField(
                            value = cmpSubject,
                            onValueChange = { cmpSubject = it },
                            label = { Text("Subject (min 4 chars)") },
                            supportingText = {
                                if (cmpSubject.trim().length < 4) {
                                    Text("${cmpSubject.trim().length}/4 characters minimum")
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("cmp_subject_input")
                        )
                        OutlinedTextField(
                            value = cmpDesc,
                            onValueChange = { cmpDesc = it },
                            label = { Text("Incident Description (min 10 chars)") },
                            supportingText = {
                                if (cmpDesc.trim().length < 10) {
                                    Text("${cmpDesc.trim().length}/10 characters minimum")
                                }
                            },
                            minLines = 3,
                            modifier = Modifier.fillMaxWidth().testTag("cmp_desc_input")
                        )
                        Button(
                            onClick = {
                                viewModel.submitComplaint(propertyId, cmpCategory, cmpSubject, cmpDesc) {
                                    cmpSubject = ""
                                    cmpDesc = ""
                                }
                            },
                            enabled = propertyId.isNotBlank() && cmpSubject.trim().length >= 4 && cmpDesc.trim().length >= 10,
                            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("cmp_submit_button")
                        ) {
                            Text("Submit Grievance")
                        }
                    }
                }
            }
            items(complaints, key = { it.id }) { cmp ->
                ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(cmp.subject, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            WorkflowBadge(cmp.status)
                        }
                        Text("${cmp.id} · ${cmp.category.displayName} · ${cmp.propertyId}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(cmp.description, style = MaterialTheme.typography.bodySmall)
                        if (!cmp.resolutionNotes.isNullOrBlank()) {
                            Text("Resolution: ${cmp.resolutionNotes}", style = MaterialTheme.typography.bodySmall, color = EmeraldGov)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    viewModel: LandGovViewModel,
    isDarkMode: Boolean,
    onToggleTheme: () -> Unit,
    onOpenSearch: () -> Unit = {},
    onOpenServicesTab: (Int) -> Unit = {},
    onOpenOfficialPortal: () -> Unit = {},
    onOpenOnboarding: () -> Unit = {},
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }
    val profileState by viewModel.userProfile.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    var showEditName by remember { mutableStateOf(false) }
    var draftName by remember { mutableStateOf("") }
    var showEditContact by remember { mutableStateOf(false) }
    var draftPhone by remember { mutableStateOf("") }
    var draftQuestion by remember { mutableStateOf("") }
    var draftAnswer by remember { mutableStateOf("") }
    var questionDropdownExpanded by remember { mutableStateOf(false) }

    val profileQuestions = remember {
        listOf(
            "",
            "What was the name of your first school?",
            "In which city were you born?",
            "What is the name of your favorite book?",
            "What was your childhood nickname?"
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("profile_back_button")) {
                Icon(Icons.Filled.ArrowBackIosNew, contentDescription = "Back")
            }
            Text("Account & Governance Profile", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }

        if (isBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        when (val st = profileState) {
            is UiState.Loading -> CircularProgressIndicator()
            is UiState.Error -> {
                ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Unable to sync Firestore profile", fontWeight = FontWeight.Bold, color = AlertRed)
                        Text(st.message, style = MaterialTheme.typography.bodySmall, color = AlertRed)
                        Button(
                            onClick = { viewModel.syncSignedInProfile() },
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("profile_retry_sync_button")
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Retry Firestore Sync")
                        }
                    }
                }
            }
            is UiState.Success -> {
                val user = st.data
                ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .background(CivicNavy),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = user.fullName.firstOrNull()?.uppercase() ?: "U",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(user.fullName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(user.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    StatusPill(
                                        text = if (user.role == UserRole.OFFICIAL) "OFFICIAL ADMIN" else "CITIZEN",
                                        containerColor = if (user.role == UserRole.OFFICIAL) EmeraldLight else Color(0xFFE0F2FE),
                                        contentColor = if (user.role == UserRole.OFFICIAL) EmeraldGov else SkyInfo
                                    )
                                    if (user.emailVerified) {
                                        StatusPill("Verified Email", EmeraldLight, EmeraldGov)
                                    }
                                }
                            }
                            IconButton(onClick = {
                                draftName = user.fullName
                                showEditName = true
                            }) {
                                Icon(Icons.Filled.Edit, contentDescription = "Edit display name")
                            }
                        }

                        HorizontalDivider()

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Mobile Number", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = user.phone.ifBlank { "Not provided" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Security Question", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = if (user.securityQuestion.isNotBlank() && user.hasSecurityAnswer) "Configured (SHA-256)" else "Not set",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = if (user.securityQuestion.isNotBlank() && user.hasSecurityAnswer) EmeraldGov else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (user.securityQuestion.isNotBlank()) {
                            Text(
                                text = "Recovery Prompt: ${user.securityQuestion}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Account Since: ${user.createdAt.take(10).ifBlank { "Active" }}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(
                                onClick = {
                                    draftPhone = user.phone
                                    draftQuestion = user.securityQuestion
                                    draftAnswer = ""
                                    showEditContact = true
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("profile_edit_contact_button")
                            ) {
                                Text("Edit Contact & Security")
                            }
                        }

                    }
                }

                if (user.role == UserRole.OFFICIAL) {
                    ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Illustrative Land Records Dataset", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "Sync all 45 non-official Karnataka sample parcels, ownership deeds, and property tax records to Firestore.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = { viewModel.seedSampleRegistry() },
                                enabled = !isBusy,
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("profile_sync_dataset_button")
                            ) {
                                Icon(Icons.Filled.CloudSync, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Load / Sync Dataset (45)")
                            }
                        }
                    }
                }

                ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onToggleTheme)
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(if (isDarkMode) Icons.Filled.DarkMode else Icons.Filled.LightMode, contentDescription = null)
                                Column {
                                    Text("Dark Theme", fontWeight = FontWeight.SemiBold)
                                    Text("High-contrast night palette for field survey", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Switch(checked = isDarkMode, onCheckedChange = { onToggleTheme() })
                        }
                    }
                }

                OutlinedButton(
                    onClick = { CredentialAuthHelper.signOut(credentialManager, scope) },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AlertRed),
                    modifier = Modifier.fillMaxWidth().height(50.dp).testTag("sign_out_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.sign_out))
                }
            }
        }
    }

    if (showEditName) {
        AlertDialog(
            onDismissRequest = { showEditName = false },
            title = { Text("Update Display Name") },
            text = {
                OutlinedTextField(
                    value = draftName,
                    onValueChange = { draftName = it },
                    label = { Text("Full Name") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.updateDisplayName(draftName)
                    showEditName = false
                }) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditName = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showEditContact) {
        AlertDialog(
            onDismissRequest = { showEditContact = false },
            title = { Text("Update Contact & Security") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = draftPhone,
                        onValueChange = { draftPhone = it },
                        label = { Text("Mobile Number (optional)") },
                        placeholder = { Text("+91 98765 43210") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    ExposedDropdownMenuBox(
                        expanded = questionDropdownExpanded,
                        onExpandedChange = { questionDropdownExpanded = it }
                    ) {
                        OutlinedTextField(
                            value = draftQuestion.ifBlank { "None (skip security question)" },
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Security Question") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = questionDropdownExpanded) },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = questionDropdownExpanded,
                            onDismissRequest = { questionDropdownExpanded = false }
                        ) {
                            profileQuestions.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(if (option.isBlank()) "None (skip)" else option) },
                                    onClick = {
                                        draftQuestion = option
                                        if (option.isBlank()) draftAnswer = ""
                                        questionDropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }
                    if (draftQuestion.isNotBlank()) {
                        OutlinedTextField(
                            value = draftAnswer,
                            onValueChange = { draftAnswer = it },
                            label = { Text("Security Answer") },
                            placeholder = { Text("Enter new answer (min 2 chars)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.updateContactAndSecurity(
                        phone = draftPhone,
                        securityQuestion = draftQuestion.ifBlank { null },
                        securityAnswer = draftAnswer.ifBlank { null }
                    )
                    showEditContact = false
                }) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditContact = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
