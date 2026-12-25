package com.landgov.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.landgov.app.data.model.*
import com.landgov.app.data.remote.FirestoreBlockchainRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class BlockchainViewModel(
    private val repository: FirestoreBlockchainRepository
) : ViewModel() {

    private val _activeUser = MutableStateFlow<UserProfile?>(null)
    val activeUser: StateFlow<UserProfile?> = _activeUser.asStateFlow()

    private val _status = MutableStateFlow<BlockchainStatusResponse?>(null)
    val status: StateFlow<BlockchainStatusResponse?> = _status.asStateFlow()

    private val _properties = MutableStateFlow<List<LedgerPropertyRecord>>(emptyList())
    val properties: StateFlow<List<LedgerPropertyRecord>> = _properties.asStateFlow()

    private val _transactions = MutableStateFlow<List<LedgerTransaction>>(emptyList())
    val transactions: StateFlow<List<LedgerTransaction>> = _transactions.asStateFlow()

    private val _requests = MutableStateFlow<LedgerRequestsResponse?>(null)
    val requests: StateFlow<LedgerRequestsResponse?> = _requests.asStateFlow()

    private val _auditLogs = MutableStateFlow<List<LedgerAuditEntry>>(emptyList())
    val auditLogs: StateFlow<List<LedgerAuditEntry>> = _auditLogs.asStateFlow()

    private val _hashHistory = MutableStateFlow<List<Pair<String, HashVerifyResponse>>>(emptyList())
    val hashHistory: StateFlow<List<Pair<String, HashVerifyResponse>>> = _hashHistory.asStateFlow()

    private val _selectedHistory = MutableStateFlow<List<LedgerTransaction>>(emptyList())
    val selectedHistory: StateFlow<List<LedgerTransaction>> = _selectedHistory.asStateFlow()

    private val _hashVerifyResult = MutableStateFlow<HashVerifyResponse?>(null)
    val hashVerifyResult: StateFlow<HashVerifyResponse?> = _hashVerifyResult.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _noticeMessage = MutableStateFlow<String?>(null)
    val noticeMessage: StateFlow<String?> = _noticeMessage.asStateFlow()

    private var hasLoadedOnce = false

    fun setActiveUser(user: UserProfile?) {
        val changed = _activeUser.value?.id != user?.id || _activeUser.value?.role != user?.role
        _activeUser.value = user
        if (user != null && (!hasLoadedOnce || changed)) {
            hasLoadedOnce = true
            refreshAll()
        }
    }

    fun clearNotices() {
        _errorMessage.value = null
        _noticeMessage.value = null
    }

    private fun requireActor(): UserProfile? {
        val u = _activeUser.value
        if (u == null) {
            _errorMessage.value = "Syncing your Firestore profile… please wait a moment and try again."
        }
        return u
    }

    fun refreshAll(query: String = "", statusFilter: String = "ALL") {
        val actor = _activeUser.value
        val isOfficial = actor?.role == UserRole.OFFICIAL
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null

            repository.getStatus(isOfficial)
                .onSuccess { _status.value = it }
                .onFailure { _errorMessage.value = it.localizedMessage }

            repository.getProperties(query, statusFilter)
                .onSuccess { _properties.value = it.properties }
                .onFailure { if (_errorMessage.value == null) _errorMessage.value = it.localizedMessage }

            repository.getTransactions(query)
                .onSuccess { _transactions.value = it.transactions }
                .onFailure { if (_errorMessage.value == null) _errorMessage.value = it.localizedMessage }

            if (actor != null) {
                repository.getRequests()
                    .onSuccess { _requests.value = it }
                    .onFailure { if (_errorMessage.value == null) _errorMessage.value = it.localizedMessage }
                repository.getHashVerifications(actor)
                    .onSuccess { _hashHistory.value = it }
                    .onFailure { if (_errorMessage.value == null) _errorMessage.value = it.localizedMessage }
                if (isOfficial) {
                    repository.getAuditLogs()
                        .onSuccess { _auditLogs.value = it.auditLogs }
                        .onFailure { if (_errorMessage.value == null) _errorMessage.value = it.localizedMessage }
                } else {
                    _auditLogs.value = emptyList()
                }
            }

            _isLoading.value = false
        }
    }

    fun loadHistory(propertyId: String) {
        viewModelScope.launch {
            repository.getPropertyHistory(propertyId)
                .onSuccess { _selectedHistory.value = it.history }
                .onFailure { _errorMessage.value = it.localizedMessage }
        }
    }

    fun registerProperty(req: BlockchainRegisterRequest) {
        val actor = requireActor() ?: return
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            repository.registerProperty(req, actor)
                .onSuccess { res ->
                    _noticeMessage.value = "Property ${res.property?.propertyId ?: req.propertyId} saved to Firestore for Official verification."
                    refreshAll()
                }
                .onFailure { _errorMessage.value = it.localizedMessage }
            _isLoading.value = false
        }
    }

    fun initiateTransfer(req: BlockchainTransferRequest) {
        val actor = requireActor() ?: return
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            repository.initiateTransfer(req, actor)
                .onSuccess { res ->
                    _noticeMessage.value = "Transfer ${res.transferRequest?.requestId.orEmpty()} saved to Firestore. Buyer confirmation required."
                    refreshAll()
                }
                .onFailure { _errorMessage.value = it.localizedMessage }
            _isLoading.value = false
        }
    }

    fun acceptTransfer(requestId: String, buyerRef: String) {
        val actor = requireActor() ?: return
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            repository.acceptTransfer(requestId, buyerRef, actor)
                .onSuccess {
                    _noticeMessage.value = "Transfer $requestId accepted by buyer ($buyerRef) and saved to Firestore."
                    refreshAll()
                }
                .onFailure { _errorMessage.value = it.localizedMessage }
            _isLoading.value = false
        }
    }

    fun approveRegistration(propertyId: String, remarks: String) {
        val actor = requireActor() ?: return
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            repository.approveRegistration(propertyId, remarks.ifBlank { null }, actor)
                .onSuccess {
                    _noticeMessage.value = "Registration $propertyId approved and anchored in Firestore block chain."
                    refreshAll()
                }
                .onFailure { _errorMessage.value = it.localizedMessage }
            _isLoading.value = false
        }
    }

    fun rejectRegistration(propertyId: String, reason: String) {
        val actor = requireActor() ?: return
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            repository.rejectRegistration(propertyId, reason.ifBlank { null }, actor)
                .onSuccess {
                    _noticeMessage.value = "Registration $propertyId rejected and recorded in Firestore."
                    refreshAll()
                }
                .onFailure { _errorMessage.value = it.localizedMessage }
            _isLoading.value = false
        }
    }

    fun approveTransfer(requestId: String, remarks: String) {
        val actor = requireActor() ?: return
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            repository.approveTransfer(requestId, remarks.ifBlank { null }, actor)
                .onSuccess {
                    _noticeMessage.value = "Transfer $requestId committed on Firestore block chain."
                    refreshAll()
                }
                .onFailure { _errorMessage.value = it.localizedMessage }
            _isLoading.value = false
        }
    }

    fun rejectTransfer(requestId: String, reason: String) {
        val actor = requireActor() ?: return
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            repository.rejectTransfer(requestId, reason.ifBlank { null }, actor)
                .onSuccess {
                    _noticeMessage.value = "Transfer $requestId rejected and recorded in Firestore."
                    refreshAll()
                }
                .onFailure { _errorMessage.value = it.localizedMessage }
            _isLoading.value = false
        }
    }

    fun testDirectInvokeRejection(propertyId: String, actorRef: String) {
        val isOfficial = _activeUser.value?.role == UserRole.OFFICIAL
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            repository.testUnauthorizedRuleRejection(propertyId, actorRef, isOfficial)
                .onSuccess { _noticeMessage.value = it }
                .onFailure { _errorMessage.value = it.localizedMessage }
            _isLoading.value = false
        }
    }

    fun verifyDocumentHash(
        expectedHash: String,
        fileBase64: String?,
        textContent: String?,
        sourceLabel: String = "document"
    ) {
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            repository.verifyDocumentHash(expectedHash, fileBase64, textContent, sourceLabel)
                .onSuccess {
                    _hashVerifyResult.value = it
                    _noticeMessage.value = "SHA-256 verification saved to Firestore."
                    val actor = _activeUser.value
                    if (actor != null) {
                        repository.getHashVerifications(actor).onSuccess { list -> _hashHistory.value = list }
                    }
                }
                .onFailure { _errorMessage.value = it.localizedMessage }
            _isLoading.value = false
        }
    }
}
