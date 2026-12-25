package com.landgov.app.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.landgov.app.data.device.DeviceHelpers
import com.landgov.app.data.gis.GisGeometry
import com.landgov.app.data.gis.LatLngPoint
import com.landgov.app.data.gis.MeasurementUnit
import com.landgov.app.data.model.*
import com.landgov.app.ui.components.*
import com.landgov.app.ui.theme.*
import com.landgov.app.ui.viewmodel.UiState
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.*
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource

enum class GisBaseMap(val label: String) {
    SATELLITE("Satellite"),
    HYBRID("Hybrid"),
    STREET("Street"),
    TERRAIN("Terrain")
}

enum class GisToolMode(val label: String) {
    INSPECT("Inspect"),
    DISTANCE("Distance"),
    AREA("Area")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GisMapScreen(
    landRecordsState: UiState<List<LandRecord>>,
    focusedParcelId: String?,
    onOpenDetail: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val allRecords = (landRecordsState as? UiState.Success)?.data.orEmpty()

    var baseMap by remember { mutableStateOf(GisBaseMap.HYBRID) }
    var is3D by remember { mutableStateOf(false) }
    var activeTool by remember { mutableStateOf(GisToolMode.INSPECT) }
    var unit by remember { mutableStateOf(MeasurementUnit.ACRE_GUNTA) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<LandUseCategory?>(null) }

    // Layer visibility state
    var showParcels by remember { mutableStateOf(true) }
    var showLabels by remember { mutableStateOf(true) }
    var showDimensions by remember { mutableStateOf(true) }
    var showDisputes by remember { mutableStateOf(true) }
    var showCoordGrid by remember { mutableStateOf(false) }
    var parcelOpacity by remember { mutableFloatStateOf(0.45f) }

    var showLayersSheet by remember { mutableStateOf(false) }
    var selectedParcel by remember { mutableStateOf<LandRecord?>(null) }
    var measurePoints by remember { mutableStateOf<List<LatLngPoint>>(emptyList()) }
    var gpsLocation by remember { mutableStateOf<LatLngPoint?>(null) }
    var jumpPin by remember { mutableStateOf<LatLngPoint?>(null) }
    var mapBanner by remember { mutableStateOf<String?>(null) }

    val filteredRecords = remember(allRecords, searchQuery, selectedCategory) {
        val q = searchQuery.trim().lowercase()
        val isCoord = GisGeometry.parseLatLngInput(searchQuery) != null
        allRecords.filter { r ->
            val matchCat = selectedCategory == null || r.landUse == selectedCategory
            val matchQuery = isCoord || q.isEmpty() ||
                r.surveyNumber.lowercase().contains(q) ||
                r.propertyId.lowercase().contains(q) ||
                r.village.lowercase().contains(q) ||
                r.taluk.lowercase().contains(q) ||
                r.district.lowercase().contains(q)
            matchCat && matchQuery
        }
    }

    var mapLibreMap by remember { mutableStateOf<MapLibreMap?>(null) }
    var currentStyle by remember { mutableStateOf<Style?>(null) }
    val density = LocalDensity.current
    var topOverlayHeightPx by remember { mutableIntStateOf(with(density) { 128.dp.roundToPx() }) }
    var bottomSheetHeightPx by remember { mutableIntStateOf(with(density) { 280.dp.roundToPx() }) }
    var lastAutoFocusedId by remember(focusedParcelId) { mutableStateOf<String?>(null) }

    val mapView = remember {
        MapLibre.getInstance(context.applicationContext)
        MapView(context).apply {
            onCreate(null)
        }
    }

    val focusParcelOnMap: (LandRecord, Boolean, Boolean) -> Unit = remember(mapView, density) {
        { parcel, animated, tilt3D ->
            val map = mapLibreMap ?: return@remember
            val performCameraMove = move@{
                val viewW = mapView.width
                val viewH = mapView.height
                if (viewW <= 0 || viewH <= 0) return@move

                val leftPad = with(density) { 28.dp.roundToPx() }
                val rightPad = with(density) { 78.dp.roundToPx() }
                val rawTopPad = topOverlayHeightPx + with(density) { 20.dp.roundToPx() }
                val rawBottomPad = bottomSheetHeightPx + with(density) { 24.dp.roundToPx() }
                val maxVerticalPad = (viewH * 0.72f).toInt()
                val totalVert = (rawTopPad + rawBottomPad).coerceAtLeast(1)
                val scale = if (totalVert > maxVerticalPad) maxVerticalPad.toFloat() / totalVert else 1f
                val topPad = (rawTopPad * scale).toInt().coerceAtLeast(with(density) { 24.dp.roundToPx() })
                val bottomPad = (rawBottomPad * scale).toInt().coerceAtLeast(with(density) { 24.dp.roundToPx() })

                val tilt = if (tilt3D) 50.0 else 0.0
                val fallbackCam = CameraPosition.Builder()
                    .target(LatLng(parcel.centroid.lat, parcel.centroid.lng))
                    .zoom(17.2)
                    .tilt(tilt)
                    .build()

                val targetCam = if (parcel.boundaryPoints.size >= 2) {
                    val lats = parcel.boundaryPoints.map { it.lat }
                    val lngs = parcel.boundaryPoints.map { it.lng }
                    val spanLat = (lats.max() - lats.min())
                    val spanLng = (lngs.max() - lngs.min())
                    if (spanLat > 1e-6 || spanLng > 1e-6) {
                        runCatching {
                            val builder = LatLngBounds.Builder()
                            parcel.boundaryPoints.forEach { builder.include(LatLng(it.lat, it.lng)) }
                            val bounds = builder.build()
                            val computed = map.getCameraForLatLngBounds(
                                bounds,
                                intArrayOf(leftPad, topPad, rightPad, bottomPad)
                            )
                            if (computed != null) {
                                CameraPosition.Builder(computed)
                                    .zoom(computed.zoom.coerceIn(13.5, 17.8))
                                    .tilt(tilt)
                                    .build()
                            } else {
                                fallbackCam
                            }
                        }.getOrDefault(fallbackCam)
                    } else {
                        fallbackCam
                    }
                } else {
                    fallbackCam
                }

                val update = CameraUpdateFactory.newCameraPosition(targetCam)
                if (animated) {
                    map.animateCamera(update, 650)
                } else {
                    map.moveCamera(update)
                }
            }

            if (mapView.width > 0 && mapView.height > 0) {
                performCameraMove()
            } else {
                mapView.post { performCameraMove() }
            }
        }
    }

    // Resolve and focus parcel whenever focusedParcelId, records, or map readiness updates
    val matchedFocusedParcel = remember(focusedParcelId, allRecords) {
        if (focusedParcelId.isNullOrBlank()) null
        else {
            val target = focusedParcelId.trim()
            allRecords.firstOrNull {
                it.id == target ||
                    it.propertyId.equals(target, ignoreCase = true) ||
                    it.surveyNumber.equals(target, ignoreCase = true)
            }
        }
    }

    LaunchedEffect(focusedParcelId, matchedFocusedParcel) {
        if (matchedFocusedParcel != null && selectedParcel?.id != matchedFocusedParcel.id) {
            searchQuery = ""
            selectedCategory = null
            showParcels = true
            selectedParcel = matchedFocusedParcel
        }
    }

    LaunchedEffect(mapLibreMap, currentStyle, matchedFocusedParcel, focusedParcelId) {
        val map = mapLibreMap ?: return@LaunchedEffect
        val target = matchedFocusedParcel ?: return@LaunchedEffect
        if (lastAutoFocusedId == target.id) return@LaunchedEffect
        lastAutoFocusedId = target.id
        showLayersSheet = false
        showParcels = true
        selectedParcel = target
        // Frame immediately on initial open so the user lands straight on the selected plot
        focusParcelOnMap(target, false, is3D)
        // Re-apply once layout/sheet measurement settles so the parcel sits dead-center above the sheet
        mapView.postDelayed({
            if (mapLibreMap != null && selectedParcel?.id == target.id) {
                focusParcelOnMap(target, true, is3D)
            }
        }, 180L)
    }

    val locationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val granted = (perms[Manifest.permission.ACCESS_FINE_LOCATION] == true) ||
            (perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true)
        if (granted) {
            scope.launch {
                DeviceHelpers.getCurrentLocation(context)
                    .onSuccess { pt ->
                        gpsLocation = pt
                        mapBanner = "GPS fix: ${String.format("%.5f, %.5f", pt.lat, pt.lng)}"
                        mapLibreMap?.animateCamera(
                            CameraUpdateFactory.newLatLngZoom(LatLng(pt.lat, pt.lng), 16.5)
                        )
                    }
                    .onFailure { mapBanner = it.localizedMessage }
            }
        } else {
            mapBanner = "Location permission denied. Enable GPS to center on your field coordinates."
        }
    }


