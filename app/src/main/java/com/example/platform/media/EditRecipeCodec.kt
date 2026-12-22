package com.example.platform.media

import com.example.domain.model.EditorFilterPreset
import com.example.domain.model.EditorParams
import org.json.JSONObject

/**
 * R8-safe, zero-reflection JSON codec for persisting non-destructive [EditorParams] recipes in Room.
 */
object EditRecipeCodec {

    fun encode(params: EditorParams): String = JSONObject().apply {
        put("rotationDegrees", params.rotationDegrees.toDouble())
        put("flipHorizontal", params.flipHorizontal)
        put("flipVertical", params.flipVertical)
        put("cropZoom", params.cropZoom.toDouble())
        put("panX", params.panX.toDouble())
        put("panY", params.panY.toDouble())
        put("brightness", params.brightness.toDouble())
        put("contrast", params.contrast.toDouble())
        put("saturation", params.saturation.toDouble())
        put("warmth", params.warmth.toDouble())
        put("blurRadius", params.blurRadius.toDouble())
        put("filterPreset", params.filterPreset.name)
        if (params.overlayColorHex != null) put("overlayColorHex", params.overlayColorHex)
        put("overlayAlpha", params.overlayAlpha.toDouble())
        put("gradientOverlay", params.gradientOverlay)
        put("overlayText", params.overlayText)
        put("textSizeSp", params.textSizeSp.toDouble())
        put("textColorHex", params.textColorHex)
        put("textAlignment", params.textAlignment)
        put("textVerticalBias", params.textVerticalBias.toDouble())
    }.toString()

    fun decode(json: String?): EditorParams {
        if (json.isNullOrBlank()) return EditorParams()
        return runCatching {
            val obj = JSONObject(json)
            EditorParams(
                rotationDegrees = obj.optDouble("rotationDegrees", 0.0).toFloat(),
                flipHorizontal = obj.optBoolean("flipHorizontal", false),
                flipVertical = obj.optBoolean("flipVertical", false),
                cropZoom = obj.optDouble("cropZoom", 1.0).toFloat().coerceIn(1f, 4f),
                panX = obj.optDouble("panX", 0.0).toFloat(),
                panY = obj.optDouble("panY", 0.0).toFloat(),
                brightness = obj.optDouble("brightness", 0.0).toFloat(),
                contrast = obj.optDouble("contrast", 1.0).toFloat(),
                saturation = obj.optDouble("saturation", 1.0).toFloat(),
                warmth = obj.optDouble("warmth", 0.0).toFloat(),
                blurRadius = obj.optDouble("blurRadius", 0.0).toFloat(),
                filterPreset = obj.optString("filterPreset", EditorFilterPreset.NONE.name)
                    .let { name -> runCatching { EditorFilterPreset.valueOf(name) }.getOrDefault(EditorFilterPreset.NONE) },
                overlayColorHex = if (obj.has("overlayColorHex") && !obj.isNull("overlayColorHex")) {
                    obj.optLong("overlayColorHex")
                } else {
                    null
                },
                overlayAlpha = obj.optDouble("overlayAlpha", 0.0).toFloat(),
                gradientOverlay = obj.optBoolean("gradientOverlay", false),
                overlayText = obj.optString("overlayText", ""),
                textSizeSp = obj.optDouble("textSizeSp", 28.0).toFloat(),
                textColorHex = obj.optLong("textColorHex", 0xFFFFFFFFL),
                textAlignment = obj.optInt("textAlignment", 1),
                textVerticalBias = obj.optDouble("textVerticalBias", 0.8).toFloat(),
            )
        }.getOrDefault(EditorParams())
    }
}
