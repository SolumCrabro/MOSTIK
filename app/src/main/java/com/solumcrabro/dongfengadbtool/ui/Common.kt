package com.solumcrabro.dongfengadbtool.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Mono = FontFamily.Monospace
val CardShape = RoundedCornerShape(16.dp)
val ButtonShape = RoundedCornerShape(14.dp)
val FieldShape = RoundedCornerShape(12.dp)
val DialogShape = RoundedCornerShape(20.dp)

@Composable
fun MostikLogo(modifier: Modifier = Modifier, size: Dp = 44.dp, accent: Color = MaterialTheme.colorScheme.primary) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension / 100f
        drawRoundRect(
            color = accent,
            cornerRadius = CornerRadius(24f * s, 24f * s),
        )
        val arch = Path().apply {
            moveTo(14f * s, 70f * s)
            cubicTo(14f * s, 20f * s, 86f * s, 20f * s, 86f * s, 70f * s)
            moveTo(10f * s, 70f * s)
            lineTo(90f * s, 70f * s)
            moveTo(32f * s, 37f * s)
            lineTo(32f * s, 70f * s)
            moveTo(68f * s, 37f * s)
            lineTo(68f * s, 70f * s)
        }
        drawPath(arch, color = Bg, style = Stroke(width = 7f * s, cap = StrokeCap.Round, join = StrokeJoin.Round))

        val prompt = Path().apply {
            moveTo(43f * s, 48f * s)
            lineTo(52f * s, 55f * s)
            lineTo(43f * s, 62f * s)
            moveTo(54f * s, 63f * s)
            lineTo(62f * s, 63f * s)
        }
        drawPath(prompt, color = Bg, style = Stroke(width = 5f * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun BigButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tonal: Boolean = false,
    danger: Boolean = false,
    height: Dp = 48.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
) {
    val m = modifier.heightIn(min = height)
    when {
        danger -> OutlinedButton(
            onClick = onClick,
            modifier = m,
            enabled = enabled,
            shape = ButtonShape,
            border = BorderStroke(1.dp, if (enabled) Bad else Bad.copy(alpha = 0.35f)),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = Color.Transparent,
                contentColor = Bad,
                disabledContentColor = Bad.copy(alpha = 0.4f),
            ),
            contentPadding = contentPadding,
        ) {
            Text(text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        tonal -> OutlinedButton(
            onClick = onClick,
            modifier = m,
            enabled = enabled,
            shape = ButtonShape,
            border = BorderStroke(1.dp, if (enabled) BtnBorder else BtnBorder.copy(alpha = 0.4f)),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = BtnBg,
                contentColor = TextPrimary,
                disabledContainerColor = BtnBg.copy(alpha = 0.5f),
                disabledContentColor = Muted.copy(alpha = 0.5f),
            ),
            contentPadding = contentPadding,
        ) {
            Text(text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        else -> Button(
            onClick = onClick,
            modifier = m,
            enabled = enabled,
            shape = ButtonShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Bg,
                disabledContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                disabledContentColor = Bg.copy(alpha = 0.6f),
            ),
            contentPadding = contentPadding,
        ) {
            Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun mostikFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = DeepBg,
    unfocusedContainerColor = DeepBg,
    disabledContainerColor = DeepBg.copy(alpha = 0.6f),
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = BtnBorder,
    disabledBorderColor = BtnBorder.copy(alpha = 0.4f),
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    focusedPlaceholderColor = Muted,
    unfocusedPlaceholderColor = Muted,
    focusedLabelColor = MaterialTheme.colorScheme.primary,
    unfocusedLabelColor = Muted,
    cursorColor = MaterialTheme.colorScheme.primary,
)

@Composable
fun MostikTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    singleLine: Boolean = true,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    enabled: Boolean = true,
    textStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        singleLine = singleLine,
        maxLines = maxLines,
        shape = FieldShape,
        textStyle = textStyle,
        label = label?.let { { Text(it) } },
        placeholder = placeholder?.let { { Text(it) } },
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        colors = mostikFieldColors(),
    )
}

@Composable
fun MostikTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    maxLines: Int = 4,
    textStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        maxLines = maxLines,
        shape = FieldShape,
        textStyle = textStyle,
        placeholder = placeholder?.let { { Text(it, fontFamily = textStyle.fontFamily) } },
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        colors = mostikFieldColors(),
    )
}

@Composable
fun MostikSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Bg,
            checkedTrackColor = MaterialTheme.colorScheme.primary,
            uncheckedThumbColor = Muted,
            uncheckedTrackColor = BtnBg,
            uncheckedBorderColor = BtnBorder,
        ),
    )
}

@Composable
fun SectionCard(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = CardShape,
        colors = CardDefaults.cardColors(containerColor = CardBg),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (title != null) {
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            }
            content()
        }
    }
}

/** Shows [content] only while connected to an Android device. */
@Composable
fun RequireConnection(connected: Boolean, onGoConnect: () -> Unit, content: @Composable () -> Unit) {
    if (connected) {
        content()
    } else {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            MostikLogo(size = 64.dp)
            Spacer(Modifier.height(16.dp))
            Text("Нет подключения к устройству", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
            Spacer(Modifier.height(6.dp))
            Text("Подключись к устройству по ADB на вкладке «Связь»", color = Muted, fontSize = 14.sp)
            Spacer(Modifier.height(20.dp))
            BigButton("К подключению", onGoConnect)
        }
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DialogShape,
        containerColor = CardBg,
        titleContentColor = TextPrimary,
        textContentColor = TextPrimary,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = { Text(text, color = Muted) },
        confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }) { Text(confirm, color = Bad, fontWeight = FontWeight.SemiBold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена", color = Muted) } },
    )
}

@Composable
fun OutputDialog(title: String, text: String, ok: Boolean, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DialogShape,
        containerColor = CardBg,
        titleContentColor = if (ok) Ok else Bad,
        textContentColor = TextPrimary,
        title = { Text(title, color = if (ok) Ok else Bad, fontWeight = FontWeight.Bold) },
        text = {
            SelectionContainer {
                Text(
                    text.ifBlank { "(пусто)" },
                    fontFamily = Mono,
                    fontSize = 13.sp,
                    color = TextPrimary,
                    modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("OK", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            }
        },
    )
}
