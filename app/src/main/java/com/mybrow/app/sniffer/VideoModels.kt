package com.mybrow.app.sniffer

import com.mybrow.app.data.DownloadType

data class VideoVariant(
    val url: String,
    val qualityLabel: String,
    val bandwidth: Long = 0L,
    val resolution: String? = null,
    val audioUrl: String? = null,
    val type: DownloadType = DownloadType.HLS
)

data class DetectedVideo(
    val id: String,
    val url: String,
    val pageUrl: String,
    val title: String,
    val mimeType: String,
    val type: DownloadType,
    val qualityLabel: String,
    val sizeBytes: Long = -1L,
    val referer: String? = null,
    val userAgent: String? = null,
    val cookies: String? = null,
    val variants: List<VideoVariant> = emptyList(),
    val detectedAt: Long = System.currentTimeMillis()
)
