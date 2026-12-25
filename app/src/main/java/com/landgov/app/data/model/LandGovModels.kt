package com.landgov.app.data.model

import com.landgov.app.data.gis.LatLngPoint

enum class UserRole {
    CITIZEN,
    OFFICIAL
}

enum class LandUseCategory(val displayName: String) {
    RESIDENTIAL("Residential"),
    AGRICULTURAL("Agricultural"),
    COMMERCIAL("Commercial"),
    INDUSTRIAL("Industrial"),
    GOVERNMENT("Government")
}

enum class VerificationStatus(val displayName: String) {
    VERIFIED("Verified"),
    PENDING("Pending"),
    UNAVAILABLE("Unavailable"),
    REJECTED("Rejected")
}

enum class DisputeStatus(val displayName: String) {
    NONE("No Dispute"),
    UNDER_REVIEW("Under Review"),
    DISPUTED("Disputed"),
    RESTRICTED("Restricted")
}

enum class PaymentStatus(val displayName: String) {
    PAID("Paid"),
    DUE("Due"),
    PARTIAL("Partial"),
    UNAVAILABLE("Unavailable")
}

enum class DocumentType(val displayName: String) {
    DEED("Sale / Title Deed"),
    SURVEY_SKETCH("Survey Sketch"),
    TAX_RECEIPT("Tax Receipt"),
    IDENTITY_PROOF("Identity Proof"),
    OTHER("Other Document")
}

enum class ApplicationType(val displayName: String) {
    RECORD_CORRECTION("Record Correction"),
    OWNERSHIP_VERIFICATION("Ownership Verification"),
    BOUNDARY_SURVEY("Boundary Survey (Podi)"),
    MUTATION_REQUEST("Mutation Request (Khata)")
}

enum class WorkflowStatus(val displayName: String) {
    SUBMITTED("Submitted"),
    UNDER_REVIEW("Under Review"),
    VERIFIED("Verified"),
    APPROVED("Approved"),
    REJECTED("Rejected")
}

enum class ComplaintCategory(val displayName: String) {
    BOUNDARY_DISPUTE("Boundary Dispute"),
    FRAUD_REPORT("Fraud Report"),
    RECORD_DISCREPANCY("Record Discrepancy"),
    ENCROACHMENT("Encroachment")
}

inline fun <reified T : Enum<T>> parseEnumOrDefault(raw: String?, default: T): T {
    if (raw.isNullOrBlank()) return default
    return enumValues<T>().firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: default
}

data class UserProfile(
    val id: String = "",
    val fullName: String = "",
    val email: String = "",
    val phone: String = "",
    val role: UserRole = UserRole.CITIZEN,
    val emailVerified: Boolean = false,
    val pendingOfficialRequest: Boolean = false,
    val securityQuestion: String = "",
    val hasSecurityAnswer: Boolean = false,
    val createdAt: String = ""
)

data class OwnershipEntry(
    val ownerName: String = "",
    val sharePercentage: Double = 100.0,
    val acquiredDate: String = "",
    val deedReference: String = "",
    val remarks: String = ""
)

data class OwnershipAccess(
    val authorized: Boolean = false,
    val reason: String = "Sign in with an authorized account or Government Official role to view ownership records.",
    val currentOwners: List<OwnershipEntry> = emptyList(),
    val transactionHistory: List<OwnershipEntry> = emptyList()
)

data class LandRecord(
    val id: String = "",
    val surveyNumber: String = "",
    val propertyId: String = "",
    val ownerName: String? = null,
    val areaSqMeters: Double = 0.0,
    val areaDisplay: String = "",
    val village: String = "",
    val taluk: String = "",
    val district: String = "",
    val state: String = "Karnataka",
    val landUse: LandUseCategory = LandUseCategory.RESIDENTIAL,
    val verificationStatus: VerificationStatus = VerificationStatus.PENDING,
    val disputeStatus: DisputeStatus = DisputeStatus.NONE,
    val restrictionNote: String? = null,
    val centroid: LatLngPoint = LatLngPoint(13.099, 77.597),
    val boundaryPoints: List<LatLngPoint> = emptyList(),
    val boundarySummary: String = "",
    val lastUpdatedAt: String = "",
    val dataSource: String = "",
    val isIllustrativeSample: Boolean = true,
    val ownershipAccess: OwnershipAccess = OwnershipAccess()
)

