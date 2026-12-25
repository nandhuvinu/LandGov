package com.landgov.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.landgov.app.data.device.DeviceHelpers
import com.landgov.app.data.gis.GisGeometry
import com.landgov.app.data.gis.MeasurementUnit
import com.landgov.app.data.model.*
import com.landgov.app.ui.components.*
import com.landgov.app.ui.theme.*
import com.landgov.app.ui.viewmodel.LandGovViewModel
import com.landgov.app.ui.viewmodel.UiState

@Composable
fun LandRecordSearchScreen(
    landRecordsState: UiState<List<LandRecord>>,
    onOpenDetail: (String) -> Unit,
    onOpenMap: (String?) -> Unit
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var surveyFilter by remember { mutableStateOf("") }
    var propertyIdFilter by remember { mutableStateOf("") }
    var ownerFilter by remember { mutableStateOf("") }
    var villageFilter by remember { mutableStateOf("") }
    var talukFilter by remember { mutableStateOf("") }
    var districtFilter by remember { mutableStateOf("") }
    var stateFilter by remember { mutableStateOf("") }
    var showAdvancedFilters by remember { mutableStateOf(false) }
    var selectedCategory by remember { mutableStateOf<LandUseCategory?>(null) }
    var selectedVerification by remember { mutableStateOf<VerificationStatus?>(null) }

    val suggestions = remember {
        listOf("SY-101/A", "LG-KA-BLR-1002", "Yelahanka", "Bengaluru Urban", "Mysuru")
    }

    val allRecords = (landRecordsState as? UiState.Success)?.data.orEmpty()
    val filtered = remember(
        allRecords, query, surveyFilter, propertyIdFilter, ownerFilter,
        villageFilter, talukFilter, districtFilter, stateFilter,
        selectedCategory, selectedVerification
    ) {
        val q = query.trim().lowercase()
        val sNum = surveyFilter.trim().lowercase()
        val pId = propertyIdFilter.trim().lowercase()
        val owner = ownerFilter.trim().lowercase()
        val vil = villageFilter.trim().lowercase()
        val tal = talukFilter.trim().lowercase()
        val dist = districtFilter.trim().lowercase()
        val st = stateFilter.trim().lowercase()

        allRecords.filter { r ->
            val matchQuery = q.isEmpty() ||
                r.surveyNumber.lowercase().contains(q) ||
                r.propertyId.lowercase().contains(q) ||
                r.village.lowercase().contains(q) ||
                r.taluk.lowercase().contains(q) ||
                r.district.lowercase().contains(q) ||
                r.state.lowercase().contains(q) ||
                (r.ownerName?.lowercase()?.contains(q) == true)
            val matchSurvey = sNum.isEmpty() || r.surveyNumber.lowercase().contains(sNum)
            val matchPropId = pId.isEmpty() || r.propertyId.lowercase().contains(pId)
            val matchOwner = owner.isEmpty() || (r.ownerName?.lowercase()?.contains(owner) == true)
            val matchVillage = vil.isEmpty() || r.village.lowercase().contains(vil)
            val matchTaluk = tal.isEmpty() || r.taluk.lowercase().contains(tal)
            val matchDistrict = dist.isEmpty() || r.district.lowercase().contains(dist)
            val matchState = st.isEmpty() || r.state.lowercase().contains(st)
            val matchCategory = selectedCategory == null || r.landUse == selectedCategory
            val matchVerification = selectedVerification == null || r.verificationStatus == selectedVerification
            matchQuery && matchSurvey && matchPropId && matchOwner && matchVillage &&
                matchTaluk && matchDistrict && matchState && matchCategory && matchVerification
        }
    }

    val hasAnyFilter = query.isNotBlank() || surveyFilter.isNotBlank() || propertyIdFilter.isNotBlank() ||
        ownerFilter.isNotBlank() || villageFilter.isNotBlank() || talukFilter.isNotBlank() ||
        districtFilter.isNotBlank() || stateFilter.isNotBlank() || selectedCategory != null ||
        selectedVerification != null

    fun resetFilters() {
        query = ""
        surveyFilter = ""
        propertyIdFilter = ""
        ownerFilter = ""
        villageFilter = ""
        talukFilter = ""
        districtFilter = ""
        stateFilter = ""
        selectedCategory = null
        selectedVerification = null
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Land Registry Search",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { showAdvancedFilters = !showAdvancedFilters },
                            modifier = Modifier.testTag("search_toggle_filters_button")
                        ) {
                            Icon(
                                imageVector = if (showAdvancedFilters) Icons.Filled.FilterListOff else Icons.Filled.Tune,
                                contentDescription = "Toggle advanced filters"
                            )
                        }
                        if (hasAnyFilter) {
                            TextButton(
                                onClick = ::resetFilters,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("search_reset_filters_button")
                            ) {
                                Text("Reset")
                            }
                        }
                        if (filtered.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    val geoJson = GisGeometry.buildGeoJsonFeatureCollection(filtered)
                                    DeviceHelpers.shareGeoJsonFile(context, "landgov_search_export.geojson", geoJson)
                                },
                                modifier = Modifier.testTag("search_export_geojson_button")
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = "Export filtered parcels as GeoJSON")
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Survey No, Property ID, Owner, Village, District...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Filled.Clear, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("search_query_input")
                )

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item {
                        Text(
                            text = "Quick:",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    items(suggestions) { s ->
                        AssistChip(
                            onClick = { query = s },
                            label = { Text(s, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        )
                    }
                }

                if (showAdvancedFilters) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = surveyFilter,
                                onValueChange = { surveyFilter = it },
                                label = { Text("Survey No") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = propertyIdFilter,
                                onValueChange = { propertyIdFilter = it },
                                label = { Text("Property ID") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = ownerFilter,
                                onValueChange = { ownerFilter = it },
                                label = { Text("Owner Name") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = villageFilter,
                                onValueChange = { villageFilter = it },
                                label = { Text("Village") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = talukFilter,
                                onValueChange = { talukFilter = it },
                                label = { Text("Taluk") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = districtFilter,
                                onValueChange = { districtFilter = it },
                                label = { Text("District") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        OutlinedTextField(
                            value = stateFilter,
                            onValueChange = { stateFilter = it },
                            label = { Text("State") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = selectedCategory == null,
                            onClick = { selectedCategory = null },
                            label = { Text("All Uses") },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("filter_use_all")
                        )
                    }
                    items(LandUseCategory.entries) { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                            label = { Text(cat.displayName) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("filter_use_${cat.name.lowercase()}")
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Status:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    listOf(null, VerificationStatus.VERIFIED, VerificationStatus.PENDING, VerificationStatus.REJECTED).forEach { st ->
                        FilterChip(
                            selected = selectedVerification == st,
                            onClick = { selectedVerification = st },
                            label = { Text(st?.displayName ?: "Any") },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        )
                    }
                }
            }
        }

        when (landRecordsState) {
            is UiState.Loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            is UiState.Error -> {
                Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(landRecordsState.message, color = AlertRed)
                }
            }
            is UiState.Success -> {
                if (filtered.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                Icons.Filled.SearchOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(48.dp)
                            )
                            Text("No matching land records found", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Try clearing your filters or searching another Karnataka district or survey number.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${filtered.size} parcel${if (filtered.size == 1) "" else "s"} matched",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                TextButton(
                                    onClick = { onOpenMap(filtered.firstOrNull()?.id) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(Icons.Filled.Map, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Inspect on GIS")
                                }
                            }
                        }
                        items(filtered, key = { it.id }) { rec ->
                            LandRecordCard(
                                record = rec,
                                onClick = { onOpenDetail(rec.id) },
                                onOpenMap = { onOpenMap(rec.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LandDetailsScreen(
    recordId: String,
    viewModel: LandGovViewModel,
    onBack: () -> Unit,
    onOpenMap: (String) -> Unit,
    onOpenServicesTab: (Int, String?) -> Unit
) {
    val context = LocalContext.current
    val recordState by viewModel.selectedRecord.collectAsStateWithLifecycle()
    val taxRecord by viewModel.selectedTax.collectAsStateWithLifecycle()
    val allDocuments by viewModel.documents.collectAsStateWithLifecycle()
    var showAllEdges by remember { mutableStateOf(false) }

    LaunchedEffect(recordId) {
        viewModel.loadRecordDetail(recordId)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    val rec = (recordState as? UiState.Success)?.data
                    Text(rec?.surveyNumber ?: "Parcel Details")
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("details_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    val rec = (recordState as? UiState.Success)?.data
                    if (rec != null) {
                        IconButton(
                            onClick = {
                                val geoJson = GisGeometry.buildGeoJsonFeatureCollection(listOf(rec))
                                DeviceHelpers.shareGeoJsonFile(context, "${rec.propertyId}.geojson", geoJson)
                            },
                            modifier = Modifier.testTag("details_export_geojson_button")
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = "Export parcel GeoJSON")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        when (val state = recordState) {
            is UiState.Loading -> {
                Box(modifier = Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            is UiState.Error -> {
                Box(modifier = Modifier.fillMaxSize().padding(innerPadding).padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = AlertRed, modifier = Modifier.size(44.dp))
                        Text(state.message, color = AlertRed)
                        Button(onClick = { viewModel.loadRecordDetail(recordId) }) {
                            Text("Retry")
                        }
                    }
                }
            }
            is UiState.Success -> {
                val rec = state.data
                val area = remember(rec.areaSqMeters) { GisGeometry.areaBreakdown(rec.areaSqMeters) }
                val perimeter = remember(rec.boundaryPoints) { GisGeometry.polygonPerimeterMeters(rec.boundaryPoints) }
                val segments = remember(rec.boundaryPoints) { GisGeometry.polygonSegments(rec.boundaryPoints) }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Header Overview Card
                    ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = rec.surveyNumber,
                                        style = MaterialTheme.typography.headlineSmall.copy(fontFamily = MonoFontFamily),
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "Property ID: ${rec.propertyId}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                VerificationBadge(rec.verificationStatus)
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LandUseBadge(rec.landUse)
                                DisputeBadge(rec.disputeStatus)
                            }

                            Text(
                                text = "${rec.village}, ${rec.taluk}, ${rec.district}, ${rec.state}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )

                            if (!rec.restrictionNote.isNullOrBlank()) {
                                Surface(
                                    color = AmberLight,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Filled.Warning, contentDescription = null, tint = AmberGov)
                                        Text(
                                            text = rec.restrictionNote,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = AmberGov,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }

                            if (rec.boundarySummary.isNotBlank()) {
                                Text(
                                    text = rec.boundarySummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Text(
                                text = "${rec.dataSource} · Updated ${rec.lastUpdatedAt.take(19).replace('T', ' ')}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Action Buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { onOpenMap(rec.id) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("details_open_map_button")
                        ) {
                            Icon(Icons.Filled.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("View on Map")
                        }
                        OutlinedButton(
                            onClick = { onOpenServicesTab(0, rec.propertyId) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("details_verify_ownership_button")
                        ) {
                            Icon(Icons.Filled.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Verify Title")
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onOpenServicesTab(2, rec.propertyId) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("details_tax_view_button")
                        ) {
                            Icon(Icons.Filled.ReceiptLong, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Tax View")
                        }
                        OutlinedButton(
                            onClick = { onOpenServicesTab(3, rec.propertyId) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("details_submit_service_button")
                        ) {
                            Icon(Icons.Filled.Assignment, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Apply / Report")
                        }
                    }

                    // Geodesic Area & Centroid Card
                    ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "Geodesic Survey Metrics",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                DetailKeyValue("Acres / Guntas", area.acresGuntas, Modifier.weight(1f))
                                DetailKeyValue("Metric Area", area.sqMeters, Modifier.weight(1f))
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                DetailKeyValue("Imperial Area", area.sqFeet, Modifier.weight(1f))
                                DetailKeyValue("Hectares", area.hectares, Modifier.weight(1f))
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                DetailKeyValue(
                                    "Geodesic Perimeter",
                                    GisGeometry.formatDistance(perimeter, MeasurementUnit.METRIC),
                                    Modifier.weight(1f)
                                )
                                DetailKeyValue(
                                    "Centroid",
                                    String.format("%.5f, %.5f", rec.centroid.lat, rec.centroid.lng),
                                    Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    // Role-Gated Ownership & Chain of Title
                    ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (rec.ownershipAccess.authorized) Icons.Filled.VerifiedUser else Icons.Filled.Lock,
                                    contentDescription = null,
                                    tint = if (rec.ownershipAccess.authorized) EmeraldGov else AmberGov
                                )
                                Text(
                                    text = "Title & Ownership Access",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            if (!rec.ownershipAccess.authorized) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = rec.ownershipAccess.reason,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            } else {
                                rec.ownershipAccess.currentOwners.forEach { owner ->
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text(owner.ownerName, fontWeight = FontWeight.Bold)
                                                Text("${owner.sharePercentage}%", fontWeight = FontWeight.SemiBold, color = EmeraldGov)
                                            }
                                            Text(
                                                "Deed: ${owner.deedReference} · Acquired: ${owner.acquiredDate}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            if (owner.remarks.isNotBlank()) {
                                                Text(owner.remarks, style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                    }
                                }
                                if (rec.ownershipAccess.transactionHistory.isNotEmpty()) {
                                    Text(
                                        text = "Historical Chain of Title (${rec.ownershipAccess.transactionHistory.size})",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    rec.ownershipAccess.transactionHistory.forEach { tx ->
                                        Text(
                                            text = "• ${tx.acquiredDate}: ${tx.ownerName} (${tx.deedReference})",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Linked Property Tax Card
                    taxRecord?.let { tax ->
                        ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Property Tax (${tax.assessmentYear})",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    StatusPill(
                                        text = tax.paymentStatus.displayName,
                                        containerColor = if (tax.paymentStatus == PaymentStatus.PAID) EmeraldLight else AmberLight,
                                        contentColor = if (tax.paymentStatus == PaymentStatus.PAID) EmeraldGov else AmberGov
                                    )
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    DetailKeyValue("Annual Assessment", "₹${tax.annualTaxAmount.toInt()}", Modifier.weight(1f))
                                    DetailKeyValue("Outstanding", "₹${tax.outstandingAmount.toInt()}", Modifier.weight(1f))
                                }
                                if (tax.gatewayNotice.isNotBlank()) {
                                    Text(
                                        text = tax.gatewayNotice,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (tax.history.isNotEmpty()) {
                                    HorizontalDivider()
                                    tax.history.forEach { h ->
                                        Text(
                                            text = "• ${h.fiscalYear}: ₹${h.amountPaid.toInt()} (${h.receiptNumber}) — ${h.status}",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                                TextButton(
                                    onClick = { onOpenServicesTab(2, rec.propertyId) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Text("Open Tax View")
                                }
                            }
                        }
                    }

                    // Available Documents for this parcel
                    val parcelDocs = remember(allDocuments, rec.propertyId) {
                        allDocuments.filter { it.propertyId.equals(rec.propertyId, ignoreCase = true) }
                    }
                    ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Available Documents (${parcelDocs.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                TextButton(
                                    onClick = { onOpenServicesTab(1, rec.propertyId) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("details_manage_docs_button")
                                ) {
                                    Text("Manage")
                                }
                            }
                            if (parcelDocs.isEmpty()) {
                                Text(
                                    text = "No documents submitted for ${rec.propertyId} yet.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                parcelDocs.forEach { d ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(d.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                        VerificationBadge(d.verificationStatus)
                                    }
                                }
                            }
                        }
                    }

                    // Boundary Edges & Bearings
                    if (segments.isNotEmpty()) {
                        ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Boundary Edges & Bearings (${segments.size})",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    TextButton(
                                        onClick = { showAllEdges = !showAllEdges },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Text(if (showAllEdges) "Collapse" else "Show All")
                                    }
                                }
                                val displayEdges = if (showAllEdges) segments else segments.take(4)
                                displayEdges.forEach { seg ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "Edge ${seg.index}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "${String.format("%.1f", seg.lengthMeters)} m  |  ${String.format("%.0f°", seg.bearingDeg)} ${seg.cardinal}",
                                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailKeyValue(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFontFamily),
            fontWeight = FontWeight.SemiBold
        )
    }
}
