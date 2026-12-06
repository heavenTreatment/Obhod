package com.heaventreat.obhod.update.model

internal enum class UpdateDownloadStage {
    DOWNLOADING,
    INSTALLING,
    FAILED
}

internal data class UpdateDownloadProgress(
    val stage: UpdateDownloadStage,
    val percent: Int,
    val message: String? = null
)
