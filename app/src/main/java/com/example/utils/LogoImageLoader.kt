package com.example.utils

import android.content.Context
import coil.ImageLoader
import coil.decode.SvgDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

object LogoImageLoader {
    private const val WIKIMEDIA_USER_AGENT = "NisanTV/2.0 (Android; Coil/2.7)"

    @Volatile
    private var instance: ImageLoader? = null

    fun get(context: Context): ImageLoader {
        return instance ?: synchronized(this) {
            val dispatcher = Dispatcher().apply {
                maxRequests = 14
                maxRequestsPerHost = 5
            }
            val httpClient = OkHttpClient.Builder()
                .dispatcher(dispatcher)
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .retryOnConnectionFailure(true)
                .addInterceptor { chain ->
                    val original = chain.request()
                    val host = original.url.host.lowercase()
                    val userAgent = if (host.contains("wikimedia.org") || host.contains("wikipedia.org")) {
                        WIKIMEDIA_USER_AGENT
                    } else {
                        StreamPlayerFactory.STREAM_USER_AGENT
                    }
                    val req = original.newBuilder()
                        .header("User-Agent", userAgent)
                        .header("Accept", "image/svg+xml,image/webp,image/png,image/jpeg,image/*,*/*;q=0.8")
                        .build()
                    chain.proceed(req)
                }
                .build()

            instance ?: ImageLoader.Builder(context.applicationContext)
                .okHttpClient(httpClient)
                .components {
                    add(SvgDecoder.Factory())
                }
                .respectCacheHeaders(false)
                .allowRgb565(true)
                .memoryCache {
                    MemoryCache.Builder(context.applicationContext)
                        .maxSizePercent(0.11)
                        .build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(File(context.applicationContext.cacheDir, "channel_logos_cache"))
                        .maxSizeBytes(48L * 1024L * 1024L)
                        .build()
                }
                .crossfade(140)
                .build()
                .also { instance = it }
        }
    }
}
