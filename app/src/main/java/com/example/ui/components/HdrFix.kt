package com.example.ui.components

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.view.TextureView
import androidx.annotation.RequiresApi

/** Experimental correction for washed-out HDR video. TextureView only. */
object HdrFix {
    private const val SRC = """
        uniform shader image;
        uniform float gain;
        uniform float lift;
        uniform float gammaPow;
        uniform float saturation;

        half4 main(float2 p) {
            half4 c = image.eval(p);
            float3 y = clamp(float3(c.rgb) * gain * float3(1.01, 1.0, 1.02) + lift, 0.0, 1.0);
            y = pow(y, float3(gammaPow));
            float l = dot(y, float3(0.2126, 0.7152, 0.0722));
            y = clamp(mix(float3(l), y, saturation), 0.0, 1.0);
            return half4(half3(y), c.a);
        }
    """

    fun apply(view: TextureView, enabled: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            applyShader(view, enabled)
        } else {
            view.setLayerPaint(if (enabled) matrixPaint() else null)
            view.invalidate()
        }
    }

    // Android 7-12: linear approximation of the shader above
    private fun matrixPaint() = Paint().apply {
        colorFilter = ColorMatrixColorFilter(
            ColorMatrix(
                floatArrayOf(
                    2.243f, -0.787f, -0.079f, 0f, -15.22f,
                    -0.234f, 1.690f, -0.079f, 0f, -15.22f,
                    -0.234f, -0.787f, 2.398f, 0f, -15.22f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun applyShader(view: TextureView, enabled: Boolean) {
        if (!enabled) {
            view.setRenderEffect(null)
            return
        }
        val shader = RuntimeShader(SRC).apply {
            setFloatUniform("gain", 1.6f)
            setFloatUniform("lift", 0.058f)
            setFloatUniform("gammaPow", 1.65f)
            setFloatUniform("saturation", 1.8f) // best fit was 2.0; eased for skin tones
        }
        view.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "image"))
    }
}
