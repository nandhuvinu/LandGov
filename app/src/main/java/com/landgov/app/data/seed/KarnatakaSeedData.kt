package com.landgov.app.data.seed

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class SeedLatLng(
    val lng: Double,
    val lat: Double
)

@Serializable
data class SeedOwnershipEntry(
    val ownerName: String,
    val sharePercentage: Double,
    val acquiredDate: String,
    val deedReference: String,
    val remarks: String
)

@Serializable
data class SeedParcelJson(
    val id: String,
    val surveyNumber: String,
    val propertyId: String,
    val ownerName: String,
    val areaSqMeters: Double,
    val areaDisplay: String,
    val village: String,
    val taluk: String,
    val district: String,
    val state: String,
    val landUse: String,
    val verificationStatus: String,
    val disputeStatus: String,
    val restrictionNote: String? = null,
    val centroid: SeedLatLng,
    val boundaryPoints: List<SeedLatLng>,
    val boundarySummary: String,
    val isIllustrativeSample: Boolean,
    val ownerUserIds: List<String> = emptyList(),
    val currentOwners: List<SeedOwnershipEntry> = emptyList(),
    val transactionHistory: List<SeedOwnershipEntry> = emptyList()
)

@Serializable
data class SeedTaxHistoryJson(
    val receiptNumber: String,
    val fiscalYear: String,
    val amountPaid: Double,
    val paidOn: String,
    val status: String
)

@Serializable
data class SeedTaxRecordJson(
    val propertyId: String,
    val surveyNumber: String,
    val assessmentYear: String,
    val annualTaxAmount: Double,
    val currency: String,
    val outstandingAmount: Double,
    val paymentStatus: String,
    val dueDate: String,
    val externalGatewayConnected: Boolean,
    val gatewayNotice: String,
    val dataSource: String,
    val history: List<SeedTaxHistoryJson> = emptyList()
)

@Serializable
data class KarnatakaSeedBundle(
    val dataSource: String,
    val parcels: List<SeedParcelJson>,
    val taxRecords: List<SeedTaxRecordJson>
)

object KarnatakaSeedData {
    private val jsonParser = Json { ignoreUnknownKeys = true }
    const val DATASET_VERSION = 4
    const val BATCH_CHUNK_SIZE = 10

    fun loadFromAssets(context: Context): KarnatakaSeedBundle {
        val raw = context.applicationContext.assets
            .open("karnataka_seed.json")
            .bufferedReader()
            .use { it.readText() }
        return jsonParser.decodeFromString(raw)
    }
}
