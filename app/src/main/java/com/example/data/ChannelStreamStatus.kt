package com.example.data

object ChannelStreamStatus {
    const val WORKING = "WORKING"
    const val TEMPORARILY_UNREACHABLE = "TEMPORARILY_UNREACHABLE"
    const val REGIONAL_RESTRICTION = "REGIONAL_RESTRICTION"
    const val VERIFYING = "VERIFYING"
    const val NO_STREAM = "NO_STREAM"
    const val OFFICIAL_WEB_ALTERNATIVE = "OFFICIAL_WEB_ALTERNATIVE"
    const val PERMANENTLY_UNAVAILABLE = "PERMANENTLY_UNAVAILABLE"

    fun labelTr(status: String): String = when (status) {
        WORKING -> "Çalışıyor"
        TEMPORARILY_UNREACHABLE -> "Geçici Erişilemiyor"
        REGIONAL_RESTRICTION -> "Bölgesel Kısıtlama"
        VERIFYING -> "Doğrulanıyor"
        NO_STREAM -> "Yayın Bulunamadı"
        OFFICIAL_WEB_ALTERNATIVE -> "Kaynak Aranıyor"
        PERMANENTLY_UNAVAILABLE -> "Kalıcı Olarak Kullanılamıyor"
        else -> "Doğrulanıyor"
    }

    fun shortBadgeTr(status: String): String = when (status) {
        WORKING -> "ÇALIŞIYOR"
        TEMPORARILY_UNREACHABLE -> "ERİŞİM YOK"
        REGIONAL_RESTRICTION -> "BÖLGE KISITLI"
        VERIFYING -> "DOĞRULANIYOR"
        NO_STREAM -> "YAYIN YOK"
        OFFICIAL_WEB_ALTERNATIVE -> "YEDEK ARANIYOR"
        PERMANENTLY_UNAVAILABLE -> "KULLANIM DIŞI"
        else -> "DOĞRULANIYOR"
    }

    fun isDeadForFilter(status: String): Boolean = when (status) {
        TEMPORARILY_UNREACHABLE,
        REGIONAL_RESTRICTION,
        NO_STREAM,
        PERMANENTLY_UNAVAILABLE -> true
        else -> false
    }
}
