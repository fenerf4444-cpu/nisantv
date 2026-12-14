package com.example.utils

import android.app.ActivityManager
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.media.MediaCodecList
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build

data class DeviceProfileData(
    val isTvDevice: Boolean,
    val formFactor: String, // TV, PHONE, TABLET
    val sdkInt: Int,
    val totalRamMb: Long,
    val isLowRamDevice: Boolean,
    val hardwareVideoCodecs: Set<String>,
    val softwareVideoCodecs: Set<String>,
    val supportedAudioCodecs: Set<String>,
    val maxSupportedHeight: Int,
    val screenResolution: String,
    val networkType: String // WIFI, ETHERNET, CELLULAR, NONE
) {
    fun supportsCodecTag(codecTag: String): Boolean {
        if (codecTag.isBlank()) return true
        val lower = codecTag.lowercase()
        val mime = when {
            lower.startsWith("avc") || lower.contains("h264") -> "video/avc"
            lower.startsWith("hev") || lower.startsWith("hvc") || lower.contains("h265") -> "video/hevc"
            lower.startsWith("vp09") || lower.startsWith("vp9") -> "video/x-vnd.on2.vp9"
            lower.startsWith("av01") || lower.contains("av1") -> "video/av01"
            lower.startsWith("mp4a") || lower.contains("aac") -> "audio/mp4a-latm"
            lower.startsWith("ac-3") -> "audio/ac3"
            lower.startsWith("ec-3") -> "audio/eac3"
            lower.startsWith("opus") -> "audio/opus"
            else -> return true
        }
        return if (mime.startsWith("video/")) {
            hardwareVideoCodecs.contains(mime) || softwareVideoCodecs.contains(mime)
        } else {
            supportedAudioCodecs.contains(mime)
        }
    }

    fun isHardwareAccelerated(codecTag: String): Boolean {
        if (codecTag.isBlank()) return true
        val lower = codecTag.lowercase()
        val mime = when {
            lower.startsWith("avc") || lower.contains("h264") -> "video/avc"
            lower.startsWith("hev") || lower.startsWith("hvc") || lower.contains("h265") -> "video/hevc"
            lower.startsWith("vp09") || lower.startsWith("vp9") -> "video/x-vnd.on2.vp9"
            lower.startsWith("av01") || lower.contains("av1") -> "video/av01"
            else -> return false
        }
        return hardwareVideoCodecs.contains(mime)
    }
}

object DeviceProfileProvider {

    /**
     * Ultra-fast (~1ms) device profile for UI/ExoPlayer startup without blocking the main thread
     * on MediaCodecList enumeration. Full codec capabilities are merged asynchronously via collect().
     */
    fun collectFast(context: Context): DeviceProfileData {
        val appContext = context.applicationContext
        val uiModeManager = appContext.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        val pm = appContext.packageManager
        val hasTvHardware = pm?.hasSystemFeature("android.hardware.type.television") == true
        val hasLeanback = pm?.hasSystemFeature("android.software.leanback") == true
        val hasTouch = pm?.hasSystemFeature("android.hardware.touchscreen") != false
        val isTv = (uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) ||
            hasTvHardware ||
            (hasLeanback && !hasTouch)

        val dm = appContext.resources.displayMetrics
        val swDp = appContext.resources.configuration.smallestScreenWidthDp
        val formFactor = when {
            isTv -> "TV"
            swDp >= 600 -> "TABLET"
            else -> "PHONE"
        }

        val activityManager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val isLowRam = try {
            activityManager?.isLowRamDevice == true
        } catch (_: Exception) {
            false
        }
        val maxDim = maxOf(dm.widthPixels, dm.heightPixels)
        val maxHeight = when {
            isLowRam -> 720
            maxDim >= 3840 -> 2160
            else -> 1080
        }

        return DeviceProfileData(
            isTvDevice = isTv,
            formFactor = formFactor,
            sdkInt = Build.VERSION.SDK_INT,
            totalRamMb = if (isLowRam) 1024L else 2048L,
            isLowRamDevice = isLowRam,
            hardwareVideoCodecs = setOf("video/avc", "video/hevc"),
            softwareVideoCodecs = setOf("video/avc"),
            supportedAudioCodecs = setOf("audio/mp4a-latm"),
            maxSupportedHeight = maxHeight,
            screenResolution = "${dm.widthPixels}x${dm.heightPixels}",
            networkType = detectNetworkType(appContext)
        )
    }

