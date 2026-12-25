package com.landgov.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.landgov.app.R
import com.landgov.app.data.model.*
import com.landgov.app.ui.theme.*
import com.landgov.app.ui.viewmodel.UiState

private data class QuickActionItem(
    val label: String,
    val subtitle: String,
    val icon: ImageVector,
    val accent: Color,
    val testTag: String,
    val onClick: () -> Unit
)

@Composable
fun HomeDashboardScreen(
    userProfileState: UiState<UserProfile>,
    landRecordsState: UiState<List<LandRecord>>,
    applicationsCount: Int,
    documentsCount: Int,
    complaintsCount: Int,
    recentApplications: List<LandApplication> = emptyList(),
    recentDocuments: List<LandDocument> = emptyList(),
    isDarkMode: Boolean,
    onToggleTheme: () -> Unit,
    onOpenGisMap: (String?) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenServicesTab: (Int) -> Unit,
    onOpenOfficialPortal: () -> Unit,
    onOpenBlockchainLedger: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenDetail: (String) -> Unit
) {
    val profile = (userProfileState as? UiState.Success)?.data
    val records = (landRecordsState as? UiState.Success)?.data.orEmpty()

    val verifiedCount = remember(records) { records.count { it.verificationStatus == VerificationStatus.VERIFIED } }
    val pendingCount = remember(records) { records.count { it.verificationStatus == VerificationStatus.PENDING } }
    val flaggedCount = remember(records) {
        records.count { it.disputeStatus == DisputeStatus.DISPUTED || it.disputeStatus == DisputeStatus.UNDER_REVIEW }
    }

    val quickActions = listOf(
        QuickActionItem(
            label = "Smart GIS Map",
            subtitle = "3D / Satellite Parcels & Measure",
            icon = Icons.Filled.Map,
            accent = SkyInfo,
            testTag = "qa_gis_map",
            onClick = { onOpenGisMap(null) }
        ),
        QuickActionItem(
            label = "Search Registry",
            subtitle = "Survey No, Village & District",
            icon = Icons.Filled.Search,
            accent = CivicNavy,
            testTag = "qa_search",
            onClick = onOpenSearch
        ),
        QuickActionItem(
            label = "Verify Ownership",
            subtitle = "Title & Encumbrance Check",
            icon = Icons.Filled.VerifiedUser,
            accent = EmeraldGov,
            testTag = "qa_verify",
            onClick = { onOpenServicesTab(0) }
        ),
        QuickActionItem(
            label = "Document Vault",
            subtitle = "Upload Deeds & Survey Scans",
            icon = Icons.Filled.UploadFile,
            accent = AmberGov,
            testTag = "qa_docs",
            onClick = { onOpenServicesTab(1) }
        ),
        QuickActionItem(
            label = "Property Tax",
            subtitle = "Assessment & Receipt Ledger",
            icon = Icons.Filled.ReceiptLong,
            accent = Color(0xFF0D9488),
            testTag = "qa_tax",
            onClick = { onOpenServicesTab(2) }
        ),
        QuickActionItem(
            label = "Applications & Issues",
            subtitle = "Mutation, Podi & Fraud Reports",
            icon = Icons.Filled.Assignment,
            accent = AlertRed,
            testTag = "qa_apps",
            onClick = { onOpenServicesTab(3) }
        ),
        QuickActionItem(
            label = "Blockchain Ledger",
            subtitle = "Fabric Chaincode & SHA-256",
            icon = Icons.Filled.AccountTree,
            accent = PurpleGov,
            testTag = "qa_blockchain",
            onClick = onOpenBlockchainLedger
        )
    ) + if (profile?.role == UserRole.OFFICIAL) {
        listOf(
            QuickActionItem(
                label = "Official Portal",
                subtitle = "Approvals, Audit & Seeder",
                icon = Icons.Filled.AdminPanelSettings,
                accent = EmeraldGov,
                testTag = "qa_official",
                onClick = onOpenOfficialPortal
            )
        )
    } else emptyList()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Top Civic Header Banner
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_gis_hero),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize()
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    CivicNavyDark.copy(alpha = 0.94f),
                                    CivicNavy.copy(alpha = 0.82f)
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Namaskara, ${profile?.fullName ?: "Citizen"}",
                                style = MaterialTheme.typography.headlineSmall,
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (profile?.role == UserRole.OFFICIAL) {
                                    "Verified Government Official · LandGov"
                                } else {
                                    "Civic Citizen Account · LandGov"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = EmeraldLight
                            )
                        }
                        Row {
                            IconButton(
                                onClick = onToggleTheme,
                                modifier = Modifier.testTag("theme_toggle_button")
                            ) {
                                Icon(
                                    imageVector = if (isDarkMode) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                                    contentDescription = "Toggle theme",
                                    tint = Color.White
                                )
                            }
                            IconButton(
                                onClick = onOpenProfile,
                                modifier = Modifier.testTag("profile_nav_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AccountCircle,
                                    contentDescription = "Account profile",
                                    tint = Color.White
                                )
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AssistChip(
                            onClick = { onOpenGisMap(null) },
                            label = { Text("Open Live GIS", color = Color.White) },
                            leadingIcon = {
                                Icon(Icons.Filled.SatelliteAlt, contentDescription = null, tint = EmeraldBright)
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = Color.White.copy(alpha = 0.14f)
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("hero_open_gis_chip")
                        )
                        if (profile?.role == UserRole.OFFICIAL) {
                            AssistChip(
                                onClick = onOpenOfficialPortal,
                                label = { Text("Official Console", color = Color.White) },
                                leadingIcon = {
                                    Icon(Icons.Filled.Shield, contentDescription = null, tint = AmberLight)
                                },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = EmeraldGov.copy(alpha = 0.85f)
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("hero_official_chip")
                            )
                        }
                    }
                }
            }
        }

        // Quick Actions Grid
        item {
            Text(
                text = "Governance",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        items(quickActions.chunked(2)) { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                pair.forEach { action ->
                    ElevatedCard(
                        modifier = Modifier
                            .weight(1f)
                            .testTag(action.testTag)
                            .clickable(onClick = action.onClick),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(action.accent.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(action.icon, contentDescription = null, tint = action.accent)
                            }
                            Text(
                                text = action.label,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = action.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                minLines = 2
                            )
                        }
                    }
                }
                if (pair.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }

        // Recent Activity Section (matching web HomeDashboardScreen)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Recent Activity",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                TextButton(
                    onClick = { onOpenServicesTab(3) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Text("Open Services")
                }
            }
        }

        item {
            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (recentApplications.isEmpty() && recentDocuments.isEmpty()) {
                        Text(
                            text = "No applications or documents submitted yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = { onOpenServicesTab(3) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("dashboard_submit_first_app_button")
                        ) {
                            Text("Submit First Application")
                        }
                    } else {
                        recentApplications.take(3).forEach { app ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = app.id,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = app.status.displayName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Text(
                                        text = "${app.applicationType.displayName} · ${app.propertyId}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                        recentDocuments.take(3).forEach { doc ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = doc.title,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "${doc.propertyId} · ${doc.documentType.displayName}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = doc.verificationStatus.displayName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (doc.verificationStatus == VerificationStatus.VERIFIED) EmeraldGov else AmberGov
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
