package com.example.platform.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Immutable
import com.example.core.database.LocalMediaEntity
import com.example.domain.model.AvailabilityState
import com.example.domain.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

@Immutable
enum class ProceduralPreset(
    val label: String,
    val primaryHex: Int,
    val secondaryHex: Int,
    val accentHex: Int,
    val backgroundHex: Int,
) {
    OBSIDIAN_AURA("Obsidian Aura", 0xFF7DF9C6.toInt(), 0xFF285B52.toInt(), 0xFFB39DFF.toInt(), 0xFF040608.toInt()),
    MINT_MESH("Mint Mesh", 0xFF56CCF2.toInt(), 0xFF7DF9C6.toInt(), 0xFF193C44.toInt(), 0xFF06090F.toInt()),
    COSMIC_HORIZON("Cosmic Horizon", 0xFF7C8CFF.toInt(), 0xFFFF7EB6.toInt(), 0xFF231942.toInt(), 0xFF05050A.toInt()),
    AMBER_DRIFT("Amber Drift", 0xFFFF9F68.toInt(), 0xFFFBBF24.toInt(), 0xFF4A2511.toInt(), 0xFF0A0604.toInt()),
    BRUTALIST_GRID("Brutalist Grid", 0xFFE2E8F0.toInt(), 0xFF334155.toInt(), 0xFF7DF9C6.toInt(), 0xFF050608.toInt()),
}

@Immutable
data class ProceduralParams(
    val preset: ProceduralPreset = ProceduralPreset.OBSIDIAN_AURA,
    val seed: Int = 42,
    val complexity: Float = 0.55f,
    val contrast: Float = 1.0f,
    val grain: Float = 0.14f,
)

/**
 * Offline procedural wallpaper generator.
 * Uses hardware-accelerated AGSL [RuntimeShader] on Android 13+ (API 33+)
 * with a deterministic multi-layer Android [Canvas] fallback on API 24–32.
 */
object ProceduralWallpaperGenerator {

    private const val AGSL_AURA_SHADER = """
        uniform float2 uResolution;
        uniform float uSeed;
        uniform float uComplexity;
        uniform float uContrast;
        uniform float uGrain;
        uniform float4 uBg;
        uniform float4 uPrimary;
        uniform float4 uSecondary;
        uniform float4 uAccent;

        float hash(float2 p) {
            return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453123);
        }

        half4 main(float2 fragCoord) {
            float2 uv = fragCoord / max(uResolution, float2(1.0));
            float t = uSeed * 0.17;
            float freq = 2.0 + uComplexity * 4.5;

            float w1 = 0.5 + 0.5 * sin(uv.x * freq + t + cos(uv.y * (freq * 0.7) - t));
            float w2 = 0.5 + 0.5 * cos(uv.y * (freq * 0.9) - t * 0.8 + sin(uv.x * (freq * 0.6) + t));
            float d1 = length(uv - float2(0.28 + 0.18 * sin(t), 0.34 + 0.16 * cos(t * 1.1)));
            float d2 = length(uv - float2(0.72 + 0.14 * cos(t * 0.9), 0.68 + 0.14 * sin(t * 0.7)));

            float glow1 = exp(-d1 * (2.6 - uComplexity * 0.8));
            float glow2 = exp(-d2 * (2.9 - uComplexity * 0.9));

            float3 col = uBg.rgb;
            col = mix(col, uSecondary.rgb, clamp(w1 * 0.45 + glow2 * 0.65, 0.0, 1.0));
            col = mix(col, uPrimary.rgb, clamp(glow1 * 0.85, 0.0, 1.0));
            col = mix(col, uAccent.rgb, clamp(w2 * glow2 * 0.75, 0.0, 1.0));

            col = pow(max(col, float3(0.0)), float3(max(0.45, 1.5 - uContrast * 0.5)));

            float n = (hash(fragCoord + float2(uSeed, uSeed * 1.3)) - 0.5) * (uGrain * 0.16);
            col = clamp(col + float3(n), 0.0, 1.0);
            return half4(col, 1.0);
        }
    """

