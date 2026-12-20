package com.example.ui

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.example.data.Channel
import com.example.utils.LogoImageLoader
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

object ChannelBrandRegistry {
    fun normalizeBrandKey(raw: String): String {
        return raw.lowercase(Locale.ROOT)
            .replace("ç", "c").replace("ğ", "g").replace("ı", "i")
            .replace("ö", "o").replace("ş", "s").replace("ü", "u")
            .replace(Regex("\\b(hd|fhd|uhd|4k|sd|live|canli|turkiye|turkey)\\b"), "")
            .replace(Regex("[^a-z0-9]"), "")
    }
}

object LogoResolutionCache {
    private val resolvedByChannelKey = ConcurrentHashMap<String, String>()
    private val verifiedByChannelId = ConcurrentHashMap<String, String>()
    private val candidatesByChannelId = ConcurrentHashMap<String, List<String>>()
    private val failedUrls: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    var revision by mutableIntStateOf(0)
        private set

    private val revisionScheduled = AtomicBoolean(false)

    private fun bumpRevisionSafely() {
        val mainLooper = try {
            Looper.getMainLooper()
        } catch (_: Throwable) {
            null
        }
        if (mainLooper == null) {
            revision++
            return
        }
        if (revisionScheduled.compareAndSet(false, true)) {
            val posted = try {
                Handler(mainLooper).post {
                    revisionScheduled.set(false)
                    revision++
                }
            } catch (_: Throwable) {
                false
            }
            if (!posted) {
                revisionScheduled.set(false)
                if (Looper.myLooper() == mainLooper) {
                    revision++
                }
            }
        }
    }

    fun bumpRevisionOnce() {
        bumpRevisionSafely()
    }

    @Volatile
    var outcomeListener: ((channelId: String, url: String, succeeded: Boolean) -> Unit)? = null

    fun getResolved(channelKey: String): String? = resolvedByChannelKey[channelKey]

    fun markResolved(channelKey: String, url: String) {
        resolvedByChannelKey[channelKey] = url
        failedUrls.remove(url)
    }

    fun markChannelVerified(channelId: String, url: String, bumpRevision: Boolean = true) {
        if (channelId.isBlank() || url.isBlank()) return
        val prev = verifiedByChannelId[channelId]
        verifiedByChannelId[channelId] = url
        failedUrls.remove(url)
        if (bumpRevision && prev != url) {
            bumpRevisionSafely()
        }
    }

    fun registerCandidates(channelId: String, urls: List<String>, bumpRevision: Boolean = true) {
        if (channelId.isBlank() || urls.isEmpty()) return
        val prev = candidatesByChannelId[channelId]
        candidatesByChannelId[channelId] = urls
        if (bumpRevision && prev != urls) {
            bumpRevisionSafely()
        }
    }

    /**
     * Candidate priority:
     * 1. Real verified logo from Room/network probe (iptv-org or IPTVtuner/TV-Logos)
     * 2. Ranked candidates from SmartLogoResolver (iptv-org logos.json -> IPTVtuner/TV-Logos)
     * 3. Valid HTTPS M3U tvg-logo
     * 4. RealLogoCatalog broadcaster CDN fallback
     */
    fun getEffectiveCandidates(channel: Channel): List<String> {
        val result = LinkedHashSet<String>()
        verifiedByChannelId[channel.id]?.let { verified ->
            if (!failedUrls.contains(verified)) {
                result.add(verified)
            }
        }
        candidatesByChannelId[channel.id]?.forEach { url ->
            if (!failedUrls.contains(url)) {
                result.add(url)
            }
        }
        val rawLogo = channel.logoUrl?.trim()
        if (!rawLogo.isNullOrBlank() &&
            rawLogo.startsWith("https://", ignoreCase = true) &&
            !failedUrls.contains(rawLogo)
        ) {
            result.add(rawLogo)
        }
        RealLogoCatalog.candidatesFor(channel).forEach { url ->
            if (!failedUrls.contains(url)) {
                result.add(url)
            }
        }
        return result.toList()
    }

    fun markFailed(url: String) {
        failedUrls.add(url)
    }

    fun isFailed(url: String): Boolean = failedUrls.contains(url)

