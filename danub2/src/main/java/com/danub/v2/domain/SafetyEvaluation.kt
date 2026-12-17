package com.danub.v2.domain

import java.util.Locale

enum class SafetyFlag {
    LOW_RATING,
    LOW_TRIPS_COUNT,
    CASH_PAYMENT,
    MULTIPLE_STOPS,
    DANGER_ZONE,
    OUTSIDE_EXCLUSIVE_ZONE
}

enum class ZoneTier {
    COMMERCIAL_BARS, // Green 🟢: High rotation, commercial, dining, bars
    RESIDENTIAL,     // Orange 🟠: Residential, valley, slower return demand
    DANGER           // Red 🔴: Crime hazard, high risk
}

data class SafetyLockInfo(
    val isLocked: Boolean,
    val reasonCode: String? = null,
    val shortReason: String? = null,
    val pill1Text: String = "🔒\nROJO",
    val pill2Text: String = "🔒\nVETO",
    val pill3Text: String = "🔒\nBLOQ"
)

fun buildSafetyLockInfo(
    isSafe: Boolean,
    flags: List<SafetyFlag>,
    matchedDangerZone: String? = null,
    detectedRating: Double? = null,
    detectedTripsCount: Int? = null,
    isCash: Boolean = false,
    hasMultipleStops: Boolean = false,
    isOutsideExclusiveZone: Boolean = false
): SafetyLockInfo {
    if (isSafe && flags.isEmpty()) {
        return SafetyLockInfo(isLocked = false)
    }

    return when {
        matchedDangerZone != null || flags.contains(SafetyFlag.DANGER_ZONE) -> {
            val z = (matchedDangerZone ?: "PELIGRO").take(5).uppercase(Locale.US)
            SafetyLockInfo(
                isLocked = true,
                reasonCode = "DANGER_ZONE",
                shortReason = matchedDangerZone ?: "ZONA ROJA",
                pill1Text = "🔒\nZONA",
                pill2Text = "🔒\n$z",
                pill3Text = "🔒\nROJA"
            )
        }
        isCash || flags.contains(SafetyFlag.CASH_PAYMENT) -> {
            SafetyLockInfo(
                isLocked = true,
                reasonCode = "CASH_PAYMENT",
                shortReason = "EFECTIVO",
                pill1Text = "🔒\nEFEC",
                pill2Text = "🔒\nTIVO",
                pill3Text = "🔒\nBLOQ"
            )
        }
        detectedRating != null && flags.contains(SafetyFlag.LOW_RATING) -> {
            val ratingStr = String.format(Locale.US, "%.1f★", detectedRating)
            SafetyLockInfo(
                isLocked = true,
                reasonCode = "LOW_RATING",
                shortReason = ratingStr,
                pill1Text = "🔒\nNOTA",
                pill2Text = "🔒\n$ratingStr",
                pill3Text = "🔒\nBAJA"
            )
        }
        hasMultipleStops || flags.contains(SafetyFlag.MULTIPLE_STOPS) -> {
            SafetyLockInfo(
                isLocked = true,
                reasonCode = "MULTIPLE_STOPS",
                shortReason = "PARADAS",
                pill1Text = "🔒\nMULT",
                pill2Text = "🔒\nPARA",
                pill3Text = "🔒\nDAS"
            )
        }
        detectedTripsCount != null && flags.contains(SafetyFlag.LOW_TRIPS_COUNT) -> {
            SafetyLockInfo(
                isLocked = true,
                reasonCode = "LOW_TRIPS_COUNT",
                shortReason = "${detectedTripsCount}v",
                pill1Text = "🔒\nCUEN",
                pill2Text = "🔒\nNUEV",
                pill3Text = "🔒\n${detectedTripsCount}v"
            )
        }
        isOutsideExclusiveZone || flags.contains(SafetyFlag.OUTSIDE_EXCLUSIVE_ZONE) -> {
            SafetyLockInfo(
                isLocked = true,
                reasonCode = "OUTSIDE_EXCLUSIVE_ZONE",
                shortReason = "FUERA ZONA",
                pill1Text = "🔒\nFUER",
                pill2Text = "🔒\nZONA",
                pill3Text = "🔒\nTURB"
            )
        }
        else -> {
            SafetyLockInfo(
                isLocked = true,
                reasonCode = "UNKNOWN_RISK",
                shortReason = "INSEGURO",
                pill1Text = "🔒\nRIES",
                pill2Text = "🔒\nGO",
                pill3Text = "🔒\nBLOQ"
            )
        }
    }
}

data class SafetyEvaluation(
    val isSafe: Boolean,
    val flags: List<SafetyFlag>,
    val warningMessage: String? = null,
    val detectedRating: Double? = null,
    val detectedTripsCount: Int? = null,
    val isCash: Boolean = false,
    val hasMultipleStops: Boolean = false,
    val matchedDangerZone: String? = null,
    val matchedGoodZone: String? = null,
    val matchedResidentialZone: String? = null,
    val matchedMountainZone: String? = null,
    val matchedNoReturnZone: String? = null,
    val matchedExclusiveZone: String? = null,
    val isExclusiveZoneActive: Boolean = false,
    val isOutsideExclusiveZone: Boolean = false,
    val isCiclopaseoCorridor: Boolean = false,
    val isGoodDestination: Boolean = matchedGoodZone != null && matchedNoReturnZone == null && matchedDangerZone == null,
    val isMountainTerrain: Boolean = matchedMountainZone != null,
    val isNoReturnZone: Boolean = matchedNoReturnZone != null,
    val zoneTier: ZoneTier = when {
        matchedDangerZone != null -> ZoneTier.DANGER
        matchedGoodZone != null && matchedNoReturnZone == null && !isOutsideExclusiveZone -> ZoneTier.COMMERCIAL_BARS
        else -> ZoneTier.RESIDENTIAL
    },
    val safetyLock: SafetyLockInfo = buildSafetyLockInfo(
        isSafe = isSafe,
        flags = flags,
        matchedDangerZone = matchedDangerZone,
        detectedRating = detectedRating,
        detectedTripsCount = detectedTripsCount,
        isCash = isCash,
        hasMultipleStops = hasMultipleStops,
        isOutsideExclusiveZone = isOutsideExclusiveZone
    )
)
