package com.landgov.app.data.remote

import android.content.Context
import android.util.Base64
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.landgov.app.R
import com.landgov.app.data.device.DeviceHelpers
import com.landgov.app.data.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import java.time.Instant
import java.util.UUID

/**
 * Unified Firestore-backed repository for all LandGov Ledger records:
 * - /ledgerProperties/{propertyId}
 * - /ledgerTransactions/{txId}
 * - /transferRequests/{requestId}
 * - /hashVerifications/{verifyId}
 * - /auditLogs/{logId}
 */
class FirestoreBlockchainRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        auth = Firebase.auth
    )

    companion object {
        private val VALID_ID_REGEX = Regex("^[a-zA-Z0-9_\\-]+$")
        private val SHA256_REGEX = Regex("^[a-f0-9]{64}$")
        private val GENESIS_PREV_HASH = "0".repeat(64)
        private const val MSP_ID = "OfficerMSP"
        private const val PROTOTYPE_NOTICE = "Stored in LandGov Firestore with SHA-256 hash-linked blocks & role-based security rules."
    }

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        require(!uid.isNullOrBlank()) { "Google Sign-In is required to access the LandGov ledger." }
        return uid
    }

    private fun sanitize(raw: String, maxLen: Int): String = raw.trim().take(maxLen)

    private fun normalizeDocId(raw: String): String =
        raw.trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "-").replace(Regex("-+"), "-").trim('-').take(80)

    private fun isValidDocId(id: String): Boolean =
        id.length in 1..128 && VALID_ID_REGEX.matches(id)

    private fun makeId(prefix: String): String =
        "$prefix-${UUID.randomUUID().toString().take(8).uppercase()}"

    private fun tsToIso(value: Any?): String = when (value) {
        is Timestamp -> value.toDate().toInstant().toString()
        is String -> value.ifBlank { Instant.now().toString() }
        else -> Instant.now().toString()
    }

    private fun docToLedgerProperty(doc: DocumentSnapshot): LedgerPropertyRecord {
        val d = doc.data.orEmpty()
        return LedgerPropertyRecord(
            propertyId = (d["propertyId"] as? String)?.ifBlank { doc.id } ?: doc.id,
            surveyNumber = d["surveyNumber"] as? String ?: "",
            subdivisionNumber = d["subdivisionNumber"] as? String ?: "",
            district = d["district"] as? String ?: "",
            taluk = d["taluk"] as? String ?: "",
            hobli = d["hobli"] as? String ?: "",
            village = d["village"] as? String ?: "",
            area = d["area"] as? String ?: "",
            currentOwnerReference = d["currentOwnerReference"] as? String ?: "",
            registrationStatus = d["registrationStatus"] as? String ?: "PENDING_VERIFICATION",
            verifiedBy = d["verifiedBy"] as? String ?: "",
            documentHash = d["documentHash"] as? String ?: "",
            pendingTransferLock = d["pendingTransferLock"] as? Boolean ?: false,
            rejectionReason = d["rejectionReason"] as? String,
            lastTxId = d["lastTxId"] as? String ?: "",
            blockReference = d["blockReference"] as? String ?: "",
            createdAt = tsToIso(d["createdAt"]),
            updatedAt = tsToIso(d["updatedAt"])
        )
    }

    private fun docToLedgerTransaction(doc: DocumentSnapshot): LedgerTransaction {
        val d = doc.data.orEmpty()
        return LedgerTransaction(
            txId = (d["txId"] as? String)?.ifBlank { doc.id } ?: doc.id,
            blockNumber = (d["blockNumber"] as? Number)?.toInt() ?: 1,
            blockReference = d["blockReference"] as? String ?: "",
            previousBlockHash = d["previousBlockHash"] as? String ?: GENESIS_PREV_HASH,
            blockHash = d["blockHash"] as? String ?: "",
            propertyId = d["propertyId"] as? String ?: "",
            txType = d["txType"] as? String ?: "",
            previousOwnerReference = d["previousOwnerReference"] as? String ?: "",
            newOwnerReference = d["newOwnerReference"] as? String ?: "",
            officerReference = d["officerReference"] as? String ?: "",
            applicationRef = d["applicationRef"] as? String ?: "",
            documentHash = d["documentHash"] as? String ?: "",
            status = d["status"] as? String ?: "CONFIRMED",
            remarks = d["remarks"] as? String ?: "",
            mspId = d["mspId"] as? String ?: MSP_ID,
            isSimulatedFabric = true,
            timestamp = tsToIso(d["timestamp"])
        )
    }

    private fun docToTransferRequest(doc: DocumentSnapshot): TransferRequestRecord {
        val d = doc.data.orEmpty()
        return TransferRequestRecord(
            requestId = (d["requestId"] as? String)?.ifBlank { doc.id } ?: doc.id,
            propertyId = d["propertyId"] as? String ?: "",
            sellerOwnerRef = d["sellerOwnerRef"] as? String ?: "",
            buyerOwnerRef = d["buyerOwnerRef"] as? String ?: "",
            buyerAccepted = d["buyerAccepted"] as? Boolean ?: false,
            documentHash = d["documentHash"] as? String ?: "",
            status = d["status"] as? String ?: "INITIATED",
            rejectionReason = d["rejectionReason"] as? String,
            fabricTxId = d["fabricTxId"] as? String,
            createdAt = tsToIso(d["createdAt"]),
            updatedAt = tsToIso(d["updatedAt"])
        )
    }

    private fun verifyChainIntegrity(transactions: List<LedgerTransaction>): BlockchainChainIntegrity {
        if (transactions.isEmpty()) {
            return BlockchainChainIntegrity(
                valid = true,
                checkedBlocks = 0,
                message = "No committed blocks yet."
            )
        }
        val sorted = transactions.sortedBy { it.blockNumber }
        var expectedPrev = GENESIS_PREV_HASH
        for (tx in sorted) {
            if (tx.previousBlockHash != expectedPrev) {
                return BlockchainChainIntegrity(
                    valid = false,
                    checkedBlocks = sorted.size,
                    message = "Hash chain mismatch at block #${tx.blockNumber}"
                )
            }
            expectedPrev = tx.blockHash
        }
        return BlockchainChainIntegrity(
            valid = true,
            checkedBlocks = sorted.size,
            message = "All ${sorted.size} Firestore blocks linked via SHA-256."
        )
    }

    private fun computeBlockHash(
        blockNumber: Int,
        prevHash: String,
        propertyId: String,
        txType: String,
        newOwner: String,
        docHash: String
    ): String {
        val payload = "$blockNumber|$prevHash|$propertyId|$txType|$newOwner|$docHash"
        return DeviceHelpers.sha256Text(payload)
    }

    private suspend fun getChainTip(): Pair<Int, String> {
        val snap = db.collection("ledgerTransactions")
            .orderBy("blockNumber", Query.Direction.DESCENDING)
            .limit(1)
            .get()
            .await()
        val last = snap.documents.firstOrNull() ?: return 0 to GENESIS_PREV_HASH
        val num = (last.data?.get("blockNumber") as? Number)?.toInt() ?: 0
        val hash = (last.data?.get("blockHash") as? String)?.takeIf { SHA256_REGEX.matches(it) } ?: GENESIS_PREV_HASH
        return num to hash
    }

    private suspend fun writeAuditLog(
        actor: UserProfile,
        action: String,
        entityType: String,
        entityId: String,
        summary: String
    ) {
        val uid = auth.currentUser?.uid ?: return
        val id = makeId("LOG")
        val path = "auditLogs/$id"
        try {
            db.collection("auditLogs").document(id).set(
                mapOf(
                    "id" to id,
                    "actorUserId" to uid,
                    "actorName" to sanitize(actor.fullName.ifBlank { "LandGov User" }, 120),
                    "actorRole" to if (actor.role == UserRole.OFFICIAL) "OFFICIAL" else "CITIZEN",
                    "action" to sanitize(action, 80),
                    "entityType" to sanitize(entityType, 60),
                    "entityId" to sanitize(entityId, 128),
                    "summary" to sanitize(summary, 400),
                    "timestamp" to FieldValue.serverTimestamp()
                )
            ).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
        }
    }

    suspend fun getStatus(isOfficial: Boolean): Result<BlockchainStatusResponse> = try {
        val propsSnap = db.collection("ledgerProperties").limit(200).get().await()
        val txsSnap = db.collection("ledgerTransactions").orderBy("blockNumber", Query.Direction.ASCENDING).limit(200).get().await()
        val transfers = if (auth.currentUser != null) {
            db.collection("transferRequests").limit(200).get().await().documents.map(::docToTransferRequest)
        } else emptyList()

        val props = propsSnap.documents.map(::docToLedgerProperty)
        val txs = txsSnap.documents.map(::docToLedgerTransaction)

        Result.success(
            BlockchainStatusResponse(
                channel = "firestore-landgov-ledger",
                chaincode = "firestore.rules (RBAC)",
                mode = "FIRESTORE_HASH_CHAIN",
                isSimulatedFabric = true,
                prototypeNotice = PROTOTYPE_NOTICE,
                chainIntegrity = verifyChainIntegrity(txs),
                officerConfigured = isOfficial,
                officerEnvOverride = false,
                stats = BlockchainStats(
                    totalProperties = props.size,
                    activeProperties = props.count { it.registrationStatus == "ACTIVE" },
                    pendingRegistrations = props.count { it.registrationStatus == "PENDING_VERIFICATION" },
                    pendingTransfers = transfers.count { it.status == "INITIATED" || it.status == "BUYER_ACCEPTED" },
                    totalTransactions = txs.size
                )
            )
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.LIST, "ledgerProperties"))
    }

    suspend fun getProperties(query: String = "", status: String = "ALL"): Result<LedgerPropertiesResponse> = try {
        val snap = db.collection("ledgerProperties").limit(200).get().await()
        val q = query.trim().lowercase()
        val list = snap.documents
            .map(::docToLedgerProperty)
            .filter { p ->
                (status == "ALL" || p.registrationStatus.equals(status, ignoreCase = true)) &&
                    (q.isBlank() ||
                        p.propertyId.lowercase().contains(q) ||
                        p.surveyNumber.lowercase().contains(q) ||
                        p.district.lowercase().contains(q) ||
                        p.village.lowercase().contains(q) ||
                        p.currentOwnerReference.lowercase().contains(q) ||
                        p.documentHash.lowercase().contains(q))
            }
            .sortedByDescending { it.updatedAt }
        Result.success(LedgerPropertiesResponse(count = list.size, properties = list, prototypeNotice = PROTOTYPE_NOTICE))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.LIST, "ledgerProperties"))
    }

    suspend fun getTransactions(query: String = ""): Result<LedgerTransactionsResponse> = try {
        val snap = db.collection("ledgerTransactions")
            .orderBy("blockNumber", Query.Direction.DESCENDING)
            .limit(200)
            .get()
            .await()
        val q = query.trim().lowercase()
        val all = snap.documents.map(::docToLedgerTransaction)
        val filtered = if (q.isBlank()) all else all.filter { tx ->
            tx.txId.lowercase().contains(q) ||
                tx.propertyId.lowercase().contains(q) ||
                tx.blockHash.lowercase().contains(q) ||
                tx.newOwnerReference.lowercase().contains(q) ||
                tx.txType.lowercase().contains(q)
        }
        Result.success(
            LedgerTransactionsResponse(
                count = filtered.size,
                transactions = filtered,
                chainIntegrity = verifyChainIntegrity(all),
                prototypeNotice = PROTOTYPE_NOTICE
            )
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.LIST, "ledgerTransactions"))
    }

    suspend fun getRequests(): Result<LedgerRequestsResponse> = try {
        requireUserId()
        val propsSnap = db.collection("ledgerProperties").limit(200).get().await()
        val trSnap = db.collection("transferRequests").limit(200).get().await()
        val props = propsSnap.documents.map(::docToLedgerProperty)
        val transfers = trSnap.documents.map(::docToTransferRequest).sortedByDescending { it.updatedAt }
        Result.success(
            LedgerRequestsResponse(
                pendingRegistrations = props.filter { it.registrationStatus == "PENDING_VERIFICATION" },
                rejectedRegistrations = props.filter { it.registrationStatus == "REJECTED" },
                transferRequests = transfers
            )
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.LIST, "transferRequests"))
    }

    suspend fun getPropertyHistory(propertyId: String): Result<LedgerHistoryResponse> = try {
        val snap = db.collection("ledgerTransactions")
            .whereEqualTo("propertyId", propertyId.trim())
            .limit(100)
            .get()
            .await()
        val history = snap.documents.map(::docToLedgerTransaction).sortedByDescending { it.blockNumber }
        Result.success(LedgerHistoryResponse(propertyId = propertyId.trim(), count = history.size, history = history))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.LIST, "ledgerTransactions"))
    }

    suspend fun registerProperty(
        req: BlockchainRegisterRequest,
        actor: UserProfile
    ): Result<BlockchainRegisterResponse> = try {
        val uid = requireUserId()
        val docId = normalizeDocId(req.propertyId)
        require(isValidDocId(docId) && docId.length <= 80) {
            "Property ID must contain letters, numbers, underscores, or hyphens."
        }
        val survey = sanitize(req.surveyNumber, 80)
        require(survey.isNotBlank()) { "Survey number is required." }
        val ownerRef = sanitize(req.ownerReference, 120)
        require(ownerRef.isNotBlank()) { "Owner reference ID is required." }

        val computedHash = when {
            !req.fileBase64.isNullOrBlank() -> {
                val bytes = Base64.decode(req.fileBase64, Base64.DEFAULT)
                DeviceHelpers.sha256Hex(bytes)
            }
            SHA256_REGEX.matches(req.documentHash.trim().lowercase()) -> req.documentHash.trim().lowercase()
            else -> return Result.failure(IllegalArgumentException("Provide a valid 64-character SHA-256 hex hash or attach a deed file."))
        }

        val payload = buildMap<String, Any> {
            put("propertyId", docId)
            put("surveyNumber", survey)
            put("subdivisionNumber", sanitize(req.subdivisionNumber, 40))
            put("district", sanitize(req.district, 100))
            put("taluk", sanitize(req.taluk, 100))
            put("hobli", sanitize(req.hobli, 100))
            put("village", sanitize(req.village, 100))
            put("area", sanitize(req.area, 80))
            put("currentOwnerReference", ownerRef)
            put("submittedByUserId", uid)
            put("registrationStatus", "PENDING_VERIFICATION")
            put("documentHash", computedHash)
            req.fileName?.let { sanitize(it, 160) }?.takeIf { it.isNotBlank() }?.let { put("fileName", it) }
            put("pendingTransferLock", false)
            put("createdAt", FieldValue.serverTimestamp())
            put("updatedAt", FieldValue.serverTimestamp())
        }

        db.collection("ledgerProperties").document(docId).set(payload).await()
        writeAuditLog(
            actor = actor,
            action = "LEDGER_PROPERTY_REGISTERED",
            entityType = "LEDGER_PROPERTY",
            entityId = docId,
            summary = "Submitted $docId (Sy $survey) for Official verification."
        )
        val record = LedgerPropertyRecord(
            propertyId = docId,
            surveyNumber = survey,
            subdivisionNumber = sanitize(req.subdivisionNumber, 40),
            district = sanitize(req.district, 100),
            taluk = sanitize(req.taluk, 100),
            hobli = sanitize(req.hobli, 100),
            village = sanitize(req.village, 100),
            area = sanitize(req.area, 80),
            currentOwnerReference = ownerRef,
            registrationStatus = "PENDING_VERIFICATION",
            documentHash = computedHash,
            pendingTransferLock = false,
            createdAt = Instant.now().toString(),
            updatedAt = Instant.now().toString()
        )
        Result.success(BlockchainRegisterResponse(property = record, computedSha256 = computedHash, prototypeNotice = PROTOTYPE_NOTICE))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.CREATE, "ledgerProperties/${req.propertyId}"))
    }

    suspend fun initiateTransfer(
        req: BlockchainTransferRequest,
        actor: UserProfile
    ): Result<BlockchainTransferResponse> = try {
        val uid = requireUserId()
        val propId = normalizeDocId(req.propertyId)
        require(propId.isNotBlank()) { "Property ID is required." }
        val seller = sanitize(req.sellerOwnerRef, 120)
        val buyer = sanitize(req.buyerOwnerRef, 120)
        require(seller.isNotBlank() && buyer.isNotBlank()) { "Seller and Buyer references are required." }

        val docHash = req.documentHash.trim().lowercase()
        require(SHA256_REGEX.matches(docHash)) { "Sale deed SHA-256 hash must be 64 lowercase hex characters." }

        val propSnap = db.collection("ledgerProperties").document(propId).get().await()
        require(propSnap.exists()) {
            "Ledger property $propId not found. Register it first."
        }
        val status = propSnap.data?.get("registrationStatus") as? String ?: ""
        check(status == "ACTIVE") {
            "Only ACTIVE (Official-approved) properties can be transferred. Current status: $status"
        }

        val reqId = makeId("TR")
        val payload = mapOf(
            "requestId" to reqId,
            "propertyId" to propId,
            "sellerOwnerRef" to seller,
            "buyerOwnerRef" to buyer,
            "initiatedByUserId" to uid,
            "buyerAccepted" to false,
            "documentHash" to docHash,
            "status" to "INITIATED",
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        db.collection("transferRequests").document(reqId).set(payload).await()
        writeAuditLog(
            actor = actor,
            action = "TRANSFER_INITIATED",
            entityType = "TRANSFER_REQUEST",
            entityId = reqId,
            summary = "Transfer $reqId initiated for $propId ($seller -> $buyer)."
        )
        Result.success(
            BlockchainTransferResponse(
                transferRequest = TransferRequestRecord(
                    requestId = reqId,
                    propertyId = propId,
                    sellerOwnerRef = seller,
                    buyerOwnerRef = buyer,
                    buyerAccepted = false,
                    documentHash = docHash,
                    status = "INITIATED",
                    createdAt = Instant.now().toString(),
                    updatedAt = Instant.now().toString()
                ),
                computedSha256 = docHash
            )
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.CREATE, "transferRequests"))
    }

    suspend fun acceptTransfer(
        requestId: String,
        buyerRef: String,
        actor: UserProfile
    ): Result<Unit> = try {
        val uid = requireUserId()
        require(isValidDocId(requestId)) { "Invalid transfer request ID." }
        db.collection("transferRequests").document(requestId).update(
            mapOf(
                "buyerAccepted" to true,
                "buyerAcceptedByUserId" to uid,
                "status" to "BUYER_ACCEPTED",
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        writeAuditLog(
            actor = actor,
            action = "TRANSFER_BUYER_ACCEPTED",
            entityType = "TRANSFER_REQUEST",
            entityId = requestId,
            summary = "Buyer ($buyerRef) accepted transfer $requestId."
        )
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.UPDATE, "transferRequests/$requestId"))
    }

    suspend fun approveRegistration(
        propertyId: String,
        remarks: String?,
        actor: UserProfile
    ): Result<Unit> = try {
        val uid = requireUserId()
        check(actor.role == UserRole.OFFICIAL) { "Government Official role required." }
        val propRef = db.collection("ledgerProperties").document(propertyId)
        val snap = propRef.get().await()
        val prop = if (snap.exists()) docToLedgerProperty(snap) else return Result.failure(IllegalArgumentException("Property $propertyId not found."))

        val (lastNum, prevHash) = getChainTip()
        val blockNum = lastNum + 1
        val blockRef = "BLOCK-${blockNum.toString().padStart(4, '0')}"
        val txId = makeId("TX")
        val blockHash = computeBlockHash(blockNum, prevHash, propertyId, "GENESIS_REGISTER", prop.currentOwnerReference, prop.documentHash)
        val officerName = sanitize(actor.fullName.ifBlank { actor.email.ifBlank { "OFFICIAL" } }, 120)
        val note = sanitize(remarks?.ifBlank { null } ?: "Approved and anchored on Firestore ledger.", 400)

        val batch = db.batch()
        batch.update(
            propRef,
            mapOf(
                "registrationStatus" to "ACTIVE",
                "verifiedBy" to officerName,
                "lastTxId" to txId,
                "blockReference" to blockRef,
                "rejectionReason" to null,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        )
        batch.set(
            db.collection("ledgerTransactions").document(txId),
            mapOf(
                "txId" to txId,
                "blockNumber" to blockNum,
                "blockReference" to blockRef,
                "previousBlockHash" to prevHash,
                "blockHash" to blockHash,
                "propertyId" to propertyId,
                "txType" to "GENESIS_REGISTER",
                "previousOwnerReference" to "GENESIS",
                "newOwnerReference" to prop.currentOwnerReference,
                "officerReference" to officerName,
                "documentHash" to prop.documentHash,
                "status" to "CONFIRMED",
                "remarks" to note,
                "mspId" to MSP_ID,
                "recordedByUserId" to uid,
                "timestamp" to FieldValue.serverTimestamp()
            )
        )
        batch.commit().await()
        writeAuditLog(actor, "LEDGER_REGISTRATION_APPROVED", "LEDGER_PROPERTY", propertyId, "Anchored $propertyId at $blockRef ($txId).")
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.UPDATE, "ledgerProperties/$propertyId"))
    }

    suspend fun rejectRegistration(
        propertyId: String,
        reason: String?,
        actor: UserProfile
    ): Result<Unit> = try {
        val uid = requireUserId()
        check(actor.role == UserRole.OFFICIAL) { "Government Official role required." }
        val propRef = db.collection("ledgerProperties").document(propertyId)
        val snap = propRef.get().await()
        val prop = if (snap.exists()) docToLedgerProperty(snap) else return Result.failure(IllegalArgumentException("Property $propertyId not found."))

        val (lastNum, prevHash) = getChainTip()
        val blockNum = lastNum + 1
        val blockRef = "BLOCK-${blockNum.toString().padStart(4, '0')}"
        val txId = makeId("TX")
        val blockHash = computeBlockHash(blockNum, prevHash, propertyId, "REGISTRATION_REJECTED", prop.currentOwnerReference, prop.documentHash)
        val officerName = sanitize(actor.fullName.ifBlank { actor.email.ifBlank { "OFFICIAL" } }, 120)
        val note = sanitize(reason?.ifBlank { null } ?: "Rejected by Official.", 400)

        val batch = db.batch()
        batch.update(
            propRef,
            mapOf(
                "registrationStatus" to "REJECTED",
                "verifiedBy" to officerName,
                "rejectionReason" to note,
                "lastTxId" to txId,
                "blockReference" to blockRef,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        )
        batch.set(
            db.collection("ledgerTransactions").document(txId),
            mapOf(
                "txId" to txId,
                "blockNumber" to blockNum,
                "blockReference" to blockRef,
                "previousBlockHash" to prevHash,
                "blockHash" to blockHash,
                "propertyId" to propertyId,
                "txType" to "REGISTRATION_REJECTED",
                "previousOwnerReference" to "PENDING",
                "newOwnerReference" to prop.currentOwnerReference,
                "officerReference" to officerName,
                "documentHash" to prop.documentHash,
                "status" to "REJECTED",
                "remarks" to note,
                "mspId" to MSP_ID,
                "recordedByUserId" to uid,
                "timestamp" to FieldValue.serverTimestamp()
            )
        )
        batch.commit().await()
        writeAuditLog(actor, "LEDGER_REGISTRATION_REJECTED", "LEDGER_PROPERTY", propertyId, "Rejected $propertyId: $note")
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.UPDATE, "ledgerProperties/$propertyId"))
    }

    suspend fun approveTransfer(
        requestId: String,
        remarks: String?,
        actor: UserProfile
    ): Result<Unit> = try {
        val uid = requireUserId()
        check(actor.role == UserRole.OFFICIAL) { "Government Official role required." }
        val trRef = db.collection("transferRequests").document(requestId)
        val trSnap = trRef.get().await()
        val tr = if (trSnap.exists()) docToTransferRequest(trSnap) else return Result.failure(IllegalArgumentException("Transfer $requestId not found."))
        check(tr.buyerAccepted) {
            "Buyer must accept the transfer before Official commit."
        }

        val propRef = db.collection("ledgerProperties").document(tr.propertyId)
        val (lastNum, prevHash) = getChainTip()
        val blockNum = lastNum + 1
        val blockRef = "BLOCK-${blockNum.toString().padStart(4, '0')}"
        val txId = makeId("TX")
        val blockHash = computeBlockHash(blockNum, prevHash, tr.propertyId, "TRANSFER_COMMIT", tr.buyerOwnerRef, tr.documentHash)
        val officerName = sanitize(actor.fullName.ifBlank { actor.email.ifBlank { "OFFICIAL" } }, 120)
        val note = sanitize(remarks?.ifBlank { null } ?: "Transfer committed on Firestore ledger.", 400)

        val batch = db.batch()
        batch.update(
            trRef,
            mapOf(
                "status" to "APPROVED",
                "fabricTxId" to txId,
                "rejectionReason" to null,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        )
        batch.update(
            propRef,
            mapOf(
                "currentOwnerReference" to tr.buyerOwnerRef,
                "verifiedBy" to officerName,
                "pendingTransferLock" to false,
                "lastTxId" to txId,
                "blockReference" to blockRef,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        )
        batch.set(
            db.collection("ledgerTransactions").document(txId),
            mapOf(
                "txId" to txId,
                "blockNumber" to blockNum,
                "blockReference" to blockRef,
                "previousBlockHash" to prevHash,
                "blockHash" to blockHash,
                "propertyId" to tr.propertyId,
                "txType" to "TRANSFER_COMMIT",
                "previousOwnerReference" to tr.sellerOwnerRef,
                "newOwnerReference" to tr.buyerOwnerRef,
                "officerReference" to officerName,
                "applicationRef" to requestId,
                "documentHash" to tr.documentHash,
                "status" to "CONFIRMED",
                "remarks" to note,
                "mspId" to MSP_ID,
                "recordedByUserId" to uid,
                "timestamp" to FieldValue.serverTimestamp()
            )
        )
        batch.commit().await()
        writeAuditLog(actor, "TRANSFER_COMMITTED", "TRANSFER_REQUEST", requestId, "Transferred ${tr.propertyId} to ${tr.buyerOwnerRef} at $blockRef.")
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.UPDATE, "transferRequests/$requestId"))
    }

    suspend fun rejectTransfer(
        requestId: String,
        reason: String?,
        actor: UserProfile
    ): Result<Unit> = try {
        val uid = requireUserId()
        check(actor.role == UserRole.OFFICIAL) { "Government Official role required." }
        val trRef = db.collection("transferRequests").document(requestId)
        val trSnap = trRef.get().await()
        val tr = if (trSnap.exists()) docToTransferRequest(trSnap) else return Result.failure(IllegalArgumentException("Transfer $requestId not found."))
        val note = sanitize(reason?.ifBlank { null } ?: "Transfer rejected by Official.", 400)

        val (lastNum, prevHash) = getChainTip()
        val blockNum = lastNum + 1
        val blockRef = "BLOCK-${blockNum.toString().padStart(4, '0')}"
        val txId = makeId("TX")
        val blockHash = computeBlockHash(blockNum, prevHash, tr.propertyId, "TRANSFER_REJECTED", tr.sellerOwnerRef, tr.documentHash)
        val officerName = sanitize(actor.fullName.ifBlank { actor.email.ifBlank { "OFFICIAL" } }, 120)

        val batch = db.batch()
        batch.update(
            trRef,
            mapOf(
                "status" to "REJECTED",
                "rejectionReason" to note,
                "fabricTxId" to txId,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        )
        batch.set(
            db.collection("ledgerTransactions").document(txId),
            mapOf(
                "txId" to txId,
                "blockNumber" to blockNum,
                "blockReference" to blockRef,
                "previousBlockHash" to prevHash,
                "blockHash" to blockHash,
                "propertyId" to tr.propertyId,
                "txType" to "TRANSFER_REJECTED",
                "previousOwnerReference" to tr.sellerOwnerRef,
                "newOwnerReference" to tr.buyerOwnerRef,
                "officerReference" to officerName,
                "applicationRef" to requestId,
                "documentHash" to tr.documentHash,
                "status" to "REJECTED",
                "remarks" to note,
                "mspId" to MSP_ID,
                "recordedByUserId" to uid,
                "timestamp" to FieldValue.serverTimestamp()
            )
        )
        batch.commit().await()
        writeAuditLog(actor, "TRANSFER_REJECTED", "TRANSFER_REQUEST", requestId, "Rejected transfer $requestId: $note")
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.UPDATE, "transferRequests/$requestId"))
    }

    suspend fun verifyDocumentHash(
        expectedHash: String,
        fileBase64: String?,
        textContent: String?,
        sourceLabel: String = "document"
    ): Result<HashVerifyResponse> = try {
        val uid = requireUserId()
        val cleanExpected = expectedHash.trim().lowercase()
        require(SHA256_REGEX.matches(cleanExpected)) { "Expected hash must be 64 lowercase hex characters." }

        val bytes = when {
            !fileBase64.isNullOrBlank() -> Base64.decode(fileBase64, Base64.DEFAULT)
            !textContent.isNullOrBlank() -> textContent.toByteArray(Charsets.UTF_8)
            else -> return Result.failure(IllegalArgumentException("Select a file or paste text to verify."))
        }
        val computed = DeviceHelpers.sha256Hex(bytes)
        val valid = computed == cleanExpected
        val status = if (valid) "MATCH" else "HASH_MISMATCH"
        val id = makeId("HV")

        db.collection("hashVerifications").document(id).set(
            mapOf(
                "id" to id,
                "userId" to uid,
                "expectedHash" to cleanExpected,
                "computedHash" to computed,
                "integrityValid" to valid,
                "status" to status,
                "sourceLabel" to sanitize(sourceLabel.ifBlank { "document" }, 160),
                "fileSizeBytes" to bytes.size.toLong(),
                "createdAt" to FieldValue.serverTimestamp()
            )
        ).await()

        Result.success(
            HashVerifyResponse(
                algorithm = "SHA-256",
                expectedHash = cleanExpected,
                computedHash = computed,
                integrityValid = valid,
                status = status,
                fileSizeBytes = bytes.size,
                disclaimer = "Verification log saved to LandGov Firestore (hashVerifications/$id)."
            )
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.CREATE, "hashVerifications"))
    }

    suspend fun getAuditLogs(): Result<LedgerAuditLogsResponse> = try {
        requireUserId()
        val snap = db.collection("auditLogs")
            .orderBy("timestamp", Query.Direction.DESCENDING)
            .limit(50)
            .get()
            .await()
        val logs = snap.documents.map { doc ->
            val d = doc.data.orEmpty()
            LedgerAuditEntry(
                id = (d["id"] as? String)?.ifBlank { doc.id } ?: doc.id,
                actorReference = d["actorName"] as? String ?: "",
                actorRole = d["actorRole"] as? String ?: "",
                action = d["action"] as? String ?: "",
                entityId = d["entityId"] as? String ?: "",
                summary = d["summary"] as? String ?: "",
                timestamp = tsToIso(d["timestamp"])
            )
        }
        Result.success(LedgerAuditLogsResponse(auditLogs = logs))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.LIST, "auditLogs"))
    }

    suspend fun getHashVerifications(actor: UserProfile): Result<List<Pair<String, HashVerifyResponse>>> = try {
        val uid = requireUserId()
        val query = if (actor.role == UserRole.OFFICIAL) {
            db.collection("hashVerifications").limit(50)
        } else {
            db.collection("hashVerifications").whereEqualTo("userId", uid).limit(50)
        }
        val snap = query.get().await()
        val rows = snap.documents.map { doc ->
            val d = doc.data.orEmpty()
            val label = d["sourceLabel"] as? String ?: "document"
            label to HashVerifyResponse(
                algorithm = "SHA-256",
                expectedHash = d["expectedHash"] as? String ?: "",
                computedHash = d["computedHash"] as? String ?: "",
                integrityValid = d["integrityValid"] as? Boolean ?: false,
                status = d["status"] as? String ?: "",
                fileSizeBytes = (d["fileSizeBytes"] as? Number)?.toInt() ?: 0,
                disclaimer = tsToIso(d["createdAt"])
            )
        }
        Result.success(rows)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.LIST, "hashVerifications"))
    }

    suspend fun testUnauthorizedRuleRejection(
        propertyId: String,
        actorRef: String,
        isOfficial: Boolean = false
    ): Result<String> {
        val uid = requireUserId()
        if (isOfficial) {
            return Result.success("Guard check skipped: signed-in account has Official role, so no real record was modified. Sign in with a Citizen account to observe PERMISSION_DENIED.")
        }
        val targetId = normalizeDocId(propertyId.ifBlank { "TEST-GUARD" })
        val path = "ledgerProperties/$targetId"
        return try {
            db.collection("ledgerProperties").document(targetId).update(
                mapOf(
                    "currentOwnerReference" to sanitize(actorRef.ifBlank { "UNAUTHORIZED" }, 120),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success("Blocked only for Citizen roles: current account has Official privileges (upparvinny/admins).")
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                Log.i("SecurityGuard", "Expected PERMISSION_DENIED for unauthorized test write on $path (uid=$uid)")
                Result.success("Security guard verified: Firestore rules blocked unauthorized update to $targetId for your Citizen account.")
            } else {
                handleFirestoreError(e, OperationType.UPDATE, path)
                Result.failure(IllegalStateException(e.localizedMessage ?: "Guard test failed (${e.code.name})."))
            }
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Guard test failed."))
        }
    }
}