    fun notifyRenderOutcome(channelId: String, url: String, succeeded: Boolean) {
        if (succeeded) {
            // Do not trigger global Compose recomposition of unrelated channels on a single image load
            markChannelVerified(channelId, url, bumpRevision = false)
        } else {
            markFailed(url)
        }
        outcomeListener?.invoke(channelId, url, succeeded)
    }

    fun clear() {
        resolvedByChannelKey.clear()
        verifiedByChannelId.clear()
        candidatesByChannelId.clear()
        failedUrls.clear()
        revisionScheduled.set(false)
        bumpRevisionSafely()
    }
}

object RealLogoCatalog {
    private const val TV_LOGO_TR = "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/turkey/"
    private const val TV_LOGO_INTL = "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/international/"
    private const val TV_LOGO_FR = "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/france/"
    private const val TV_LOGO_DE = "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/germany/"
    private const val TV_LOGO_US = "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/united-states/"
    private const val TV_LOGO_UK = "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/united-kingdom/"
    private const val TV_LOGO_JP = "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/japan/"

    private val verifiedUrls: Map<String, List<String>> = mapOf(
        "trt1" to listOf(
            "${TV_LOGO_TR}trt-1-tr.png",
            "https://assets.uzunmuhalefet.com/logos/aae0367d-c9ab-45a2-8518-0968cd5d2f55.png",
            "https://upload.wikimedia.org/wikipedia/commons/6/6c/TRT_1_logo_%282012-2021%29.png"
        ),
        "trt2" to listOf(
            "${TV_LOGO_TR}trt-2-tr.png",
            "${TV_LOGO_TR}trt2-tr.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/e/e4/TRT_2_logo_2021.svg/512px-TRT_2_logo_2021.svg.png"
        ),
        "trthaber" to listOf(
            "${TV_LOGO_TR}trt-haber-tr.png",
            "${TV_LOGO_TR}trthaber-tr.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/c/cd/TRT_Haber_logo_2021.svg/512px-TRT_Haber_logo_2021.svg.png"
        ),
        "trtspor" to listOf(
            "${TV_LOGO_TR}trt-spor-tr.png",
            "https://assets.uzunmuhalefet.com/logos/bbe065e2-ff43-4c9c-aec8-1734bd397daf.png"
        ),
        "trtsporyildiz" to listOf(
            "${TV_LOGO_TR}trt-spor-yildiz-tr.png",
            "${TV_LOGO_TR}trt-spor-2-tr.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/3/30/TRT_Spor_Y%C4%B1ld%C4%B1z_logo_2021.svg/512px-TRT_Spor_Y%C4%B1ld%C4%B1z_logo_2021.svg.png"
        ),
        "trtspor2" to listOf(
            "${TV_LOGO_TR}trt-spor-yildiz-tr.png",
            "${TV_LOGO_TR}trt-spor-2-tr.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/3/30/TRT_Spor_Y%C4%B1ld%C4%B1z_logo_2021.svg/512px-TRT_Spor_Y%C4%B1ld%C4%B1z_logo_2021.svg.png"
        ),
        "trtbelgesel" to listOf(
            "${TV_LOGO_TR}trt-belgesel-tr.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/4/4b/TRT_Belgesel_logo_2021.svg/512px-TRT_Belgesel_logo_2021.svg.png"
        ),
        "trtcocuk" to listOf(
            "${TV_LOGO_TR}trt-cocuk-tr.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/f/f9/TRT_%C3%87ocuk_logo_2021.svg/512px-TRT_%C3%87ocuk_logo_2021.svg.png"
        ),
        "trtdiyanetcocuk" to listOf(
            "${TV_LOGO_TR}trt-diyanet-cocuk-tr.png",
            "${TV_LOGO_TR}diyanet-tv-tr.png"
        ),
        "trtmuzik" to listOf(
            "${TV_LOGO_TR}trt-muzik-tr.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/8/87/TRT_M%C3%BCzik_logo_2021.svg/512px-TRT_M%C3%BCzik_logo_2021.svg.png"
        ),
        "trtturk" to listOf(
            "${TV_LOGO_TR}trt-turk-tr.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/f/f6/TRT_T%C3%BCrk_logo_2021.svg/512px-TRT_T%C3%BCrk_logo_2021.svg.png"
        ),
        "trtavaz" to listOf(
            "${TV_LOGO_TR}trt-avaz-tr.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/3/3d/TRT_Avaz_logo_2021.svg/512px-TRT_Avaz_logo_2021.svg.png"
        ),
        "trtkurdi" to listOf(
            "${TV_LOGO_TR}trt-kurdi-tr.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/c/c5/TRT_Kurd%C3%AE_logo_%282021%29.svg/512px-TRT_Kurd%C3%AE_logo_%282021%29.svg.png"
        ),
        "trtworld" to listOf(
            "${TV_LOGO_TR}trt-world-tr.png",
            "${TV_LOGO_INTL}trt-world.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/8/87/TRT_World_logo_%282021%29.svg/512px-TRT_World_logo_%282021%29.svg.png"
        ),
        "kanald" to listOf(
            "${TV_LOGO_TR}kanal-d-tr.png",
            "https://assets.uzunmuhalefet.com/logos/f49135ae-a8f7-45b4-8762-e3e447215e7d.png",
            "https://upload.wikimedia.org/wikipedia/commons/9/9b/Kanal_D_Logo_2011-2013.png"
        ),
        "atv" to listOf(
            "${TV_LOGO_TR}atv-tr.png",
            "https://assets.uzunmuhalefet.com/logos/ff506778-7000-4a3b-8376-994a8f32058b.png",
            "https://upload.wikimedia.org/wikipedia/commons/b/bb/ATV_logo.png"
        ),
        "a2" to listOf(
            "${TV_LOGO_TR}a2-tr.png",
            "https://upload.wikimedia.org/wikipedia/tr/thumb/1/19/A2_logo.png/512px-A2_logo.png"
        ),
        "dizia2" to listOf(
            "${TV_LOGO_TR}a2-tr.png",
            "https://upload.wikimedia.org/wikipedia/tr/thumb/1/19/A2_logo.png/512px-A2_logo.png"
        ),
        "showtv" to listOf(
            "${TV_LOGO_TR}show-tv-tr.png",
            "${TV_LOGO_TR}show-tr.png",
            "https://assets.uzunmuhalefet.com/logos/49ce7689-87c7-4a06-80a7-f5cdf9a19481.png"
        ),
        "startv" to listOf(
            "${TV_LOGO_TR}star-tv-tr.png",
            "${TV_LOGO_TR}star-tr.png",
            "https://assets.uzunmuhalefet.com/logos/8bd73113-9389-419a-9341-55c3e82469b5.png"
        ),
        "nowtv" to listOf(
            "${TV_LOGO_TR}now-tr.png",
            "${TV_LOGO_TR}now-tv-tr.png",
            "https://assets.uzunmuhalefet.com/logos/e540b948-8fba-4163-ac65-1d4e8f8bf1bc.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/d/db/NOW_TV_%28Turkey%29_wordmark-red.svg/500px-NOW_TV_%28Turkey%29_wordmark-red.svg.png"
        ),
        "now" to listOf(
            "${TV_LOGO_TR}now-tr.png",
            "${TV_LOGO_TR}now-tv-tr.png",
            "https://assets.uzunmuhalefet.com/logos/e540b948-8fba-4163-ac65-1d4e8f8bf1bc.png"
        ),
        "tv8" to listOf(
            "${TV_LOGO_TR}tv-8-tr.png",
            "${TV_LOGO_TR}tv8-tr.png",
            "https://assets.uzunmuhalefet.com/logos/8a33c746-0aff-44e0-9f1a-1bb3515de3ad.png",
            "https://upload.wikimedia.org/wikipedia/commons/7/79/TV8_Logo_2009-2013.png"
        ),
        "tv85" to listOf(
            "${TV_LOGO_TR}tv-8-5-tr.png",
            "${TV_LOGO_TR}tv8-5-tr.png",
            "${TV_LOGO_TR}tv85-tr.png",
            "https://upload.wikimedia.org/wikipedia/tr/thumb/9/9f/TV8%2C5_logo.png/512px-TV8%2C5_logo.png"
        ),
        "teve2" to listOf(
            "${TV_LOGO_TR}teve2-tr.png",
            "${TV_LOGO_TR}teve-2-tr.png",
            "https://upload.wikimedia.org/wikipedia/tr/6/65/Teve2_logo.png"
        ),
        "diziteve2" to listOf(
            "${TV_LOGO_TR}teve2-tr.png",
            "${TV_LOGO_TR}teve-2-tr.png",
            "https://upload.wikimedia.org/wikipedia/tr/6/65/Teve2_logo.png"
        ),
        "tv4" to listOf(
            "${TV_LOGO_TR}tv4-tr.png",
            "${TV_LOGO_TR}tv-4-tr.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/c/cd/TV4_logo_%28Turkey%29.svg/512px-TV4_logo_%28Turkey%29.svg.png"
        ),
        "dmax" to listOf(
            "${TV_LOGO_TR}dmax-tr.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/7/7b/DMAX_Logo_2016.svg/512px-DMAX_Logo_2016.svg.png"
        ),
        "tlc" to listOf(
            "${TV_LOGO_TR}tlc-tr.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/7/78/TLC_logo.svg/512px-TLC_logo.svg.png"
        ),
        "beyaztv" to listOf(
            "${TV_LOGO_TR}beyaz-tv-tr.png",
            "https://upload.wikimedia.org/wikipedia/tr/thumb/8/87/Beyaz_TV_logo.png/512px-Beyaz_TV_logo.png"
        ),
        "kanal7" to listOf(
            "${TV_LOGO_TR}kanal-7-tr.png",
            "https://upload.wikimedia.org/wikipedia/tr/thumb/b/b5/Kanal_7_logo.png/512px-Kanal_7_logo.png"
        ),
        "360" to listOf(
            "${TV_LOGO_TR}360-tr.png",
            "${TV_LOGO_TR}360-tv-tr.png",
            "https://upload.wikimedia.org/wikipedia/tr/thumb/7/75/360_TV_logo.png/512px-360_TV_logo.png"
        ),
        "tvnet" to listOf(
            "${TV_LOGO_TR}tvnet-tr.png",
            "https://upload.wikimedia.org/wikipedia/tr/9/90/TVNET_logo.png"
        ),
        "ntv" to listOf(
            "${TV_LOGO_TR}ntv-tr.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/c/cd/NTV_Turkey_logo.svg/512px-NTV_Turkey_logo.svg.png"
        ),
        "cnnturk" to listOf(
            "${TV_LOGO_TR}cnn-turk-tr.png",
            "${TV_LOGO_TR}cnnturk-tr.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/3/30/CNN_T%C3%BCrk_logo.svg/512px-CNN_T%C3%BCrk_logo.svg.png"
        ),
        "haberturk" to listOf(
            "${TV_LOGO_TR}haberturk-tr.png",
            "${TV_LOGO_TR}haberturk-tv-tr.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/c/c2/Habert%C3%BCrk_TV_logo.svg/512px-Habert%C3%BCrk_TV_logo.svg.png"
        ),
        "bloomberght" to listOf(
            "${TV_LOGO_TR}bloomberg-ht-tr.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/2/23/Bloomberg_HT_logo.svg/512px-Bloomberg_HT_logo.svg.png"
        ),
        "ahaber" to listOf(
            "${TV_LOGO_TR}a-haber-tr.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/e/e0/A_Haber_logo.svg/512px-A_Haber_logo.svg.png"
        ),
        "apara" to listOf(
            "${TV_LOGO_TR}a-para-tr.png",
            "https://upload.wikimedia.org/wikipedia/tr/thumb/0/03/A_Para_logo.png/512px-A_Para_logo.png"
        ),
        "halktv" to listOf(
            "${TV_LOGO_TR}halk-tv-tr.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/e/e4/Halk_TV_logo.svg/512px-Halk_TV_logo.svg.png"
        ),
        "haberglobal" to listOf(
            "${TV_LOGO_TR}haber-global-tr.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/0/07/Haber_Global_logo.svg/512px-Haber_Global_logo.svg.png"
        ),
        "sozcutv" to listOf("${TV_LOGO_TR}sozcu-tv-tr.png", "${TV_LOGO_TR}szc-tv-tr.png"),
        "tele1" to listOf("${TV_LOGO_TR}tele1-tr.png", "${TV_LOGO_TR}tele-1-tr.png"),
        "tv24" to listOf(
            "${TV_LOGO_TR}24-tv-tr.png",
            "${TV_LOGO_TR}24-tr.png",
            "https://upload.wikimedia.org/wikipedia/tr/thumb/8/87/24_logo_%282017%29.png/512px-24_logo_%282017%29.png"
        ),
        "tgrthaber" to listOf(
            "${TV_LOGO_TR}tgrt-haber-tr.png",
            "https://upload.wikimedia.org/wikipedia/tr/thumb/d/d4/TGRT_Haber_logo.png/512px-TGRT_Haber_logo.png"
        ),
        "ulketv" to listOf(
            "${TV_LOGO_TR}ulke-tv-tr.png",
            "https://upload.wikimedia.org/wikipedia/tr/thumb/a/ad/%C3%9Clke_TV_logo.png/512px-%C3%9Clke_TV_logo.png"
        ),
        "ekoturk" to listOf(
            "${TV_LOGO_TR}ekoturk-tr.png",
            "${TV_LOGO_TR}ekoturk-tv-tr.png",
            "https://upload.wikimedia.org/wikipedia/tr/thumb/9/91/Ekot%C3%BCrk_logo.png/512px-Ekot%C3%BCrk_logo.png"
        ),
        "aspor" to listOf(
            "${TV_LOGO_TR}a-spor-tr.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/c/c3/A_Spor_logo.svg/512px-A_Spor_logo.svg.png"
        ),
        "htspor" to listOf("${TV_LOGO_TR}ht-spor-tr.png", "${TV_LOGO_TR}haberturk-spor-tr.png"),
        "sportstv" to listOf(
            "${TV_LOGO_TR}sportstv-tr.png",
            "${TV_LOGO_TR}sports-tv-tr.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/0/05/Sportstv_logo.png/512px-Sportstv_logo.png"
        ),
        "fbtv" to listOf(
            "${TV_LOGO_TR}fenerbahce-tv-tr.png",
            "${TV_LOGO_TR}fb-tv-tr.png",
            "https://upload.wikimedia.org/wikipedia/tr/thumb/8/86/Fenerbah%C3%A7e_TV_logo.png/512px-Fenerbah%C3%A7e_TV_logo.png"
        ),
        "gstv" to listOf("${TV_LOGO_TR}gs-tv-tr.png", "${TV_LOGO_TR}galatasaray-tv-tr.png"),
        "tjktv" to listOf("${TV_LOGO_TR}tjk-tv-tr.png"),
        "redbulltv" to listOf(
            "${TV_LOGO_INTL}red-bull-tv.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/6/60/Red_Bull_TV_logo.svg/512px-Red_Bull_TV_logo.svg.png"
        ),
        "redbull" to listOf(
            "${TV_LOGO_INTL}red-bull-tv.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/6/60/Red_Bull_TV_logo.svg/512px-Red_Bull_TV_logo.svg.png"
        ),
        "minikacocuk" to listOf(
            "${TV_LOGO_TR}minika-cocuk-tr.png",
            "https://upload.wikimedia.org/wikipedia/tr/thumb/e/e0/Minika_%C3%87ocuk_logo.png/512px-Minika_%C3%87ocuk_logo.png"
        ),
        "minikago" to listOf(
            "${TV_LOGO_TR}minika-go-tr.png",
            "https://upload.wikimedia.org/wikipedia/tr/thumb/8/81/Minika_GO_logo.png/512px-Minika_GO_logo.png"
        ),
        "cartoonnetwork" to listOf(
            "${TV_LOGO_TR}cartoon-network-tr.png",
            "${TV_LOGO_INTL}cartoon-network.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/8/80/Cartoon_Network_2010_logo.svg/512px-Cartoon_Network_2010_logo.svg.png"
        ),
        "powertv" to listOf(
            "${TV_LOGO_TR}power-tv-tr.png",
            "https://upload.wikimedia.org/wikipedia/tr/thumb/a/ab/Power_TV_logo.png/512px-Power_TV_logo.png"
        ),
        "powerturk" to listOf("${TV_LOGO_TR}powerturk-tv-tr.png", "${TV_LOGO_TR}powerturk-tr.png"),
        "kralpop" to listOf(
            "${TV_LOGO_TR}kral-pop-tv-tr.png",
            "${TV_LOGO_TR}kral-pop-tr.png",
            "https://upload.wikimedia.org/wikipedia/tr/thumb/c/c5/Kral_Pop_TV_logo.png/512px-Kral_Pop_TV_logo.png"
        ),
        "kraltv" to listOf("${TV_LOGO_TR}kral-tv-tr.png"),
        "dreamturk" to listOf("${TV_LOGO_TR}dream-turk-tr.png"),
        "number1tv" to listOf("${TV_LOGO_TR}number-1-tv-tr.png", "${TV_LOGO_TR}nr1-tv-tr.png"),
        "number1" to listOf("${TV_LOGO_TR}number-1-tv-tr.png", "${TV_LOGO_TR}nr1-tv-tr.png"),
        "kontv" to listOf("${TV_LOGO_TR}kon-tv-tr.png", "${TV_LOGO_TR}kontv-tr.png"),
        "benguturk" to listOf("${TV_LOGO_TR}benguturk-tv-tr.png", "${TV_LOGO_TR}benguturk-tr.png"),
        "kanalv" to listOf("${TV_LOGO_TR}kanal-v-tr.png"),
        "ciftcitv" to listOf("${TV_LOGO_TR}ciftci-tv-tr.png"),
        "yabantv" to listOf("${TV_LOGO_TR}yaban-tv-tr.png"),
        "nasatv" to listOf(
            "${TV_LOGO_US}nasa-tv-us.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/e/e5/NASA_logo.svg/512px-NASA_logo.svg.png"
        ),
        "euronews" to listOf(
            "${TV_LOGO_INTL}euronews.png",
            "${TV_LOGO_TR}euronews-tr.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/4/4c/Euronews_2016_logo.svg/512px-Euronews_2016_logo.svg.png"
        ),
        "france24" to listOf(
            "${TV_LOGO_FR}france-24-fr.png",
            "${TV_LOGO_INTL}france-24.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/8/82/France_24_logo.svg/512px-France_24_logo.svg.png"
        ),
        "dw" to listOf(
            "${TV_LOGO_DE}dw-de.png",
            "${TV_LOGO_INTL}dw.png",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/6/67/Deutsche_Welle_logo.svg/512px-Deutsche_Welle_logo.svg.png"
        ),
        "aljazeera" to listOf(
            "${TV_LOGO_INTL}al-jazeera-english.png",
            "https://upload.wikimedia.org/wikipedia/en/thumb/f/f2/Al_Jazeera_English_logo.svg/512px-Al_Jazeera_English_logo.svg.png"
        ),
        "bbc" to listOf("${TV_LOGO_UK}bbc-news-uk.png"),
        "nhkworld" to listOf(
            "${TV_LOGO_JP}nhk-world-japan-jp.png",
            "${TV_LOGO_INTL}nhk-world-japan.png"
        ),
        "nhk" to listOf(
            "${TV_LOGO_JP}nhk-world-japan-jp.png",
            "${TV_LOGO_INTL}nhk-world-japan.png"
        ),
        "trtfm" to listOf("${TV_LOGO_TR}trt-fm-tr.png"),
        "trtradyo1" to listOf("${TV_LOGO_TR}trt-radyo-1-tr.png"),
        "powerturkfm" to listOf("${TV_LOGO_TR}powerturk-fm-tr.png", "${TV_LOGO_TR}powerturk-tv-tr.png")
    )

