package com.andres.framedultra.darkroom

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Color
import android.graphics.RuntimeShader
import android.graphics.Shader

object AgslDarkroomShader {

    private val fallbackLutBitmap: Bitmap by lazy {
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply {
            setPixel(0, 0, Color.BLACK)
        }
    }

    const val AGSL_SOURCE: String = """
        uniform shader src;
        uniform shader uLut;
        uniform float2 uResolution;
        uniform float uExposure;
        uniform float uContrast;
        uniform float uHighlights;
        uniform float uShadows;
        uniform float uWarmth;
        uniform float uTint;
        uniform float uSaturation;
        uniform float uFade;
        uniform float uGrain;
        uniform float uHalation;
        uniform float uVignette;
        uniform float uSeed;
        uniform float uHasLut;
        uniform float uLutSize;
        uniform float uLutIntensity;

        float lumaRec709(float3 c) {
            return dot(c, float3(0.2126, 0.7152, 0.0722));
        }

        float hash12(float2 p) {
            float3 p3 = fract(float3(p.xyx) * 0.1031);
            p3 += dot(p3, p3.yzx + 33.33);
            return fract((p3.x + p3.y) * p3.z);
        }

        float3 sample3dLut(float3 rgb, float size) {
            float maxIdx = size - 1.0;
            float3 scaled = clamp(rgb, 0.0, 1.0) * maxIdx;
            float b0 = floor(scaled.b);
            float b1 = min(b0 + 1.0, maxIdx);
            float fb = scaled.b - b0;

            float rx = scaled.r + 0.5;
            float gy = scaled.g + 0.5;

            float2 uv0 = float2(b0 * size + rx, gy);
            float2 uv1 = float2(b1 * size + rx, gy);

            float3 c0 = uLut.eval(uv0).rgb;
            float3 c1 = uLut.eval(uv1).rgb;
            return mix(c0, c1, fb);
        }

        half4 main(float2 fragCoord) {
            half4 rawSample = src.eval(fragCoord);
            float alpha = float(rawSample.a);
            float3 rgb = alpha > 0.0001 ? float3(rawSample.rgb) / alpha : float3(0.0);

            // 1. Exposure in EV stops
            rgb *= exp2(uExposure);

            // 2. Warmth & Tint balance
            rgb.r *= 1.0 + uWarmth * 0.18 + uTint * 0.06;
            rgb.g *= 1.0 - uTint * 0.12;
            rgb.b *= 1.0 - uWarmth * 0.18 + uTint * 0.06;
            rgb = clamp(rgb, 0.0, 1.0);

            // 3. Highlights & Shadows recovery
            float lum = lumaRec709(rgb);
            float shadowWeight = pow(1.0 - clamp(lum, 0.0, 1.0), 2.0);
            float highlightWeight = pow(clamp(lum, 0.0, 1.0), 2.0);
            float tonalityDelta = uShadows * shadowWeight * 0.45 + uHighlights * highlightWeight * 0.40;
            rgb = clamp(rgb + tonalityDelta, 0.0, 1.0);

            // 4. Filmic S-curve contrast around mid-grey (0.5)
            float contrastFactor = 1.0 + uContrast * 0.75;
            float3 curved = clamp((rgb - 0.5) * contrastFactor + 0.5, 0.0, 1.0);
            // Smooth toe/shoulder roll-off
            rgb = mix(rgb, curved * curved * (3.0 - 2.0 * curved), clamp(abs(uContrast), 0.0, 1.0));
            if (uContrast < 0.0) {
                rgb = mix(rgb, float3(0.5), -uContrast * 0.25);
            } else {
                rgb = curved;
            }

            // 5. Saturation (supports full monochrome at -1.0)
            float postLum = lumaRec709(rgb);
            rgb = mix(float3(postLum), rgb, clamp(1.0 + uSaturation, 0.0, 2.0));

            // 6. Optional 3D .cube LUT blend
            if (uHasLut > 0.5 && uLutSize >= 2.0) {
                float3 lutColor = sample3dLut(rgb, uLutSize);
                rgb = mix(rgb, lutColor, clamp(uLutIntensity, 0.0, 1.0));
            }

            // 7. Warm film halation from bright neighboring highlights
            if (uHalation > 0.001) {
                float rStep = max(2.0, min(uResolution.x, uResolution.y) * 0.0045);
                float3 h0 = float3(src.eval(fragCoord + float2(rStep, 0.0)).rgb);
                float3 h1 = float3(src.eval(fragCoord - float2(rStep, 0.0)).rgb);
                float3 h2 = float3(src.eval(fragCoord + float2(0.0, rStep)).rgb);
                float3 h3 = float3(src.eval(fragCoord - float2(0.0, rStep)).rgb);
                float3 avgNeighbor = (h0 + h1 + h2 + h3) * 0.25;
                float bright = smoothstep(0.72, 1.0, lumaRec709(avgNeighbor));
                float3 halationTint = float3(1.0, 0.24, 0.06);
                rgb = clamp(rgb + halationTint * bright * uHalation * 0.42, 0.0, 1.0);
            }

            // 8. Matte black-point fade
            if (uFade > 0.001) {
                float lift = uFade * 0.14;
                rgb = lift + rgb * (1.0 - lift * 0.85);
            }

            // 9. Luminance-dependent organic film grain (peaks in midtones)
            if (uGrain > 0.001) {
                float2 noiseCoord = floor(fragCoord * 0.85) + float2(uSeed * 17.3, uSeed * 43.7);
                float n1 = hash12(noiseCoord);
                float n2 = hash12(noiseCoord + float2(19.1, 7.3));
                float triNoise = (n1 + n2 - 1.0);
                float midtoneMask = clamp(4.0 * postLum * (1.0 - postLum), 0.15, 1.0);
                rgb = clamp(rgb + triNoise * uGrain * 0.11 * midtoneMask, 0.0, 1.0);
            }

            // 10. Optical elliptical vignette
            if (uVignette > 0.001) {
                float2 uv = fragCoord / max(uResolution, float2(1.0));
                float2 centered = (uv - 0.5) * 2.0;
                float dist2 = dot(centered, centered);
                float vig = smoothstep(0.45, 1.85, dist2);
                rgb *= 1.0 - vig * clamp(uVignette, 0.0, 1.0) * 0.68;
            }

            return half4(half3(clamp(rgb, 0.0, 1.0) * alpha), half(alpha));
        }
    """

