/**
 * Reference examples for advanced MotionLab features.
 *
 * These functions are NOT invoked by the live app — they exist as a documentation
 * artefact you can copy from. Each function is independently runnable and assumes
 * the SDK has already been initialized and a user identified.
 *
 * Topics covered here:
 *  - Insights enrichment (norms + AI-generated insights for a measurement)
 *  - Parameter metadata + norm structure (for rendering scales, ranges, units)
 *  - Historical reads (querying past measurements with a time-range filter)
 */
package com.onestep.sdksample.examples

import android.util.Log
import co.onestep.android.core.OSTActivityType
import co.onestep.android.core.OSTParamName
import co.onestep.android.core.OSTResult
import co.onestep.android.core.OneStep
import co.onestep.android.core.getOr
import co.onestep.android.core.insights.OSTDiscreteColor
import co.onestep.android.core.insights.OSTInsight
import co.onestep.android.core.insights.OSTNorm
import co.onestep.android.core.insights.OSTNormPart
import co.onestep.android.core.insights.OSTParameterMetadata
import co.onestep.android.core.insights.getInsights
import co.onestep.android.core.motionLab.OSTMotionMeasurement
import co.onestep.android.core.motionLab.OSTResultState
import co.onestep.android.core.motionLab.OSTTimeRangeFilter
import co.onestep.android.core.motionLab.getMotionLab
import java.util.Calendar

private const val TAG = "MotionLabExamples"

data class ScoredParameter(
    val metadata: OSTParameterMetadata,
    val value: Float,
    val isWithinNorms: Boolean?,
    val score: OSTDiscreteColor?,
)

data class EnrichedMeasurement(
    val parameters: List<ScoredParameter>,
    val insights: List<OSTInsight>,
)

data class ParameterNorm(
    val metadata: OSTParameterMetadata,
    val norm: OSTNorm?,
)

/**
 * Enrich a measurement with parameter metadata, norms, and AI-generated insights.
 *
 * Use this when you want to render a result screen with friendly labels, scoring,
 * and explanatory text rather than raw parameter values.
 */
suspend fun enrichWithInsightsAndNorms(measurement: OSTMotionMeasurement): EnrichedMeasurement? {
    val oneStep = OneStep.getInstance().getOr(null) ?: return null
    val insightsProduct = oneStep.getInsights().getOr(null) ?: return null
    val motionService = insightsProduct.getMotionDataService().getOr(null) ?: return null

    // For each parameter you care about, look up its metadata and compare the value
    // to the clinical norm.
    val focusParams = listOf(
        OSTParamName.WALKING_VELOCITY,
        OSTParamName.WALKING_DOUBLE_SUPPORT,
        OSTParamName.WALKING_STRIDE_LENGTH,
    )
    val parameters = focusParams.mapNotNull { param ->
        val value = measurement.params[param] ?: return@mapNotNull null
        ScoredParameter(
            metadata = motionService.getParameterMetadata(param),
            value = value,
            isWithinNorms = motionService.isWithinNorms(param, value),
            score = motionService.discreteScore(param, value),
        )
    }

    // Fetch AI-generated insights (markdown summaries) for the measurement.
    val insights = when (val result = insightsProduct.getMeasurementInsights(measurement.id)) {
        is OSTResult.Success -> result.data.insights.take(3)
        is OSTResult.Error -> {
            Log.e(TAG, "Failed to fetch insights: ${result.cause.type.name}")
            emptyList()
        }
    }
    return EnrichedMeasurement(parameters, insights)
}

/**
 * Look up norms and metadata for the parameters in a measurement.
 *
 * The norm's [OSTNormPart] segments describe the boundary colours and ranges,
 * which is what you need for a "red / yellow / green" UI gauge.
 */
suspend fun fetchNormsAndMetadata(measurement: OSTMotionMeasurement): List<ParameterNorm> {
    val oneStep = OneStep.getInstance().getOr(null) ?: return emptyList()
    val motionService = oneStep.getInsights().getOr(null)
        ?.getMotionDataService()?.getOr(null) ?: return emptyList()

    return measurement.params.keys.map { param ->
        ParameterNorm(
            metadata = motionService.getParameterMetadata(param),
            norm = motionService.getNormByName(param),
        )
    }
}

/**
 * Query historical motion measurements collected by the SDK.
 *
 * Useful for: server sync (when you don't use BE↔BE integration), activity history,
 * trend widgets ("today" vs "past week" vs "baseline").
 */
suspend fun weeklyAverageWalkScore(): Double? {
    val oneStep = OneStep.getInstance().getOr(null) ?: return null
    val motionLab = oneStep.getMotionLab().getOr(null) ?: return null

    val startOfWeek = Calendar.getInstance().apply {
        set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    val records = motionLab.readMotionMeasurements {
        timeRangeFilter = OSTTimeRangeFilter.after(startOfWeek)
    }.getOr(emptyList())
        .filter { it.type == OSTActivityType.WALK }
        .filter { it.resultState == OSTResultState.FULL_ANALYSIS }

    val walkScores = records.mapNotNull { it.params[OSTParamName.WALKING_WALK_SCORE] }
    return if (walkScores.isNotEmpty()) walkScores.average() else null
}
