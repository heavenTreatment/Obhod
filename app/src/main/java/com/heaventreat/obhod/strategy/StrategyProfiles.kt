package com.heaventreat.obhod.strategy

data class StrategyProfileOption(
    val id: String,
    val title: String,
    val description: String,
    val enabled: Boolean = true
)

object StrategyProfiles {
    const val BYEBYEDPI_ID = "byebye-dpi"
    const val ROOT_ID = "root"
    const val DEFAULT_ID = BYEBYEDPI_ID

    internal const val LEGACY_ROOT_ID = "sulinux"

    val options = listOf(
        StrategyProfileOption(
            BYEBYEDPI_ID,
            "ByeByeDPI",
            "Основной вариант обхода. Подбирает рабочую TCP-тактику для текущей сети по реальным HTTPS-подключениям."
        ),
        StrategyProfileOption(
            ROOT_ID,
            "Zapret Root",
            "Root-режим (Zapret Root через KernelSU-модуль nZAPRET) временно недоступен.",
            false
        )
    )

    fun isEnabled(id: String): Boolean = options.any { it.id == id && it.enabled }

    fun isValid(id: String): Boolean = isEnabled(id)

    fun normalize(id: String): String =
        if (id == LEGACY_ROOT_ID || id == ROOT_ID) DEFAULT_ID else id

    fun label(id: String): String =
        options.firstOrNull { it.id == id }?.title
            ?: options.firstOrNull { it.id == normalize(id) }?.title
            ?: options.first().title
}