data class OwnershipVerificationResult(
    val requestId: String,
    val surveyNumber: String,
    val propertyId: String,
    val status: VerificationStatus,
    val sourceAuthority: String,
    val checkedAt: String,
    val lastUpdatedAt: String?,
    val message: String,
    val legalDisclaimer: String,
    val authorized: Boolean,
    val registeredOwners: List<OwnershipEntry> = emptyList(),
    val disputeStatus: DisputeStatus? = null
)

data class TaxHistoryEntry(
    val receiptNumber: String = "",
    val fiscalYear: String = "",
    val amountPaid: Double = 0.0,
    val paidOn: String = "",
    val status: String = ""
)

data class PropertyTaxRecord(
    val propertyId: String = "",
    val surveyNumber: String = "",
    val assessmentYear: String = "2026-2027",
    val annualTaxAmount: Double = 0.0,
    val currency: String = "INR",
    val outstandingAmount: Double = 0.0,
    val paymentStatus: PaymentStatus = PaymentStatus.UNAVAILABLE,
    val dueDate: String = "N/A",
    val externalGatewayConnected: Boolean = false,
    val gatewayNotice: String = "",
    val dataSource: String = "",
    val history: List<TaxHistoryEntry> = emptyList()
)

data class DocumentHistoryEntry(
    val action: String = "",
    val actor: String = "",
    val timestamp: String = "",
    val note: String? = null
)

data class LandDocument(
    val id: String = "",
    val propertyId: String = "",
    val surveyNumber: String = "",
    val title: String = "",
    val documentType: DocumentType = DocumentType.OTHER,
    val mimeType: String = "application/pdf",
    val fileSizeBytes: Long = 0L,
    val originalFileName: String = "",
    val uploadedByUserId: String = "",
    val uploadedByName: String = "",
    val verificationStatus: VerificationStatus = VerificationStatus.PENDING,
    val reviewNotes: String? = null,
    val uploadedAt: String = "",
    val reviewedAt: String? = null,
    val history: List<DocumentHistoryEntry> = emptyList(),
    val hasFileContent: Boolean = false,
    val chunkCount: Int = 0,
    val fileSha256: String? = null
)

data class DocumentFileContent(
    val document: LandDocument,
    val bytes: ByteArray,
    val sha256Hex: String,
    val integrityVerified: Boolean
)

data class ApplicationTimelineEntry(
    val status: WorkflowStatus = WorkflowStatus.SUBMITTED,
    val note: String = "",
    val actor: String = "",
    val timestamp: String = ""
)

data class LandApplication(
    val id: String = "",
    val applicantUserId: String = "",
    val applicantName: String = "",
    val propertyId: String = "",
    val surveyNumber: String = "",
    val applicationType: ApplicationType = ApplicationType.RECORD_CORRECTION,
    val description: String = "",
    val status: WorkflowStatus = WorkflowStatus.SUBMITTED,
    val officialRemarks: String? = null,
    val submittedAt: String = "",
    val updatedAt: String = "",
    val timeline: List<ApplicationTimelineEntry> = emptyList()
)

data class LandComplaint(
    val id: String = "",
    val complainantUserId: String = "",
    val complainantName: String = "",
    val propertyId: String = "",
    val surveyNumber: String = "",
    val category: ComplaintCategory = ComplaintCategory.BOUNDARY_DISPUTE,
    val subject: String = "",
    val description: String = "",
    val status: WorkflowStatus = WorkflowStatus.SUBMITTED,
    val resolutionNotes: String? = null,
    val submittedAt: String = "",
    val updatedAt: String = ""
)

data class AuditLogEntry(
    val id: String = "",
    val actorUserId: String = "",
    val actorName: String = "",
    val actorRole: UserRole = UserRole.CITIZEN,
    val action: String = "",
    val entityType: String = "",
    val entityId: String = "",
    val summary: String = "",
    val timestamp: String = ""
)

data class OfficialDashboardData(
    val landRecords: List<LandRecord> = emptyList(),
    val applications: List<LandApplication> = emptyList(),
    val complaints: List<LandComplaint> = emptyList(),
    val documents: List<LandDocument> = emptyList(),
    val auditLogs: List<AuditLogEntry> = emptyList(),
    val pendingRoleRequests: List<UserProfile> = emptyList()
)

data class SeedRegistryResult(
    val parcelCount: Int,
    val addedParcels: Int,
    val updatedParcels: Int,
    val addedTaxRecords: Int
)
