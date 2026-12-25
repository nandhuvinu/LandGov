package com.landgov.app.ui.viewmodel

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import com.landgov.app.data.auth.CredentialAuthHelper
import com.landgov.app.data.model.*
import com.landgov.app.data.remote.FirestoreLandGovRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

val Context.landGovSettingsStore by preferencesDataStore(name = "landgov_settings")

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

sealed interface DocumentPreviewState {
    data object Idle : DocumentPreviewState
    data class Loading(val document: LandDocument) : DocumentPreviewState
    data class Ready(val content: DocumentFileContent) : DocumentPreviewState
    data class Error(val document: LandDocument, val message: String) : DocumentPreviewState
}

class ThemeViewModel(private val appContext: Context) : ViewModel() {
    private val darkKey = booleanPreferencesKey("dark_mode")

    val isDarkMode: StateFlow<Boolean> = appContext.landGovSettingsStore.data
        .map { prefs -> prefs[darkKey] ?: false }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), false)

    fun toggleDarkMode() {
        viewModelScope.launch {
            val next = !isDarkMode.value
            appContext.landGovSettingsStore.edit { prefs -> prefs[darkKey] = next }
        }
    }
}

class LandGovViewModel(
    private val repository: FirestoreLandGovRepository,
    val currentUserId: String
) : ViewModel() {

    private val _userProfile = MutableStateFlow<UiState<UserProfile>>(UiState.Loading)
    val userProfile: StateFlow<UiState<UserProfile>> = _userProfile.asStateFlow()

    val landRecordsState: StateFlow<UiState<List<LandRecord>>> = repository.observeLandRecords(100L)
        .map<List<LandRecord>, UiState<List<LandRecord>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreErr = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreErr == null && error is CancellationException) throw error
            val root = firestoreErr ?: error
            Log.w(TAG, "Error observing land records", root)
            emit(UiState.Error(root.localizedMessage ?: "Failed to load land records"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    private val _documents = MutableStateFlow<List<LandDocument>>(emptyList())
    val documents: StateFlow<List<LandDocument>> = _documents.asStateFlow()

    private val _applications = MutableStateFlow<List<LandApplication>>(emptyList())
    val applications: StateFlow<List<LandApplication>> = _applications.asStateFlow()

    private val _complaints = MutableStateFlow<List<LandComplaint>>(emptyList())
    val complaints: StateFlow<List<LandComplaint>> = _complaints.asStateFlow()

    private val _officialDashboard = MutableStateFlow<UiState<OfficialDashboardData>>(UiState.Loading)
    val officialDashboard: StateFlow<UiState<OfficialDashboardData>> = _officialDashboard.asStateFlow()

    private val _selectedRecord = MutableStateFlow<UiState<LandRecord>>(UiState.Loading)
    val selectedRecord: StateFlow<UiState<LandRecord>> = _selectedRecord.asStateFlow()

    private val _selectedTax = MutableStateFlow<PropertyTaxRecord?>(null)
    val selectedTax: StateFlow<PropertyTaxRecord?> = _selectedTax.asStateFlow()

    private val _verificationResult = MutableStateFlow<OwnershipVerificationResult?>(null)
    val verificationResult: StateFlow<OwnershipVerificationResult?> = _verificationResult.asStateFlow()

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _documentPreview = MutableStateFlow<DocumentPreviewState>(DocumentPreviewState.Idle)
    val documentPreview: StateFlow<DocumentPreviewState> = _documentPreview.asStateFlow()

    init {
        syncSignedInProfile()
    }

    fun clearBanner() {
        _bannerMessage.value = null
    }

    fun syncSignedInProfile() {
        val fbUser = Firebase.auth.currentUser
        if (fbUser == null || fbUser.uid != currentUserId) {
            _userProfile.value = UiState.Error("Signed-in session changed.")
            return
        }
        val registrationOverrides = CredentialAuthHelper.consumePendingRegistrationOverrides()
        viewModelScope.launch {
            _userProfile.value = UiState.Loading
            repository.syncUserOnSignIn(fbUser, registrationOverrides)
                .onSuccess { profile ->
                    _userProfile.value = UiState.Success(profile)
                    startUserStreams(profile)
                    if (profile.role == UserRole.OFFICIAL) {
                        repository.ensureSampleDatabaseInitialized(profile)
                            .onSuccess { seedRes ->
                                if (seedRes != null && (seedRes.addedParcels > 0 || seedRes.addedTaxRecords > 0)) {
                                    _bannerMessage.value = "Firestore database synced: ${seedRes.parcelCount} parcels & ${seedRes.addedTaxRecords} tax records."
                                }
                            }
                            .onFailure { err ->
                                Log.w(TAG, "Auto-seed failed", err)
                                _bannerMessage.value = "Database auto-sync failed: ${err.localizedMessage ?: "Permission denied"}"
                            }
                        loadOfficialDashboard(profile)
                    }
                }
                .onFailure { err ->
                    _userProfile.value = UiState.Error(err.localizedMessage ?: "Failed to sync user profile")
                }
        }
    }

    private fun startUserStreams(profile: UserProfile) {
        viewModelScope.launch {
            repository.observeDocuments(profile)
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    val root = fsErr ?: error
                    Log.w(TAG, "observeDocuments error", root)
                    _bannerMessage.value = "Could not load documents: ${root.localizedMessage ?: "Database error"}"
                }
                .collect { docs ->
                    _documents.value = docs
                    if (profile.role == UserRole.OFFICIAL) {
                        val current = _officialDashboard.value
                        if (current is UiState.Success) {
                            _officialDashboard.value = UiState.Success(current.data.copy(documents = docs))
                        }
                    }
                }
        }
        viewModelScope.launch {
            repository.observeApplications(profile)
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    val root = fsErr ?: error
                    Log.w(TAG, "observeApplications error", root)
                    _bannerMessage.value = "Could not load applications: ${root.localizedMessage ?: "Database error"}"
                }
                .collect { apps ->
                    _applications.value = apps
                    if (profile.role == UserRole.OFFICIAL) {
                        val current = _officialDashboard.value
                        if (current is UiState.Success) {
                            _officialDashboard.value = UiState.Success(current.data.copy(applications = apps))
                        }
                    }
                }
        }
        viewModelScope.launch {
            repository.observeComplaints(profile)
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    val root = fsErr ?: error
                    Log.w(TAG, "observeComplaints error", root)
                    _bannerMessage.value = "Could not load complaints: ${root.localizedMessage ?: "Database error"}"
                }
                .collect { cmps ->
                    _complaints.value = cmps
                    if (profile.role == UserRole.OFFICIAL) {
                        val current = _officialDashboard.value
                        if (current is UiState.Success) {
                            _officialDashboard.value = UiState.Success(current.data.copy(complaints = cmps))
                        }
                    }
                }
        }
    }

    fun loadRecordDetail(recordIdOrPropertyId: String) {
        val viewer = (_userProfile.value as? UiState.Success)?.data
        viewModelScope.launch {
            _selectedRecord.value = UiState.Loading
            _selectedTax.value = null
            repository.getLandRecord(recordIdOrPropertyId, viewer)
                .onSuccess { rec ->
                    _selectedRecord.value = UiState.Success(rec)
                    repository.getPropertyTax(rec.propertyId)
                        .onSuccess { _selectedTax.value = it }
                        .onFailure { err -> Log.w(TAG, "Tax lookup failed for ${rec.propertyId}", err) }
                }
                .onFailure { err ->
                    _selectedRecord.value = UiState.Error(err.localizedMessage ?: "Record not found")
                }
        }
    }

    private fun requireSignedInProfile(): UserProfile? {
        return when (val st = _userProfile.value) {
            is UiState.Success -> st.data
            is UiState.Loading -> {
                _bannerMessage.value = "Syncing your Firestore profile… please wait a moment and try again."
                null
            }
            is UiState.Error -> {
                _bannerMessage.value = "Profile sync error: ${st.message}. Open Profile and tap Retry Sync."
                null
            }
        }
    }

    fun verifyOwnership(queryText: String) {
        val user = requireSignedInProfile() ?: return
        viewModelScope.launch {
            _isBusy.value = true
            repository.verifyOwnership(queryText, user)
                .onSuccess { _verificationResult.value = it }
                .onFailure { _bannerMessage.value = it.localizedMessage ?: "Verification failed" }
            _isBusy.value = false
        }
    }

    fun lookupTax(propertyId: String, onResult: (PropertyTaxRecord) -> Unit) {
        viewModelScope.launch {
            _isBusy.value = true
            repository.getPropertyTax(propertyId.trim())
                .onSuccess { onResult(it) }
                .onFailure { _bannerMessage.value = it.localizedMessage ?: "Tax lookup failed" }
            _isBusy.value = false
        }
    }

    fun submitDocumentMetadata(
        propertyId: String,
        title: String,
        documentType: DocumentType,
        fileName: String,
        mimeType: String,
        fileSizeBytes: Long,
        fileBytes: ByteArray? = null,
        onDone: () -> Unit = {}
    ) {
        val user = requireSignedInProfile() ?: return
        viewModelScope.launch {
            _isBusy.value = true
            repository.createDocumentMetadata(
                propertyId = propertyId,
                title = title,
                documentType = documentType,
                fileName = fileName,
                mimeType = mimeType,
                fileSizeBytes = fileSizeBytes,
                user = user,
                fileBytes = fileBytes
            ).onSuccess {
                _bannerMessage.value = if (it.hasFileContent) {
                    "Document \"${it.title}\" and file uploaded for Official review."
                } else {
                    "Document metadata \"${it.title}\" saved for Official review."
                }
                if (user.role == UserRole.OFFICIAL) loadOfficialDashboard(user)
                onDone()
            }.onFailure {
                _bannerMessage.value = it.localizedMessage ?: "Failed to submit document"
            }
            _isBusy.value = false
        }
    }

    fun openDocumentPreview(doc: LandDocument) {
        val viewer = requireSignedInProfile() ?: return
        viewModelScope.launch {
            _documentPreview.value = DocumentPreviewState.Loading(doc)
            repository.getDocumentFileContent(doc, viewer)
                .onSuccess { content ->
                    _documentPreview.value = DocumentPreviewState.Ready(content)
                }
                .onFailure { err ->
                    _documentPreview.value = DocumentPreviewState.Error(
                        doc,
                        err.localizedMessage ?: "Could not load uploaded file."
                    )
                }
        }
    }

    fun closeDocumentPreview() {
        _documentPreview.value = DocumentPreviewState.Idle
    }

    fun submitApplication(
        propertyId: String,
        applicationType: ApplicationType,
        description: String,
        onDone: () -> Unit = {}
    ) {
        val user = requireSignedInProfile() ?: return
        viewModelScope.launch {
            _isBusy.value = true
            repository.createApplication(propertyId, applicationType, description, user)
                .onSuccess {
                    _bannerMessage.value = "Application ${it.id} submitted."
                    if (user.role == UserRole.OFFICIAL) loadOfficialDashboard(user)
                    onDone()
                }
                .onFailure {
                    _bannerMessage.value = it.localizedMessage ?: "Application submission failed"
                }
            _isBusy.value = false
        }
    }

    fun submitComplaint(
        propertyId: String,
        category: ComplaintCategory,
        subject: String,
        description: String,
        onDone: () -> Unit = {}
    ) {
        val user = requireSignedInProfile() ?: return
        viewModelScope.launch {
            _isBusy.value = true
            repository.createComplaint(propertyId, category, subject, description, user)
                .onSuccess {
                    _bannerMessage.value = "Complaint ${it.id} filed."
                    if (user.role == UserRole.OFFICIAL) loadOfficialDashboard(user)
                    onDone()
                }
                .onFailure {
                    _bannerMessage.value = it.localizedMessage ?: "Failed to file complaint"
                }
            _isBusy.value = false
        }
    }

    fun requestOfficialRole() {
        val user = requireSignedInProfile() ?: return
        viewModelScope.launch {
            _isBusy.value = true
            repository.requestOfficialRole(user)
                .onSuccess { updated ->
                    _userProfile.value = UiState.Success(updated)
                    _bannerMessage.value = "Official role approval request submitted."
                }
                .onFailure {
                    _bannerMessage.value = it.localizedMessage ?: "Role request failed"
                }
            _isBusy.value = false
        }
    }

    fun updateDisplayName(newName: String) {
        val user = requireSignedInProfile() ?: return
        viewModelScope.launch {
            _isBusy.value = true
            repository.updateDisplayName(user, newName)
                .onSuccess { updated ->
                    _userProfile.value = UiState.Success(updated)
                    _bannerMessage.value = "Profile display name updated."
                }
                .onFailure {
                    _bannerMessage.value = it.localizedMessage ?: "Name update failed"
                }
            _isBusy.value = false
        }
    }

    fun updateContactAndSecurity(
        phone: String,
        securityQuestion: String?,
        securityAnswer: String?
    ) {
        val user = requireSignedInProfile() ?: return
        viewModelScope.launch {
            _isBusy.value = true
            repository.updatePrivateProfile(user, phone, securityQuestion, securityAnswer)
                .onSuccess { updated ->
                    _userProfile.value = UiState.Success(updated)
                    _bannerMessage.value = "Contact & security details saved to Firestore."
                }
                .onFailure {
                    _bannerMessage.value = it.localizedMessage ?: "Failed to update profile details"
                }
            _isBusy.value = false
        }
    }

    fun refreshOfficialDashboard() {
        val user = (_userProfile.value as? UiState.Success)?.data ?: return
        if (user.role == UserRole.OFFICIAL) {
            loadOfficialDashboard(user)
        }
    }

    private fun loadOfficialDashboard(user: UserProfile) {
        viewModelScope.launch {
            _officialDashboard.value = UiState.Loading
            repository.getOfficialDashboard(user)
                .onSuccess { data ->
                    _documents.value = data.documents
                    _applications.value = data.applications
                    _complaints.value = data.complaints
                    _officialDashboard.value = UiState.Success(data)
                }
                .onFailure {
                    _officialDashboard.value = UiState.Error(it.localizedMessage ?: "Failed to load official portal")
                }
        }
    }

    fun updateRecordStatus(
        recordId: String,
        verificationStatus: VerificationStatus,
        disputeStatus: DisputeStatus,
        restrictionNote: String
    ) {
        val actor = requireSignedInProfile() ?: return
        viewModelScope.launch {
            _isBusy.value = true
            repository.updateOfficialRecordStatus(recordId, verificationStatus, disputeStatus, restrictionNote, actor)
                .onSuccess {
                    _bannerMessage.value = "Parcel $recordId updated."
                    loadOfficialDashboard(actor)
                }
                .onFailure { _bannerMessage.value = it.localizedMessage ?: "Failed to update parcel" }
            _isBusy.value = false
        }
    }

    fun reviewDocument(doc: LandDocument, status: VerificationStatus, notes: String) {
        val actor = requireSignedInProfile() ?: return
        viewModelScope.launch {
            _isBusy.value = true
            repository.reviewOfficialDocument(doc, status, notes, actor)
                .onSuccess {
                    _bannerMessage.value = "Document ${doc.id} marked ${status.name}."
                    loadOfficialDashboard(actor)
                }
                .onFailure { _bannerMessage.value = it.localizedMessage ?: "Review failed" }
            _isBusy.value = false
        }
    }

    fun updateApplicationStatus(app: LandApplication, status: WorkflowStatus, remarks: String) {
        val actor = requireSignedInProfile() ?: return
        viewModelScope.launch {
            _isBusy.value = true
            repository.updateOfficialApplication(app, status, remarks, actor)
                .onSuccess {
                    _bannerMessage.value = "Application ${app.id} updated to ${status.name}."
                    loadOfficialDashboard(actor)
                }
                .onFailure { _bannerMessage.value = it.localizedMessage ?: "Application update failed" }
            _isBusy.value = false
        }
    }

    fun updateComplaintStatus(cmpId: String, status: WorkflowStatus, notes: String) {
        val actor = requireSignedInProfile() ?: return
        viewModelScope.launch {
            _isBusy.value = true
            repository.updateOfficialComplaint(cmpId, status, notes, actor)
                .onSuccess {
                    _bannerMessage.value = "Complaint $cmpId updated to ${status.name}."
                    loadOfficialDashboard(actor)
                }
                .onFailure { _bannerMessage.value = it.localizedMessage ?: "Complaint update failed" }
            _isBusy.value = false
        }
    }

    fun approveOfficialRequest(targetUserId: String) {
        val actor = requireSignedInProfile() ?: return
        viewModelScope.launch {
            _isBusy.value = true
            repository.approveOfficialRoleRequest(targetUserId, actor)
                .onSuccess {
                    _bannerMessage.value = "Approved Official role for $targetUserId."
                    loadOfficialDashboard(actor)
                }
                .onFailure { _bannerMessage.value = it.localizedMessage ?: "Approval failed" }
            _isBusy.value = false
        }
    }

    fun seedSampleRegistry() {
        val actor = requireSignedInProfile() ?: return
        viewModelScope.launch {
            _isBusy.value = true
            repository.seedSampleRegistry(actor)
                .onSuccess { res ->
                    _bannerMessage.value = "Synced ${res.parcelCount} Karnataka parcels (+${res.addedParcels} new, +${res.addedTaxRecords} tax)."
                    loadOfficialDashboard(actor)
                }
                .onFailure { _bannerMessage.value = it.localizedMessage ?: "Seeding failed" }
            _isBusy.value = false
        }
    }

    private companion object {
        const val TAG = "LandGovVM"
    }
}
