package com.landgov.app.data.gis

import com.landgov.app.data.model.LandRecord
import kotlin.math.*

data class LatLngPoint(
    val lat: Double,
    val lng: Double
)

enum class MeasurementUnit(val label: String) {
    ACRE_GUNTA("Ac / Gu"),
    METRIC("m² / m"),
    IMPERIAL("sq.ft / ft"),
    HECTARE("ha / km")
}

data class SegmentMetric(
    val index: Int,
    val start: LatLngPoint,
    val end: LatLngPoint,
    val mid: LatLngPoint,
    val lengthMeters: Double,
    val bearingDeg: Double,
    val cardinal: String
)

data class AreaBreakdown(
    val sqMeters: String,
    val sqFeet: String,
    val acresGuntas: String,
    val hectares: String
)

object GisGeometry {
    private const val EARTH_RADIUS_M = 6378137.0
    private const val SQM_PER_ACRE = 4046.8564224
    private const val SQM_PER_SQFT = 0.09290304

    fun haversineDistanceMeters(a: LatLngPoint, b: LatLngPoint): Double {
        val phi1 = Math.toRadians(a.lat)
        val phi2 = Math.toRadians(b.lat)
        val dPhi = Math.toRadians(b.lat - a.lat)
        val dLambda = Math.toRadians(b.lng - a.lng)
        val h = sin(dPhi / 2).pow(2) + cos(phi1) * cos(phi2) * sin(dLambda / 2).pow(2)
        return 2 * EARTH_RADIUS_M * asin(min(1.0, sqrt(h)))
    }

