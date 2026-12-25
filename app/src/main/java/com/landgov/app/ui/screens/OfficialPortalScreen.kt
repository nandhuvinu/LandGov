package com.landgov.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.landgov.app.data.model.*
import com.landgov.app.ui.components.*
import com.landgov.app.ui.theme.*
import com.landgov.app.ui.viewmodel.LandGovViewModel
import com.landgov.app.ui.viewmodel.UiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfficialPortalScreen(
    viewModel: LandGovViewModel
) {
    val profileState by viewModel.userProfile.collectAsStateWithLifecycle()
    val dashboardState by viewModel.officialDashboard.collectAsStateWithLifecycle()
    val liveDocuments by viewModel.documents.collectAsStateWithLifecycle()
    val liveApplications by viewModel.applications.collectAsStateWithLifecycle()
    val liveComplaints by viewModel.complaints.collectAsStateWithLifecycle()
    val previewState by viewModel.documentPreview.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    val profile = (profileState as? UiState.Success)?.data
    if (profile != null && profile.role != UserRole.OFFICIAL) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            ElevatedCard(shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.GppMaybe, contentDescription = null, tint = AmberGov, modifier = Modifier.size(44.dp))
                    Text("Government Official Access Required", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Your account is currently a Citizen profile. Request Official accreditation from Profile to unlock administrative approvals and parcel seeding.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        return
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    val pendingDocsCount = liveDocuments.count { it.verificationStatus == VerificationStatus.PENDING }
    val tabs = listOf(
        "Overview",
        "Parcels",
        if (pendingDocsCount > 0) "Documents ($pendingDocsCount)" else "Documents",
        "Applications",
        "Complaints",
        "Roles & Audit"
    )

    // Modal editors
    var editingParcel by remember { mutableStateOf<LandRecord?>(null) }
    var reviewingDoc by remember { mutableStateOf<LandDocument?>(null) }
    var updatingApp by remember { mutableStateOf<LandApplication?>(null) }
    var updatingComplaint by remember { mutableStateOf<LandComplaint?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Official Governance Portal", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Zero-Trust Firestore Admin Controls", style = MaterialTheme.typography.labelSmall, color = EmeraldGov)
                }
                IconButton(
                    onClick = { viewModel.refreshOfficialDashboard() },
                    modifier = Modifier.testTag("official_refresh_button")
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh dashboard")
                }
            }
        }

        PrimaryScrollableTabRow(selectedTabIndex = selectedTab, edgePadding = 12.dp) {
            tabs.forEachIndexed { idx, label ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = { Text(label) },
                    modifier = Modifier.testTag("official_tab_$idx")
                )
            }
        }

        if (isBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        when {
            selectedTab == 2 -> {
                OfficialDocumentsTab(
                    documents = liveDocuments,
                    onViewFile = { viewModel.openDocumentPreview(it) },
                    onReview = { reviewingDoc = it }
                )
            }
            selectedTab == 3 -> {
                OfficialApplicationsTab(apps = liveApplications, onUpdate = { updatingApp = it })
            }
            selectedTab == 4 -> {
                OfficialComplaintsTab(complaints = liveComplaints, onUpdate = { updatingComplaint = it })
            }
            dashboardState is UiState.Loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            dashboardState is UiState.Error -> {
                val err = (dashboardState as UiState.Error).message
                Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(err, color = AlertRed)
                        Button(onClick = { viewModel.refreshOfficialDashboard() }) { Text("Retry") }
                    }
                }
            }
            dashboardState is UiState.Success -> {
                val data = (dashboardState as UiState.Success).data.copy(
                    documents = liveDocuments,
                    applications = liveApplications,
                    complaints = liveComplaints
                )
                when (selectedTab) {
                    0 -> OfficialOverviewTab(data = data, onSeed = { viewModel.seedSampleRegistry() })
                    1 -> OfficialParcelsTab(parcels = data.landRecords, onEdit = { editingParcel = it })
                    5 -> OfficialRolesAndAuditTab(
                        pendingRoles = data.pendingRoleRequests,
                        auditLogs = data.auditLogs,
                        onApproveRole = { viewModel.approveOfficialRequest(it) }
                    )
                }
            }
        }
    }

    editingParcel?.let { parcel ->
        var vStatus by remember(parcel) { mutableStateOf(parcel.verificationStatus) }
        var dStatus by remember(parcel) { mutableStateOf(parcel.disputeStatus) }
        var note by remember(parcel) { mutableStateOf(parcel.restrictionNote.orEmpty()) }
        AlertDialog(
            onDismissRequest = { editingParcel = null },
            title = { Text("Update ${parcel.surveyNumber}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Verification Status", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(VerificationStatus.entries) { st ->
                            FilterChip(selected = vStatus == st, onClick = { vStatus = st }, label = { Text(st.displayName) })
                        }
                    }
                    Text("Dispute Status", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(DisputeStatus.entries) { st ->
                            FilterChip(selected = dStatus == st, onClick = { dStatus = st }, label = { Text(st.displayName) })
                        }
                    }
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Restriction / Official Note") },
                        minLines = 2
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.updateRecordStatus(parcel.id, vStatus, dStatus, note)
                    editingParcel = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingParcel = null }) { Text("Cancel") } }
        )
    }

    reviewingDoc?.let { doc ->
        var status by remember(doc) { mutableStateOf(VerificationStatus.VERIFIED) }
        var notes by remember(doc) { mutableStateOf(doc.reviewNotes.orEmpty()) }
        AlertDialog(
            onDismissRequest = { reviewingDoc = null },
            title = { Text("Review ${doc.title}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (doc.hasFileContent) {
                        OutlinedButton(
                            onClick = { viewModel.openDocumentPreview(doc) },
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Icon(
                                imageVector = if (doc.mimeType == "application/pdf") Icons.Filled.PictureAsPdf else Icons.Filled.Image,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(if (doc.mimeType == "application/pdf") "Preview Uploaded PDF" else "Preview Uploaded Image")
                        }
                    } else {
                        Text(
                            "No file attachment stored for this earlier metadata-only submission.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = status == VerificationStatus.VERIFIED,
                            onClick = { status = VerificationStatus.VERIFIED },
                            label = { Text("Approve / Verify") }
                        )
                        FilterChip(
                            selected = status == VerificationStatus.REJECTED,
                            onClick = { status = VerificationStatus.REJECTED },
                            label = { Text("Reject") }
                        )
                    }
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Review Notes") },
                        minLines = 2
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.reviewDocument(doc, status, notes)
                    reviewingDoc = null
                }) { Text("Confirm") }
            },
            dismissButton = { TextButton(onClick = { reviewingDoc = null }) { Text("Cancel") } }
        )
    }

    updatingApp?.let { app ->
        var status by remember(app) { mutableStateOf(app.status) }
        var remarks by remember(app) { mutableStateOf(app.officialRemarks.orEmpty()) }
        AlertDialog(
            onDismissRequest = { updatingApp = null },
            title = { Text("Update ${app.id}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(WorkflowStatus.entries) { ws ->
                            FilterChip(selected = status == ws, onClick = { status = ws }, label = { Text(ws.displayName) })
                        }
                    }
                    OutlinedTextField(
                        value = remarks,
                        onValueChange = { remarks = it },
                        label = { Text("Official Remarks") },
                        minLines = 2
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.updateApplicationStatus(app, status, remarks)
                    updatingApp = null
                }) { Text("Update") }
            },
            dismissButton = { TextButton(onClick = { updatingApp = null }) { Text("Cancel") } }
        )
    }

    updatingComplaint?.let { cmp ->
        var status by remember(cmp) { mutableStateOf(cmp.status) }
        var notes by remember(cmp) { mutableStateOf(cmp.resolutionNotes.orEmpty()) }
        AlertDialog(
            onDismissRequest = { updatingComplaint = null },
            title = { Text("Resolve ${cmp.id}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(WorkflowStatus.entries) { ws ->
                            FilterChip(selected = status == ws, onClick = { status = ws }, label = { Text(ws.displayName) })
                        }
                    }
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Resolution Notes") },
                        minLines = 2
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.updateComplaintStatus(cmp.id, status, notes)
                    updatingComplaint = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { updatingComplaint = null }) { Text("Cancel") } }
        )
    }

    DocumentPreviewDialog(
        state = previewState,
        onDismiss = { viewModel.closeDocumentPreview() }
    )
}