    fun createShader(
        params: DarkroomParams,
        width: Float,
        height: Float,
        seed: Float = 1f,
        lutStripBitmap: Bitmap? = null,
        lutSize: Int = 0
    ): RuntimeShader {
        val shader = RuntimeShader(AGSL_SOURCE)
        val lutBmp = lutStripBitmap ?: fallbackLutBitmap
        val lutShader = BitmapShader(lutBmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)

        shader.setInputShader("uLut", lutShader)
        shader.setFloatUniform("uResolution", width.coerceAtLeast(1f), height.coerceAtLeast(1f))
        shader.setFloatUniform("uExposure", params.exposure.coerceIn(-3f, 3f))
        shader.setFloatUniform("uContrast", params.contrast.coerceIn(-1f, 1f))
        shader.setFloatUniform("uHighlights", params.highlights.coerceIn(-1f, 1f))
        shader.setFloatUniform("uShadows", params.shadows.coerceIn(-1f, 1f))
        shader.setFloatUniform("uWarmth", params.warmth.coerceIn(-1f, 1f))
        shader.setFloatUniform("uTint", params.tint.coerceIn(-1f, 1f))
        shader.setFloatUniform("uSaturation", params.saturation.coerceIn(-1f, 1f))
        shader.setFloatUniform("uFade", params.fade.coerceIn(0f, 1f))
        shader.setFloatUniform("uGrain", params.grain.coerceIn(0f, 1f))
        shader.setFloatUniform("uHalation", params.halation.coerceIn(0f, 1f))
        shader.setFloatUniform("uVignette", params.vignette.coerceIn(0f, 1f))
        shader.setFloatUniform("uSeed", seed)
        shader.setFloatUniform("uHasLut", if (lutStripBitmap != null && lutSize >= 2) 1f else 0f)
        shader.setFloatUniform("uLutSize", lutSize.toFloat())
        shader.setFloatUniform("uLutIntensity", params.lutIntensity.coerceIn(0f, 1f))
        return shader
    }
}