    fun bearingDegrees(a: LatLngPoint, b: LatLngPoint): Double {
        val phi1 = Math.toRadians(a.lat)
        val phi2 = Math.toRadians(b.lat)
        val dLambda = Math.toRadians(b.lng - a.lng)
        val y = sin(dLambda) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLambda)
        val deg = Math.toDegrees(atan2(y, x))
        return (deg + 360.0) % 360.0
    }

    fun cardinalDirection(bearingDeg: Double): String {
        val dirs = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val idx = ((bearingDeg % 360.0) / 45.0).roundToInt() % 8
        return dirs[idx]
    }

    fun midpoint(a: LatLngPoint, b: LatLngPoint): LatLngPoint =
        LatLngPoint(lat = (a.lat + b.lat) / 2.0, lng = (a.lng + b.lng) / 2.0)

    fun polylineLengthMeters(points: List<LatLngPoint>): Double {
        if (points.size < 2) return 0.0
        var total = 0.0
        for (i in 0 until points.size - 1) {
            total += haversineDistanceMeters(points[i], points[i + 1])
        }
        return total
    }

    fun polygonAreaSqMeters(points: List<LatLngPoint>): Double {
        if (points.size < 3) return 0.0
        val clean = if (points.size > 1 && points.first() == points.last()) {
            points.dropLast(1)
        } else {
            points
        }
        if (clean.size < 3) return 0.0
        var sum = 0.0
        for (i in clean.indices) {
            val p1 = clean[i]
            val p2 = clean[(i + 1) % clean.size]
            val lam1 = Math.toRadians(p1.lng)
            val lam2 = Math.toRadians(p2.lng)
            val phi1 = Math.toRadians(p1.lat)
            val phi2 = Math.toRadians(p2.lat)
            sum += (lam2 - lam1) * (2.0 + sin(phi1) + sin(phi2))
        }
        return abs(sum * EARTH_RADIUS_M * EARTH_RADIUS_M / 2.0)
    }

    fun polygonPerimeterMeters(points: List<LatLngPoint>): Double {
        if (points.size < 2) return 0.0
        val clean = if (points.size > 1 && points.first() == points.last()) {
            points.dropLast(1)
        } else {
            points
        }
        var total = 0.0
        for (i in clean.indices) {
            total += haversineDistanceMeters(clean[i], clean[(i + 1) % clean.size])
        }
        return total
    }

    fun polygonSegments(points: List<LatLngPoint>): List<SegmentMetric> {
        val clean = if (points.size > 1 && points.first() == points.last()) {
            points.dropLast(1)
        } else {
            points
        }
        if (clean.size < 2) return emptyList()
        return clean.indices.map { i ->
            val start = clean[i]
            val end = clean[(i + 1) % clean.size]
            val bearing = bearingDegrees(start, end)
            SegmentMetric(
                index = i + 1,
                start = start,
                end = end,
                mid = midpoint(start, end),
                lengthMeters = haversineDistanceMeters(start, end),
                bearingDeg = bearing,
                cardinal = cardinalDirection(bearing)
            )
        }
    }

    fun formatDistance(meters: Double, unit: MeasurementUnit): String {
        if (!meters.isFinite() || meters < 0) return "0 m"
        return when (unit) {
            MeasurementUnit.IMPERIAL -> {
                val feet = meters / 0.3048
                if (feet >= 5280) String.format("%.2f mi", feet / 5280.0)
                else String.format("%.1f ft", feet)
            }
            MeasurementUnit.HECTARE -> {
                if (meters >= 1000) String.format("%.2f km", meters / 1000.0)
                else "${meters.roundToInt()} m"
            }
            MeasurementUnit.METRIC, MeasurementUnit.ACRE_GUNTA -> {
                if (meters >= 1000) String.format("%.2f km", meters / 1000.0)
                else String.format("%.1f m", meters)
            }
        }
    }

    fun formatArea(sqMeters: Double, unit: MeasurementUnit): String {
        if (!sqMeters.isFinite() || sqMeters <= 0) return "0 sq.m"
        return when (unit) {
            MeasurementUnit.ACRE_GUNTA -> {
                val totalAcres = sqMeters / SQM_PER_ACRE
                val wholeAcres = floor(totalAcres).toInt()
                val guntas = ((totalAcres - wholeAcres) * 40.0 * 10.0).roundToInt() / 10.0
                if (wholeAcres > 0) "${wholeAcres} Ac ${guntas} Gu"
                else "${guntas} Guntas (${sqMeters.roundToInt()} m²)"
            }
            MeasurementUnit.HECTARE -> {
                val ha = sqMeters / 10000.0
                String.format("%.3f ha", ha)
            }
            MeasurementUnit.IMPERIAL -> {
                val sqft = sqMeters / SQM_PER_SQFT
                "${String.format("%,d", sqft.roundToInt())} sq.ft"
            }
            MeasurementUnit.METRIC -> "${String.format("%,d", sqMeters.roundToInt())} m²"
        }
    }

    fun areaBreakdown(sqMeters: Double): AreaBreakdown {
        val totalAcres = sqMeters / SQM_PER_ACRE
        val acres = floor(totalAcres).toInt()
        val guntas = ((totalAcres - acres) * 40.0 * 10.0).roundToInt() / 10.0
        val sqft = (sqMeters / SQM_PER_SQFT).roundToInt()
        return AreaBreakdown(
            sqMeters = "${String.format("%,d", sqMeters.roundToInt())} m²",
            sqFeet = "${String.format("%,d", sqft)} sq.ft",
            acresGuntas = "$acres Ac $guntas Gu",
            hectares = String.format("%.4f ha", sqMeters / 10000.0)
        )
    }

    fun parseLatLngInput(input: String): LatLngPoint? {
        val match = Regex("""^\s*(-?\d+(?:\.\d+)?)\s*[,;\s]\s*(-?\d+(?:\.\d+)?)\s*$""").find(input)
            ?: return null
        val lat = match.groupValues[1].toDoubleOrNull() ?: return null
        val lng = match.groupValues[2].toDoubleOrNull() ?: return null
        if (lat < -90 || lat > 90 || lng < -180 || lng > 180) return null
        return LatLngPoint(lat, lng)
    }

    fun buildGeoJsonFeatureCollection(records: List<LandRecord>): String {
        val features = records.joinToString(",\n") { rec ->
            val ring = if (rec.boundaryPoints.isNotEmpty()) {
                val pts = rec.boundaryPoints.map { "[${it.lng}, ${it.lat}]" }.toMutableList()
                if (rec.boundaryPoints.first() != rec.boundaryPoints.last()) {
                    pts.add("[${rec.boundaryPoints.first().lng}, ${rec.boundaryPoints.first().lat}]")
                }
                pts.joinToString(", ")
            } else ""
            """
            {
              "type": "Feature",
              "geometry": {
                "type": "Polygon",
                "coordinates": [[$ring]]
              },
              "properties": {
                "id": "${rec.id}",
                "surveyNumber": "${rec.surveyNumber}",
                "propertyId": "${rec.propertyId}",
                "ownerName": "${rec.ownerName ?: "Restricted / Confidential"}",
                "areaSqMeters": ${rec.areaSqMeters},
                "areaDisplay": "${rec.areaDisplay}",
                "village": "${rec.village}",
                "taluk": "${rec.taluk}",
                "district": "${rec.district}",
                "state": "${rec.state}",
                "landUse": "${rec.landUse.name}",
                "verificationStatus": "${rec.verificationStatus.name}",
                "disputeStatus": "${rec.disputeStatus.name}"
              }
            }
            """.trimIndent()
        }
        return """
        {
          "type": "FeatureCollection",
          "features": [
            $features
          ]
        }
        """.trimIndent()
    }
}
