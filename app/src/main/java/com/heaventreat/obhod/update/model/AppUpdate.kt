package com.heaventreat.obhod.update.model

internal data class AppUpdate(
    val tag: String,
    val version: ReleaseVersion,
    val releasePageUrl: String,
    val apkName: String?,
    val apkUrl: String?
)