    val lifecycleHolder = remember(mapView) {
        object {
            var started = false
            var resumed = false
            var disposed = false
            var map: MapLibreMap? = null
        }
    }

    fun destroyMapOnce() {
        if (lifecycleHolder.disposed) return
        lifecycleHolder.disposed = true
        lifecycleHolder.map?.cancelTransitions()
        if (lifecycleHolder.resumed) {
            lifecycleHolder.resumed = false
            mapView.onPause()
        }
        if (lifecycleHolder.started) {
            lifecycleHolder.started = false
            mapView.onStop()
        }
        currentStyle = null
        mapLibreMap = null
        lifecycleHolder.map = null
        mapView.onDestroy()
    }

    // Apply style whenever baseMap changes
    LaunchedEffect(mapLibreMap, baseMap) {
        val map = mapLibreMap ?: return@LaunchedEffect
        if (lifecycleHolder.disposed) return@LaunchedEffect
        val styleJson = buildMapLibreStyleJson(baseMap)
        map.setStyle(Style.Builder().fromJson(styleJson)) { style ->
            if (lifecycleHolder.disposed) return@setStyle
            setupGisSourcesAndLayers(style)
            currentStyle = style
            syncGisGeoJsonData(
                style = style,
                records = filteredRecords,
                selectedParcel = selectedParcel,
                measurePoints = measurePoints,
                activeTool = activeTool,
                gpsLocation = gpsLocation,
                jumpPin = jumpPin,
                showParcels = showParcels,
                showLabels = showLabels,
                showDimensions = showDimensions,
                showDisputes = showDisputes,
                showCoordGrid = showCoordGrid,
                is3D = is3D,
                parcelOpacity = parcelOpacity
            )
        }
    }

    // Reactive layer & data sync without resetting base style
    LaunchedEffect(
        currentStyle,
        filteredRecords,
        selectedParcel,
        measurePoints,
        activeTool,
        gpsLocation,
        jumpPin,
        showParcels,
        showLabels,
        showDimensions,
        showDisputes,
        showCoordGrid,
        is3D,
        parcelOpacity
    ) {
        val style = currentStyle ?: return@LaunchedEffect
        syncGisGeoJsonData(
            style = style,
            records = filteredRecords,
            selectedParcel = selectedParcel,
            measurePoints = measurePoints,
            activeTool = activeTool,
            gpsLocation = gpsLocation,
            jumpPin = jumpPin,
            showParcels = showParcels,
            showLabels = showLabels,
            showDimensions = showDimensions,
            showDisputes = showDisputes,
            showCoordGrid = showCoordGrid,
            is3D = is3D,
            parcelOpacity = parcelOpacity
        )
    }