    fun render(
        width: Int,
        height: Int,
        params: ProceduralParams,
        forceCanvasFallback: Boolean = false,
    ): Bitmap {
        val safeW = width.coerceIn(64, 2400)
        val safeH = height.coerceIn(64, 3200)
        val bitmap = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val renderedWithAgsl = if (!forceCanvasFallback &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            params.preset != ProceduralPreset.BRUTALIST_GRID
        ) {
            runCatching {
                renderWithAgsl(canvas, safeW.toFloat(), safeH.toFloat(), params)
                true
            }.getOrDefault(false)
        } else {
            false
        }

        if (!renderedWithAgsl) {
            renderWithCanvasFallback(canvas, safeW, safeH, params)
        }
        return bitmap
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun renderWithAgsl(
        canvas: Canvas,
        width: Float,
        height: Float,
        params: ProceduralParams,
    ) {
        val shader = RuntimeShader(AGSL_AURA_SHADER)
        shader.setFloatUniform("uResolution", width, height)
        shader.setFloatUniform("uSeed", params.seed.toFloat())
        shader.setFloatUniform("uComplexity", params.complexity.coerceIn(0f, 1f))
        shader.setFloatUniform("uContrast", params.contrast.coerceIn(0.5f, 1.8f))
        shader.setFloatUniform("uGrain", params.grain.coerceIn(0f, 1f))
        shader.setColorUniform("uBg", params.preset.backgroundHex)
        shader.setColorUniform("uPrimary", params.preset.primaryHex)
        shader.setColorUniform("uSecondary", params.preset.secondaryHex)
        shader.setColorUniform("uAccent", params.preset.accentHex)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
        canvas.drawRect(0f, 0f, width, height, paint)
    }

    internal fun renderWithCanvasFallback(
        canvas: Canvas,
        width: Int,
        height: Int,
        params: ProceduralParams,
    ) {
        val wf = width.toFloat()
        val hf = height.toFloat()
        val rng = Random(params.seed)
        val preset = params.preset

        // Base atmospheric gradient
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, wf, hf,
                intArrayOf(preset.backgroundHex, blendColors(preset.backgroundHex, preset.secondaryHex, 0.25f), preset.backgroundHex),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, wf, hf, bgPaint)

        if (preset == ProceduralPreset.BRUTALIST_GRID) {
            val cols = (5 + (params.complexity * 8).toInt()).coerceIn(4, 14)
            val step = wf / cols.toFloat()
            val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(preset.primaryHex, 48)
                strokeWidth = (wf * 0.0025f).coerceAtLeast(1f)
            }
            var x = 0f
            while (x <= wf) {
                canvas.drawLine(x, 0f, x, hf, gridPaint)
                x += step
            }
            var y = 0f
            while (y <= hf) {
                canvas.drawLine(0f, y, wf, y, gridPaint)
                y += step
            }
            val blockCount = (3 + (params.complexity * 5).toInt()).coerceIn(3, 9)
            val blockPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            repeat(blockCount) { idx ->
                val cx = rng.nextFloat() * wf
                val cy = rng.nextFloat() * hf
                val radius = step * (0.8f + rng.nextFloat() * 1.8f)
                val color = if (idx % 2 == 0) preset.accentHex else preset.secondaryHex
                blockPaint.shader = RadialGradient(
                    cx, cy, radius.coerceAtLeast(8f),
                    intArrayOf(withAlpha(color, (145 * params.contrast).toInt().coerceIn(40, 210)), Color.TRANSPARENT),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawCircle(cx, cy, radius, blockPaint)
            }
        } else {
            val blobCount = (4 + (params.complexity * 5).toInt()).coerceIn(4, 10)
            val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            val palette = intArrayOf(preset.primaryHex, preset.secondaryHex, preset.accentHex)
            repeat(blobCount) { i ->
                val angle = (i.toDouble() / blobCount) * Math.PI * 2.0 + params.seed * 0.37
                val cx = (0.5 + 0.34 * cos(angle) + (rng.nextFloat() - 0.5) * 0.25).toFloat() * wf
                val cy = (0.5 + 0.34 * sin(angle * 1.1) + (rng.nextFloat() - 0.5) * 0.28).toFloat() * hf
                val radius = (minOf(wf, hf) * (0.42f + rng.nextFloat() * 0.45f)).coerceAtLeast(24f)
                val base = palette[i % palette.size]
                val alpha = (115 * params.contrast).toInt().coerceIn(40, 220)
                orbPaint.shader = RadialGradient(
                    cx, cy, radius,
                    intArrayOf(withAlpha(base, alpha), withAlpha(base, alpha / 3), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawCircle(cx, cy, radius, orbPaint)
            }
        }

        // Subtle deterministic grain speckles for anti-banding on OLED displays
        val grainStrength = params.grain.coerceIn(0f, 1f)
        if (grainStrength > 0.02f) {
            val speckCount = (width * height / 420).coerceIn(120, 4000)
            val grainPaint = Paint().apply {
                strokeWidth = 1.5f
            }
            repeat(speckCount) {
                val gx = rng.nextFloat() * wf
                val gy = rng.nextFloat() * hf
                val bright = rng.nextBoolean()
                val alpha = (grainStrength * (if (bright) 28 else 22)).toInt().coerceIn(2, 48)
                grainPaint.color = if (bright) Color.argb(alpha, 255, 255, 255) else Color.argb(alpha, 0, 0, 0)
                canvas.drawPoint(gx, gy, grainPaint)
            }
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun blendColors(c1: Int, c2: Int, ratio: Float): Int {
        val inv = 1f - ratio
        return Color.rgb(
            (Color.red(c1) * inv + Color.red(c2) * ratio).toInt().coerceIn(0, 255),
            (Color.green(c1) * inv + Color.green(c2) * ratio).toInt().coerceIn(0, 255),
            (Color.blue(c1) * inv + Color.blue(c2) * ratio).toInt().coerceIn(0, 255),
        )
    }

    suspend fun exportToLocalMedia(
        context: Context,
        params: ProceduralParams,
        width: Int,
        height: Int,
    ): Result<LocalMediaEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val outW = width.coerceIn(720, 1440)
            val outH = height.coerceIn(1280, 3200)
            val bitmap = render(outW, outH, params)
            val dir = File(context.filesDir, "exports").apply { mkdirs() }
            val id = "procedural:${UUID.randomUUID()}"
            val outFile = File(dir, "${id.replace(':', '_')}.png")
            FileOutputStream(outFile).use { stream ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            }
            bitmap.recycle()
            val now = System.currentTimeMillis()
            LocalMediaEntity(
                id = id,
                sourceUri = outFile.toURI().toString(),
                managedFilePath = outFile.absolutePath,
                mediaType = MediaType.IMAGE.name,
                title = "${params.preset.label} #${params.seed}",
                mimeType = "image/png",
                width = outW,
                height = outH,
                durationMs = 0L,
                sizeBytes = outFile.length(),
                importedAt = now,
                lastModifiedAt = now,
                isManagedCopy = true,
                isFavorite = false,
                origin = "editor",
                attributionText = "Generated offline with Kroma Procedural Studio",
                sourcePageUri = "",
                availabilityState = AvailabilityState.AVAILABLE.name,
            )
        }
    }
}
