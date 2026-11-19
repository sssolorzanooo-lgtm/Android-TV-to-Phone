package com.example.stream

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.Surface
import com.example.model.StreamStats
import com.example.model.TvKey
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class DemoStreamGenerator(
    private val surface: Surface,
    private val onStatsUpdated: (StreamStats) -> Unit
) {
    private val isRunning = AtomicBoolean(false)
    private var renderThread: Thread? = null

    // Simulated TV state
    private val selectedRow = AtomicInteger(1) // 0: Top Nav, 1: Hero Banner, 2: Favorite Apps, 3: Continue Watching
    private val selectedCol = AtomicInteger(0)
    private val currentVolume = AtomicInteger(42)
    private var showVolumeToastUntil = 0L
    private var activeApp = "Android TV Home"
    private var isMuted = false
    private var isPoweredOn = true

    // TV Apps
    val apps = listOf(
        "YouTube" to Color.parseColor("#FF0000"),
        "Netflix" to Color.parseColor("#E50914"),
        "Prime Video" to Color.parseColor("#00A8E1"),
        "Disney+" to Color.parseColor("#113CCF"),
        "Spotify" to Color.parseColor("#1ED760"),
        "Plex" to Color.parseColor("#E5A00D"),
        "Twitch" to Color.parseColor("#9146FF"),
        "Settings" to Color.parseColor("#4A5568")
    )

    fun start() {
        isRunning.set(true)
        renderThread = Thread({
            var frameCount = 0L
            var lastStatTime = System.currentTimeMillis()
            val timeFormat = SimpleDateFormat("h:mm a", Locale.getDefault())

            val bgPaint = Paint().apply { isAntiAlias = true }
            val cardPaint = Paint().apply { isAntiAlias = true }
            val textPaint = Paint().apply {
                isAntiAlias = true
                color = Color.WHITE
                textSize = 36f
            }
            val titlePaint = Paint().apply {
                isAntiAlias = true
                color = Color.WHITE
                textSize = 48f
                isFakeBoldText = true
            }
            val focusBorderPaint = Paint().apply {
                isAntiAlias = true
                style = Paint.Style.STROKE
                strokeWidth = 6f
                color = Color.parseColor("#00E5FF")
            }
            val badgePaint = Paint().apply {
                isAntiAlias = true
                color = Color.parseColor("#1E293B")
            }

            while (isRunning.get()) {
                val loopStart = System.currentTimeMillis()
                try {
                    val canvas: Canvas? = if (surface.isValid) {
                        surface.lockHardwareCanvas()
                    } else null

                    if (canvas != null) {
                        try {
                            val w = canvas.width.toFloat()
                            val h = canvas.height.toFloat()

                            if (!isPoweredOn) {
                                canvas.drawColor(Color.BLACK)
                                textPaint.textSize = 32f
                                textPaint.color = Color.DKGRAY
                                canvas.drawText("TV is in Standby (Press Power on remote to wake)", 80f, h / 2, textPaint)
                            } else {
                                // Draw Android TV Deep Gradient Background
                                val gradient = LinearGradient(
                                    0f, 0f, w, h,
                                    Color.parseColor("#0B111E"),
                                    Color.parseColor("#1E2638"),
                                    Shader.TileMode.CLAMP
                                )
                                bgPaint.shader = gradient
                                canvas.drawRect(0f, 0f, w, h, bgPaint)

                                // Header: Google TV / Android TV logo + Time + Wifi + Profile
                                titlePaint.textSize = 38f
                                titlePaint.color = Color.parseColor("#E2E8F0")
                                canvas.drawText("Google TV", 60f, 70f, titlePaint)

                                textPaint.textSize = 28f
                                textPaint.color = Color.parseColor("#94A3B8")
                                canvas.drawText("For You  •  Live  •  Movies  •  Shows  •  Apps  •  Library", 280f, 68f, textPaint)

                                val timeStr = timeFormat.format(Date())
                                textPaint.color = Color.WHITE
                                val timeWidth = textPaint.measureText(timeStr)
                                canvas.drawText(timeStr, w - timeWidth - 80f, 68f, textPaint)

                                // Active App / Hero Spotlight Banner
                                val heroRect = RectF(60f, 110f, w - 60f, 370f)
                                cardPaint.shader = LinearGradient(
                                    heroRect.left, heroRect.top, heroRect.right, heroRect.bottom,
                                    Color.parseColor("#1E3A8A"),
                                    Color.parseColor("#0F172A"),
                                    Shader.TileMode.CLAMP
                                )
                                canvas.drawRoundRect(heroRect, 24f, 24f, cardPaint)

                                // Hero banner content
                                textPaint.textSize = 22f
                                textPaint.color = Color.parseColor("#00E5FF")
                                canvas.drawText("FEATURED ON ANDROID TV", 100f, 160f, textPaint)

                                titlePaint.textSize = 44f
                                titlePaint.color = Color.WHITE
                                canvas.drawText("Cosmic Odyssey: Interstellar Journeys", 100f, 220f, titlePaint)

                                textPaint.textSize = 26f
                                textPaint.color = Color.parseColor("#CBD5E1")
                                canvas.drawText("4K Ultra HD • 5.1 Surround Sound • Watch Now", 100f, 270f, textPaint)

                                // Row 1: "Your Apps" carousel
                                textPaint.textSize = 30f
                                textPaint.color = Color.parseColor("#F1F5F9")
                                canvas.drawText("Your Apps & Channels", 60f, 430f, textPaint)

                                val appCardW = 180f
                                val appCardH = 120f
                                val startX = 60f
                                val startY = 460f
                                val spacing = 24f

                                for (i in apps.indices) {
                                    val (name, color) = apps[i]
                                    val left = startX + i * (appCardW + spacing)
                                    val right = left + appCardW
                                    val rect = RectF(left, startY, right, startY + appCardH)

                                    if (right < w + 200) {
                                        cardPaint.shader = null
                                        cardPaint.color = color
                                        canvas.drawRoundRect(rect, 18f, 18f, cardPaint)

                                        // App name
                                        textPaint.textSize = 24f
                                        textPaint.color = Color.WHITE
                                        val textW = textPaint.measureText(name)
                                        canvas.drawText(name, left + (appCardW - textW) / 2, startY + appCardH / 2 + 8f, textPaint)

                                        // Focus outline if selected
                                        if (selectedRow.get() == 2 && selectedCol.get() == i) {
                                            canvas.drawRoundRect(rect, 18f, 18f, focusBorderPaint)
                                        }
                                    }
                                }

                                // Row 2: "Continue Watching" cards
                                textPaint.textSize = 30f
                                textPaint.color = Color.parseColor("#F1F5F9")
                                canvas.drawText("Continue Watching", 60f, 630f, textPaint)

                                val watchW = 320f
                                val watchH = 160f
                                val watchY = 660f
                                val watchItems = listOf(
                                    "Planet Earth III" to "Episode 4 • 24m left",
                                    "Stranger Things" to "Season 4 • Episode 8",
                                    "Cyberpunk Edgerunners" to "Episode 6 • 12m left",
                                    "Formula 1: Drive to Survive" to "Season 6 • Episode 2"
                                )

                                for (i in watchItems.indices) {
                                    val (showName, sub) = watchItems[i]
                                    val left = startX + i * (watchW + spacing)
                                    val right = left + watchW
                                    val rect = RectF(left, watchY, right, watchY + watchH)

                                    if (right < w + 200) {
                                        cardPaint.shader = LinearGradient(
                                            rect.left, rect.top, rect.right, rect.bottom,
                                            Color.parseColor("#24314A"),
                                            Color.parseColor("#151D2D"),
                                            Shader.TileMode.CLAMP
                                        )
                                        canvas.drawRoundRect(rect, 18f, 18f, cardPaint)

                                        textPaint.textSize = 24f
                                        textPaint.color = Color.WHITE
                                        canvas.drawText(showName, left + 20f, watchY + 60f, textPaint)

                                        textPaint.textSize = 20f
                                        textPaint.color = Color.parseColor("#94A3B8")
                                        canvas.drawText(sub, left + 20f, watchY + 100f, textPaint)

                                        // Progress bar
                                        val progBg = RectF(left + 20f, watchY + watchH - 24f, right - 20f, watchY + watchH - 16f)
                                        cardPaint.shader = null
                                        cardPaint.color = Color.parseColor("#334155")
                                        canvas.drawRoundRect(progBg, 4f, 4f, cardPaint)

                                        val progFilled = RectF(left + 20f, watchY + watchH - 24f, left + 20f + (watchW - 40f) * 0.65f, watchY + watchH - 16f)
                                        cardPaint.color = Color.parseColor("#00E5FF")
                                        canvas.drawRoundRect(progFilled, 4f, 4f, cardPaint)

                                        if (selectedRow.get() == 3 && selectedCol.get() == i) {
                                            canvas.drawRoundRect(rect, 18f, 18f, focusBorderPaint)
                                        }
                                    }
                                }

                                // Volume HUD Toast if active
                                if (System.currentTimeMillis() < showVolumeToastUntil) {
                                    val toastRect = RectF(w / 2 - 180f, 40f, w / 2 + 180f, 110f)
                                    cardPaint.shader = null
                                    cardPaint.color = Color.parseColor("#E20F172A")
                                    canvas.drawRoundRect(toastRect, 30f, 30f, cardPaint)

                                    textPaint.textSize = 26f
                                    textPaint.color = Color.WHITE
                                    val volText = if (isMuted) "Volume: MUTED" else "Volume: ${currentVolume.get()}%"
                                    val volW = textPaint.measureText(volText)
                                    canvas.drawText(volText, w / 2 - volW / 2, 85f, textPaint)
                                }
                            }
                        } finally {
                            surface.unlockCanvasAndPost(canvas)
                        }
                    }

                    frameCount++
                    val now = System.currentTimeMillis()
                    if (now - lastStatTime >= 1000) {
                        val fps = (frameCount * 1000f) / (now - lastStatTime)
                        onStatsUpdated(
                            StreamStats(
                                fps = (fps * 10).toInt() / 10f,
                                bitrateKbps = 3800L + (0..400).random(),
                                totalBytesReceived = frameCount * 65000L,
                                framesDecoded = frameCount,
                                droppedFrames = 0L,
                                width = 1920,
                                height = 1080,
                                latencyMs = 8L,
                                protocolUsed = "Simulated TV Display"
                            )
                        )
                        frameCount = 0
                        lastStatTime = now
                    }

                    val frameDuration = System.currentTimeMillis() - loopStart
                    val sleepMs = 33L - frameDuration // ~30 fps smooth
                    if (sleepMs > 0) Thread.sleep(sleepMs)
                } catch (e: Exception) {
                    if (isRunning.get()) Thread.sleep(50)
                }
            }
        }, "DemoStreamThread").apply { start() }
    }

    fun handleKey(key: TvKey) {
        when (key) {
            TvKey.DPAD_UP -> {
                if (selectedRow.get() > 1) selectedRow.decrementAndGet()
            }
            TvKey.DPAD_DOWN -> {
                if (selectedRow.get() < 3) selectedRow.incrementAndGet()
            }
            TvKey.DPAD_LEFT -> {
                if (selectedCol.get() > 0) selectedCol.decrementAndGet()
            }
            TvKey.DPAD_RIGHT -> {
                val maxCol = if (selectedRow.get() == 2) apps.size - 1 else 3
                if (selectedCol.get() < maxCol) selectedCol.incrementAndGet()
            }
            TvKey.DPAD_CENTER -> {
                if (selectedRow.get() == 2) {
                    activeApp = apps.getOrNull(selectedCol.get())?.first ?: "App"
                }
            }
            TvKey.HOME, TvKey.BACK -> {
                selectedRow.set(2)
                selectedCol.set(0)
                activeApp = "Android TV Home"
            }
            TvKey.VOLUME_UP -> {
                isMuted = false
                currentVolume.updateAndGet { (it + 5).coerceAtMost(100) }
                showVolumeToastUntil = System.currentTimeMillis() + 2500
            }
            TvKey.VOLUME_DOWN -> {
                isMuted = false
                currentVolume.updateAndGet { (it - 5).coerceAtLeast(0) }
                showVolumeToastUntil = System.currentTimeMillis() + 2500
            }
            TvKey.VOLUME_MUTE -> {
                isMuted = !isMuted
                showVolumeToastUntil = System.currentTimeMillis() + 2500
            }
            TvKey.POWER -> {
                isPoweredOn = !isPoweredOn
            }
            else -> {}
        }
    }

    fun handleTap(normX: Float, normY: Float) {
        // Map normalized tap coordinates (0..1) to simulated TV apps
        if (normY in 0.45f..0.65f) {
            val col = ((normX * 8).toInt()).coerceIn(0, apps.size - 1)
            selectedRow.set(2)
            selectedCol.set(col)
            activeApp = apps[col].first
        }
    }

    fun stop() {
        isRunning.set(false)
        renderThread?.interrupt()
        renderThread = null
    }
}