    // Sync pitch when 3D toggled
    LaunchedEffect(is3D) {
        val map = mapLibreMap ?: return@LaunchedEffect
        val cam = map.cameraPosition
        map.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder(cam)
                    .tilt(if (is3D) 54.0 else 0.0)
                    .build()
            ),
            450
        )
    }

    // Keep latest click behavior updated cleanly
    val latestTool by rememberUpdatedState(activeTool)
    val latestRecords by rememberUpdatedState(filteredRecords)
    val latestIs3D by rememberUpdatedState(is3D)
    val latestMatchedFocused by rememberUpdatedState(matchedFocusedParcel)
    val latestFocusParcel by rememberUpdatedState(focusParcelOnMap)

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            factory = { ctx ->
                val container = SafeMapContainer(ctx) { destroyMapOnce() }
                mapView.apply {
                    (parent as? ViewGroup)?.removeView(this)
                    container.addView(
                        this,
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT
                        )
                    )
                    getMapAsync { map ->
                        if (lifecycleHolder.disposed) return@getMapAsync
                        lifecycleHolder.map = map
                        mapLibreMap = map
                        map.uiSettings.isCompassEnabled = true
                        map.uiSettings.isRotateGesturesEnabled = true
                        map.uiSettings.isTiltGesturesEnabled = true
                        val initialFocus = latestMatchedFocused
                        if (initialFocus != null) {
                            map.cameraPosition = CameraPosition.Builder()
                                .target(LatLng(initialFocus.centroid.lat, initialFocus.centroid.lng))
                                .zoom(17.0)
                                .tilt(if (latestIs3D) 50.0 else 0.0)
                                .build()
                        } else {
                            map.cameraPosition = CameraPosition.Builder()
                                .target(LatLng(12.9716, 77.5946))
                                .zoom(7.5)
                                .build()
                        }

                        map.addOnMapClickListener { latLng ->
                            if (lifecycleHolder.disposed) return@addOnMapClickListener true
                            val pt = LatLngPoint(latLng.latitude, latLng.longitude)
                            if (latestTool == GisToolMode.DISTANCE || latestTool == GisToolMode.AREA) {
                                measurePoints = measurePoints + pt
                            } else {
                                val screenPt = map.projection.toScreenLocation(latLng)
                                val hitFeature = map.queryRenderedFeatures(
                                    screenPt,
                                    "selected-parcel-fill",
                                    "parcels-fill",
                                    "parcels-extrusion"
                                ).firstOrNull()
                                val hitId = hitFeature?.getStringProperty("id")
                                val picked = if (!hitId.isNullOrBlank()) {
                                    latestRecords.firstOrNull { it.id == hitId }
                                } else {
                                    latestRecords.firstOrNull { rec ->
                                        pointInPolygon(pt, rec.boundaryPoints)
                                    }
                                }
                                selectedParcel = picked
                                if (picked != null) {
                                    latestFocusParcel(picked, true, latestIs3D)
                                }
                            }
                            true
                        }
                    }
                }
                container
            },
            onRelease = { destroyMapOnce() },
            modifier = Modifier.fillMaxSize()
        )

        // Registered AFTER AndroidView so Compose LIFO onDispose pauses/stops/destroys
        // MapLibre render thread BEFORE AndroidView detaches the TextureView surface.
        DisposableEffect(lifecycleOwner, mapView) {
            val observer = LifecycleEventObserver { _, event ->
                if (lifecycleHolder.disposed) return@LifecycleEventObserver
                when (event) {
                    Lifecycle.Event.ON_START -> if (!lifecycleHolder.started) {
                        lifecycleHolder.started = true
                        mapView.onStart()
                    }
                    Lifecycle.Event.ON_RESUME -> if (!lifecycleHolder.resumed) {
                        lifecycleHolder.resumed = true
                        mapView.onResume()
                    }
                    Lifecycle.Event.ON_PAUSE -> if (lifecycleHolder.resumed) {
                        lifecycleHolder.resumed = false
                        mapView.onPause()
                    }
                    Lifecycle.Event.ON_STOP -> if (lifecycleHolder.started) {
                        lifecycleHolder.started = false
                        mapView.onStop()
                    }
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                destroyMapOnce()
            }
        }

        // Top Search & Category Filter Overlay
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .onSizeChanged { size ->
                    if (size.height > 0) topOverlayHeightPx = size.height
                }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                tonalElevation = 4.dp,
                shadowElevation = 6.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.padding(start = 6.dp))
                    TextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Survey No or Lat, Lng (e.g. 13.09, 77.59)") },
                        singleLine = true,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("gis_search_input")
                    )
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = {
                            val coord = GisGeometry.parseLatLngInput(searchQuery)
                            if (coord != null) {
                                jumpPin = coord
                                mapBanner = "Jumped to ${String.format("%.5f, %.5f", coord.lat, coord.lng)}"
                                mapLibreMap?.animateCamera(
                                    CameraUpdateFactory.newLatLngZoom(LatLng(coord.lat, coord.lng), 16.5)
                                )
                            } else if (filteredRecords.isNotEmpty()) {
                                val first = filteredRecords.first()
                                selectedParcel = first
                                focusParcelOnMap(first, true, is3D)
                            }
                        }) {
                            Icon(Icons.Filled.MyLocation, contentDescription = "Go to parcel or coordinates")
                        }
                        IconButton(onClick = {
                            searchQuery = ""
                            jumpPin = null
                        }) {
                            Icon(Icons.Filled.Clear, contentDescription = "Clear map search")
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { selectedCategory = null },
                    label = { Text("All (${allRecords.size})") },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                    ),
                    modifier = Modifier.minimumInteractiveComponentSize()
                )
                LandUseCategory.entries.forEach { cat ->
                    val count = remember(allRecords, cat) { allRecords.count { it.landUse == cat } }
                    val zoneColor = landUseColor(cat)
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = {
                            val next = if (selectedCategory == cat) null else cat
                            selectedCategory = next
                            if (next != null) {
                                val matching = allRecords.filter { it.landUse == next }
                                val focusTarget = matching.firstOrNull()
                                if (focusTarget != null) {
                                    selectedParcel = null
                                    showParcels = true
                                    focusCategoryOnMap(mapLibreMap, mapView, matching, density, topOverlayHeightPx, is3D)
                                }
                            }
                        },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(zoneColor, RoundedCornerShape(999.dp))
                            )
                        },
                        label = { Text("${cat.displayName} ($count)") },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                        ),
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("gis_cat_${cat.name.lowercase()}")
                    )
                }
            }

            mapBanner?.let { msg ->
                Surface(
                    color = CivicNavy.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(msg, color = Color.White, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        IconButton(onClick = { mapBanner = null }) {
                            Icon(Icons.Filled.Close, contentDescription = "Dismiss map banner", tint = Color.White)
                        }
                    }
                }
            }
        }

        // Right Control Rail (anchored cleanly below top filters so bottom sheet never hides it)
        val railTopPadding = with(density) { topOverlayHeightPx.toDp() } + 4.dp
        val railBottomPadding = if (selectedParcel != null) {
            with(density) { bottomSheetHeightPx.toDp() } + 8.dp
        } else {
            76.dp
        }
        Surface(
            shape = RoundedCornerShape(18.dp),
            tonalElevation = 4.dp,
            shadowElevation = 6.dp,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = railTopPadding, bottom = railBottomPadding, end = 10.dp)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconButton(
                    onClick = {
                        val nextIdx = (baseMap.ordinal + 1) % GisBaseMap.entries.size
                        baseMap = GisBaseMap.entries[nextIdx]
                        mapBanner = "Base Map: ${baseMap.label}"
                    },
                    modifier = Modifier.testTag("gis_basemap_button")
                ) {
                    Icon(Icons.Filled.SatelliteAlt, contentDescription = "Switch Base Map (${baseMap.label})")
                }
                IconButton(
                    onClick = { is3D = !is3D },
                    modifier = Modifier.testTag("gis_3d_button")
                ) {
                    Icon(
                        if (is3D) Icons.Filled.ViewInAr else Icons.Filled.Map,
                        contentDescription = "Toggle 3D Extrusion",
                        tint = if (is3D) EmeraldGov else LocalContentColor.current
                    )
                }
                IconButton(
                    onClick = { showLayersSheet = true },
                    modifier = Modifier.testTag("gis_layers_button")
                ) {
                    Icon(Icons.Filled.Layers, contentDescription = "GIS Layers & Opacity")
                }
                IconButton(
                    onClick = {
                        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        if (fine || coarse) {
                            scope.launch {
                                DeviceHelpers.getCurrentLocation(context)
                                    .onSuccess { pt ->
                                        gpsLocation = pt
                                        mapBanner = "GPS fix: ${String.format("%.5f, %.5f", pt.lat, pt.lng)}"
                                        mapLibreMap?.animateCamera(
                                            CameraUpdateFactory.newLatLngZoom(LatLng(pt.lat, pt.lng), 16.5)
                                        )
                                    }
                                    .onFailure { mapBanner = it.localizedMessage }
                            }
                        } else {
                            locationPermLauncher.launch(
                                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                            )
                        }
                    },
                    modifier = Modifier.testTag("gis_gps_button")
                ) {
                    Icon(Icons.Filled.GpsFixed, contentDescription = "Center on GPS Location")
                }
                IconButton(
                    onClick = {
                        selectedParcel = null
                        if (filteredRecords.isNotEmpty()) {
                            val builder = LatLngBounds.Builder()
                            filteredRecords.forEach { builder.include(LatLng(it.centroid.lat, it.centroid.lng)) }
                            mapLibreMap?.animateCamera(CameraUpdateFactory.newLatLngBounds(builder.build(), 90))
                        }
                    },
                    modifier = Modifier.testTag("gis_fit_all_button")
                ) {
                    Icon(Icons.Filled.FitScreen, contentDescription = "Fit All Karnataka Parcels")
                }
                IconButton(onClick = { mapLibreMap?.animateCamera(CameraUpdateFactory.zoomIn()) }) {
                    Icon(Icons.Filled.Add, contentDescription = "Zoom In")
                }
                IconButton(onClick = { mapLibreMap?.animateCamera(CameraUpdateFactory.zoomOut()) }) {
                    Icon(Icons.Filled.Remove, contentDescription = "Zoom Out")
                }
                IconButton(
                    onClick = {
                        val geoJson = GisGeometry.buildGeoJsonFeatureCollection(filteredRecords)
                        DeviceHelpers.shareGeoJsonFile(context, "karnataka_parcels.geojson", geoJson)
                    },
                    modifier = Modifier.testTag("gis_export_geojson_button")
                ) {
                    Icon(Icons.Filled.Share, contentDescription = "Export Map GeoJSON")
                }
            }
        }

        // Bottom Measure HUD & Tool Controls
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (activeTool != GisToolMode.INSPECT && measurePoints.isNotEmpty()) {
                val metricText = if (activeTool == GisToolMode.DISTANCE) {
                    val dist = GisGeometry.polylineLengthMeters(measurePoints)
                    "Length: ${GisGeometry.formatDistance(dist, unit)} (${measurePoints.size} pts)"
                } else {
                    val area = GisGeometry.polygonAreaSqMeters(measurePoints)
                    val peri = GisGeometry.polygonPerimeterMeters(measurePoints)
                    "Area: ${GisGeometry.formatArea(area, unit)} · Perim: ${GisGeometry.formatDistance(peri, unit)}"
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = CivicNavy,
                    shadowElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(metricText, color = Color.White, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                        IconButton(onClick = { if (measurePoints.isNotEmpty()) measurePoints = measurePoints.dropLast(1) }) {
                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo vertex", tint = Color.White)
                        }
                        IconButton(onClick = { measurePoints = emptyList() }) {
                            Icon(Icons.Filled.DeleteSweep, contentDescription = "Clear measurement", tint = AmberLight)
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(18.dp),
                tonalElevation = 4.dp,
                shadowElevation = 6.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GisToolMode.entries.forEach { tool ->
                        FilterChip(
                            selected = activeTool == tool,
                            onClick = { activeTool = tool },
                            label = { Text(tool.label) },
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("gis_tool_${tool.name.lowercase()}")
                        )
                    }
                    VerticalDivider(modifier = Modifier.height(24.dp))
                    AssistChip(
                        onClick = {
                            val next = (unit.ordinal + 1) % MeasurementUnit.entries.size
                            unit = MeasurementUnit.entries[next]
                        },
                        label = { Text("Unit: ${unit.label}") },
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("gis_unit_chip")
                    )
                }
            }
        }
        // In-container GIS Layers & Opacity Sheet (avoids secondary Dialog window Surface churn)
        BackHandler(enabled = showLayersSheet || selectedParcel != null) {
            if (showLayersSheet) showLayersSheet = false
            else selectedParcel = null
        }

        // Only dim/block the map for the modal layers drawer — keep the map fully bright
        // and interactive when inspecting a selected land parcel above the bottom sheet.
        AnimatedVisibility(
            visible = showLayersSheet,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        showLayersSheet = false
                    }
            )
        }

        AnimatedVisibility(
            visible = showLayersSheet,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Surface(
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                tonalElevation = 6.dp,
                shadowElevation = 12.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("GIS Layers & Base Map", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        IconButton(onClick = { showLayersSheet = false }) {
                            Icon(Icons.Filled.Close, contentDescription = "Close layers panel")
                        }
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GisBaseMap.entries.forEach { bm ->
                            FilterChip(
                                selected = baseMap == bm,
                                onClick = { baseMap = bm },
                                label = { Text(bm.label) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            )
                        }
                    }
                    LayerToggleRow("Parcel Boundaries & Fills", showParcels) { showParcels = it }
                    LayerToggleRow("Survey No Labels", showLabels) { showLabels = it }
                    LayerToggleRow("Edge Dimensions & Vertices", showDimensions) { showDimensions = it }
                    LayerToggleRow("Dispute / Restriction Rings", showDisputes) { showDisputes = it }
                    LayerToggleRow("Coordinate Reference Grid", showCoordGrid) { showCoordGrid = it }

                    Text("Parcel Opacity (${(parcelOpacity * 100).toInt()}%)", style = MaterialTheme.typography.labelLarge)
                    Slider(value = parcelOpacity, onValueChange = { parcelOpacity = it }, valueRange = 0.1f..0.9f)

                    HorizontalDivider()
                    Text("Land-Use Area Legend", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LandUseCategory.entries.forEach { cat ->
                            val count = allRecords.count { it.landUse == cat }
                            val isSelectedCat = selectedCategory == cat
                            Surface(
                                color = if (isSelectedCat) landUseColor(cat).copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val next = if (selectedCategory == cat) null else cat
                                        selectedCategory = next
                                        showLayersSheet = false
                                        if (next != null) {
                                            val matching = allRecords.filter { it.landUse == next }
                                            if (matching.isNotEmpty()) {
                                                selectedParcel = null
                                                showParcels = true
                                                focusCategoryOnMap(mapLibreMap, mapView, matching, density, topOverlayHeightPx, is3D)
                                            }
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    LandUsePatternSwatch(
                                        category = cat,
                                        color = landUseColor(cat),
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(landUseAreaLabel(cat), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                        Text(landUsePatternDesc(cat), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Text("$count", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }

        AnimatedVisibility(
            visible = selectedParcel != null && !showLayersSheet,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            selectedParcel?.let { parcel ->
                val breakdown = remember(parcel.areaSqMeters) { GisGeometry.areaBreakdown(parcel.areaSqMeters) }
                val perim = remember(parcel.boundaryPoints) { GisGeometry.polygonPerimeterMeters(parcel.boundaryPoints) }
                val segs = remember(parcel.boundaryPoints) { GisGeometry.polygonSegments(parcel.boundaryPoints) }

                Surface(
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    tonalElevation = 6.dp,
                    shadowElevation = 12.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                        .onSizeChanged { size ->
                            if (size.height > 0) bottomSheetHeightPx = size.height
                        }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(parcel.surveyNumber, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                                Text(parcel.propertyId, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                VerificationBadge(parcel.verificationStatus)
                                IconButton(
                                    onClick = { focusParcelOnMap(parcel, true, is3D) },
                                    modifier = Modifier.testTag("gis_focus_selected_parcel")
                                ) {
                                    Icon(
                                        Icons.Filled.CenterFocusStrong,
                                        contentDescription = "Center map on this land parcel",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(onClick = { selectedParcel = null }) {
                                    Icon(Icons.Filled.Close, contentDescription = "Close parcel inspector")
                                }
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            LandUseBadge(parcel.landUse)
                            if (parcel.disputeStatus != DisputeStatus.NONE) {
                                DisputeBadge(parcel.disputeStatus)
                            }
                            Surface(
                                color = Color(0xFFFEF9C3),
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .background(Color(0xFFEAB308), RoundedCornerShape(999.dp))
                                    )
                                    Text(
                                        "Highlighted on map",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF713F12),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        Text("${parcel.village}, ${parcel.taluk}, ${parcel.district}, ${parcel.state}", style = MaterialTheme.typography.bodyMedium)

                        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Measured Area: ${GisGeometry.formatArea(parcel.areaSqMeters, unit)}", fontWeight = FontWeight.Bold)
                                Text("Acres/Guntas: ${breakdown.acresGuntas} · ${breakdown.sqMeters} · ${breakdown.sqFeet}", style = MaterialTheme.typography.bodySmall)
                                Text(
                                    "Geodesic Perimeter: ${GisGeometry.formatDistance(perim, unit)} · ${segs.size} edges · ${String.format("%.5f, %.5f", parcel.centroid.lat, parcel.centroid.lng)}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    val id = parcel.id
                                    selectedParcel = null
                                    onOpenDetail(id)
                                },
                                modifier = Modifier.weight(1f).height(48.dp).testTag("gis_sheet_open_detail")
                            ) {
                                Text("Full Land Record")
                            }
                            OutlinedButton(
                                onClick = {
                                    val geo = GisGeometry.buildGeoJsonFeatureCollection(listOf(parcel))
                                    DeviceHelpers.shareGeoJsonFile(context, "${parcel.propertyId}.geojson", geo)
                                },
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Text("Export GeoJSON")
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }
    }
}

private class SafeMapContainer(
    context: Context,
    private val onDetaching: () -> Unit
) : FrameLayout(context) {
    override fun onDetachedFromWindow() {
        onDetaching()
        super.onDetachedFromWindow()
    }
}

@Composable
private fun LayerToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun pointInPolygon(point: LatLngPoint, polygon: List<LatLngPoint>): Boolean {
    if (polygon.size < 3) return false
    var inside = false
    var j = polygon.size - 1
    for (i in polygon.indices) {
        val xi = polygon[i].lng
        val yi = polygon[i].lat
        val xj = polygon[j].lng
        val yj = polygon[j].lat
        val intersect = ((yi > point.lat) != (yj > point.lat)) &&
            (point.lng < (xj - xi) * (point.lat - yi) / ((yj - yi).takeIf { it != 0.0 } ?: 1e-12) + xi)
        if (intersect) inside = !inside
        j = i
    }
    return inside
}

private fun buildMapLibreStyleJson(baseMap: GisBaseMap): String {
    val sources = JSONObject()
    val layers = JSONArray()

    when (baseMap) {
        GisBaseMap.SATELLITE -> {
            sources.put("esri-sat", rasterTileSource("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}", 19))
            layers.put(rasterLayer("esri-sat-layer", "esri-sat"))
        }
        GisBaseMap.HYBRID -> {
            sources.put("esri-sat", rasterTileSource("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}", 19))
            sources.put("esri-ref", rasterTileSource("https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer/tile/{z}/{y}/{x}", 19))
            layers.put(rasterLayer("esri-sat-layer", "esri-sat"))
            layers.put(rasterLayer("esri-ref-layer", "esri-ref"))
        }
        GisBaseMap.STREET -> {
            sources.put("osm", rasterTileSource("https://tile.openstreetmap.org/{z}/{x}/{y}.png", 19))
            layers.put(rasterLayer("osm-layer", "osm"))
        }
        GisBaseMap.TERRAIN -> {
            sources.put("topo", rasterTileSource("https://tile.opentopomap.org/{z}/{x}/{y}.png", 17))
            layers.put(rasterLayer("topo-layer", "topo"))
        }
    }

    return JSONObject().apply {
        put("version", 8)
        put("glyphs", "https://demotiles.maplibre.org/font/{fontstack}/{range}.pbf")
        put("sources", sources)
        put("layers", layers)
    }.toString()
}

private fun rasterTileSource(url: String, maxZoom: Int): JSONObject = JSONObject().apply {
    put("type", "raster")
    put("tiles", JSONArray().put(url))
    put("tileSize", 256)
    put("maxzoom", maxZoom)
}

private fun rasterLayer(id: String, sourceId: String): JSONObject = JSONObject().apply {
    put("id", id)
    put("type", "raster")
    put("source", sourceId)
}

private fun setupGisSourcesAndLayers(style: Style) {
    val emptyCollection = """{"type":"FeatureCollection","features":[]}"""
    listOf(
        "grid-src",
        "parcels-src",
        "parcels-pattern-src",
        "parcels-pattern-pts-src",
        "disputes-src",
        "selected-parcel-src",
        "selected-parcel-vertices-src",
        "selected-parcel-pin-src",
        "selected-parcel-label-src",
        "vertices-src",
        "labels-src",
        "dimensions-src",
        "measure-src",
        "measure-pts-src",
        "pins-src"
    ).forEach { id ->
        if (style.getSource(id) == null) {
            style.addSource(GeoJsonSource(id, emptyCollection))
        }
    }

    if (style.getLayer("grid-line") == null) {
        style.addLayer(
            LineLayer("grid-line", "grid-src").withProperties(
                PropertyFactory.lineColor("#94A3B8"),
                PropertyFactory.lineWidth(0.8f),
                PropertyFactory.lineOpacity(0.45f)
            )
        )
    }

    if (style.getLayer("parcels-fill") == null) {
        style.addLayer(
            FillLayer("parcels-fill", "parcels-src").withProperties(
                PropertyFactory.fillColor(Expression.get("color")),
                PropertyFactory.fillOpacity(0.45f)
            )
        )
    }

    // Pure vector polygon-clipped pattern overlays (avoids MapLibre fillPattern/addImage RenderThread crashes)
    if (style.getLayer("parcels-pattern-lines") == null) {
        style.addLayer(
            LineLayer("parcels-pattern-lines", "parcels-pattern-src").withProperties(
                PropertyFactory.lineColor(Expression.get("color")),
                PropertyFactory.lineWidth(Expression.get("width")),
                PropertyFactory.lineOpacity(0.75f)
            )
        )
    }

    if (style.getLayer("parcels-pattern-dots") == null) {
        style.addLayer(
            CircleLayer("parcels-pattern-dots", "parcels-pattern-pts-src").withProperties(
                PropertyFactory.circleRadius(Expression.get("radius")),
                PropertyFactory.circleColor(Expression.get("color")),
                PropertyFactory.circleStrokeColor(Expression.get("strokeColor")),
                PropertyFactory.circleStrokeWidth(1f),
                PropertyFactory.circleOpacity(0.88f)
            )
        )
    }

    if (style.getLayer("parcels-extrusion") == null) {
        style.addLayer(
            FillExtrusionLayer("parcels-extrusion", "parcels-src").withProperties(
                PropertyFactory.fillExtrusionColor(Expression.get("color")),
                PropertyFactory.fillExtrusionHeight(Expression.get("extrudeHeight")),
                PropertyFactory.fillExtrusionBase(0f),
                PropertyFactory.fillExtrusionOpacity(0.72f),
                PropertyFactory.visibility(Property.NONE)
            )
        )
    }

    if (style.getLayer("parcels-line") == null) {
        style.addLayer(
            LineLayer("parcels-line", "parcels-src").withProperties(
                PropertyFactory.lineColor(Expression.get("outlineColor")),
                PropertyFactory.lineWidth(Expression.get("outlineWidth"))
            )
        )
    }

    if (style.getLayer("disputes-line") == null) {
        style.addLayer(
            LineLayer("disputes-line", "disputes-src").withProperties(
                PropertyFactory.lineColor(Expression.get("color")),
                PropertyFactory.lineWidth(3f),
                PropertyFactory.lineDasharray(arrayOf(2.5f, 2f))
            )
        )
    }

    if (style.getLayer("vertices-circle") == null) {
        style.addLayer(
            CircleLayer("vertices-circle", "vertices-src").withProperties(
                PropertyFactory.circleRadius(3.5f),
                PropertyFactory.circleColor("#FFFFFF"),
                PropertyFactory.circleStrokeColor("#0F2A4A"),
                PropertyFactory.circleStrokeWidth(1.5f)
            )
        )
    }

    if (style.getLayer("labels-symbol") == null) {
        style.addLayer(
            SymbolLayer("labels-symbol", "labels-src").withProperties(
                PropertyFactory.textField(Expression.get("label")),
                PropertyFactory.textSize(11f),
                PropertyFactory.textColor("#FFFFFF"),
                PropertyFactory.textHaloColor("#0F172A"),
                PropertyFactory.textHaloWidth(1.8f),
                PropertyFactory.textFont(arrayOf("Open Sans Semibold")),
                PropertyFactory.textAllowOverlap(false)
            )
        )
    }

    if (style.getLayer("dimensions-symbol") == null) {
        style.addLayer(
            SymbolLayer("dimensions-symbol", "dimensions-src").withProperties(
                PropertyFactory.textField(Expression.get("label")),
                PropertyFactory.textSize(9.5f),
                PropertyFactory.textColor("#E2E8F0"),
                PropertyFactory.textHaloColor("#0F172A"),
                PropertyFactory.textHaloWidth(1.5f),
                PropertyFactory.textFont(arrayOf("Open Sans Semibold"))
            )
        )
    }

    if (style.getLayer("measure-fill") == null) {
        style.addLayer(
            FillLayer("measure-fill", "measure-src").withProperties(
                PropertyFactory.fillColor("#38BDF8"),
                PropertyFactory.fillOpacity(0.28f)
            )
        )
    }

    if (style.getLayer("measure-line") == null) {
        style.addLayer(
            LineLayer("measure-line", "measure-src").withProperties(
                PropertyFactory.lineColor("#38BDF8"),
                PropertyFactory.lineWidth(3f)
            )
        )
    }

    if (style.getLayer("measure-pts") == null) {
        style.addLayer(
            CircleLayer("measure-pts", "measure-pts-src").withProperties(
                PropertyFactory.circleRadius(6f),
                PropertyFactory.circleColor("#38BDF8"),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(2f)
            )
        )
    }

    if (style.getLayer("pins-circle") == null) {
        style.addLayer(
            CircleLayer("pins-circle", "pins-src").withProperties(
                PropertyFactory.circleRadius(8f),
                PropertyFactory.circleColor(Expression.get("color")),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(2.5f)
            )
        )
    }

    // High-contrast selected land parcel highlight layers (rendered on top of everything)
    if (style.getLayer("selected-parcel-fill") == null) {
        style.addLayer(
            FillLayer("selected-parcel-fill", "selected-parcel-src").withProperties(
                PropertyFactory.fillColor("#FACC15"),
                PropertyFactory.fillOpacity(0.36f)
            )
        )
    }

    if (style.getLayer("selected-parcel-glow") == null) {
        style.addLayer(
            LineLayer("selected-parcel-glow", "selected-parcel-src").withProperties(
                PropertyFactory.lineColor("#0F172A"),
                PropertyFactory.lineWidth(9.5f),
                PropertyFactory.lineOpacity(0.85f),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND)
            )
        )
    }

    if (style.getLayer("selected-parcel-line") == null) {
        style.addLayer(
            LineLayer("selected-parcel-line", "selected-parcel-src").withProperties(
                PropertyFactory.lineColor("#FACC15"),
                PropertyFactory.lineWidth(4.5f),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND)
            )
        )
    }

    if (style.getLayer("selected-parcel-vertices-halo") == null) {
        style.addLayer(
            CircleLayer("selected-parcel-vertices-halo", "selected-parcel-vertices-src").withProperties(
                PropertyFactory.circleRadius(10f),
                PropertyFactory.circleColor("#FACC15"),
                PropertyFactory.circleOpacity(0.42f)
            )
        )
    }

    if (style.getLayer("selected-parcel-vertices") == null) {
        style.addLayer(
            CircleLayer("selected-parcel-vertices", "selected-parcel-vertices-src").withProperties(
                PropertyFactory.circleRadius(5.5f),
                PropertyFactory.circleColor("#FFFFFF"),
                PropertyFactory.circleStrokeColor("#0F172A"),
                PropertyFactory.circleStrokeWidth(2.2f)
            )
        )
    }

    if (style.getLayer("selected-parcel-pin-halo") == null) {
        style.addLayer(
            CircleLayer("selected-parcel-pin-halo", "selected-parcel-pin-src").withProperties(
                PropertyFactory.circleRadius(20f),
                PropertyFactory.circleColor("#FACC15"),
                PropertyFactory.circleOpacity(0.28f),
                PropertyFactory.circleStrokeColor("#FACC15"),
                PropertyFactory.circleStrokeWidth(2f)
            )
        )
    }

    if (style.getLayer("selected-parcel-pin-dot") == null) {
        style.addLayer(
            CircleLayer("selected-parcel-pin-dot", "selected-parcel-pin-src").withProperties(
                PropertyFactory.circleRadius(7.5f),
                PropertyFactory.circleColor("#FACC15"),
                PropertyFactory.circleStrokeColor("#0F172A"),
                PropertyFactory.circleStrokeWidth(2.5f)
            )
        )
    }

    if (style.getLayer("selected-parcel-label") == null) {
        style.addLayer(
            SymbolLayer("selected-parcel-label", "selected-parcel-label-src").withProperties(
                PropertyFactory.textField(Expression.get("label")),
                PropertyFactory.textSize(13.5f),
                PropertyFactory.textColor("#FEF08A"),
                PropertyFactory.textHaloColor("#0F172A"),
                PropertyFactory.textHaloWidth(2.4f),
                PropertyFactory.textFont(arrayOf("Open Sans Semibold")),
                PropertyFactory.textOffset(arrayOf(0f, -1.9f)),
                PropertyFactory.textAllowOverlap(true),
                PropertyFactory.textIgnorePlacement(true)
            )
        )
    }
}

private fun syncGisGeoJsonData(
    style: Style,
    records: List<LandRecord>,
    selectedParcel: LandRecord?,
    measurePoints: List<LatLngPoint>,
    activeTool: GisToolMode,
    gpsLocation: LatLngPoint?,
    jumpPin: LatLngPoint?,
    showParcels: Boolean,
    showLabels: Boolean,
    showDimensions: Boolean,
    showDisputes: Boolean,
    showCoordGrid: Boolean,
    is3D: Boolean,
    parcelOpacity: Float
) {
    val parcelFeatures = JSONArray()
    val patternLineFeatures = JSONArray()
    val patternDotFeatures = JSONArray()
    val disputeFeatures = JSONArray()
    val labelFeatures = JSONArray()
    val dimFeatures = JSONArray()
    val vertexFeatures = JSONArray()

    val selectedParcelFeatures = JSONArray()
    val selectedVertexFeatures = JSONArray()
    val selectedPinFeatures = JSONArray()
    val selectedLabelFeatures = JSONArray()

    records.forEach { rec ->
        if (rec.boundaryPoints.size >= 3) {
            val isSelected = selectedParcel?.id == rec.id
            val ring = JSONArray()
            rec.boundaryPoints.forEach { pt ->
                ring.put(JSONArray().put(pt.lng).put(pt.lat))
                if (showDimensions && !isSelected) {
                    vertexFeatures.put(pointFeature(pt.lng, pt.lat, JSONObject()))
                }
            }
            ring.put(JSONArray().put(rec.boundaryPoints.first().lng).put(rec.boundaryPoints.first().lat))

            val extrudeHeight = when (rec.landUse) {
                LandUseCategory.COMMERCIAL -> 32.0
                LandUseCategory.INDUSTRIAL -> 26.0
                LandUseCategory.GOVERNMENT -> 24.0
                LandUseCategory.RESIDENTIAL -> 14.0
                LandUseCategory.AGRICULTURAL -> 4.0
            }

            parcelFeatures.put(
                JSONObject().apply {
                    put("type", "Feature")
                    put("geometry", JSONObject().apply {
                        put("type", "Polygon")
                        put("coordinates", JSONArray().put(ring))
                    })
                    put("properties", JSONObject().apply {
                        val zoneHex = landUseColorHex(rec.landUse)
                        put("id", rec.id)
                        put("landUse", rec.landUse.name)
                        put("color", if (isSelected && is3D) "#FACC15" else zoneHex)
                        put("outlineColor", if (isSelected) "#FACC15" else zoneHex)
                        put("outlineWidth", if (isSelected) 3.8 else 2.2)
                        put("extrudeHeight", if (isSelected) extrudeHeight + 8.0 else extrudeHeight)
                    })
                }
            )

            appendZonePatternFeatures(rec, patternLineFeatures, patternDotFeatures)

            if (rec.disputeStatus != DisputeStatus.NONE) {
                disputeFeatures.put(
                    JSONObject().apply {
                        put("type", "Feature")
                        put("geometry", JSONObject().apply {
                            put("type", "LineString")
                            put("coordinates", ring)
                        })
                        put("properties", JSONObject().apply {
                            put(
                                "color",
                                when (rec.disputeStatus) {
                                    DisputeStatus.DISPUTED -> "#EF4444"
                                    DisputeStatus.UNDER_REVIEW -> "#F59E0B"
                                    DisputeStatus.RESTRICTED -> "#A855F7"
                                    DisputeStatus.NONE -> "#38BDF8"
                                }
                            )
                        })
                    }
                )
            }

            if (!isSelected) {
                labelFeatures.put(
                    pointFeature(
                        rec.centroid.lng,
                        rec.centroid.lat,
                        JSONObject().put("label", "${rec.surveyNumber}\n${landUseAreaLabel(rec.landUse)}")
                    )
                )
            }

            if (showDimensions && (isSelected || records.size <= 12)) {
                GisGeometry.polygonSegments(rec.boundaryPoints).forEach { seg ->
                    dimFeatures.put(
                        pointFeature(
                            seg.mid.lng,
                            seg.mid.lat,
                            JSONObject().put("label", "${String.format("%.0f", seg.lengthMeters)}m")
                        )
                    )
                }
            }
        }
    }

    // Always build dedicated highlight geometry for the selected parcel even if filtered out
    selectedParcel?.let { sel ->
        if (sel.boundaryPoints.size >= 3) {
            val ring = JSONArray()
            sel.boundaryPoints.forEach { pt ->
                ring.put(JSONArray().put(pt.lng).put(pt.lat))
                selectedVertexFeatures.put(pointFeature(pt.lng, pt.lat, JSONObject()))
            }
            ring.put(JSONArray().put(sel.boundaryPoints.first().lng).put(sel.boundaryPoints.first().lat))
            selectedParcelFeatures.put(
                JSONObject().apply {
                    put("type", "Feature")
                    put("geometry", JSONObject().apply {
                        put("type", "Polygon")
                        put("coordinates", JSONArray().put(ring))
                    })
                    put("properties", JSONObject().put("id", sel.id))
                }
            )
        }
        selectedPinFeatures.put(pointFeature(sel.centroid.lng, sel.centroid.lat, JSONObject()))
        selectedLabelFeatures.put(
            pointFeature(
                sel.centroid.lng,
                sel.centroid.lat,
                JSONObject().put("label", "${sel.surveyNumber}\n${landUseAreaLabel(sel.landUse)}")
            )
        )
    }

    style.getSourceAs<GeoJsonSource>("parcels-src")?.setGeoJson(featureCollection(parcelFeatures))
    style.getSourceAs<GeoJsonSource>("parcels-pattern-src")?.setGeoJson(featureCollection(patternLineFeatures))
    style.getSourceAs<GeoJsonSource>("parcels-pattern-pts-src")?.setGeoJson(featureCollection(patternDotFeatures))
    style.getSourceAs<GeoJsonSource>("disputes-src")?.setGeoJson(featureCollection(disputeFeatures))
    style.getSourceAs<GeoJsonSource>("labels-src")?.setGeoJson(featureCollection(labelFeatures))
    style.getSourceAs<GeoJsonSource>("dimensions-src")?.setGeoJson(featureCollection(dimFeatures))
    style.getSourceAs<GeoJsonSource>("vertices-src")?.setGeoJson(featureCollection(vertexFeatures))
    style.getSourceAs<GeoJsonSource>("selected-parcel-src")?.setGeoJson(featureCollection(selectedParcelFeatures))
    style.getSourceAs<GeoJsonSource>("selected-parcel-vertices-src")?.setGeoJson(featureCollection(selectedVertexFeatures))
    style.getSourceAs<GeoJsonSource>("selected-parcel-pin-src")?.setGeoJson(featureCollection(selectedPinFeatures))
    style.getSourceAs<GeoJsonSource>("selected-parcel-label-src")?.setGeoJson(featureCollection(selectedLabelFeatures))

    // Measurement GeoJSON
    val measureFeatures = JSONArray()
    val measurePtFeatures = JSONArray()
    measurePoints.forEach { pt ->
        measurePtFeatures.put(pointFeature(pt.lng, pt.lat, JSONObject()))
    }
    if (measurePoints.size >= 2) {
        val coords = JSONArray()
        measurePoints.forEach { coords.put(JSONArray().put(it.lng).put(it.lat)) }
        if (activeTool == GisToolMode.AREA && measurePoints.size >= 3) {
            coords.put(JSONArray().put(measurePoints.first().lng).put(measurePoints.first().lat))
            measureFeatures.put(JSONObject().apply {
                put("type", "Feature")
                put("geometry", JSONObject().apply {
                    put("type", "Polygon")
                    put("coordinates", JSONArray().put(coords))
                })
                put("properties", JSONObject())
            })
        } else {
            measureFeatures.put(JSONObject().apply {
                put("type", "Feature")
                put("geometry", JSONObject().apply {
                    put("type", "LineString")
                    put("coordinates", coords)
                })
                put("properties", JSONObject())
            })
        }
    }
    style.getSourceAs<GeoJsonSource>("measure-src")?.setGeoJson(featureCollection(measureFeatures))
    style.getSourceAs<GeoJsonSource>("measure-pts-src")?.setGeoJson(featureCollection(measurePtFeatures))

    // GPS + Jump Pin
    val pinFeatures = JSONArray()
    gpsLocation?.let { pt ->
        pinFeatures.put(pointFeature(pt.lng, pt.lat, JSONObject().put("color", "#0284C7")))
    }
    jumpPin?.let { pt ->
        pinFeatures.put(pointFeature(pt.lng, pt.lat, JSONObject().put("color", "#F59E0B")))
    }
    style.getSourceAs<GeoJsonSource>("pins-src")?.setGeoJson(featureCollection(pinFeatures))

    // Coordinate reference grid around Karnataka
    val gridFeatures = JSONArray()
    if (showCoordGrid) {
        var lat = 11.5
        while (lat <= 18.5) {
            gridFeatures.put(lineFeature(listOf(74.0 to lat, 78.8 to lat)))
            lat += 0.5
        }
        var lng = 74.0
        while (lng <= 78.8) {
            gridFeatures.put(lineFeature(listOf(lng to 11.5, lng to 18.5)))
            lng += 0.5
        }
    }
    style.getSourceAs<GeoJsonSource>("grid-src")?.setGeoJson(featureCollection(gridFeatures))

    // Update layer visibilities & opacity
    style.getLayer("parcels-fill")?.setProperties(
        PropertyFactory.visibility(if (showParcels && !is3D) Property.VISIBLE else Property.NONE),
        PropertyFactory.fillOpacity(parcelOpacity)
    )
    style.getLayer("parcels-pattern-lines")?.setProperties(
        PropertyFactory.visibility(if (showParcels && !is3D) Property.VISIBLE else Property.NONE),
        PropertyFactory.lineOpacity((parcelOpacity + 0.30f).coerceAtMost(0.95f))
    )
    style.getLayer("parcels-pattern-dots")?.setProperties(
        PropertyFactory.visibility(if (showParcels && !is3D) Property.VISIBLE else Property.NONE),
        PropertyFactory.circleOpacity((parcelOpacity + 0.35f).coerceAtMost(0.95f))
    )
    style.getLayer("parcels-extrusion")?.setProperties(
        PropertyFactory.visibility(if (showParcels && is3D) Property.VISIBLE else Property.NONE),
        PropertyFactory.fillExtrusionOpacity((parcelOpacity + 0.2f).coerceAtMost(0.92f))
    )
    style.getLayer("parcels-line")?.setProperties(
        PropertyFactory.visibility(if (showParcels) Property.VISIBLE else Property.NONE)
    )
    style.getLayer("disputes-line")?.setProperties(
        PropertyFactory.visibility(if (showDisputes) Property.VISIBLE else Property.NONE)
    )
    style.getLayer("labels-symbol")?.setProperties(
        PropertyFactory.visibility(if (showLabels) Property.VISIBLE else Property.NONE)
    )
    style.getLayer("dimensions-symbol")?.setProperties(
        PropertyFactory.visibility(if (showDimensions) Property.VISIBLE else Property.NONE)
    )
    style.getLayer("vertices-circle")?.setProperties(
        PropertyFactory.visibility(if (showDimensions) Property.VISIBLE else Property.NONE)
    )
    style.getLayer("grid-line")?.setProperties(
        PropertyFactory.visibility(if (showCoordGrid) Property.VISIBLE else Property.NONE)
    )
    val hasSel = selectedParcel != null
    val selVisible = if (hasSel) Property.VISIBLE else Property.NONE
    style.getLayer("selected-parcel-fill")?.setProperties(
        PropertyFactory.visibility(if (hasSel && !is3D) Property.VISIBLE else Property.NONE)
    )
    style.getLayer("selected-parcel-glow")?.setProperties(PropertyFactory.visibility(selVisible))
    style.getLayer("selected-parcel-line")?.setProperties(PropertyFactory.visibility(selVisible))
    style.getLayer("selected-parcel-vertices-halo")?.setProperties(PropertyFactory.visibility(selVisible))
    style.getLayer("selected-parcel-vertices")?.setProperties(PropertyFactory.visibility(selVisible))
    style.getLayer("selected-parcel-pin-halo")?.setProperties(PropertyFactory.visibility(selVisible))
    style.getLayer("selected-parcel-pin-dot")?.setProperties(PropertyFactory.visibility(selVisible))
    style.getLayer("selected-parcel-label")?.setProperties(PropertyFactory.visibility(selVisible))
}

private fun featureCollection(features: JSONArray): String = JSONObject().apply {
    put("type", "FeatureCollection")
    put("features", features)
}.toString()

private fun pointFeature(lng: Double, lat: Double, props: JSONObject): JSONObject = JSONObject().apply {
    put("type", "Feature")
    put("geometry", JSONObject().apply {
        put("type", "Point")
        put("coordinates", JSONArray().put(lng).put(lat))
    })
    put("properties", props)
}

private fun lineFeature(points: List<Pair<Double, Double>>): JSONObject {
    val arr = JSONArray()
    points.forEach { (lng, lat) -> arr.put(JSONArray().put(lng).put(lat)) }
    return JSONObject().apply {
        put("type", "Feature")
        put("geometry", JSONObject().apply {
            put("type", "LineString")
            put("coordinates", arr)
        })
        put("properties", JSONObject())
    }
}

private fun landUseAreaLabel(category: LandUseCategory): String = when (category) {
    LandUseCategory.RESIDENTIAL -> "Residential Area"
    LandUseCategory.AGRICULTURAL -> "Agricultural Area"
    LandUseCategory.COMMERCIAL -> "Commercial Area"
    LandUseCategory.INDUSTRIAL -> "Industrial Area"
    LandUseCategory.GOVERNMENT -> "Government Area"
}

private fun landUsePatternDesc(category: LandUseCategory): String = when (category) {
    LandUseCategory.RESIDENTIAL -> "Housing plot grid & dots (blue zone)"
    LandUseCategory.AGRICULTURAL -> "Crop furrow diagonal stripes (green zone)"
    LandUseCategory.COMMERCIAL -> "Cross-hatch trade grid (amber zone)"
    LandUseCategory.INDUSTRIAL -> "Heavy diagonal stripes (violet zone)"
    LandUseCategory.GOVERNMENT -> "Horizontal civic bands & emblem (crimson zone)"
}

@Composable
private fun LandUsePatternSwatch(
    category: LandUseCategory,
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .background(color.copy(alpha = 0.38f), RoundedCornerShape(5.dp))
    ) {
        val w = size.width
        val h = size.height
        val whiteLine = Color.White.copy(alpha = 0.88f)
        clipRect {
            when (category) {
                LandUseCategory.AGRICULTURAL -> {
                    for (i in -1..3) {
                        val x = w * i * 0.4f
                        drawLine(whiteLine, Offset(x, 0f), Offset(x + h, h), strokeWidth = 1.6.dp.toPx())
                    }
                }
                LandUseCategory.RESIDENTIAL -> {
                    drawLine(whiteLine, Offset(w / 2f, 0f), Offset(w / 2f, h), strokeWidth = 1.2.dp.toPx())
                    drawLine(whiteLine, Offset(0f, h / 2f), Offset(w, h / 2f), strokeWidth = 1.2.dp.toPx())
                    drawCircle(Color.White, radius = 2.dp.toPx(), center = Offset(w * 0.25f, h * 0.25f))
                    drawCircle(Color.White, radius = 2.dp.toPx(), center = Offset(w * 0.75f, h * 0.75f))
                }
                LandUseCategory.COMMERCIAL -> {
                    drawLine(whiteLine, Offset(0f, 0f), Offset(w, h), strokeWidth = 1.4.dp.toPx())
                    drawLine(whiteLine, Offset(w, 0f), Offset(0f, h), strokeWidth = 1.4.dp.toPx())
                    drawLine(whiteLine, Offset(w / 2f, 0f), Offset(w, h / 2f), strokeWidth = 1.dp.toPx())
                    drawLine(whiteLine, Offset(0f, h / 2f), Offset(w / 2f, h), strokeWidth = 1.dp.toPx())
                }
                LandUseCategory.INDUSTRIAL -> {
                    for (i in -1..3) {
                        val x = w * i * 0.45f
                        drawLine(whiteLine, Offset(x, h), Offset(x + h, 0f), strokeWidth = 2.2.dp.toPx())
                    }
                }
                LandUseCategory.GOVERNMENT -> {
                    for (f in listOf(0.25f, 0.5f, 0.75f)) {
                        drawLine(whiteLine, Offset(0f, h * f), Offset(w, h * f), strokeWidth = 1.3.dp.toPx())
                    }
                    drawCircle(Color.White, radius = 2.4.dp.toPx(), center = Offset(w / 2f, h / 2f))
                }
            }
        }
        drawRoundRect(
            color = color,
            topLeft = Offset.Zero,
            size = Size(w, h),
            style = Stroke(width = 1.4.dp.toPx())
        )
    }
}

private fun appendZonePatternFeatures(
    rec: LandRecord,
    lineFeatures: JSONArray,
    dotFeatures: JSONArray
) {
    val pts = rec.boundaryPoints
    if (pts.size < 3) return
    val minLng = pts.minOf { it.lng }
    val maxLng = pts.maxOf { it.lng }
    val minLat = pts.minOf { it.lat }
    val maxLat = pts.maxOf { it.lat }
    val spanLng = maxLng - minLng
    val spanLat = maxLat - minLat
    val maxSpan = maxOf(spanLng, spanLat)
    if (maxSpan <= 1e-8) return

    val normPoly = pts.map { Pair((it.lng - minLng) / maxSpan, (it.lat - minLat) / maxSpan) }
    val normW = spanLng / maxSpan
    val normH = spanLat / maxSpan

    fun emitLine(x0: Double, y0: Double, x1: Double, y1: Double, colorHex: String, width: Double) {
        val segments = clipLineToPolygon(x0, y0, x1, y1, normPoly)
        segments.forEach { (sx0, sy0, sx1, sy1) ->
            val lng0 = minLng + sx0 * maxSpan
            val lat0 = minLat + sy0 * maxSpan
            val lng1 = minLng + sx1 * maxSpan
            val lat1 = minLat + sy1 * maxSpan
            lineFeatures.put(
                JSONObject().apply {
                    put("type", "Feature")
                    put("geometry", JSONObject().apply {
                        put("type", "LineString")
                        put(
                            "coordinates",
                            JSONArray()
                                .put(JSONArray().put(lng0).put(lat0))
                                .put(JSONArray().put(lng1).put(lat1))
                        )
                    })
                    put("properties", JSONObject().apply {
                        put("color", colorHex)
                        put("width", width)
                    })
                }
            )
        }
    }

    fun emitDot(lng: Double, lat: Double, colorHex: String, strokeHex: String, radius: Double) {
        dotFeatures.put(
            pointFeature(
                lng,
                lat,
                JSONObject().apply {
                    put("color", colorHex)
                    put("strokeColor", strokeHex)
                    put("radius", radius)
                }
            )
        )
    }

    when (rec.landUse) {
        LandUseCategory.AGRICULTURAL -> {
            // Diagonal crop / tilled field furrows
            val step = 0.14
            var k = -normH
            while (k <= normW + normH) {
                emitLine(k, 0.0, k + normH, normH, "#DCFCE7", 1.5)
                k += step
            }
        }
        LandUseCategory.RESIDENTIAL -> {
            // Neat housing plot grid + centered plot dots
            val step = 0.24
            var x = step * 0.5
            while (x < normW) {
                emitLine(x, 0.0, x, normH, "#E0F2FE", 1.1)
                x += step
            }
            var y = step * 0.5
            while (y < normH) {
                emitLine(0.0, y, normW, y, "#E0F2FE", 1.1)
                y += step
            }
            var gx = step
            while (gx < normW) {
                var gy = step
                while (gy < normH) {
                    val lng = minLng + gx * maxSpan
                    val lat = minLat + gy * maxSpan
                    if (pointInPolygon(LatLngPoint(lat, lng), pts)) {
                        emitDot(lng, lat, "#FFFFFF", "#0284C7", 2.6)
                    }
                    gy += step
                }
                gx += step
            }
        }
        LandUseCategory.COMMERCIAL -> {
            // Crisp diamond cross-hatch
            val step = 0.22
            var k = -normH
            while (k <= normW + normH) {
                emitLine(k, 0.0, k + normH, normH, "#FEF3C7", 1.3)
                emitLine(k, normH, k + normH, 0.0, "#FEF3C7", 1.3)
                k += step
            }
        }
        LandUseCategory.INDUSTRIAL -> {
            // Heavy reverse-diagonal industrial hazard stripes
            val step = 0.18
            var k = -normH
            while (k <= normW + normH) {
                emitLine(k, normH, k + normH, 0.0, "#EDE9FE", 2.6)
                k += step
            }
        }
        LandUseCategory.GOVERNMENT -> {
            // Formal horizontal civic bands + center emblem dot
            val step = 0.18
            var y = step * 0.5
            while (y < normH) {
                emitLine(0.0, y, normW, y, "#FEE2E2", 1.5)
                y += step
            }
            emitDot(rec.centroid.lng, rec.centroid.lat, "#FFFFFF", "#DC2626", 4.2)
        }
    }
}

private data class ClippedSegment(val x0: Double, val y0: Double, val x1: Double, val y1: Double)

private fun clipLineToPolygon(
    x0: Double,
    y0: Double,
    x1: Double,
    y1: Double,
    poly: List<Pair<Double, Double>>
): List<ClippedSegment> {
    val dx = x1 - x0
    val dy = y1 - y0
    val ts = ArrayList<Double>(4)
    val n = poly.size
    for (i in 0 until n) {
        val (ax, ay) = poly[i]
        val (bx, by) = poly[(i + 1) % n]
        val ex = bx - ax
        val ey = by - ay
        val denom = dx * ey - dy * ex
        if (kotlin.math.abs(denom) < 1e-12) continue
        val t = ((ax - x0) * ey - (ay - y0) * ex) / denom
        val u = ((ax - x0) * dy - (ay - y0) * dx) / denom
        if (u >= 0.0 && u < 1.0) {
            ts.add(t)
        }
    }
    if (ts.size < 2) return emptyList()
    ts.sort()
    val result = ArrayList<ClippedSegment>(ts.size / 2)
    var i = 0
    while (i + 1 < ts.size) {
        val ta = ts[i].coerceIn(0.0, 1.0)
        val tb = ts[i + 1].coerceIn(0.0, 1.0)
        if (tb - ta > 1e-4) {
            result.add(
                ClippedSegment(
                    x0 + dx * ta,
                    y0 + dy * ta,
                    x0 + dx * tb,
                    y0 + dy * tb
                )
            )
        }
        i += 2
    }
    return result
}

private fun focusCategoryOnMap(
    map: MapLibreMap?,
    mapView: MapView,
    parcels: List<LandRecord>,
    density: androidx.compose.ui.unit.Density,
    topOverlayHeightPx: Int,
    tilt3D: Boolean
) {
    if (map == null || parcels.isEmpty()) return
    val execute = move@{
        if (mapView.width <= 0 || mapView.height <= 0) return@move
        val builder = LatLngBounds.Builder()
        var added = 0
        parcels.forEach { p ->
            if (p.boundaryPoints.isNotEmpty()) {
                p.boundaryPoints.forEach {
                    builder.include(LatLng(it.lat, it.lng))
                    added++
                }
            } else {
                builder.include(LatLng(p.centroid.lat, p.centroid.lng))
                added++
            }
        }
        if (added == 0) return@move
        val tilt = if (tilt3D) 48.0 else 0.0
        val padSide = with(density) { 42.dp.roundToPx() }
        val padTop = (topOverlayHeightPx + with(density) { 24.dp.roundToPx() })
        val padBottom = with(density) { 100.dp.roundToPx() }
        val cam = runCatching {
            val bounds = builder.build()
            val computed = map.getCameraForLatLngBounds(
                bounds,
                intArrayOf(padSide, padTop, padSide + with(density) { 40.dp.roundToPx() }, padBottom)
            )
            if (computed != null) {
                CameraPosition.Builder(computed)
                    .zoom(computed.zoom.coerceIn(7.0, 16.5))
                    .tilt(tilt)
                    .build()
            } else null
        }.getOrNull() ?: CameraPosition.Builder()
            .target(LatLng(parcels.first().centroid.lat, parcels.first().centroid.lng))
            .zoom(13.5)
            .tilt(tilt)
            .build()
        map.animateCamera(CameraUpdateFactory.newCameraPosition(cam), 700)
    }
    if (mapView.width > 0 && mapView.height > 0) execute() else mapView.post { execute() }
}
