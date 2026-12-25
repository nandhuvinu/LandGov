package com.landgov.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.landgov.app.data.device.DeviceHelpers
import com.landgov.app.data.model.*
import com.landgov.app.ui.components.MetricStatCard
import com.landgov.app.ui.components.StatusPill
import com.landgov.app.ui.theme.*
import com.landgov.app.ui.viewmodel.BlockchainViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlockchainRegistryScreen(
    viewModel: BlockchainViewModel
) {
    val activeUser by viewModel.activeUser.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val properties by viewModel.properties.collectAsStateWithLifecycle()
    val transactions by viewModel.transactions.collectAsStateWithLifecycle()
    val requests by viewModel.requests.collectAsStateWithLifecycle()
    val auditLogs by viewModel.auditLogs.collectAsStateWithLifecycle()
    val hashHistory by viewModel.hashHistory.collectAsStateWithLifecycle()
    val selectedHistory by viewModel.selectedHistory.collectAsStateWithLifecycle()
    val hashVerifyResult by viewModel.hashVerifyResult.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val noticeMessage by viewModel.noticeMessage.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Ledger", "Register & Transfer", "Integrity & Security", "Official Review")

    var historyPropertyId by remember { mutableStateOf<String?>(null) }
    val isOfficial = activeUser?.role == UserRole.OFFICIAL

    Column(modifier = Modifier.fillMaxSize()) {
        // Header & Chain Integrity Strip
        Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("LandGov Firestore Ledger", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            text = "${status?.channel ?: "firestore-landgov-ledger"} · ${status?.chaincode ?: "SHA-256 Hash Chain"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { viewModel.refreshAll() }, modifier = Modifier.testTag("blockchain_refresh_button")) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh Firestore Ledger")
                    }
                }

                status?.let { st ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        StatusPill(
                            text = if (st.chainIntegrity.valid) "Chain Valid (${st.chainIntegrity.checkedBlocks} blocks)" else "Integrity Alert",
                            containerColor = if (st.chainIntegrity.valid) EmeraldLight else AlertRedLight,
                            contentColor = if (st.chainIntegrity.valid) EmeraldGov else AlertRed
                        )
                        if (isOfficial) {
                            StatusPill(
                                text = "Official Access",
                                containerColor = Color(0xFFE0F2FE),
                                contentColor = SkyInfo
                            )
                        }
                    }
                }
            }
        }

        if (isLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        errorMessage?.let { err ->
            Surface(color = AlertRedLight, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(err, color = AlertRed, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { viewModel.clearNotices() }) { Text("Dismiss") }
                }
            }
        }

        noticeMessage?.let { msg ->
            Surface(color = EmeraldLight, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(msg, color = EmeraldGov, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { viewModel.clearNotices() }) { Text("OK") }
                }
            }
        }

        PrimaryScrollableTabRow(selectedTabIndex = selectedTab, edgePadding = 12.dp) {
            tabs.forEachIndexed { idx, label ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = { Text(label) },
                    modifier = Modifier.testTag("blockchain_tab_$idx")
                )
            }
        }

        when (selectedTab) {
            0 -> LedgerExplorerTab(
                status = status,
                properties = properties,
                transactions = transactions,
                onRefresh = { q, st -> viewModel.refreshAll(q, st) },
                onViewHistory = { propId ->
                    historyPropertyId = propId
                    viewModel.loadHistory(propId)
                }
            )
            1 -> RegisterAndTransferTab(
                requests = requests,
                onRegister = { viewModel.registerProperty(it) },
                onInitiateTransfer = { viewModel.initiateTransfer(it) },
                onAcceptTransfer = { reqId, buyer -> viewModel.acceptTransfer(reqId, buyer) }
            )
            2 -> IntegrityAndSecurityTab(
                hashVerifyResult = hashVerifyResult,
                hashHistory = hashHistory,
                onVerifyHash = { exp, b64, txt, label -> viewModel.verifyDocumentHash(exp, b64, txt, label) },
                onTestDirectInvoke = { propId, actor -> viewModel.testDirectInvokeRejection(propId, actor) }
            )
            3 -> OfficerMspTab(
                activeUser = activeUser,
                requests = requests,
                auditLogs = auditLogs,
                onApproveReg = { id, rem -> viewModel.approveRegistration(id, rem) },
                onRejectReg = { id, rsn -> viewModel.rejectRegistration(id, rsn) },
                onApproveTransfer = { id, rem -> viewModel.approveTransfer(id, rem) },
                onRejectTransfer = { id, rsn -> viewModel.rejectTransfer(id, rsn) }
            )
        }
    }

    historyPropertyId?.let { propId ->
        AlertDialog(
            onDismissRequest = { historyPropertyId = null },
            title = { Text("Block History: $propId") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (selectedHistory.isEmpty()) {
                        Text("No confirmed chaincode transactions found.")
                    } else {
                        selectedHistory.forEach { tx ->
                            Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("#${tx.blockNumber} · ${tx.txType}", fontWeight = FontWeight.Bold)
                                    Text("TX: ${tx.txId}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily))
                                    Text("${tx.previousOwnerReference.ifBlank { "GENESIS" }} -> ${tx.newOwnerReference}", style = MaterialTheme.typography.bodySmall)
                                    Text("Hash: ${tx.blockHash.take(24)}…", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { historyPropertyId = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun LedgerExplorerTab(
    status: BlockchainStatusResponse?,
    properties: List<LedgerPropertyRecord>,
    transactions: List<LedgerTransaction>,
    onRefresh: (String, String) -> Unit,
    onViewHistory: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf("ALL") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        status?.stats?.let { s ->
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricStatCard("Ledger Props", "${s.totalProperties}", CivicNavy, Icons.Filled.AccountBalance, Modifier.weight(1f))
                    MetricStatCard("Active", "${s.activeProperties}", EmeraldGov, Icons.Filled.Verified, Modifier.weight(1f))
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search Property ID / Survey / Hash") },
                    trailingIcon = {
                        IconButton(onClick = { onRefresh(query, statusFilter) }) {
                            Icon(Icons.Filled.Search, contentDescription = "Search ledger")
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("ALL", "ACTIVE", "PENDING_VERIFICATION", "REJECTED")) { st ->
                        FilterChip(
                            selected = statusFilter == st,
                            onClick = {
                                statusFilter = st
                                onRefresh(query, st)
                            },
                            label = { Text(st) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        )
                    }
                }
            }
        }

        item {
            Text("Anchored Properties (${properties.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }

        if (properties.isEmpty()) {
            item {
                ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "No ledger properties stored in Firestore yet. Use the Register & Transfer tab to submit a property.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }

        items(properties, key = { it.propertyId }) { prop ->
            ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${prop.propertyId} · Sy ${prop.surveyNumber}", fontWeight = FontWeight.Bold)
                            Text("${prop.village}, ${prop.taluk}, ${prop.district} (${prop.area})", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StatusPill(
                            text = prop.registrationStatus,
                            containerColor = if (prop.registrationStatus == "ACTIVE") EmeraldLight else AmberLight,
                            contentColor = if (prop.registrationStatus == "ACTIVE") EmeraldGov else AmberGov
                        )
                    }
                    Text("Owner Ref: ${prop.currentOwnerReference} · Block: ${prop.blockReference.ifBlank { "Pending" }}", style = MaterialTheme.typography.bodySmall)
                    Text("Doc SHA-256: ${prop.documentHash.take(28)}…", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { onViewHistory(prop.propertyId) }, modifier = Modifier.minimumInteractiveComponentSize()) {
                            Text("Block History")
                        }
                    }
                }
            }
        }

        item {
            Text("Immutable Block Transactions (${transactions.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }

        if (transactions.isEmpty()) {
            item {
                ElevatedCard(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "No committed blocks yet. Blocks are appended when an Official approves a registration or transfer.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }

        items(transactions, key = { it.txId }) { tx ->
            ElevatedCard(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Block #${tx.blockNumber} · ${tx.txType}", fontWeight = FontWeight.Bold, color = PurpleGov)
                        Text(tx.propertyId, style = MaterialTheme.typography.labelMedium)
                    }
                    Text("TX: ${tx.txId}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily))
                    Text("Hash: ${tx.blockHash.take(26)}…", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily))
                    Text("Prev: ${tx.previousBlockHash.take(26)}…", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun RegisterAndTransferTab(
    requests: LedgerRequestsResponse?,
    onRegister: (BlockchainRegisterRequest) -> Unit,
    onInitiateTransfer: (BlockchainTransferRequest) -> Unit,
    onAcceptTransfer: (String, String) -> Unit
) {
    val context = LocalContext.current
    var propertyId by remember { mutableStateOf("") }
    var surveyNumber by remember { mutableStateOf("") }
    var subdivision by remember { mutableStateOf("1") }
    var district by remember { mutableStateOf("Bengaluru Urban") }
    var taluk by remember { mutableStateOf("Yelahanka") }
    var hobli by remember { mutableStateOf("Yelahanka") }
    var village by remember { mutableStateOf("Jakkur") }
    var area by remember { mutableStateOf("2400 sq.ft") }
    var ownerRef by remember { mutableStateOf("") }
    var docHash by remember { mutableStateOf("") }
    var fileBase64 by remember { mutableStateOf<String?>(null) }
    var fileName by remember { mutableStateOf<String?>(null) }

    var txPropId by remember { mutableStateOf("") }
    var sellerRef by remember { mutableStateOf("") }
    var buyerRef by remember { mutableStateOf("") }
    var txDocHash by remember { mutableStateOf("") }

    var buyerAcceptInput by remember { mutableStateOf("") }

    val regFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            DeviceHelpers.readUriFileInfo(context, uri, includeBase64 = true)?.let { info ->
                docHash = info.sha256Hex
                fileBase64 = info.base64Content
                fileName = info.fileName
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Register Land Parcel on Fabric", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    OutlinedTextField(value = propertyId, onValueChange = { propertyId = it }, label = { Text("Property ID (e.g. KA-BLR-2026-901)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = surveyNumber, onValueChange = { surveyNumber = it }, label = { Text("Survey No") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = subdivision, onValueChange = { subdivision = it }, label = { Text("Subdiv") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = district, onValueChange = { district = it }, label = { Text("District") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = taluk, onValueChange = { taluk = it }, label = { Text("Taluk") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = village, onValueChange = { village = it }, label = { Text("Village") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = area, onValueChange = { area = it }, label = { Text("Area") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = ownerRef, onValueChange = { ownerRef = it }, label = { Text("Owner Reference ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = docHash, onValueChange = { docHash = it }, label = { Text("Deed SHA-256 Hash (or pick file below)") }, singleLine = true, modifier = Modifier.fillMaxWidth())

                    OutlinedButton(
                        onClick = { regFilePicker.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.Filled.AttachFile, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(fileName?.let { "Hashed: $it" } ?: "Pick Deed File to Compute SHA-256")
                    }

                    Button(
                        onClick = {
                            onRegister(
                                BlockchainRegisterRequest(
                                    propertyId = propertyId.trim(),
                                    surveyNumber = surveyNumber.trim(),
                                    subdivisionNumber = subdivision.trim(),
                                    district = district.trim(),
                                    taluk = taluk.trim(),
                                    hobli = hobli.trim(),
                                    village = village.trim(),
                                    area = area.trim(),
                                    ownerReference = ownerRef.trim(),
                                    documentHash = docHash.trim(),
                                    fileBase64 = fileBase64,
                                    fileName = fileName
                                )
                            )
                        },
                        enabled = propertyId.isNotBlank() && surveyNumber.isNotBlank() && ownerRef.isNotBlank() && (docHash.length == 64 || fileBase64 != null),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Text("Submit Fabric Registration")
                    }
                }
            }
        }

        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Initiate Ownership Transfer", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    OutlinedTextField(value = txPropId, onValueChange = { txPropId = it }, label = { Text("Active Property ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = sellerRef, onValueChange = { sellerRef = it }, label = { Text("Seller Reference ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = buyerRef, onValueChange = { buyerRef = it }, label = { Text("Buyer Reference ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = txDocHash, onValueChange = { txDocHash = it }, label = { Text("Sale Deed SHA-256 (64 hex chars)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Button(
                        onClick = {
                            onInitiateTransfer(
                                BlockchainTransferRequest(
                                    propertyId = txPropId.trim(),
                                    sellerOwnerRef = sellerRef.trim(),
                                    buyerOwnerRef = buyerRef.trim(),
                                    documentHash = txDocHash.trim()
                                )
                            )
                        },
                        enabled = txPropId.isNotBlank() && sellerRef.isNotBlank() && buyerRef.isNotBlank() && txDocHash.trim().length == 64,
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Text("Initiate Transfer Request")
                    }
                }
            }
        }

        val transfers = requests?.transferRequests.orEmpty().filter { !it.buyerAccepted && it.status == "INITIATED" }
        if (transfers.isNotEmpty()) {
            item {
                Text("Awaiting Buyer Acceptance (${transfers.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = buyerAcceptInput,
                    onValueChange = { buyerAcceptInput = it },
                    label = { Text("Confirming Buyer Reference ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            items(transfers, key = { it.requestId }) { tr ->
                ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(14.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${tr.requestId} · ${tr.propertyId}", fontWeight = FontWeight.Bold)
                            Text("${tr.sellerOwnerRef} -> ${tr.buyerOwnerRef}", style = MaterialTheme.typography.bodySmall)
                        }
                        Button(
                            onClick = {
                                val ref = buyerAcceptInput.ifBlank { tr.buyerOwnerRef }
                                onAcceptTransfer(tr.requestId, ref)
                            },
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("Accept")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IntegrityAndSecurityTab(
    hashVerifyResult: HashVerifyResponse?,
    hashHistory: List<Pair<String, HashVerifyResponse>>,
    onVerifyHash: (String, String?, String?, String) -> Unit,
    onTestDirectInvoke: (String, String) -> Unit
) {
    val context = LocalContext.current
    var expectedHash by remember { mutableStateOf("") }
    var textPayload by remember { mutableStateOf("") }
    var fileBase64 by remember { mutableStateOf<String?>(null) }
    var fileName by remember { mutableStateOf<String?>(null) }

    var directPropId by remember { mutableStateOf("KA-BLR-2026-001") }
    var directOwner by remember { mutableStateOf("CITIZEN-UNAUTHORIZED") }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            DeviceHelpers.readUriFileInfo(context, uri, includeBase64 = true)?.let { info ->
                fileBase64 = info.base64Content
                fileName = info.fileName
                if (expectedHash.isBlank()) expectedHash = info.sha256Hex
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("SHA-256 Document Integrity Verifier", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = expectedHash,
                    onValueChange = { expectedHash = it },
                    label = { Text("Expected Ledger SHA-256 Hash") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = { filePicker.launch(arrayOf("*/*")) },
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Icon(Icons.Filled.UploadFile, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(fileName?.let { "Selected: $it" } ?: "Pick File from Device")
                }
                OutlinedTextField(
                    value = textPayload,
                    onValueChange = { textPayload = it },
                    label = { Text("Or Paste Deed Text Content") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        onVerifyHash(
                            expectedHash.trim(),
                            fileBase64,
                            textPayload.takeIf { it.isNotBlank() },
                            fileName ?: "pasted_deed_text"
                        )
                    },
                    enabled = expectedHash.trim().length == 64 && (fileBase64 != null || textPayload.isNotBlank()),
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    Text("Verify & Save to Firestore")
                }

                hashVerifyResult?.let { res ->
                    Surface(
                        color = if (res.integrityValid) EmeraldLight else AlertRedLight,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = if (res.integrityValid) "INTEGRITY VALID (MATCH)" else "TAMPER ALERT (${res.status})",
                                fontWeight = FontWeight.Bold,
                                color = if (res.integrityValid) EmeraldGov else AlertRed
                            )
                            Text("Computed: ${res.computedHash}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily))
                            if (res.disclaimer.isNotBlank()) {
                                Text(res.disclaimer, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        if (hashHistory.isNotEmpty()) {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Saved Verification Logs (${hashHistory.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    hashHistory.take(10).forEach { (label, entry) ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("$label · ${entry.status}", fontWeight = FontWeight.Bold, color = if (entry.integrityValid) EmeraldGov else AlertRed)
                                Text("Hash: ${entry.computedHash.take(28)}…", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily))
                            }
                        }
                    }
                }
            }
        }

        ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Firestore Security Rule Guard Test", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "Demonstrates that direct ledger mutation without Official privileges is rejected by firestore.rules.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(value = directPropId, onValueChange = { directPropId = it }, label = { Text("Property ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = directOwner, onValueChange = { directOwner = it }, label = { Text("Unauthorized Actor Ref") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedButton(
                    onClick = { onTestDirectInvoke(directPropId.trim(), directOwner.trim()) },
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text("Test Unauthorized Firestore Write")
                }
            }
        }
    }
}

@Composable
private fun OfficerMspTab(
    activeUser: UserProfile?,
    requests: LedgerRequestsResponse?,
    auditLogs: List<LedgerAuditEntry>,
    onApproveReg: (String, String) -> Unit,
    onRejectReg: (String, String) -> Unit,
    onApproveTransfer: (String, String) -> Unit,
    onRejectTransfer: (String, String) -> Unit
) {
    var decisionRemarks by remember { mutableStateOf("") }
    val isOfficial = activeUser?.role == UserRole.OFFICIAL

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Official Approval Authority", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (isOfficial) {
                        Text(
                            "Signed in as ${activeUser?.fullName?.ifBlank { activeUser.email } ?: "Official"} (Firestore OFFICIAL role).",
                            color = EmeraldGov,
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        Text(
                            "Signed in as ${activeUser?.fullName?.ifBlank { "Citizen" } ?: "Citizen"} (CITIZEN role). Only approved Government Officials can approve ledger registrations, commit transfers, or view audit logs.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        if (isOfficial) {
            item {
                OutlinedTextField(
                    value = decisionRemarks,
                    onValueChange = { decisionRemarks = it },
                    label = { Text("Optional Remarks / Rejection Reason") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            val pendingRegs = requests?.pendingRegistrations.orEmpty()
            item { Text("Pending Registrations (${pendingRegs.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
            items(pendingRegs, key = { it.propertyId }) { reg ->
                ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${reg.propertyId} · Sy ${reg.surveyNumber}", fontWeight = FontWeight.Bold)
                        Text("Owner: ${reg.currentOwnerReference} · ${reg.village}, ${reg.district}", style = MaterialTheme.typography.bodySmall)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { onApproveReg(reg.propertyId, decisionRemarks) }, modifier = Modifier.weight(1f).height(48.dp)) {
                                Text("Approve")
                            }
                            OutlinedButton(onClick = { onRejectReg(reg.propertyId, decisionRemarks.ifBlank { "Rejected by Official" }) }, modifier = Modifier.weight(1f).height(48.dp)) {
                                Text("Reject")
                            }
                        }
                    }
                }
            }

            val pendingTransfers = requests?.transferRequests.orEmpty().filter { it.status == "BUYER_ACCEPTED" || it.status == "INITIATED" }
            item { Text("Transfer Requests (${pendingTransfers.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
            items(pendingTransfers, key = { it.requestId }) { tr ->
                ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${tr.requestId} · ${tr.propertyId} (${tr.status})", fontWeight = FontWeight.Bold)
                        Text("${tr.sellerOwnerRef} -> ${tr.buyerOwnerRef}", style = MaterialTheme.typography.bodySmall)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onApproveTransfer(tr.requestId, decisionRemarks) },
                                enabled = tr.buyerAccepted,
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) { Text("Commit Transfer") }
                            OutlinedButton(
                                onClick = { onRejectTransfer(tr.requestId, decisionRemarks.ifBlank { "Rejected by Official" }) },
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) { Text("Reject") }
                        }
                    }
                }
            }

            item { Text("Ledger Audit Logs (${auditLogs.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
            items(auditLogs, key = { it.id }) { log ->
                ElevatedCard(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("${log.action} · ${log.entityId}", fontWeight = FontWeight.Bold)
                        Text(log.summary, style = MaterialTheme.typography.bodySmall)
                        Text("${log.actorReference} (${log.actorRole}) · ${log.timestamp}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