    fun candidatesFor(channel: Channel): List<String> {
        val result = LinkedHashSet<String>()
        val idKey = ChannelBrandRegistry.normalizeBrandKey(channel.id.substringBefore('.').substringBefore('@'))
        val nameKey = ChannelBrandRegistry.normalizeBrandKey(channel.name)
        val cacheKey = idKey.ifBlank { nameKey }

        LogoResolutionCache.getResolved(cacheKey)?.let { resolved ->
            if (!LogoResolutionCache.isFailed(resolved)) {
                result.add(resolved)
            }
        }

        val rawLogo = channel.logoUrl?.trim()
        val isRasterPrimary = !rawLogo.isNullOrBlank() &&
            rawLogo.startsWith("https://", ignoreCase = true) &&
            !rawLogo.substringBefore('?').endsWith(".svg", ignoreCase = true)

        verifiedUrls[idKey]?.let { result.addAll(it) }
        verifiedUrls[nameKey]?.let { result.addAll(it) }

        if (isRasterPrimary && !rawLogo!!.contains("upload.wikimedia.org", ignoreCase = true)) {
            result.add(rawLogo)
        }
        if (isRasterPrimary && rawLogo!!.contains("upload.wikimedia.org", ignoreCase = true)) {
            result.add(rawLogo)
        }

        val nonFailed = result.filterNot { LogoResolutionCache.isFailed(it) }
        return if (nonFailed.isNotEmpty()) nonFailed else result.toList()
    }
}