@Composable
private fun OfficialOverviewTab(
    data: OfficialDashboardData,
    onSeed: () -> Unit
) {
    val pendingDocs = data.documents.count { it.verificationStatus == VerificationStatus.PENDING }
    val openApps = data.applications.count { it.status == WorkflowStatus.SUBMITTED || it.status == WorkflowStatus.UNDER_REVIEW }
    val openComplaints = data.complaints.count { it.status == WorkflowStatus.SUBMITTED || it.status == WorkflowStatus.UNDER_REVIEW }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricStatCard("Parcels", "${data.landRecords.size}", CivicNavy, Icons.Filled.Layers, Modifier.weight(1f))
                MetricStatCard("Pending Docs", "$pendingDocs", AmberGov, Icons.Filled.Description, Modifier.weight(1f))
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricStatCard("Open Apps", "$openApps", SkyInfo, Icons.Filled.Assignment, Modifier.weight(1f))
                MetricStatCard("Complaints", "$openComplaints", AlertRed, Icons.Filled.ReportProblem, Modifier.weight(1f))
            }
        }
        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Karnataka Illustrative GIS Dataset Seeder", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Idempotently sync all 45 illustrative Karnataka survey parcels and 30 linked property tax records into Cloud Firestore without overwriting existing administrative edits.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onSeed,
                        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("seed_karnataka_button")
                    ) {
                        Icon(Icons.Filled.CloudSync, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Sync 45 Karnataka Sample Parcels")
                    }
                }
            }
        }
    }
}

