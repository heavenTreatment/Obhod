@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.heaventreat.obhod.ui.screen

import android.app.StatusBarManager
import android.content.ComponentName
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.heaventreat.obhod.R
import com.heaventreat.obhod.notification.ObhodTileService
import com.heaventreat.obhod.strategy.ByeByeDpiManager
import com.heaventreat.obhod.strategy.StrategyProfiles

private object Spacing {
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val lg = 24.dp
}

@Composable
internal fun HomeScreen(
    vpnRunning: Boolean,
    starting: Boolean,
    selectedStrategyIndex: Int,
    onStrategySelected: (Int) -> Unit,
    batteryOptimizationIgnored: Boolean,
    onRequestBatteryOptimization: () -> Unit,
    autoSelectionStatus: String,
    autoSelectionProgress: ByeByeDpiManager.Progress?,
    byeByeDpiFullAnalysis: Boolean,
    onByeByeDpiFullAnalysisChanged: (Boolean) -> Unit,
    onRunAutoSelection: () -> Unit,
    onToggle: () -> Unit,
    onOpenProxy: () -> Unit
) {
    val selected = StrategyProfiles.options.getOrNull(selectedStrategyIndex)
        ?: StrategyProfiles.options.first()
    val kernelMode = selected.id == StrategyProfiles.ROOT_ID
    val autoMode = selected.id == StrategyProfiles.BYEBYEDPI_ID
    val controlsEnabled = !vpnRunning && !starting

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val twoPane = maxWidth >= 840.dp
        val horizontalMargin = if (maxWidth >= 600.dp) Spacing.lg else Spacing.md

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 1040.dp)
                    .padding(horizontal = horizontalMargin, vertical = Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                // header
                HomeHeader()

                // content
                if (twoPane) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(
                            modifier = Modifier.weight(1.05f),
                            verticalArrangement = Arrangement.spacedBy(Spacing.md)
                        ) {
                            ConnectionHero(
                                vpnRunning = vpnRunning,
                                starting = starting,
                                strategyTitle = selected.title,
                                kernelMode = kernelMode,
                                autoMode = autoMode,
                                onToggle = onToggle
                            )
                            MtProxyCard(onOpenProxy = onOpenProxy)
                            StrategySection(
                                selectedIndex = selectedStrategyIndex,
                                enabled = controlsEnabled,
                                onSelected = onStrategySelected
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(Spacing.md)
                        ) {
                            StrategySelectionCard(
                                kernelMode = kernelMode,
                                autoMode = autoMode,
                                starting = starting,
                                status = autoSelectionStatus,
                                progress = autoSelectionProgress,
                                fullAnalysis = byeByeDpiFullAnalysis,
                                onFullAnalysisChanged = onByeByeDpiFullAnalysisChanged,
                                onRunAutoSelection = onRunAutoSelection
                            )
                            SettingsSection(
                                batteryOptimizationIgnored = batteryOptimizationIgnored,
                                onRequestBatteryOptimization = onRequestBatteryOptimization
                            )
                        }
                    }
                } else {
                    ConnectionHero(
                        vpnRunning = vpnRunning,
                        starting = starting,
                        strategyTitle = selected.title,
                        kernelMode = kernelMode,
                        autoMode = autoMode,
                        onToggle = onToggle
                    )
                    MtProxyCard(onOpenProxy = onOpenProxy)
                    StrategySection(
                        selectedIndex = selectedStrategyIndex,
                        enabled = controlsEnabled,
                        onSelected = onStrategySelected
                    )
                    StrategySelectionCard(
                        kernelMode = kernelMode,
                        autoMode = autoMode,
                        starting = starting,
                        status = autoSelectionStatus,
                        progress = autoSelectionProgress,
                        fullAnalysis = byeByeDpiFullAnalysis,
                        onFullAnalysisChanged = onByeByeDpiFullAnalysisChanged,
                        onRunAutoSelection = onRunAutoSelection
                    )
                    SettingsSection(
                        batteryOptimizationIgnored = batteryOptimizationIgnored,
                        onRequestBatteryOptimization = onRequestBatteryOptimization
                    )
                }

                // footer
                Spacer(Modifier.height(Spacing.xs))
            }
        }
    }
}

@Composable
private fun HomeHeader() {
    Text(
        text = "Обход",
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = Spacing.xs)
    )
}

