package com.landgov.app.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Serializable
data class GisMapRoute(val focusedParcelId: String? = null)

@Serializable
data object SearchRoute

@Serializable
data class LandDetailRoute(val recordId: String)

@Serializable
data class CitizenServicesRoute(val initialTab: Int = 0, val initialPropertyId: String? = null)

@Serializable
data object OfficialPortalRoute

@Serializable
data object BlockchainLedgerRoute

@Serializable
data object ProfileRoute

@Serializable
data object OnboardingTourRoute