@Composable
private fun OfficialParcelsTab(parcels: List<LandRecord>, onEdit: (LandRecord) -> Unit) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(parcels, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) parcels else parcels.filter {
            it.surveyNumber.lowercase().contains(q) || it.propertyId.lowercase().contains(q) || it.district.lowercase().contains(q)
        }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Filter parcels") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        items(filtered, key = { it.id }) { p ->
            ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${p.surveyNumber} (${p.propertyId})", fontWeight = FontWeight.Bold)
                            Text("${p.village}, ${p.district}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        VerificationBadge(p.verificationStatus)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        DisputeBadge(p.disputeStatus)
                        FilledTonalButton(
                            onClick = { onEdit(p) },
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("Update Status")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OfficialDocumentsTab(
    documents: List<LandDocument>,
    onViewFile: (LandDocument) -> Unit,
    onReview: (LandDocument) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                text = "Citizen Document Queue (${documents.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }
        if (documents.isEmpty()) {
            item { Text("No citizen documents queued.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            items(documents, key = { it.id }) { d ->
                val sizeKb = (d.fileSizeBytes / 1024L).coerceAtLeast(1L)
                val isPdf = d.mimeType == "application/pdf"
                ElevatedCard(
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("official_doc_card_${d.id}")
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(d.title, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            VerificationBadge(d.verificationStatus)
                        }
                        Text(
                            "${d.documentType.displayName} · Survey ${d.surveyNumber.ifBlank { "-" }} (${d.propertyId})",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (isPdf) Icons.Filled.PictureAsPdf else Icons.Filled.Image,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                "${d.originalFileName} (${sizeKb} KB) · by ${d.uploadedByName.ifBlank { "Citizen" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (d.uploadedAt.isNotBlank()) {
                            Text(
                                "Uploaded: ${d.uploadedAt.take(19).replace('T', ' ')} · ${d.id}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!d.hasFileContent) {
                            Text(
                                "Metadata only (no file attached)",
                                style = MaterialTheme.typography.labelSmall,
                                color = AmberGov
                            )
                        }
                        if (!d.reviewNotes.isNullOrBlank()) {
                            Text(
                                "Official Note: ${d.reviewNotes}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (d.hasFileContent) {
                                OutlinedButton(
                                    onClick = { onViewFile(d) },
                                    modifier = Modifier.height(48.dp).testTag("official_doc_view_${d.id}")
                                ) {
                                    Icon(
                                        imageVector = if (isPdf) Icons.Filled.PictureAsPdf else Icons.Filled.Image,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (isPdf) "View PDF" else "View Image")
                                }
                            }
                            FilledTonalButton(
                                onClick = { onReview(d) },
                                modifier = Modifier.height(48.dp).testTag("official_doc_review_${d.id}")
                            ) {
                                Text("Review")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OfficialApplicationsTab(apps: List<LandApplication>, onUpdate: (LandApplication) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (apps.isEmpty()) {
            item { Text("No applications queued.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            items(apps, key = { it.id }) { a ->
                ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(a.applicationType.displayName, fontWeight = FontWeight.Bold)
                            WorkflowBadge(a.status)
                        }
                        Text("${a.id} · ${a.propertyId} · ${a.applicantName}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(a.description, style = MaterialTheme.typography.bodySmall)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            FilledTonalButton(onClick = { onUpdate(a) }, modifier = Modifier.height(48.dp)) {
                                Text("Update Workflow")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OfficialComplaintsTab(complaints: List<LandComplaint>, onUpdate: (LandComplaint) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (complaints.isEmpty()) {
            item { Text("No complaints queued.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            items(complaints, key = { it.id }) { c ->
                ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(c.subject, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            WorkflowBadge(c.status)
                        }
                        Text("${c.id} · ${c.category.displayName} · ${c.complainantName}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(c.description, style = MaterialTheme.typography.bodySmall)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            FilledTonalButton(onClick = { onUpdate(c) }, modifier = Modifier.height(48.dp)) {
                                Text("Resolve")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OfficialRolesAndAuditTab(
    pendingRoles: List<UserProfile>,
    auditLogs: List<AuditLogEntry>,
    onApproveRole: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Pending Official Role Requests (${pendingRoles.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        if (pendingRoles.isEmpty()) {
            item { Text("No pending Official role requests.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            items(pendingRoles, key = { it.id }) { u ->
                ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(14.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(u.fullName, fontWeight = FontWeight.Bold)
                            Text(u.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Button(onClick = { onApproveRole(u.id) }, modifier = Modifier.height(48.dp)) {
                            Text("Approve")
                        }
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(6.dp))
            Text("Immutable Governance Audit Log (${auditLogs.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        items(auditLogs, key = { it.id }) { log ->
            ElevatedCard(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(log.action, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text(log.entityId, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(log.summary, style = MaterialTheme.typography.bodySmall)
                    Text("${log.actorName} (${log.actorRole.name}) · ${log.timestamp}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