@Composable
private fun MtProxyCard(onOpenProxy: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onOpenProxy,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.secondaryContainer,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.65f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = Spacing.md, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            Surface(
                shape = CircleShape,
                color = colors.primary,
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.VpnKey,
                        contentDescription = null,
                        tint = colors.onPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "MTProxy для Telegram",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSecondaryContainer
                )
                Text(
                    text = "Прокси без VPN · открыть и подключить",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSecondaryContainer.copy(alpha = 0.78f)
                )
            }
            Surface(
                shape = CircleShape,
                color = colors.surfaceContainerLowest
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "Открыть MTProxy",
                    tint = colors.onSurface,
                    modifier = Modifier.padding(8.dp).size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun ConnectionHero(
    vpnRunning: Boolean,
    starting: Boolean,
    strategyTitle: String,
    kernelMode: Boolean,
    autoMode: Boolean,
    onToggle: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val active = vpnRunning && !starting

    // state
    val title = when {
        starting -> if (autoMode) "Подбор стратегии…" else "Подготовка…"
        active && kernelMode -> "Zapret Root включён"
        active -> "Обход включён"
        else -> "Обход выключен"
    }
    val subtitle = when {
        starting -> when {
            kernelMode -> "Проверяем root и применяем правила…"
            autoMode -> "Подбираем стратегию и запускаем туннель…"
            else -> "Запускаем системный обход…"
        }
        active && kernelMode -> "Root-редирект · $strategyTitle"
        active -> "Системный обход · $strategyTitle"
        else -> "Профиль: $strategyTitle"
    }

    val containerColor by animateColorAsState(
        targetValue = if (active) colors.primary else colors.surfaceContainerHigh,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "hero-container"
    )
    val contentColor = if (active) colors.onPrimary else colors.onSurface
    val supportingColor = if (active) {
        colors.onPrimary.copy(alpha = 0.74f)
    } else {
        colors.onSurfaceVariant
    }
    val outerRingColor = if (active) {
        colors.onPrimary.copy(alpha = 0.12f)
    } else {
        colors.surfaceContainerHighest.copy(alpha = 0.85f)
    }
    val innerEmblemColor = if (active) {
        colors.onPrimary.copy(alpha = 0.2f)
    } else {
        colors.surfaceContainerLowest
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = containerColor,
        border = if (active) null else BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier.padding(Spacing.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .background(outerRingColor, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .background(innerEmblemColor, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (starting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.5.dp,
                            color = colors.primary
                        )
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.ic_shield),
                            contentDescription = null,
                            tint = if (active) colors.onPrimary else colors.onSurfaceVariant,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }

            // header
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = contentColor,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = supportingColor,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!vpnRunning && !starting && kernelMode) {
                Text(
                    text = "Для root-режима нужен доступ root.",
                    style = MaterialTheme.typography.labelMedium,
                    color = supportingColor,
                    textAlign = TextAlign.Center
                )
            }

            // actions
            if (active) {
                Button(
                    onClick = onToggle,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.onPrimary,
                        contentColor = colors.primary
                    )
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_stop),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(Spacing.xs))
                    Text("Выключить обход", style = MaterialTheme.typography.titleSmall)
                }
            } else {
                Button(
                    onClick = onToggle,
                    enabled = !starting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
                    shape = CircleShape
                ) {
                    if (starting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = colors.onPrimary
                        )
                        Spacer(Modifier.width(Spacing.xs))
                        Text("Запуск…", style = MaterialTheme.typography.titleSmall)
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.ic_play),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(Spacing.xs))
                        Text("Включить обход", style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun StrategySection(
    selectedIndex: Int,
    enabled: Boolean,
    onSelected: (Int) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val selected = StrategyProfiles.options.getOrNull(selectedIndex)
        ?: StrategyProfiles.options.first()

    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        // header
        SectionHeader(title = "Режим обхода")
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            color = colors.surfaceContainerLow,
            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.55f))
        ) {
            Column(
                modifier = Modifier.padding(Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                // tabs
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape,
                    color = colors.surfaceContainerHighest
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectableGroup()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        StrategyProfiles.options.forEachIndexed { index, option ->
                            val isSelected = index == selectedIndex
                            val isRoot = option.id == StrategyProfiles.ROOT_ID
                            val bg by animateColorAsState(
                                targetValue = when {
                                    isSelected && enabled -> colors.primary
                                    isSelected -> colors.secondary
                                    else -> Color.Transparent
                                },
                                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                label = "profile-tab-bg"
                            )
                            val fg by animateColorAsState(
                                targetValue = if (isSelected) {
                                    if (enabled) colors.onPrimary else colors.onSecondary
                                } else {
                                    colors.onSurfaceVariant
                                },
                                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                label = "profile-tab-fg"
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp)
                                    .clip(CircleShape)
                                    .background(bg)
                                    .selectable(
                                        selected = isSelected,
                                        enabled = enabled,
                                        role = Role.RadioButton,
                                        onClick = { onSelected(index) }
                                    )
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (isRoot) {
                                        Icon(
                                            imageVector = Icons.Filled.AdminPanelSettings,
                                            contentDescription = null,
                                            tint = fg,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    } else {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_shield),
                                            contentDescription = null,
                                            tint = fg,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Text(
                                        text = option.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = fg,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // content
                AnimatedContent(
                    targetState = selected,
                    transitionSpec = {
                        fadeIn(tween(180)) togetherWith fadeOut(tween(120))
                    },
                    label = "profile-description"
                ) { option ->
                    Text(
                        text = option.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant
                    )
                }

                if (!enabled) {
                    Text(
                        text = "Смена профиля доступна после выключения обхода",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant.copy(alpha = 0.8f)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StrategySelectionCard(
    kernelMode: Boolean,
    autoMode: Boolean,
    starting: Boolean,
    status: String,
    progress: ByeByeDpiManager.Progress?,
    fullAnalysis: Boolean,
    onFullAnalysisChanged: (Boolean) -> Unit,
    onRunAutoSelection: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val statusText = status.takeIf { it.isNotBlank() && !starting && progress?.isRunning != true }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier.padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            // header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                Surface(
                    shape = CircleShape,
                    color = colors.primaryContainer,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (kernelMode) Icons.Filled.Terminal else Icons.Filled.Tune,
                            contentDescription = null,
                            tint = colors.onPrimaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = if (kernelMode) "Настройка nZAPRET" else "Подбор тактики",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (kernelMode) {
                            "Перезапуск правил обхода для текущей сети."
                        } else {
                            "Проверка ByeByeDPI для текущей сети."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
                if (progress?.isRunning == true) {
                    Surface(
                        shape = CircleShape,
                        color = colors.primary
                    ) {
                        Text(
                            text = "ИДЁТ",
                            modifier = Modifier.padding(horizontal = Spacing.sm, vertical = 5.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onPrimary
                        )
                    }
                }
            }

            // progress
            AnimatedVisibility(
                visible = progress != null,
                enter = fadeIn(animationSpec = tween(220)) +
                    expandVertically(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessLow
                        )
                    ),
                exit = fadeOut(animationSpec = tween(150)) +
                    shrinkVertically(
                        animationSpec = spring(stiffness = Spring.StiffnessMedium)
                    )
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = colors.surfaceContainerHigh
                ) {
                    progress?.let {
                        AutoSelectionTaskbar(
                            progress = it,
                            onPrimaryBackground = false,
                            modifier = Modifier.padding(Spacing.md)
                        )
                    }
                }
            }

            statusText?.let {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = colors.surfaceContainer
                ) {
                    Text(
                        text = it,
                        modifier = Modifier.padding(horizontal = Spacing.sm, vertical = 10.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // options
            if (autoMode) {
                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.6f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(
                            value = fullAnalysis,
                            enabled = !starting,
                            role = Role.Switch,
                            onValueChange = onFullAnalysisChanged
                        )
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Полный анализ",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "Перебор всех стратегий в поиске лучшей из всех. Занимает больше времени перебора.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = fullAnalysis,
                        onCheckedChange = null,
                        enabled = !starting
                    )
                }
            }

            // actions
            FilledTonalButton(
                onClick = onRunAutoSelection,
                enabled = !starting,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                if (starting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.RestartAlt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(Spacing.xs))
                Text(
                    text = when {
                        starting && autoMode -> "Подбираем стратегию…"
                        starting -> "Настройка…"
                        kernelMode -> "Настроить nZAPRET"
                        else -> "Подобрать стратегию заново"
                    }
                )
            }
        }
    }
}

@Composable
private fun AutoSelectionTaskbar(
    progress: ByeByeDpiManager.Progress,
    onPrimaryBackground: Boolean,
    modifier: Modifier = Modifier
) {
    val total = progress.total
    if (total == 0) return

    val animatedProgress by animateFloatAsState(
        targetValue = progress.fraction.coerceIn(0f, 1f),
        label = "strategy-test-progress"
    )
    val colors = MaterialTheme.colorScheme
    val summaryColor = when {
        onPrimaryBackground -> colors.onPrimary
        progress.isRunning -> colors.onSurfaceVariant
        progress.successful > 0 && progress.failed == 0 -> colors.tertiary
        progress.failed > 0 && progress.successful == 0 -> colors.error
        else -> colors.onSurfaceVariant
    }
    val summary = buildString {
        append("${progress.checked}/$total · ${progress.successPercent}% успех")
        if (progress.checked > 0) append(" · ${progress.failurePercent}% сбои")
        progress.currentCandidate?.let { append(" · $it") }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(Spacing.xs)
    ) {
        LinearWavyProgressIndicator(
            progress = { animatedProgress },
            modifier = Modifier
                .fillMaxWidth()
                .height(12.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = "$summary · ${(progress.fraction * 100).toInt()}% завершено"
                },
            color = if (onPrimaryBackground) colors.onPrimary else colors.primary,
            trackColor = if (onPrimaryBackground) {
                colors.onPrimary.copy(alpha = 0.18f)
            } else {
                colors.surfaceContainerHighest
            }
        )
        Text(
            text = summary,
            style = MaterialTheme.typography.labelSmall,
            color = summaryColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

@Composable
private fun SettingsSection(
    batteryOptimizationIgnored: Boolean,
    onRequestBatteryOptimization: () -> Unit
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var showAutostartHelp by rememberSaveable { mutableStateOf(false) }

    val requestAddQuickTile = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                context.getSystemService(StatusBarManager::class.java)
                    ?.requestAddTileService(
                        ComponentName(context, ObhodTileService::class.java),
                        "Обход",
                        android.graphics.drawable.Icon.createWithResource(
                            context,
                            R.drawable.ic_shield
                        ),
                        context.mainExecutor
                    ) { _ -> }
            }.onFailure {
                Toast.makeText(
                    context,
                    "Добавьте плитку \"Обход\" вручную в настройках шторки",
                    Toast.LENGTH_LONG
                ).show()
            }
        } else {
            Toast.makeText(
                context,
                "Добавьте плитку \"Обход\" вручную в настройках шторки",
                Toast.LENGTH_LONG
            ).show()
        }
        Unit
    }

    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        // header
        SectionHeader(title = "Дополнительно")

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = colors.surfaceContainerLow,
            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.55f))
        ) {
            Column(
                modifier = Modifier.padding(Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = colors.secondaryContainer,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.BatteryFull,
                                contentDescription = null,
                                tint = colors.onSecondaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Работа при выключенном экране",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (batteryOptimizationIgnored) {
                                "Ограничение батареи снято"
                            } else {
                                "Система может остановить обход в фоне. Снимите ограничение батареи, чтобы он работал постоянно."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    if (batteryOptimizationIgnored) {
                        Surface(
                            shape = CircleShape,
                            color = colors.primaryContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = colors.onPrimaryContainer,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Готово",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onPrimaryContainer
                                )
                            }
                        }
                    }
                }
                if (!batteryOptimizationIgnored) {
                    FilledTonalButton(
                        onClick = onRequestBatteryOptimization,
                        shape = CircleShape,
                        modifier = Modifier.height(36.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp)
                    ) {
                        Text("Снять ограничение", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        // tiles
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                BentoActionTile(
                    icon = Icons.Filled.RestartAlt,
                    trailingIcon = Icons.AutoMirrored.Filled.MenuBook,
                    title = "Автозапуск",
                    subtitle = "Инструкция после перезагрузки",
                    onClick = { showAutostartHelp = true },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                BentoActionTile(
                    icon = Icons.Filled.Dashboard,
                    trailingIcon = null,
                    title = "Плитка в шторке",
                    subtitle = "Быстрый запуск одним касанием",
                    onClick = requestAddQuickTile,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        } else {
            BentoActionTile(
                icon = Icons.Filled.RestartAlt,
                trailingIcon = Icons.AutoMirrored.Filled.MenuBook,
                title = "Автозапуск после перезагрузки",
                subtitle = "Покажем, где разрешить Obhod запускаться самому",
                onClick = { showAutostartHelp = true },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    // dialogs
    if (showAutostartHelp) {
        AlertDialog(
            onDismissRequest = { showAutostartHelp = false },
            title = { Text("Как разрешить автозапуск") },
            text = {
                Text(
                    "1. Откройте Настройки - Приложения - Obhod.\n\n" +
                        "2. Включите Автозапуск, Фоновая работа или Без ограничений - название и расположение зависит от прошивки.\n\n" +
                        "3. На Xiaomi и Huawei дополнительно проверьте раздел Безопасность или Управление приложениями и разрешите запуск после перезагрузки."
                )
            },
            confirmButton = {
                TextButton(onClick = { showAutostartHelp = false }) {
                    Text("Понятно")
                }
            }
        )
    }
}

@Composable
private fun BentoActionTile(
    icon: ImageVector,
    trailingIcon: ImageVector?,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier.padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = colors.secondaryContainer,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = colors.onSecondaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                if (trailingIcon != null) {
                    Icon(
                        imageVector = trailingIcon,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
        }
    }
}
