@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.heaventreat.obhod.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Save
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import com.heaventreat.obhod.logging.AppLog
import com.heaventreat.obhod.R

@Composable
internal fun LogsScreen(
    onCopyText: (String) -> Unit,
    onExportDiagnosticReport: (String) -> Unit
) {
    val entries by AppLog.entries.collectAsState()
    val newestFirst = entries.asReversed()
    var confirmDiagnosticExport by rememberSaveable { mutableStateOf(false) }
    var confirmClearLogs by rememberSaveable { mutableStateOf(false) }
    var operatorRegion by rememberSaveable { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Логи",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = entries.size.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 2.dp)
            )
            IconButton(
                onClick = { onCopyText(entries.joinToString("\n") { it.asLine() }) },
                enabled = entries.isNotEmpty(),
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_copy),
                    contentDescription = "Скопировать все логи"
                )
            }
            IconButton(
                onClick = { confirmDiagnosticExport = true },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Save,
                    contentDescription = "Сохранить логи и диагностику"
                )
            }
            IconButton(
                onClick = { confirmClearLogs = true },
                enabled = entries.isNotEmpty(),
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_delete),
                    contentDescription = "Очистить логи"
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

        if (entries.isEmpty()) {
            EmptyLogs()
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)
            ) {
                items(newestFirst, key = { it.id }, contentType = { "log" }) { entry ->
                    LogRow(entry = entry, onClick = { onCopyText(entry.asLine()) })
                }
            }
        }

        if (confirmClearLogs) {
            AlertDialog(
                onDismissRequest = { confirmClearLogs = false },
                title = { Text("Очистить логи?") },
                text = { Text("Все записи будут удалены.") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            AppLog.clear()
                            confirmClearLogs = false
                        }
                    ) {
                        Text("Очистить")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmClearLogs = false }) {
                        Text("Отмена")
                    }
                }
            )
        }
        if (confirmDiagnosticExport) {
            AlertDialog(
                onDismissRequest = {
                    confirmDiagnosticExport = false
                    operatorRegion = ""
                },
                title = { Text("Сохранить отчет?") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = buildAnnotatedString {
                                append(
                                    "В отчет войдут версия приложения и устройства, тип сети, " +
                                        "результаты калибровки, статистика подключений и журнал приложения. " +
                                        "Статистика включает профили, длительность сеансов, смены сети, " +
                                        "состояния ядра и классифицированные сетевые ошибки. Журнал может " +
                                        "содержать домены, IP-адреса и параметры соединений.\n\n" +
                                        "При указании оператора / региона, они также войдут в отчет. " +
                                        "Важно понимать, что указывать такую информацию для других " +
                                        "не рекомендуется, как и отправлять кому-то отчет вне нужды. " +
                                        "Логи потребовать может "
                                )
                                pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                                append("лишь разработчик ")
                                withLink(
                                    LinkAnnotation.Url(
                                        url = "https://t.me/skytr1x",
                                        styles = TextLinkStyles(
                                            style = SpanStyle(
                                                fontWeight = FontWeight.Bold,
                                                textDecoration = TextDecoration.Underline
                                            )
                                        )
                                    )
                                ) {
                                    append("skytr1x")
                                }
                                pop()
                                append(" и лишь с ")
                                pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                                append("вашего согласия")
                                pop()
                                append(" для внесения правок.")
                            }
                        )
                        OutlinedTextField(
                            value = operatorRegion,
                            onValueChange = { value ->
                                operatorRegion = value.filterNot(Char::isISOControl).take(80)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Оператор / регион (необязательно)") },
                            supportingText = { Text("Заполняется вручную; геолокация не используется.") },
                            singleLine = true
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            confirmDiagnosticExport = false
                            onExportDiagnosticReport(operatorRegion.trim())
                            operatorRegion = ""
                        }
                    ) {
                        Text("Выбрать место")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            confirmDiagnosticExport = false
                            operatorRegion = ""
                        }
                    ) {
                        Text("Отмена")
                    }
                }
            )
        }
    }
}

@Composable
private fun LogRow(entry: AppLog.Entry, onClick: () -> Unit) {
    val warning = entry.level == 'W' || entry.level == 'E'
    val accent = if (warning) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = entry.time,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = entry.tag,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (entry.level != 'I') {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = entry.level.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = accent
                )
            }
        }
        Text(
            text = entry.message,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = if (warning) accent else MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}

@Composable
private fun EmptyLogs() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_audit),
            contentDescription = null,
            modifier = Modifier.size(32.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        Text("Пока пусто", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(2.dp))
        Text(
            text = "Здесь появятся логи обхода",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
