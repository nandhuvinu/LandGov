package com.landgov.app.data.remote

import android.content.Context
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.snapshots
import com.landgov.app.R
import com.landgov.app.data.auth.RegistrationProfileOverrides
import com.landgov.app.data.gis.LatLngPoint
import com.landgov.app.data.model.*
import com.landgov.app.data.seed.KarnatakaSeedData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import android.util.Base64
import com.landgov.app.data.device.DeviceHelpers
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID

class FirestoreLandGovRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
    private val appContext: Context? = null
) {
    constructor(context: Context) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        auth = Firebase.auth,
        appContext = context.applicationContext
    )

    companion object {
        const val SANDBOX_SOURCE = "LandGov Illustrative Sandbox (Non-Official Sample)"
        const val ADMIN_EMAIL = "upparvinny@gmail.com"
        private val VALID_ID_REGEX = Regex("^[a-zA-Z0-9_\\-]+$")
    }

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        require(!uid.isNullOrBlank()) { "Google Sign-In is required to access LandGov records." }
        return uid
    }

    private fun makeId(prefix: String): String =
        "$prefix-${UUID.randomUUID().toString().take(8).uppercase()}"

    private fun sanitizeText(raw: String, maxLen: Int): String =
        raw.trim().take(maxLen)

    private fun isValidDocId(id: String): Boolean =
        id.length in 1..128 && VALID_ID_REGEX.matches(id)

    private fun tsToIso(value: Any?): String = when (value) {
        is Timestamp -> value.toDate().toInstant().toString()
        is String -> value.ifBlank { Instant.now().toString() }
        else -> Instant.now().toString()
    }

    private fun docToLandRecord(
        doc: DocumentSnapshot,
        ownershipAccess: OwnershipAccess = OwnershipAccess()
    ): LandRecord {
        val data = doc.data.orEmpty()
        val id = (data["id"] as? String)?.ifBlank { doc.id } ?: doc.id
        val centroidMap = data["centroid"] as? Map<*, *>
        val centroid = LatLngPoint(
            lat = (centroidMap?.get("lat") as? Number)?.toDouble() ?: 13.099,
            lng = (centroidMap?.get("lng") as? Number)?.toDouble() ?: 77.597
        )
        val rawBoundary = data["boundaryPoints"] as? List<*> ?: emptyList<Any>()
        val boundaryPoints = rawBoundary.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val lat = (m["lat"] as? Number)?.toDouble() ?: return@mapNotNull null
            val lng = (m["lng"] as? Number)?.toDouble() ?: return@mapNotNull null
            LatLngPoint(lat = lat, lng = lng)
        }
        val tsEstimate = doc.getTimestamp(
            "updatedAt",
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
        )
        return LandRecord(
            id = id,
            surveyNumber = data["surveyNumber"] as? String ?: "",
            propertyId = data["propertyId"] as? String ?: "",
            ownerName = data["ownerName"] as? String,
            areaSqMeters = (data["areaSqMeters"] as? Number)?.toDouble() ?: 0.0,
            areaDisplay = data["areaDisplay"] as? String ?: "",
            village = data["village"] as? String ?: "",
            taluk = data["taluk"] as? String ?: "",
            district = data["district"] as? String ?: "",
            state = data["state"] as? String ?: "Karnataka",
            landUse = parseEnumOrDefault(data["landUse"] as? String, LandUseCategory.RESIDENTIAL),
            verificationStatus = parseEnumOrDefault(
                data["verificationStatus"] as? String,
                VerificationStatus.PENDING
            ),
            disputeStatus = parseEnumOrDefault(data["disputeStatus"] as? String, DisputeStatus.NONE),
            restrictionNote = data["restrictionNote"] as? String,
            centroid = centroid,
            boundaryPoints = boundaryPoints,
            boundarySummary = data["boundarySummary"] as? String ?: "",
            lastUpdatedAt = data["lastUpdatedAt"] as? String ?: tsToIso(tsEstimate),
            dataSource = data["dataSource"] as? String ?: SANDBOX_SOURCE,
            isIllustrativeSample = data["isIllustrativeSample"] as? Boolean ?: true,
            ownershipAccess = ownershipAccess
        )
    }

    private fun parseOwnershipEntries(raw: Any?): List<OwnershipEntry> {
        val list = raw as? List<*> ?: return emptyList()
        return list.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            OwnershipEntry(
                ownerName = m["ownerName"] as? String ?: "",
                sharePercentage = (m["sharePercentage"] as? Number)?.toDouble() ?: 100.0,
                acquiredDate = m["acquiredDate"] as? String ?: "",
                deedReference = m["deedReference"] as? String ?: "",
                remarks = m["remarks"] as? String ?: ""
            )
        }
    }

    private fun docToLandDocument(doc: DocumentSnapshot): LandDocument {
        val d = doc.data.orEmpty()
        val rawHistory = d["history"] as? List<*> ?: emptyList<Any>()
        val history = rawHistory.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            DocumentHistoryEntry(
                action = m["action"] as? String ?: "",
                actor = m["actor"] as? String ?: "",
                timestamp = m["timestamp"] as? String ?: "",
                note = m["note"] as? String
            )
        }
        return LandDocument(
            id = (d["id"] as? String)?.ifBlank { doc.id } ?: doc.id,
            propertyId = d["propertyId"] as? String ?: "",
            surveyNumber = d["surveyNumber"] as? String ?: "",
            title = d["title"] as? String ?: "",
            documentType = parseEnumOrDefault(d["documentType"] as? String, DocumentType.OTHER),
            mimeType = d["mimeType"] as? String ?: "application/pdf",
            fileSizeBytes = (d["fileSizeBytes"] as? Number)?.toLong() ?: 0L,
            originalFileName = d["originalFileName"] as? String ?: "",
            uploadedByUserId = d["uploadedByUserId"] as? String ?: "",
            uploadedByName = d["uploadedByName"] as? String ?: "",
            verificationStatus = parseEnumOrDefault(
                d["verificationStatus"] as? String,
                VerificationStatus.PENDING
            ),
            reviewNotes = d["reviewNotes"] as? String,
            uploadedAt = d["uploadedAt"] as? String ?: "",
            reviewedAt = d["reviewedAt"] as? String,
            history = history,
            hasFileContent = d["hasFileContent"] as? Boolean ?: false,
            chunkCount = (d["chunkCount"] as? Number)?.toInt() ?: 0,
            fileSha256 = d["fileSha256"] as? String
        )
    }

    private fun docToApplication(doc: DocumentSnapshot): LandApplication {
        val d = doc.data.orEmpty()
        val tsEstimate = doc.getTimestamp(
            "updatedAt",
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
        )
        val rawTimeline = d["timeline"] as? List<*> ?: emptyList<Any>()
        val timeline = rawTimeline.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            ApplicationTimelineEntry(
                status = parseEnumOrDefault(m["status"] as? String, WorkflowStatus.SUBMITTED),
                note = m["note"] as? String ?: "",
                actor = m["actor"] as? String ?: "",
                timestamp = m["timestamp"] as? String ?: ""
            )
        }
        return LandApplication(
            id = (d["id"] as? String)?.ifBlank { doc.id } ?: doc.id,
            applicantUserId = d["applicantUserId"] as? String ?: "",
            applicantName = d["applicantName"] as? String ?: "",
            propertyId = d["propertyId"] as? String ?: "",
            surveyNumber = d["surveyNumber"] as? String ?: "",
            applicationType = parseEnumOrDefault(
                d["applicationType"] as? String,
                ApplicationType.RECORD_CORRECTION
            ),
            description = d["description"] as? String ?: "",
            status = parseEnumOrDefault(d["status"] as? String, WorkflowStatus.SUBMITTED),
            officialRemarks = d["officialRemarks"] as? String,
            submittedAt = d["submittedAt"] as? String ?: "",
            updatedAt = tsToIso(tsEstimate),
            timeline = timeline
        )
    }

    private fun docToComplaint(doc: DocumentSnapshot): LandComplaint {
        val d = doc.data.orEmpty()
        val tsEstimate = doc.getTimestamp(
            "updatedAt",
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
        )
        return LandComplaint(
            id = (d["id"] as? String)?.ifBlank { doc.id } ?: doc.id,
            complainantUserId = d["complainantUserId"] as? String ?: "",
            complainantName = d["complainantName"] as? String ?: "",
            propertyId = d["propertyId"] as? String ?: "",
            surveyNumber = d["surveyNumber"] as? String ?: "",
            category = parseEnumOrDefault(
                d["category"] as? String,
                ComplaintCategory.BOUNDARY_DISPUTE
            ),
            subject = d["subject"] as? String ?: "",
            description = d["description"] as? String ?: "",
            status = parseEnumOrDefault(d["status"] as? String, WorkflowStatus.SUBMITTED),
            resolutionNotes = d["resolutionNotes"] as? String,
            submittedAt = d["submittedAt"] as? String ?: "",
            updatedAt = tsToIso(tsEstimate)
        )
    }

    private suspend fun writeAuditLog(
        actor: UserProfile,
        action: String,
        entityType: String,
        entityId: String,
        summary: String
    ) {
        val id = "audit-${UUID.randomUUID().toString().take(8)}"
        val path = "auditLogs/$id"
        try {
            val safeRole = if (actor.role == UserRole.OFFICIAL) {
                UserRole.OFFICIAL.name
            } else {
                UserRole.CITIZEN.name
            }
            db.collection("auditLogs").document(id).set(
                mapOf(
                    "id" to id,
                    "actorUserId" to actor.id,
                    "actorName" to sanitizeText(actor.fullName.ifBlank { "LandGov User" }, 120),
                    "actorRole" to safeRole,
                    "action" to sanitizeText(action, 80),
                    "entityType" to sanitizeText(entityType, 60),
                    "entityId" to sanitizeText(entityId, 128),
                    "summary" to sanitizeText(summary, 400),
                    "timestamp" to FieldValue.serverTimestamp()
                )
            ).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Log structured context without masking an already-committed primary write
            handleFirestoreError(e, OperationType.CREATE, path)
        }
    }

    private fun hashSecurityAnswer(uid: String, answer: String): String {
        val normalized = "$uid:${answer.trim().lowercase()}"
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    suspend fun syncUserOnSignIn(
        fbUser: FirebaseUser,
        overrides: RegistrationProfileOverrides? = null
    ): Result<UserProfile> = try {
        val uid = fbUser.uid
        require(uid.isNotBlank()) { "Authenticated user UID is missing." }
        fbUser.getIdToken(false).await()

        val email = (fbUser.email ?: "unknown@example.com").trim().lowercase()
        val rawName = sanitizeText(
            overrides?.fullName?.takeIf { it.isNotBlank() }
                ?: fbUser.displayName
                ?: email.substringBefore('@').ifBlank { "LandGov User" },
            120
        )
        val safeFullName = if (rawName.length >= 2) rawName else "LandGov User"
        val safeEmail = sanitizeText(email, 160)
        val safePhone = sanitizeText(overrides?.phone ?: fbUser.phoneNumber ?: "", 30)
        val safeQuestion = overrides?.securityQuestion?.let { sanitizeText(it, 160) }?.takeIf { it.isNotBlank() }
        val safeAnswerHash = if (safeQuestion != null && !overrides?.securityAnswer.isNullOrBlank()) {
            hashSecurityAnswer(uid, overrides!!.securityAnswer!!)
        } else {
            null
        }

        val profileRef = db.collection("users").document(uid)
        val privateRef = profileRef.collection("private").document("info")
        val adminRef = db.collection("admins").document(uid)

        val profile = db.runTransaction { tx ->
            val profileSnap = tx.get(profileRef)
            val privateSnap = tx.get(privateRef)
            val adminSnap = tx.get(adminRef)

            var createdAt = Instant.now().toString()
            var resolvedName = safeFullName
            var pendingOfficialRequest = false
            var profileRole = UserRole.CITIZEN

            if (!profileSnap.exists()) {
                tx.set(
                    profileRef,
                    mapOf(
                        "uid" to uid,
                        "fullName" to safeFullName,
                        "role" to UserRole.CITIZEN.name,
                        "pendingOfficialRequest" to false,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                val data = profileSnap.data.orEmpty()
                val estCreated = profileSnap.getTimestamp(
                    "createdAt",
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                createdAt = tsToIso(estCreated)
                val existingName = (data["fullName"] as? String).orEmpty()
                val overrideName = overrides?.fullName?.let { sanitizeText(it, 120) }?.takeIf { it.length >= 2 }
                resolvedName = overrideName ?: existingName.ifBlank { safeFullName }
                pendingOfficialRequest = data["pendingOfficialRequest"] as? Boolean ?: false
                if (data["role"] as? String == UserRole.OFFICIAL.name) {
                    profileRole = UserRole.OFFICIAL
                }
                if (overrideName != null && overrideName != existingName && fbUser.isEmailVerified) {
                    tx.update(
                        profileRef,
                        mapOf(
                            "fullName" to overrideName,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }

            if (!privateSnap.exists()) {
                val privPayload = buildMap<String, Any> {
                    put("uid", uid)
                    put("email", safeEmail)
                    put("phone", safePhone)
                    put("emailVerified", fbUser.isEmailVerified)
                    if (safeQuestion != null) put("securityQuestion", safeQuestion)
                    if (safeAnswerHash != null) put("securityAnswerHash", safeAnswerHash)
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                tx.set(privateRef, privPayload)
            } else if (fbUser.isEmailVerified && (overrides != null)) {
                val privDataExisting = privateSnap.data.orEmpty()
                val nextPhone = overrides.phone?.let { sanitizeText(it, 30) }
                    ?.takeIf { it.isNotBlank() }
                    ?: (privDataExisting["phone"] as? String).orEmpty()
                val nextQuestion = safeQuestion ?: (privDataExisting["securityQuestion"] as? String)
                val nextAnswerHash = safeAnswerHash ?: (privDataExisting["securityAnswerHash"] as? String)
                val updateMap = buildMap<String, Any> {
                    put("email", safeEmail)
                    put("phone", nextPhone)
                    put("emailVerified", fbUser.isEmailVerified)
                    if (!nextQuestion.isNullOrBlank()) put("securityQuestion", nextQuestion)
                    if (!nextAnswerHash.isNullOrBlank()) put("securityAnswerHash", nextAnswerHash)
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                tx.update(privateRef, updateMap)
            }

            val isOfficial = fbUser.isEmailVerified && (email == ADMIN_EMAIL || adminSnap.exists())

            val privData = privateSnap.data
            val resolvedQuestion = safeQuestion ?: (privData?.get("securityQuestion") as? String).orEmpty()
            val resolvedHasAnswer = !safeAnswerHash.isNullOrBlank() ||
                !(privData?.get("securityAnswerHash") as? String).isNullOrBlank()

            UserProfile(
                id = uid,
                fullName = resolvedName,
                email = (privData?.get("email") as? String) ?: safeEmail,
                phone = safePhone.ifBlank { (privData?.get("phone") as? String).orEmpty() },
                role = if (isOfficial) UserRole.OFFICIAL else UserRole.CITIZEN,
                emailVerified = fbUser.isEmailVerified,
                pendingOfficialRequest = pendingOfficialRequest,
                securityQuestion = resolvedQuestion,
                hasSecurityAnswer = resolvedHasAnswer,
                createdAt = createdAt
            )
        }.await()

        Result.success(profile)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.WRITE, "users/${fbUser.uid}"))
    }

    suspend fun requestOfficialRole(user: UserProfile): Result<UserProfile> {
        val uid = requireUserId()
        check(uid == user.id) { "Signed-in user mismatch." }
        val path = "users/$uid"
        return try {
            db.collection("users").document(uid).update(
                mapOf(
                    "pendingOfficialRequest" to true,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            writeAuditLog(
                actor = user,
                action = "OFFICIAL_ROLE_REQUESTED",
                entityType = "USER",
                entityId = uid,
                summary = "Requested Government Official role approval for ${user.email}"
            )
            Result.success(user.copy(pendingOfficialRequest = true))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(handleFirestoreError(e, OperationType.UPDATE, path))
        }
    }

    suspend fun updatePrivateProfile(
        user: UserProfile,
        newPhone: String,
        securityQuestion: String?,
        securityAnswer: String?
    ): Result<UserProfile> {
        val uid = requireUserId()
        check(uid == user.id) { "Signed-in user mismatch." }
        val fbUser = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in."))
        val cleanPhone = sanitizeText(newPhone, 30)
        val cleanQuestion = securityQuestion?.let { sanitizeText(it, 160) }?.takeIf { it.isNotBlank() }
        val cleanAnswer = securityAnswer?.trim()?.takeIf { it.isNotBlank() }
        if (cleanQuestion != null && cleanAnswer == null && !user.hasSecurityAnswer) {
            return Result.failure(IllegalArgumentException("Please provide a security answer (min 2 characters)."))
        }
        if (cleanAnswer != null && cleanAnswer.length < 2) {
            return Result.failure(IllegalArgumentException("Security answer must be at least 2 characters."))
        }

        val privateRef = db.collection("users").document(uid).collection("private").document("info")
        val path = "users/$uid/private/info"
        return try {
            val updated = db.runTransaction { tx ->
                val snap = tx.get(privateRef)
                val existingData = snap.data.orEmpty()
                val existingAnswerHash = existingData["securityAnswerHash"] as? String
                val nextAnswerHash = when {
                    cleanQuestion == null -> null
                    cleanAnswer != null -> hashSecurityAnswer(uid, cleanAnswer)
                    else -> existingAnswerHash
                }
                val emailValue = (existingData["email"] as? String)?.ifBlank { null }
                    ?: sanitizeText(user.email.ifBlank { fbUser.email ?: "unknown@example.com" }, 160)

                val payload = buildMap<String, Any> {
                    put("uid", uid)
                    put("email", emailValue)
                    put("phone", cleanPhone)
                    put("emailVerified", fbUser.isEmailVerified)
                    if (cleanQuestion != null) {
                        put("securityQuestion", cleanQuestion)
                    }
                    if (!nextAnswerHash.isNullOrBlank()) {
                        put("securityAnswerHash", nextAnswerHash)
                    }
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                if (!snap.exists()) {
                    tx.set(privateRef, payload)
                } else {
                    val updateOnly = HashMap<String, Any>(payload.filterKeys { it != "uid" })
                    if (cleanQuestion == null) {
                        updateOnly["securityQuestion"] = FieldValue.delete()
                        updateOnly["securityAnswerHash"] = FieldValue.delete()
                    }
                    tx.update(privateRef, updateOnly)
                }
                user.copy(
                    phone = cleanPhone,
                    securityQuestion = cleanQuestion.orEmpty(),
                    hasSecurityAnswer = !nextAnswerHash.isNullOrBlank()
                )
            }.await()
            Result.success(updated)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(handleFirestoreError(e, OperationType.UPDATE, path))
        }
    }

    suspend fun updateDisplayName(user: UserProfile, newFullName: String): Result<UserProfile> {
        val uid = requireUserId()
        check(uid == user.id) { "Signed-in user mismatch." }
        val cleanName = sanitizeText(newFullName, 120)
        require(cleanName.length in 2..120) { "Full name must be between 2 and 120 characters." }
        val path = "users/$uid"
        return try {
            db.collection("users").document(uid).update(
                mapOf(
                    "fullName" to cleanName,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(user.copy(fullName = cleanName))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(handleFirestoreError(e, OperationType.UPDATE, path))
        }
    }

    fun observeLandRecords(pageLimit: Long = 100L): Flow<List<LandRecord>> =
        db.collection("landRecords")
            .limit(pageLimit)
            .snapshots()
            .map { snapshot ->
                snapshot.documents.map { docToLandRecord(it) }.sortedBy { it.id }
            }

    suspend fun listLandRecords(pageLimit: Long = 100L): Result<List<LandRecord>> = try {
        val snap = db.collection("landRecords").limit(pageLimit).get().await()
        val list = snap.documents.map { docToLandRecord(it) }.sortedBy { it.id }
        Result.success(list)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.LIST, "landRecords"))
    }

    suspend fun getLandRecord(idOrPropertyId: String, viewer: UserProfile?): Result<LandRecord> {
        val cleanRef = idOrPropertyId.trim()
        val path = "landRecords/$cleanRef"
        if (cleanRef.isEmpty()) {
            return Result.failure(IllegalArgumentException("Please enter a Survey Number or Property ID."))
        }
        return try {
            var doc: DocumentSnapshot? = if (isValidDocId(cleanRef)) {
                db.collection("landRecords").document(cleanRef).get().await().takeIf { it.exists() }
            } else {
                null
            }
            if (doc == null) {
                val byProp = db.collection("landRecords")
                    .whereEqualTo("propertyId", cleanRef)
                    .limit(1)
                    .get()
                    .await()
                if (!byProp.isEmpty) {
                    doc = byProp.documents.first()
                }
            }
            if (doc == null) {
                val bySurvey = db.collection("landRecords")
                    .whereEqualTo("surveyNumber", cleanRef)
                    .limit(1)
                    .get()
                    .await()
                if (!bySurvey.isEmpty) {
                    doc = bySurvey.documents.first()
                }
            }
            if (doc == null) {
                val norm = cleanRef.lowercase()
                val allSnap = db.collection("landRecords").limit(100L).get().await()
                doc = allSnap.documents.firstOrNull { d ->
                    val data = d.data.orEmpty()
                    d.id.equals(cleanRef, ignoreCase = true) ||
                        (data["propertyId"] as? String)?.trim()?.lowercase() == norm ||
                        (data["surveyNumber"] as? String)?.trim()?.lowercase() == norm
                }
            }
            if (doc == null || !doc.exists()) {
                return Result.failure(IllegalStateException("Land record not found."))
            }
            val recordId = (doc.data?.get("id") as? String)?.ifBlank { doc.id } ?: doc.id
            var ownershipAccess = OwnershipAccess(
                authorized = false,
                reason = if (viewer != null) {
                    "Private titleholder and transaction records are restricted to authorized owners and verified Government Officials."
                } else {
                    "Sign in with an authorized account or Government Official role to view ownership records."
                }
            )

            if (viewer != null && isValidDocId(recordId)) {
                try {
                    val ownSnap = db.collection("landRecords")
                        .document(recordId)
                        .collection("ownership")
                        .document("details")
                        .get()
                        .await()
                    if (ownSnap.exists()) {
                        val ownData = ownSnap.data.orEmpty()
                        ownershipAccess = OwnershipAccess(
                            authorized = true,
                            currentOwners = parseOwnershipEntries(ownData["currentOwners"]),
                            transactionHistory = parseOwnershipEntries(ownData["transactionHistory"])
                        )
                    }
                } catch (_: Exception) {
                    // Ownership subcollection is strictly gated by Firestore rules; surface default unauthorized notice
                }
            }

            Result.success(docToLandRecord(doc, ownershipAccess))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(handleFirestoreError(e, OperationType.GET, path))
        }
    }

    private suspend fun lookupPublicLandRecord(rawRef: String): DocumentSnapshot? {
        val cleanRef = rawRef.trim()
        if (cleanRef.isEmpty()) return null
        if (isValidDocId(cleanRef)) {
            val direct = db.collection("landRecords").document(cleanRef).get().await()
            if (direct.exists()) return direct
        }
        val byProp = db.collection("landRecords")
            .whereEqualTo("propertyId", cleanRef)
            .limit(1)
            .get()
            .await()
        if (!byProp.isEmpty) return byProp.documents.first()
        val bySurvey = db.collection("landRecords")
            .whereEqualTo("surveyNumber", cleanRef)
            .limit(1)
            .get()
            .await()
        if (!bySurvey.isEmpty) return bySurvey.documents.first()
        val norm = cleanRef.lowercase()
        val allSnap = db.collection("landRecords").limit(100L).get().await()
        return allSnap.documents.firstOrNull { d ->
            val data = d.data.orEmpty()
            d.id.equals(cleanRef, ignoreCase = true) ||
                (data["propertyId"] as? String)?.trim()?.lowercase() == norm ||
                (data["surveyNumber"] as? String)?.trim()?.lowercase() == norm
        }
    }

    private suspend fun resolveParcelIds(rawRef: String): Pair<String, String> {
        val cleanRef = sanitizeText(rawRef, 80)
        require(cleanRef.isNotBlank()) { "Please enter a Property ID or Survey Number." }
        val matchedData = try {
            lookupPublicLandRecord(cleanRef)?.data
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        return if (matchedData != null) {
            sanitizeText((matchedData["propertyId"] as? String)?.ifBlank { cleanRef } ?: cleanRef, 80) to
                sanitizeText((matchedData["surveyNumber"] as? String)?.ifBlank { cleanRef } ?: cleanRef, 80)
        } else {
            cleanRef to cleanRef
        }
    }

    suspend fun verifyOwnership(
        surveyOrPropertyId: String,
        viewer: UserProfile
    ): Result<OwnershipVerificationResult> = try {
        requireUserId()
        val queryRef = sanitizeText(surveyOrPropertyId, 100)
        require(queryRef.isNotBlank()) { "Please enter a Survey Number or Property ID." }

        val records = listLandRecords(100L).getOrThrow()
        val norm = queryRef.lowercase()
        val match = records.firstOrNull {
            it.surveyNumber.lowercase() == norm ||
                it.propertyId.lowercase() == norm ||
                it.id.lowercase() == norm
        }

        val requestId = makeId("VER")
        val nowIso = Instant.now().toString()

        if (match == null) {
            writeVerificationLog(
                actor = viewer,
                queryText = queryRef,
                propertyId = "UNAVAILABLE",
                surveyNumber = queryRef,
                status = VerificationStatus.UNAVAILABLE,
                sourceAuthority = "External State Land Registry API Not Connected (Firestore Sandbox)",
                authorized = false
            )
            writeAuditLog(
                actor = viewer,
                action = "OWNERSHIP_VERIFICATION_QUERY",
                entityType = "PARCEL",
                entityId = queryRef,
                summary = "Verification lookup for \"$queryRef\" returned UNAVAILABLE."
            )
            Result.success(
                OwnershipVerificationResult(
                    requestId = requestId,
                    surveyNumber = queryRef,
                    propertyId = "UNAVAILABLE",
                    status = VerificationStatus.UNAVAILABLE,
                    sourceAuthority = "External State Land Registry API Not Connected (Firestore Sandbox)",
                    checkedAt = nowIso,
                    lastUpdatedAt = null,
                    message = "No matching record was found in the Firestore sandbox registry, and no external government cadastral API is connected.",
                    legalDisclaimer = "User-submitted identifiers or documents do not establish legal ownership.",
                    authorized = false
                )
            )
        } else {
            val detailed = getLandRecord(match.id, viewer).getOrThrow()
            writeVerificationLog(
                actor = viewer,
                queryText = queryRef,
                propertyId = match.propertyId,
                surveyNumber = match.surveyNumber,
                status = match.verificationStatus,
                sourceAuthority = match.dataSource,
                authorized = detailed.ownershipAccess.authorized
            )
            writeAuditLog(
                actor = viewer,
                action = "OWNERSHIP_VERIFICATION_QUERY",
                entityType = "LAND_RECORD",
                entityId = match.id,
                summary = "Verification lookup for ${match.propertyId} (${match.surveyNumber}) -> ${match.verificationStatus}"
            )
            val statusMsg = when (match.verificationStatus) {
                VerificationStatus.VERIFIED -> "Record status is VERIFIED in the LandGov Firestore sandbox database."
                VerificationStatus.PENDING -> "Record verification is currently PENDING official review."
                VerificationStatus.REJECTED -> "Record verification was REJECTED due to an active discrepancy or dispute flag."
                VerificationStatus.UNAVAILABLE -> "Record verification is currently unavailable."
            }
            Result.success(
                OwnershipVerificationResult(
                    requestId = requestId,
                    surveyNumber = match.surveyNumber,
                    propertyId = match.propertyId,
                    status = match.verificationStatus,
                    sourceAuthority = match.dataSource,
                    checkedAt = nowIso,
                    lastUpdatedAt = match.lastUpdatedAt,
                    message = statusMsg,
                    legalDisclaimer = "Illustrative sandbox response only. User-supplied claimant names or uploaded files never prove legal ownership.",
                    authorized = detailed.ownershipAccess.authorized,
                    registeredOwners = detailed.ownershipAccess.currentOwners,
                    disputeStatus = match.disputeStatus
                )
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.GET, "landRecords/$surveyOrPropertyId"))
    }

    private suspend fun writeVerificationLog(
        actor: UserProfile,
        queryText: String,
        propertyId: String,
        surveyNumber: String,
        status: VerificationStatus,
        sourceAuthority: String,
        authorized: Boolean
    ) {
        val uid = auth.currentUser?.uid ?: return
        val id = makeId("VL")
        val path = "verificationLogs/$id"
        try {
            db.collection("verificationLogs").document(id).set(
                mapOf(
                    "id" to id,
                    "userId" to uid,
                    "userName" to sanitizeText(actor.fullName.ifBlank { "LandGov User" }, 120),
                    "queryText" to sanitizeText(queryText, 120),
                    "propertyId" to sanitizeText(propertyId, 80),
                    "surveyNumber" to sanitizeText(surveyNumber, 80),
                    "status" to status.name,
                    "sourceAuthority" to sanitizeText(sourceAuthority, 200),
                    "authorized" to authorized,
                    "checkedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
        }
    }

    suspend fun getPropertyTax(propertyId: String): Result<PropertyTaxRecord> {
        val cleanInput = propertyId.trim()
        if (cleanInput.isEmpty()) {
            return Result.failure(IllegalArgumentException("Please enter a Property ID or Survey Number."))
        }
        var path = "taxRecords/$cleanInput"
        return try {
            val resolvedId = if (isValidDocId(cleanInput)) {
                val direct = db.collection("taxRecords").document(cleanInput).get().await()
                if (direct.exists()) cleanInput
                else (lookupPublicLandRecord(cleanInput)?.data?.get("propertyId") as? String)
                    ?.trim()?.takeIf { it.isNotBlank() } ?: cleanInput
            } else {
                (lookupPublicLandRecord(cleanInput)?.data?.get("propertyId") as? String)
                    ?.trim()?.takeIf { it.isNotBlank() } ?: cleanInput
            }
            path = "taxRecords/$resolvedId"
            val snap = if (isValidDocId(resolvedId)) {
                db.collection("taxRecords").document(resolvedId).get().await()
            } else {
                null
            }
            if (snap == null || !snap.exists()) {
                Result.success(
                    PropertyTaxRecord(
                        propertyId = resolvedId,
                        surveyNumber = cleanInput,
                        paymentStatus = PaymentStatus.UNAVAILABLE,
                        gatewayNotice = "Tax assessment data is unavailable for this parcel in the Firestore database because no municipal tax API is connected.",
                        dataSource = SANDBOX_SOURCE
                    )
                )
            } else {
                val d = snap.data.orEmpty()
                val rawHist = d["history"] as? List<*> ?: emptyList<Any>()
                val hist = rawHist.mapNotNull { item ->
                    val m = item as? Map<*, *> ?: return@mapNotNull null
                    TaxHistoryEntry(
                        receiptNumber = m["receiptNumber"] as? String ?: "",
                        fiscalYear = m["fiscalYear"] as? String ?: "",
                        amountPaid = (m["amountPaid"] as? Number)?.toDouble() ?: 0.0,
                        paidOn = m["paidOn"] as? String ?: "",
                        status = m["status"] as? String ?: ""
                    )
                }
                Result.success(
                    PropertyTaxRecord(
                        propertyId = d["propertyId"] as? String ?: propertyId,
                        surveyNumber = d["surveyNumber"] as? String ?: propertyId,
                        assessmentYear = d["assessmentYear"] as? String ?: "2026-2027",
                        annualTaxAmount = (d["annualTaxAmount"] as? Number)?.toDouble() ?: 0.0,
                        currency = d["currency"] as? String ?: "INR",
                        outstandingAmount = (d["outstandingAmount"] as? Number)?.toDouble() ?: 0.0,
                        paymentStatus = parseEnumOrDefault(
                            d["paymentStatus"] as? String,
                            PaymentStatus.UNAVAILABLE
                        ),
                        dueDate = d["dueDate"] as? String ?: "N/A",
                        externalGatewayConnected = d["externalGatewayConnected"] as? Boolean ?: false,
                        gatewayNotice = d["gatewayNotice"] as? String ?: "",
                        dataSource = d["dataSource"] as? String ?: SANDBOX_SOURCE,
                        history = hist
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(handleFirestoreError(e, OperationType.GET, path))
        }
    }

    private fun sortByTimestampDesc(
        docs: List<DocumentSnapshot>,
        timestampField: String,
        fallbackIsoField: String? = null
    ): List<DocumentSnapshot> = docs.sortedByDescending { doc ->
        val tsMillis = doc.getTimestamp(
            timestampField,
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
        )?.toDate()?.time
        if (tsMillis != null) {
            tsMillis
        } else if (fallbackIsoField != null) {
            runCatching {
                Instant.parse(doc.getString(fallbackIsoField) ?: "").toEpochMilli()
            }.getOrDefault(0L)
        } else {
            0L
        }
    }

    fun observeDocuments(user: UserProfile): Flow<List<LandDocument>> {
        val fbUser = auth.currentUser
        val uid = fbUser?.uid ?: user.id
        val canListAll = user.role == UserRole.OFFICIAL &&
            fbUser != null &&
            (fbUser.email?.equals(ADMIN_EMAIL, ignoreCase = true) == true || fbUser.isEmailVerified)

        val query = if (canListAll) {
            db.collection("documents").limit(50)
        } else {
            db.collection("documents").whereEqualTo("uploadedByUserId", uid).limit(50)
        }
        return query.snapshots().map { snap ->
            sortByTimestampDesc(snap.documents, "updatedAt", "uploadedAt")
                .map { docToLandDocument(it) }
        }
    }

    suspend fun createDocumentMetadata(
        propertyId: String,
        title: String,
        documentType: DocumentType,
        fileName: String,
        mimeType: String,
        fileSizeBytes: Long,
        user: UserProfile,
        fileBytes: ByteArray? = null
    ): Result<LandDocument> = try {
        val uid = requireUserId()
        check(uid == user.id) { "Signed-in user mismatch." }
        val allowedMimes = setOf("application/pdf", "image/png", "image/jpeg", "image/webp")
        require(mimeType in allowedMimes) {
            "Unsupported file format. Allowed formats: PDF, PNG, JPEG, WEBP."
        }
        val effectiveSize = fileBytes?.size?.toLong() ?: fileSizeBytes
        require(effectiveSize in 1L..(5L * 1024L * 1024L)) {
            "File must be between 1 byte and 5 MB."
        }
        val cleanTitle = sanitizeText(title, 160)
        require(cleanTitle.length >= 2) { "Document title must be at least 2 characters." }

        val (resolvedPropertyId, resolvedSurveyNo) = resolveParcelIds(propertyId)
        val id = makeId("DOC")
        val nowIso = Instant.now().toString()
        val safeName = sanitizeText(user.fullName.ifBlank { "LandGov User" }, 120)
        val safeOrigFile = sanitizeText(fileName.ifBlank { "document" }, 160)

        val rawChunkSize = 450_000 // ~600 KB Base64, comfortably below Firestore's 1 MiB doc cap
        var fileSha256: String? = null
        var chunkCount = 0
        val hasFileContent = fileBytes != null && fileBytes.isNotEmpty()
        if (hasFileContent) {
            val bytes = fileBytes!!
            val totalChunks = (bytes.size + rawChunkSize - 1) / rawChunkSize
            require(totalChunks in 1..10) {
                "File is too large for Firestore storage (max ~4.2 MB)."
            }
            fileSha256 = DeviceHelpers.sha256Hex(bytes)
            // Write chunks FIRST so Official Portal listeners only see complete uploads
            for (idx in 0 until totalChunks) {
                val start = idx * rawChunkSize
                val end = minOf(bytes.size, start + rawChunkSize)
                val slice = bytes.copyOfRange(start, end)
                val b64 = Base64.encodeToString(slice, Base64.NO_WRAP)
                val chunkPayload = mapOf(
                    "uploadedByUserId" to uid,
                    "chunkIndex" to idx,
                    "totalChunks" to totalChunks,
                    "mimeType" to mimeType,
                    "originalFileName" to safeOrigFile,
                    "base64Data" to b64,
                    "createdAt" to FieldValue.serverTimestamp()
                )
                db.collection("documents")
                    .document(id)
                    .collection("files")
                    .document("chunk_$idx")
                    .set(chunkPayload)
                    .await()
            }
            chunkCount = totalChunks
        }

        val noteText = if (hasFileContent) {
            "File uploaded ($chunkCount chunk${if (chunkCount == 1) "" else "s"}) and saved in Firestore for Official review."
        } else {
            "Document metadata saved in Firestore for official review."
        }

        val historyItem = mapOf(
            "action" to "SUBMITTED",
            "actor" to safeName,
            "timestamp" to nowIso,
            "note" to noteText
        )

        val payload = hashMapOf<String, Any?>(
            "id" to id,
            "propertyId" to resolvedPropertyId,
            "surveyNumber" to resolvedSurveyNo,
            "title" to cleanTitle,
            "documentType" to documentType.name,
            "mimeType" to mimeType,
            "fileSizeBytes" to effectiveSize,
            "originalFileName" to safeOrigFile,
            "uploadedByUserId" to uid,
            "uploadedByName" to safeName,
            "verificationStatus" to VerificationStatus.PENDING.name,
            "reviewNotes" to null,
            "uploadedAt" to nowIso,
            "reviewedAt" to null,
            "updatedAt" to FieldValue.serverTimestamp(),
            "history" to listOf(historyItem),
            "hasFileContent" to hasFileContent,
            "chunkCount" to chunkCount,
            "fileSha256" to fileSha256
        )

        db.collection("documents").document(id).set(payload).await()
        writeAuditLog(
            actor = user,
            action = "DOCUMENT_SUBMITTED",
            entityType = "DOCUMENT",
            entityId = id,
            summary = "Submitted ${if (hasFileContent) "file" else "metadata"} \"$cleanTitle\" ($safeOrigFile) for $resolvedPropertyId"
        )

        Result.success(
            LandDocument(
                id = id,
                propertyId = resolvedPropertyId,
                surveyNumber = resolvedSurveyNo,
                title = cleanTitle,
                documentType = documentType,
                mimeType = mimeType,
                fileSizeBytes = effectiveSize,
                originalFileName = safeOrigFile,
                uploadedByUserId = uid,
                uploadedByName = safeName,
                verificationStatus = VerificationStatus.PENDING,
                uploadedAt = nowIso,
                history = listOf(
                    DocumentHistoryEntry(
                        action = "SUBMITTED",
                        actor = safeName,
                        timestamp = nowIso,
                        note = noteText
                    )
                ),
                hasFileContent = hasFileContent,
                chunkCount = chunkCount,
                fileSha256 = fileSha256
            )
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.CREATE, "documents"))
    }

    suspend fun getDocumentFileContent(
        docItem: LandDocument,
        viewer: UserProfile
    ): Result<DocumentFileContent> = try {
        val uid = requireUserId()
        val fbUser = auth.currentUser
        val canReadAll = viewer.role == UserRole.OFFICIAL &&
            fbUser != null &&
            (fbUser.email?.equals(ADMIN_EMAIL, ignoreCase = true) == true || fbUser.isEmailVerified)

        val query = if (canReadAll) {
            db.collection("documents").document(docItem.id).collection("files")
        } else {
            db.collection("documents").document(docItem.id).collection("files")
                .whereEqualTo("uploadedByUserId", uid)
        }
        val snap = query.get().await()
        if (snap.isEmpty) {
            Result.failure(
                IllegalStateException(
                    "No uploaded file data found for this document (it may have been submitted before file attachments were enabled)."
                )
            )
        } else {
            val ordered = snap.documents.sortedBy {
                (it.data?.get("chunkIndex") as? Number)?.toInt() ?: 0
            }
            val out = ByteArrayOutputStream()
            for (chunk in ordered) {
                val b64 = chunk.data?.get("base64Data") as? String ?: continue
                val decoded = Base64.decode(b64, Base64.NO_WRAP)
                out.write(decoded)
            }
            val bytes = out.toByteArray()
            if (bytes.isEmpty()) {
                Result.failure(IllegalStateException("Uploaded file data is empty or corrupted."))
            } else {
                val computedHash = DeviceHelpers.sha256Hex(bytes)
                val verified = docItem.fileSha256.isNullOrBlank() ||
                    docItem.fileSha256.equals(computedHash, ignoreCase = true)
                Result.success(
                    DocumentFileContent(
                        document = docItem,
                        bytes = bytes,
                        sha256Hex = computedHash,
                        integrityVerified = verified
                    )
                )
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.LIST, "documents/${docItem.id}/files"))
    }

    fun observeApplications(user: UserProfile): Flow<List<LandApplication>> {
        val fbUser = auth.currentUser
        val uid = fbUser?.uid ?: user.id
        val canListAll = user.role == UserRole.OFFICIAL &&
            fbUser != null &&
            (fbUser.email?.equals(ADMIN_EMAIL, ignoreCase = true) == true || fbUser.isEmailVerified)

        val query = if (canListAll) {
            db.collection("applications").limit(50)
        } else {
            db.collection("applications").whereEqualTo("applicantUserId", uid).limit(50)
        }
        return query.snapshots().map { snap ->
            sortByTimestampDesc(snap.documents, "updatedAt", "submittedAt")
                .map { docToApplication(it) }
        }
    }

    suspend fun createApplication(
        propertyId: String,
        applicationType: ApplicationType,
        description: String,
        user: UserProfile
    ): Result<LandApplication> = try {
        val uid = requireUserId()
        check(uid == user.id) { "Signed-in user mismatch." }
        val desc = sanitizeText(description, 1500)
        require(desc.length >= 10) { "Description must be at least 10 characters." }

        val (resolvedPropertyId, resolvedSurveyNo) = resolveParcelIds(propertyId)
        val id = makeId("APP")
        val nowIso = Instant.now().toString()
        val safeName = sanitizeText(user.fullName.ifBlank { "LandGov User" }, 120)

        val timelineMap = mapOf(
            "status" to WorkflowStatus.SUBMITTED.name,
            "note" to "Application submitted by citizen.",
            "actor" to safeName,
            "timestamp" to nowIso
        )

        val payload = hashMapOf<String, Any?>(
            "id" to id,
            "applicantUserId" to uid,
            "applicantName" to safeName,
            "propertyId" to resolvedPropertyId,
            "surveyNumber" to resolvedSurveyNo,
            "applicationType" to applicationType.name,
            "description" to desc,
            "status" to WorkflowStatus.SUBMITTED.name,
            "officialRemarks" to null,
            "submittedAt" to nowIso,
            "updatedAt" to FieldValue.serverTimestamp(),
            "timeline" to listOf(timelineMap)
        )

        db.collection("applications").document(id).set(payload).await()
        writeAuditLog(
            actor = user,
            action = "APPLICATION_SUBMITTED",
            entityType = "APPLICATION",
            entityId = id,
            summary = "Submitted ${applicationType.name} for $resolvedPropertyId"
        )

        Result.success(
            LandApplication(
                id = id,
                applicantUserId = uid,
                applicantName = safeName,
                propertyId = resolvedPropertyId,
                surveyNumber = resolvedSurveyNo,
                applicationType = applicationType,
                description = desc,
                status = WorkflowStatus.SUBMITTED,
                submittedAt = nowIso,
                updatedAt = nowIso,
                timeline = listOf(
                    ApplicationTimelineEntry(
                        status = WorkflowStatus.SUBMITTED,
                        note = "Application submitted by citizen.",
                        actor = safeName,
                        timestamp = nowIso
                    )
                )
            )
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.CREATE, "applications"))
    }

    fun observeComplaints(user: UserProfile): Flow<List<LandComplaint>> {
        val fbUser = auth.currentUser
        val uid = fbUser?.uid ?: user.id
        val canListAll = user.role == UserRole.OFFICIAL &&
            fbUser != null &&
            (fbUser.email?.equals(ADMIN_EMAIL, ignoreCase = true) == true || fbUser.isEmailVerified)

        val query = if (canListAll) {
            db.collection("complaints").limit(50)
        } else {
            db.collection("complaints").whereEqualTo("complainantUserId", uid).limit(50)
        }
        return query.snapshots().map { snap ->
            sortByTimestampDesc(snap.documents, "updatedAt", "submittedAt")
                .map { docToComplaint(it) }
        }
    }

    suspend fun createComplaint(
        propertyId: String,
        category: ComplaintCategory,
        subject: String,
        description: String,
        user: UserProfile
    ): Result<LandComplaint> = try {
        val uid = requireUserId()
        check(uid == user.id) { "Signed-in user mismatch." }
        val cleanSubject = sanitizeText(subject, 160)
        val cleanDesc = sanitizeText(description, 1500)
        require(cleanSubject.length >= 4 && cleanDesc.length >= 10) {
            "Subject (min 4 chars) and description (min 10 chars) are required."
        }

        val (resolvedPropertyId, resolvedSurveyNo) = resolveParcelIds(propertyId)
        val id = makeId("CMP")
        val nowIso = Instant.now().toString()
        val safeName = sanitizeText(user.fullName.ifBlank { "LandGov User" }, 120)

        val payload = hashMapOf<String, Any?>(
            "id" to id,
            "complainantUserId" to uid,
            "complainantName" to safeName,
            "propertyId" to resolvedPropertyId,
            "surveyNumber" to resolvedSurveyNo,
            "category" to category.name,
            "subject" to cleanSubject,
            "description" to cleanDesc,
            "status" to WorkflowStatus.SUBMITTED.name,
            "resolutionNotes" to null,
            "submittedAt" to nowIso,
            "updatedAt" to FieldValue.serverTimestamp()
        )

        db.collection("complaints").document(id).set(payload).await()
        writeAuditLog(
            actor = user,
            action = "COMPLAINT_SUBMITTED",
            entityType = "COMPLAINT",
            entityId = id,
            summary = "Filed ${category.name} complaint on $resolvedPropertyId: $cleanSubject"
        )

        Result.success(
            LandComplaint(
                id = id,
                complainantUserId = uid,
                complainantName = safeName,
                propertyId = resolvedPropertyId,
                surveyNumber = resolvedSurveyNo,
                category = category,
                subject = cleanSubject,
                description = cleanDesc,
                status = WorkflowStatus.SUBMITTED,
                submittedAt = nowIso,
                updatedAt = nowIso
            )
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.CREATE, "complaints"))
    }

    suspend fun getOfficialDashboard(user: UserProfile): Result<OfficialDashboardData> = try {
        requireUserId()
        val records = listLandRecords(100L).getOrThrow()

        val appsSnap = db.collection("applications")
            .limit(50)
            .get()
            .await()
        val complaintsSnap = db.collection("complaints")
            .limit(50)
            .get()
            .await()
        val docsSnap = db.collection("documents")
            .limit(50)
            .get()
            .await()
        val auditSnap = db.collection("auditLogs")
            .limit(50)
            .get()
            .await()
        val usersSnap = db.collection("users")
            .whereEqualTo("pendingOfficialRequest", true)
            .limit(30)
            .get()
            .await()

        val auditLogs = sortByTimestampDesc(auditSnap.documents, "timestamp").map { doc ->
            val d = doc.data.orEmpty()
            val tsEst = doc.getTimestamp("timestamp", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            AuditLogEntry(
                id = (d["id"] as? String)?.ifBlank { doc.id } ?: doc.id,
                actorUserId = d["actorUserId"] as? String ?: "",
                actorName = d["actorName"] as? String ?: "",
                actorRole = parseEnumOrDefault(d["actorRole"] as? String, UserRole.CITIZEN),
                action = d["action"] as? String ?: "",
                entityType = d["entityType"] as? String ?: "",
                entityId = d["entityId"] as? String ?: "",
                summary = d["summary"] as? String ?: "",
                timestamp = tsToIso(tsEst)
            )
        }

        val pendingUsers = usersSnap.documents
            .filter { it.data?.get("role") != UserRole.OFFICIAL.name }
            .map { doc ->
                val d = doc.data.orEmpty()
                val email = try {
                    db.collection("users").document(doc.id).collection("private").document("info")
                        .get().await().data?.get("email") as? String ?: ""
                } catch (_: Exception) {
                    ""
                }
                val tsEst = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                UserProfile(
                    id = doc.id,
                    fullName = d["fullName"] as? String ?: "",
                    email = email,
                    role = parseEnumOrDefault(d["role"] as? String, UserRole.CITIZEN),
                    emailVerified = true,
                    pendingOfficialRequest = d["pendingOfficialRequest"] as? Boolean ?: false,
                    createdAt = tsToIso(tsEst)
                )
            }

        Result.success(
            OfficialDashboardData(
                landRecords = records,
                applications = sortByTimestampDesc(appsSnap.documents, "updatedAt", "submittedAt").map { docToApplication(it) },
                complaints = sortByTimestampDesc(complaintsSnap.documents, "updatedAt", "submittedAt").map { docToComplaint(it) },
                documents = sortByTimestampDesc(docsSnap.documents, "updatedAt", "uploadedAt").map { docToLandDocument(it) },
                auditLogs = auditLogs,
                pendingRoleRequests = pendingUsers
            )
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.LIST, "official/dashboard"))
    }

    suspend fun updateOfficialRecordStatus(
        recordId: String,
        verificationStatus: VerificationStatus,
        disputeStatus: DisputeStatus,
        restrictionNote: String,
        actor: UserProfile
    ): Result<Unit> = try {
        requireUserId()
        val note = sanitizeText(restrictionNote, 400).ifBlank { null }
        db.collection("landRecords").document(recordId).update(
            hashMapOf<String, Any?>(
                "verificationStatus" to verificationStatus.name,
                "disputeStatus" to disputeStatus.name,
                "restrictionNote" to note,
                "lastUpdatedAt" to Instant.now().toString(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        writeAuditLog(
            actor = actor,
            action = "LAND_RECORD_STATUS_UPDATED",
            entityType = "LAND_RECORD",
            entityId = recordId,
            summary = "Updated $recordId verification=${verificationStatus.name}, dispute=${disputeStatus.name}"
        )
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.UPDATE, "landRecords/$recordId"))
    }

    suspend fun reviewOfficialDocument(
        docItem: LandDocument,
        verificationStatus: VerificationStatus,
        reviewNotes: String,
        actor: UserProfile
    ): Result<Unit> = try {
        requireUserId()
        val nowIso = Instant.now().toString()
        val note = sanitizeText(reviewNotes, 400)
        val newEntry = buildMap<String, Any> {
            put("action", "REVIEW_${verificationStatus.name}")
            put("actor", sanitizeText(actor.fullName, 120))
            put("timestamp", nowIso)
            if (note.isNotBlank()) put("note", note)
        }
        val existingMaps = docItem.history.take(28).map { h ->
            buildMap<String, Any> {
                put("action", h.action)
                put("actor", h.actor)
                put("timestamp", h.timestamp)
                h.note?.takeIf { it.isNotBlank() }?.let { put("note", it) }
            }
        }

        db.collection("documents").document(docItem.id).update(
            hashMapOf<String, Any?>(
                "verificationStatus" to verificationStatus.name,
                "reviewNotes" to note.ifBlank { null },
                "reviewedAt" to nowIso,
                "history" to listOf(newEntry) + existingMaps,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()

        writeAuditLog(
            actor = actor,
            action = "DOCUMENT_REVIEWED",
            entityType = "DOCUMENT",
            entityId = docItem.id,
            summary = "Marked document ${docItem.title} as ${verificationStatus.name}"
        )
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.UPDATE, "documents/${docItem.id}"))
    }

    suspend fun updateOfficialApplication(
        appItem: LandApplication,
        status: WorkflowStatus,
        officialRemarks: String,
        actor: UserProfile
    ): Result<Unit> = try {
        requireUserId()
        val nowIso = Instant.now().toString()
        val remarks = sanitizeText(officialRemarks, 500)
        val newEntry = mapOf(
            "status" to status.name,
            "note" to remarks.ifBlank { "Status updated to ${status.name}" },
            "actor" to sanitizeText(actor.fullName, 120),
            "timestamp" to nowIso
        )
        val existingMaps = appItem.timeline.take(28).map { t ->
            mapOf(
                "status" to t.status.name,
                "note" to t.note,
                "actor" to t.actor,
                "timestamp" to t.timestamp
            )
        }

        db.collection("applications").document(appItem.id).update(
            hashMapOf<String, Any?>(
                "status" to status.name,
                "officialRemarks" to remarks.ifBlank { null },
                "timeline" to listOf(newEntry) + existingMaps,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()

        writeAuditLog(
            actor = actor,
            action = "APPLICATION_UPDATED",
            entityType = "APPLICATION",
            entityId = appItem.id,
            summary = "Updated application ${appItem.id} to ${status.name}"
        )
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.UPDATE, "applications/${appItem.id}"))
    }

    suspend fun updateOfficialComplaint(
        cmpId: String,
        status: WorkflowStatus,
        resolutionNotes: String,
        actor: UserProfile
    ): Result<Unit> = try {
        requireUserId()
        val notes = sanitizeText(resolutionNotes, 500).ifBlank { null }
        db.collection("complaints").document(cmpId).update(
            hashMapOf<String, Any?>(
                "status" to status.name,
                "resolutionNotes" to notes,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        writeAuditLog(
            actor = actor,
            action = "COMPLAINT_UPDATED",
            entityType = "COMPLAINT",
            entityId = cmpId,
            summary = "Updated complaint $cmpId to ${status.name}"
        )
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.UPDATE, "complaints/$cmpId"))
    }

    suspend fun approveOfficialRoleRequest(
        targetUserId: String,
        actor: UserProfile
    ): Result<Unit> = try {
        requireUserId()
        db.collection("admins").document(targetUserId).set(
            mapOf(
                "uid" to targetUserId,
                "grantedBy" to actor.id,
                "createdAt" to FieldValue.serverTimestamp()
            )
        ).await()
        db.collection("users").document(targetUserId).update(
            mapOf(
                "role" to UserRole.OFFICIAL.name,
                "pendingOfficialRequest" to false,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        writeAuditLog(
            actor = actor,
            action = "OFFICIAL_ROLE_APPROVED",
            entityType = "USER",
            entityId = targetUserId,
            summary = "Approved Government Official role for user $targetUserId"
        )
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.UPDATE, "users/$targetUserId"))
    }

    suspend fun ensureSampleDatabaseInitialized(actor: UserProfile): Result<SeedRegistryResult?> = try {
        requireUserId()
        val metaSnap = db.collection("meta").document("seed").get().await()
        val prevVersion = (metaSnap.data?.get("datasetVersion") as? Number)?.toInt() ?: 0
        val hasAnyRecord = !db.collection("landRecords").limit(1).get().await().isEmpty
        if (metaSnap.exists() && hasAnyRecord && prevVersion >= KarnatakaSeedData.DATASET_VERSION) {
            Result.success(null)
        } else {
            seedSampleRegistry(actor).map { it }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.GET, "meta/seed"))
    }

    suspend fun seedSampleRegistry(actor: UserProfile): Result<SeedRegistryResult> = try {
        requireUserId()
        val ctx = appContext ?: error("Application context required to load Karnataka seed bundle.")
        auth.currentUser?.getIdToken(true)?.await()

        val bundle = KarnatakaSeedData.loadFromAssets(ctx)
        val nowIso = Instant.now().toString()
        val safeActorName = sanitizeText(actor.fullName.ifBlank { "LandGov Official" }, 120)

        val existingParcelsSnap = db.collection("landRecords").get().await()
        val existingTaxSnap = db.collection("taxRecords").get().await()
        val metaSnap = db.collection("meta").document("seed").get().await()

        val existingById = existingParcelsSnap.documents.associate { it.id to it.data.orEmpty() }
        val existingTaxIds = existingTaxSnap.documents.map { it.id }.toSet()
        val prevVersion = (metaSnap.data?.get("datasetVersion") as? Number)?.toInt() ?: 0

        val missingParcels = bundle.parcels.filter { it.id !in existingById }
        val parcelsNeedingOwnerSync = bundle.parcels.filter { p ->
            val existing = existingById[p.id]
            existing != null && existing["ownerName"] != p.ownerName
        }
        val missingTax = bundle.taxRecords.filter { it.propertyId !in existingTaxIds }
        val totalAfter = existingById.size + missingParcels.size

        // Phase 1: create missing landRecords & sync ownerName in batches <= 10
        val parcelOps = missingParcels.map { true to it } + parcelsNeedingOwnerSync.map { false to it }
        for (chunk in parcelOps.chunked(KarnatakaSeedData.BATCH_CHUNK_SIZE)) {
            val batch = db.batch()
            for ((isCreate, p) in chunk) {
                val docRef = db.collection("landRecords").document(p.id)
                if (isCreate) {
                    batch.set(
                        docRef,
                        hashMapOf<String, Any?>(
                            "id" to p.id,
                            "surveyNumber" to p.surveyNumber,
                            "propertyId" to p.propertyId,
                            "ownerName" to p.ownerName,
                            "areaSqMeters" to p.areaSqMeters,
                            "areaDisplay" to p.areaDisplay,
                            "village" to p.village,
                            "taluk" to p.taluk,
                            "district" to p.district,
                            "state" to p.state,
                            "landUse" to p.landUse,
                            "verificationStatus" to p.verificationStatus,
                            "disputeStatus" to p.disputeStatus,
                            "restrictionNote" to p.restrictionNote,
                            "centroid" to mapOf("lat" to p.centroid.lat, "lng" to p.centroid.lng),
                            "boundaryPoints" to p.boundaryPoints.map {
                                mapOf("lng" to it.lng, "lat" to it.lat)
                            },
                            "boundarySummary" to p.boundarySummary,
                            "lastUpdatedAt" to nowIso,
                            "dataSource" to bundle.dataSource,
                            "isIllustrativeSample" to p.isIllustrativeSample,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    batch.update(
                        docRef,
                        mapOf(
                            "ownerName" to p.ownerName,
                            "lastUpdatedAt" to nowIso,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }
            batch.commit().await()
        }

        // Phase 2: ownership/details subcollections
        val ownershipTargets = if (prevVersion < KarnatakaSeedData.DATASET_VERSION) {
            bundle.parcels
        } else {
            missingParcels + parcelsNeedingOwnerSync
        }
        for (chunk in ownershipTargets.chunked(KarnatakaSeedData.BATCH_CHUNK_SIZE)) {
            val batch = db.batch()
            for (p in chunk) {
                val ownRef = db.collection("landRecords")
                    .document(p.id)
                    .collection("ownership")
                    .document("details")
                batch.set(
                    ownRef,
                    mapOf(
                        "recordId" to p.id,
                        "ownerUserIds" to p.ownerUserIds,
                        "currentOwners" to p.currentOwners.map { o ->
                            mapOf(
                                "ownerName" to o.ownerName,
                                "sharePercentage" to o.sharePercentage,
                                "acquiredDate" to o.acquiredDate,
                                "deedReference" to o.deedReference,
                                "remarks" to o.remarks
                            )
                        },
                        "transactionHistory" to p.transactionHistory.map { o ->
                            mapOf(
                                "ownerName" to o.ownerName,
                                "sharePercentage" to o.sharePercentage,
                                "acquiredDate" to o.acquiredDate,
                                "deedReference" to o.deedReference,
                                "remarks" to o.remarks
                            )
                        },
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
        }

        // Phase 3: missing tax records
        for (chunk in missingTax.chunked(KarnatakaSeedData.BATCH_CHUNK_SIZE)) {
            val batch = db.batch()
            for (tax in chunk) {
                batch.set(
                    db.collection("taxRecords").document(tax.propertyId),
                    mapOf(
                        "propertyId" to tax.propertyId,
                        "surveyNumber" to tax.surveyNumber,
                        "assessmentYear" to tax.assessmentYear,
                        "annualTaxAmount" to tax.annualTaxAmount,
                        "currency" to tax.currency,
                        "outstandingAmount" to tax.outstandingAmount,
                        "paymentStatus" to tax.paymentStatus,
                        "dueDate" to tax.dueDate,
                        "externalGatewayConnected" to tax.externalGatewayConnected,
                        "gatewayNotice" to tax.gatewayNotice,
                        "dataSource" to tax.dataSource,
                        "history" to tax.history.map { h ->
                            mapOf(
                                "receiptNumber" to h.receiptNumber,
                                "fiscalYear" to h.fiscalYear,
                                "amountPaid" to h.amountPaid,
                                "paidOn" to h.paidOn,
                                "status" to h.status
                            )
                        },
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
        }

        // Phase 4: meta/seed + audit log
        val finalBatch = db.batch()
        finalBatch.set(
            db.collection("meta").document("seed"),
            mapOf(
                "seeded" to true,
                "seededBy" to actor.id,
                "seededAt" to FieldValue.serverTimestamp(),
                "parcelCount" to minOf(100, totalAfter),
                "datasetVersion" to KarnatakaSeedData.DATASET_VERSION
            )
        )
        val auditId = "audit-${UUID.randomUUID().toString().take(8)}"
        finalBatch.set(
            db.collection("auditLogs").document(auditId),
            mapOf(
                "id" to auditId,
                "actorUserId" to actor.id,
                "actorName" to safeActorName,
                "actorRole" to actor.role.name,
                "action" to "SANDBOX_SEED",
                "entityType" to "SYSTEM",
                "entityId" to "sandbox-v${KarnatakaSeedData.DATASET_VERSION}",
                "summary" to "Synced ${missingParcels.size} parcel(s), updated ${parcelsNeedingOwnerSync.size}, added ${missingTax.size} tax record(s) (total: $totalAfter).".take(400),
                "timestamp" to FieldValue.serverTimestamp()
            )
        )
        finalBatch.commit().await()

        Result.success(
            SeedRegistryResult(
                parcelCount = totalAfter,
                addedParcels = missingParcels.size,
                updatedParcels = parcelsNeedingOwnerSync.size,
                addedTaxRecords = missingTax.size
            )
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, OperationType.WRITE, "meta/seed"))
    }
}
