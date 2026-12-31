package com.solumcrabro.dongfengadbtool.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsDialog(
    currentAccent: AccentPreset,
    onSelectAccent: (AccentPreset) -> Unit,
    scanPorts: String,
    onScanPortsChange: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DialogShape,
        containerColor = CardBg,
        titleContentColor = TextPrimary,
        textContentColor = TextPrimary,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MostikLogo(size = 32.dp)
                Text("Настройки", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Цвет акцента", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AccentPreset.entries.forEach { preset ->
                            val selected = preset == currentAccent
                            Surface(
                                shape = ButtonShape,
                                color = if (selected) preset.container else DeepBg,
                                border = BorderStroke(1.dp, if (selected) preset.accent else BtnBorder),
                                modifier = Modifier.clickable { onSelectAccent(preset) },
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(Modifier.size(14.dp).clip(CircleShape).background(preset.accent))
                                    Text(
                                        preset.label,
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) preset.accent else TextPrimary,
                                    )
                                }
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Порты поиска в сети", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    MostikTextField(
                        value = scanPorts,
                        onValueChange = { onScanPortsChange(it.filter { c -> c.isDigit() || c == ',' || c == ' ' }) },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = "5555",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    Text(
                        "Список портов через запятую для сканера устройств в локальной сети (по умолчанию 5555).",
                        color = Muted,
                        fontSize = 12.sp,
                    )
                }

                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(FieldShape)
                        .background(DeepBg)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("Как подключиться", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Text("1. Подключи телефон и целевое устройство к одной сети Wi‑Fi или Wi‑Fi Direct.", color = Muted, fontSize = 12.sp)
                    Text("2. Включи на устройстве ADB по сети (или один раз выполни с ПК `adb tcpip 5555`).", color = Muted, fontSize = 12.sp)
                    Text("3. Введи IP и порт во вкладке «Связь» или нажми «Найти в сети» и подтверди отладку на экране устройства.", color = Muted, fontSize = 12.sp)
                    Text(
                        "Беспроводная отладка Android 11+ с кодом сопряжения (TLS) не поддерживается.",
                        color = Muted.copy(alpha = 0.8f),
                        fontSize = 11.sp,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Готово", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            }
        },
    )
}
