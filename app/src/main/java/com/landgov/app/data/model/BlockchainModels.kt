package com.landgov.app.data.model

data class BlockchainChainIntegrity(
    val valid: Boolean = true,
    val checkedBlocks: Int = 0,
    val message: String? = null
)

data class BlockchainStats(
    val totalProperties: Int = 0,
    val activeProperties: Int = 0,
    val pendingRegistrations: Int = 0,
    val pendingTransfers: Int = 0,
    val totalTransactions: Int = 0
)

data class BlockchainStatusResponse(
    val channel: String = "landgov-channel",
    val chaincode: String = "landregistry-cc",
    val mode: String = "SIMULATED_FABRIC_LOCAL",
    val isSimulatedFabric: Boolean = true,
    val prototypeNotice: String = "",
    val chainIntegrity: BlockchainChainIntegrity = BlockchainChainIntegrity(),
    val officerConfigured: Boolean = false,
    val officerEnvOverride: Boolean = false,
    val stats: BlockchainStats = BlockchainStats()
)

data class OfficerIdentity(
    val referenceId: String = "",
    val mspId: String = "OfficerMSP",
    val role: String = "OFFICER"
)

data class LedgerPropertyRecord(
    val propertyId: String = "",
    val surveyNumber: String = "",
    val subdivisionNumber: String = "",
    val district: String = "",
    val taluk: String = "",
    val hobli: String = "",
    val village: String = "",
    val area: String = "",
    val currentOwnerReference: String = "",
    val registrationStatus: String = "PENDING_VERIFICATION",
    val verifiedBy: String = "",
    val documentHash: String = "",
    val pendingTransferLock: Boolean = false,
    val rejectionReason: String? = null,
    val lastTxId: String = "",
    val blockReference: String = "",
    val createdAt: String = "",
    val updatedAt: String = ""
)

data class LedgerPropertiesResponse(
    val count: Int = 0,
    val properties: List<LedgerPropertyRecord> = emptyList(),
    val prototypeNotice: String = ""
)

data class LedgerTransaction(
    val txId: String = "",
    val blockNumber: Int = 0,
    val blockReference: String = "",
    val previousBlockHash: String = "",
    val blockHash: String = "",
    val propertyId: String = "",
    val txType: String = "",
    val previousOwnerReference: String = "",
    val newOwnerReference: String = "",
    val officerReference: String = "",
    val applicationRef: String = "",
    val documentHash: String = "",
    val status: String = "CONFIRMED",
    val remarks: String = "",
    val mspId: String = "",
    val isSimulatedFabric: Boolean = true,
    val timestamp: String = ""
)

data class LedgerTransactionsResponse(
    val count: Int = 0,
    val transactions: List<LedgerTransaction> = emptyList(),
    val chainIntegrity: BlockchainChainIntegrity = BlockchainChainIntegrity(),
    val prototypeNotice: String = ""
)

data class LedgerHistoryResponse(
    val propertyId: String = "",
    val count: Int = 0,
    val history: List<LedgerTransaction> = emptyList()
)

data class TransferRequestRecord(
    val requestId: String = "",
    val propertyId: String = "",
    val sellerOwnerRef: String = "",
    val buyerOwnerRef: String = "",
    val buyerAccepted: Boolean = false,
    val documentHash: String = "",
    val status: String = "INITIATED",
    val rejectionReason: String? = null,
    val fabricTxId: String? = null,
    val createdAt: String = "",
    val updatedAt: String = ""
)

data class LedgerRequestsResponse(
    val pendingRegistrations: List<LedgerPropertyRecord> = emptyList(),
    val rejectedRegistrations: List<LedgerPropertyRecord> = emptyList(),
    val transferRequests: List<TransferRequestRecord> = emptyList()
)

data class BlockchainRegisterRequest(
    val propertyId: String,
    val surveyNumber: String,
    val subdivisionNumber: String,
    val district: String,
    val taluk: String,
    val hobli: String,
    val village: String,
    val area: String,
    val ownerReference: String,
    val documentHash: String = "",
    val fileBase64: String? = null,
    val fileName: String? = null
)

data class BlockchainRegisterResponse(
    val property: LedgerPropertyRecord? = null,
    val computedSha256: String = "",
    val prototypeNotice: String = ""
)

data class BlockchainTransferRequest(
    val propertyId: String,
    val sellerOwnerRef: String,
    val buyerOwnerRef: String,
    val documentHash: String = "",
    val fileBase64: String? = null
)

data class BlockchainTransferResponse(
    val transferRequest: TransferRequestRecord? = null,
    val computedSha256: String = ""
)

data class HashVerifyResponse(
    val algorithm: String = "SHA-256",
    val expectedHash: String = "",
    val computedHash: String = "",
    val integrityValid: Boolean = false,
    val status: String = "",
    val fileSizeBytes: Int = 0,
    val disclaimer: String = ""
)

data class LedgerAuditEntry(
    val id: String = "",
    val actorReference: String = "",
    val actorRole: String = "",
    val action: String = "",
    val entityId: String = "",
    val summary: String = "",
    val timestamp: String = ""
)

data class LedgerAuditLogsResponse(
    val auditLogs: List<LedgerAuditEntry> = emptyList()
)