    fun collect(context: Context): DeviceProfileData {
        val appContext = context.applicationContext
        val uiModeManager = appContext.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        val pm = appContext.packageManager
        val hasTvHardware = pm?.hasSystemFeature("android.hardware.type.television") == true
        val hasLeanback = pm?.hasSystemFeature("android.software.leanback") == true
        val hasTouch = pm?.hasSystemFeature("android.hardware.touchscreen") != false
        val isTv = (uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) ||
            hasTvHardware ||
            (hasLeanback && !hasTouch)

        val dm = appContext.resources.displayMetrics
        val swDp = appContext.resources.configuration.smallestScreenWidthDp
        val formFactor = when {
            isTv -> "TV"
            swDp >= 600 -> "TABLET"
            else -> "PHONE"
        }

        val activityManager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        val totalRamMb = try {
            activityManager?.getMemoryInfo(memInfo)
            (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(512L)
        } catch (_: Exception) {
            2048L
        }
        val isLowRam = try {
            activityManager?.isLowRamDevice == true || totalRamMb < 1536L
        } catch (_: Exception) {
            false
        }

        val hwVideo = LinkedHashSet<String>()
        val swVideo = LinkedHashSet<String>()
        val audioCodecs = LinkedHashSet<String>()

        try {
            val codecInfos = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            for (info in codecInfos) {
                if (info.isEncoder) continue
                val isSwOnly = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    info.isSoftwareOnly
                } else {
                    val lowerName = info.name.lowercase()
                    lowerName.startsWith("omx.google.") || lowerName.startsWith("c2.android.")
                }
                for (type in info.supportedTypes) {
                    val mime = type.lowercase()
                    if (mime.startsWith("video/")) {
                        if (isSwOnly) swVideo.add(mime) else hwVideo.add(mime)
                    } else if (mime.startsWith("audio/")) {
                        audioCodecs.add(mime)
                    }
                }
            }
        } catch (_: Exception) {
            hwVideo.add("video/avc")
            audioCodecs.add("audio/mp4a-latm")
        }

        // Safe defaults under Robolectric/minimal runtimes
        if (hwVideo.isEmpty() && swVideo.isEmpty()) {
            swVideo.add("video/avc")
        }
        if (audioCodecs.isEmpty()) {
            audioCodecs.add("audio/mp4a-latm")
        }

        val maxDim = maxOf(dm.widthPixels, dm.heightPixels)
        val maxHeight = when {
            isLowRam -> 720
            maxDim >= 3840 && (hwVideo.contains("video/hevc") || hwVideo.contains("video/avc")) -> 2160
            else -> 1080
        }

        return DeviceProfileData(
            isTvDevice = isTv,
            formFactor = formFactor,
            sdkInt = Build.VERSION.SDK_INT,
            totalRamMb = totalRamMb,
            isLowRamDevice = isLowRam,
            hardwareVideoCodecs = hwVideo,
            softwareVideoCodecs = swVideo,
            supportedAudioCodecs = audioCodecs,
            maxSupportedHeight = maxHeight,
            screenResolution = "${dm.widthPixels}x${dm.heightPixels}",
            networkType = detectNetworkType(appContext)
        )
    }

    @Suppress("DEPRECATION")
    fun detectNetworkType(context: Context): String {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return "NONE"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val net = cm.activeNetwork ?: return "NONE"
                val caps = cm.getNetworkCapabilities(net) ?: return "NONE"
                when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELLULAR"
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> "WIFI"
                    else -> "NONE"
                }
            } else {
                val info = cm.activeNetworkInfo ?: return "NONE"
                if (!info.isConnected) return "NONE"
                when (info.type) {
                    ConnectivityManager.TYPE_ETHERNET -> "ETHERNET"
                    ConnectivityManager.TYPE_WIFI -> "WIFI"
                    ConnectivityManager.TYPE_MOBILE -> "CELLULAR"
                    else -> "WIFI"
                }
            }
        } catch (_: Exception) {
            "WIFI"
        }
    }
}