/**
 * Official broadcaster logo renderer powered by iptv-org + IPTVtuner/TV-Logos + M3U + CDN fallback.
 * Uses LogoImageLoader (with SvgDecoder + disk cache) and ContentScale.Fit (never crops or stretches).
 * Falls back strictly to an understated neutral glass TV monogram when loading or offline.
 */
@Composable
fun ChannelLogoBadge(
    channel: Channel,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp
) {
    val context = LocalContext.current
    val imageLoader = remember(context) { LogoImageLoader.get(context) }

    val cacheKey = remember(channel.id, channel.name) {
        ChannelBrandRegistry.normalizeBrandKey(channel.id.substringBefore('.').substringBefore('@'))
            .ifBlank { ChannelBrandRegistry.normalizeBrandKey(channel.name) }
    }
    val cacheRev = LogoResolutionCache.revision
    val candidates = remember(channel.id, channel.name, channel.logoUrl, cacheRev) {
        LogoResolutionCache.getEffectiveCandidates(channel)
    }
    var failedLocalUrls by remember(channel.id, channel.logoUrl) { mutableStateOf<Set<String>>(emptySet()) }
    val activeUrl = candidates.firstOrNull { !failedLocalUrls.contains(it) }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .border(
                width = 0.65.dp,
                brush = Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.28f),
                        Color.White.copy(alpha = 0.08f)
                    )
                ),
                shape = RoundedCornerShape(cornerRadius)
            ),
        contentAlignment = Alignment.Center
    ) {
        if (activeUrl != null) {
            val painter = rememberAsyncImagePainter(
                model = ImageRequest.Builder(context)
                    .data(activeUrl)
                    .size(192, 192)
                    .scale(Scale.FIT)
                    .precision(Precision.INEXACT)
                    .crossfade(140)
                    .build(),
                imageLoader = imageLoader
            )
            val state = painter.state
            LaunchedEffect(state, activeUrl) {
                when (state) {
                    is AsyncImagePainter.State.Success -> {
                        LogoResolutionCache.markResolved(cacheKey, activeUrl)
                        LogoResolutionCache.notifyRenderOutcome(channel.id, activeUrl, succeeded = true)
                    }
                    is AsyncImagePainter.State.Error -> {
                        LogoResolutionCache.notifyRenderOutcome(channel.id, activeUrl, succeeded = false)
                        failedLocalUrls = failedLocalUrls + activeUrl
                    }
                    else -> Unit
                }
            }

            if (state is AsyncImagePainter.State.Success) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    Color(0xFFF8FAFC),
                                    Color(0xFFE6EEF8)
                                )
                            )
                        )
                        .padding(horizontal = 4.dp, vertical = 3.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painter,
                        contentDescription = channel.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            } else {
                NeutralChannelFallbackBadge(channel = channel, modifier = Modifier.fillMaxSize())
            }
        } else {
            NeutralChannelFallbackBadge(channel = channel, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun NeutralChannelFallbackBadge(
    channel: Channel,
    modifier: Modifier = Modifier
) {
    val shortName = remember(channel.name) {
        channel.name
            .replace(Regex("\\b(HD|FHD|UHD|4K|SD|TR)\\b", RegexOption.IGNORE_CASE), "")
            .trim()
            .ifBlank { channel.name }
    }
    BoxWithConstraints(
        modifier = modifier
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(0xCC1E2C44), Color(0xCC0E1729))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        val compactRow = maxHeight < 28.dp
        if (compactRow) {
            Text(
                text = shortName.take(8),
                color = Color(0xFFF1F5F9),
                fontSize = 8.5.sp,
                lineHeight = 9.5.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = androidx.compose.ui.text.TextStyle(
                    platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)
                ),
                modifier = Modifier.padding(horizontal = 3.dp)
            )
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp)
            ) {
                Icon(
                    imageVector = if (channel.contentType == "RADIO") Icons.Rounded.Radio else Icons.Rounded.LiveTv,
                    contentDescription = null,
                    tint = Color(0xFF7DD3FC),
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = shortName.take(10),
                    color = Color(0xFFF1F5F9),
                    fontSize = 8.5.sp,
                    lineHeight = 10.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = androidx.compose.ui.text.TextStyle(
                        platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)
                    )
                )
            }
        }
    }
}
