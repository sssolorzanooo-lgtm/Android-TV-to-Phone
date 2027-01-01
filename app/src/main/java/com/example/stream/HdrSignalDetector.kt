package com.example.stream

/**
 * Parses filtered `dumpsys SurfaceFlinger` output from an Android TV to determine whether
 * HDR / Dolby Vision video is actively playing.
 *
 * Verified against NVIDIA Shield TV SDR, HDR, and Dolby Vision captures:
 * - Never treats generic "Unknown dataspace" / `0xffffffff` as HDR (SDR can report `0xffffffff`
 *   with pixel format `0x146`).
 * - Matches `hdr metadata types > 0`, standard BT.2020 PQ/ST2084/HLG dataspaces, exact
 *   `0x45587e50`, active video pixel formats `0x18b` / `0x10b`, or Nvidia HWC
 *   `[Dynamically switching Rec.709 on]`.
 */
object HdrSignalDetector {
    const val DUMPSYS_HDR_COMMAND: String =
        "dumpsys SurfaceFlinger | grep -iE '^\\* Layer|isOpaque=|hdr metadata types=|Dynamically switching Rec\\.709|format 0x|defaultPixelFormat='"

    private val HDR_METADATA_REGEX = Regex("""hdr metadata types=(\d+)""", RegexOption.IGNORE_CASE)
    private val DATASPACE_REGEX = Regex("""dataspace=([^\s]+)""", RegexOption.IGNORE_CASE)
    private val FORMAT_REGEX = Regex("""(?:format|defaultPixelFormat=(?:Unknown\s+)?)\s*0x([0-9a-f]+)""", RegexOption.IGNORE_CASE)
    private val HDR_PIXEL_FORMATS = setOf("18b", "10b")

    fun detectHdr(output: String?): Boolean {
        if (output.isNullOrBlank()) return false

        if (output.contains("[Dynamically switching Rec.709 on]", ignoreCase = true)) {
            return true
        }

        var inVideoSurfaceViewLayer = false
        for (rawLine in output.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            if (line.startsWith("* Layer")) {
                val isSurfaceView = line.contains("SurfaceView -", ignoreCase = true)
                val isBackground = line.contains("Background for", ignoreCase = true)
                inVideoSurfaceViewLayer = isSurfaceView && !isBackground
                continue
            }

            // Active video SurfaceView checks (ignoring Background and UI layers)
            if (inVideoSurfaceViewLayer) {
                HDR_METADATA_REGEX.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { types ->
                    if (types > 0) return true
                }

                DATASPACE_REGEX.find(line)?.groupValues?.getOrNull(1)?.let { ds ->
                    val normalizedDs = ds.lowercase()
                    if (normalizedDs == "0x45587e50") return true
                    if (isStandardHdrDataspace(ds)) return true
                }
            }

            // Fallback: check HWC / SurfaceFlinger buffer pixel format (`0x18b` HDR, `0x10b` DV; never `0x146`)
            FORMAT_REGEX.findAll(line).forEach { match ->
                val normalizedHex = match.groupValues[1].lowercase().trimStart('0')
                if (normalizedHex in HDR_PIXEL_FORMATS) {
                    return true
                }
            }
        }

        return false
    }

    private fun isStandardHdrDataspace(rawDataspace: String): Boolean {
        val upper = rawDataspace.uppercase()
        if (upper.startsWith("0XFFFFFFFF") || upper.startsWith("UNKNOWN") || upper.startsWith("ARBITRARY")) {
            return false
        }
        if (!upper.contains("BT2020")) return false
        return upper.contains("PQ") || upper.contains("ST2084") || upper.contains("HLG") || upper.contains("DOLBY")
    }
}

/**
 * Requires [requiredConsecutive] identical readings before switching state so brief ads,
 * seeks, or transient query failures do not cause visual flicker.
 */
class HdrFixDebouncer(
    private val requiredConsecutive: Int = 2,
    initialState: Boolean = false
) {
    var currentState: Boolean = initialState
        private set

    private var pendingState: Boolean? = null
    private var pendingCount: Int = 0

    fun record(reading: Boolean): Boolean {
        if (reading == currentState) {
            pendingState = null
            pendingCount = 0
            return currentState
        }
        if (pendingState == reading) {
            pendingCount += 1
        } else {
            pendingState = reading
            pendingCount = 1
        }
        if (pendingCount >= requiredConsecutive) {
            currentState = reading
            pendingState = null
            pendingCount = 0
        }
        return currentState
    }

    fun reset(state: Boolean = false) {
        currentState = state
        pendingState = null
        pendingCount = 0
    }
}
