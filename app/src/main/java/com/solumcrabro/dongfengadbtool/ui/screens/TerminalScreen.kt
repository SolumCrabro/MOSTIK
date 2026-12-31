package com.solumcrabro.dongfengadbtool.ui.screens

import android.app.Application
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.solumcrabro.dongfengadbtool.AdbToolApp
import com.solumcrabro.dongfengadbtool.adb.ShellEvent
import com.solumcrabro.dongfengadbtool.adb.describe
import com.solumcrabro.dongfengadbtool.data.QuickCommand
import com.solumcrabro.dongfengadbtool.ui.Bad
import com.solumcrabro.dongfengadbtool.ui.BigButton
import com.solumcrabro.dongfengadbtool.ui.BtnBg
import com.solumcrabro.dongfengadbtool.ui.BtnBorder
import com.solumcrabro.dongfengadbtool.ui.ButtonShape
import com.solumcrabro.dongfengadbtool.ui.CardBg
import com.solumcrabro.dongfengadbtool.ui.CardShape
import com.solumcrabro.dongfengadbtool.ui.ConfirmDialog
import com.solumcrabro.dongfengadbtool.ui.DeepBg
import com.solumcrabro.dongfengadbtool.ui.DialogShape
import com.solumcrabro.dongfengadbtool.ui.Mono
import com.solumcrabro.dongfengadbtool.ui.MostikTextField
import com.solumcrabro.dongfengadbtool.ui.Muted
import com.solumcrabro.dongfengadbtool.ui.TextPrimary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class TermEntry(val cwd: String, val command: String) {
    var output by mutableStateOf("")
    var exitCode by mutableStateOf<Int?>(null)
    var finished by mutableStateOf(false)
}

class TerminalViewModel(app: Application) : AndroidViewModel(app) {
    private val tool = app as AdbToolApp
    val entries = mutableStateListOf<TermEntry>()
    val quickCommands = mutableStateListOf<QuickCommand>().apply { addAll(tool.prefs.quickCommands) }
    var input by mutableStateOf(TextFieldValue(""))
    var cwd by mutableStateOf("/")
        private set
    var running by mutableStateOf(false)
        private set

    private val history = tool.prefs.history.toMutableList()
    private var historyIndex = history.size
    private var job: Job? = null

    val targetPackage get() = safePackage(tool.prefs.lastPackage)

    companion object {
        private val PKG_RE = Regex("^[A-Za-z0-9._]+$")

        fun isValidPackage(pkg: String): Boolean = pkg.isNotEmpty() && PKG_RE.matches(pkg)

        fun safePackage(raw: String): String {
            val trimmed = raw.trim()
            return if (isValidPackage(trimmed)) trimmed else "<пакет>"
        }
    }

    fun submit() {
        val cmd = input.text.trim()
        if (cmd.isEmpty() || running) return
        input = TextFieldValue("")
        if (history.lastOrNull() != cmd) {
            history += cmd
            tool.prefs.history = history
        }
        historyIndex = history.size
        execute(cmd)
    }

    fun execute(cmd: String) {
        if (running) return
        when (cmd) {
            "clear" -> { entries.clear(); return }
        }
        val entry = TermEntry(cwd, cmd)
        entries += entry
        if (entries.size > MAX_ENTRIES) entries.removeRange(0, entries.size - MAX_ENTRIES)
        running = true
        job = viewModelScope.launch {
            val text = StringBuilder()
            try {
                tool.adb.stream(wrap(cmd, cwd)).collect { event ->
                    when (event) {
                        is ShellEvent.Out -> text.append(event.text)
                        is ShellEvent.Err -> text.append(event.text)
                        is ShellEvent.Exit -> entry.exitCode = event.code
                    }
                    if (text.length > MAX_OUTPUT * 2) text.delete(0, text.length - MAX_OUTPUT)
                    if (event !is ShellEvent.Exit) entry.output = visible(text)
                }
                val marker = text.lastIndexOf(CWD_MARKER)
                if (marker >= 0) {
                    cwd = text.substring(marker + CWD_MARKER.length).trim().ifEmpty { cwd }
                    text.setLength(marker)
                }
                entry.output = text.toString().trimEnd().takeLast(MAX_OUTPUT)
            } catch (e: CancellationException) {
                entry.output = (visible(text) + "\n^C").trimStart()
                throw e
            } catch (e: Exception) {
                entry.output = (visible(text) + "\n" + e.describe()).trim()
                entry.exitCode = -1
            } finally {
                entry.finished = true
                running = false
            }
        }
    }

    private fun visible(text: StringBuilder): String {
        val marker = text.lastIndexOf(CWD_MARKER)
        val s = if (marker >= 0) text.substring(0, marker) else text.toString()
        return s.takeLast(MAX_OUTPUT)
    }

    fun stop() {
        job?.cancel()
    }

    fun historyUp() {
        if (history.isEmpty()) return
        historyIndex = (historyIndex - 1).coerceAtLeast(0)
        setInput(history[historyIndex])
    }

    fun historyDown() {
        historyIndex = (historyIndex + 1).coerceAtMost(history.size)
        setInput(history.getOrElse(historyIndex) { "" })
    }

    fun setInput(text: String) {
        input = TextFieldValue(text, TextRange(text.length))
    }

    fun saveQuick(index: Int?, command: QuickCommand) {
        if (index == null) quickCommands += command else quickCommands[index] = command
        tool.prefs.quickCommands = quickCommands.toList()
    }

    fun deleteQuick(index: Int) {
        quickCommands.removeAt(index)
        tool.prefs.quickCommands = quickCommands.toList()
    }

    private fun wrap(cmd: String, dir: String) =
        "cd '${dir.replace("'", "'\\''")}' 2>/dev/null\n$cmd\n__rc=\$?\nprintf '\\n$CWD_MARKER%s' \"\$PWD\" >&2\nexit \$__rc"

    companion object {
        private const val CWD_MARKER = "\u0001CWD:"
        private const val MAX_ENTRIES = 200
        private const val MAX_OUTPUT = 200_000
        private val DANGEROUS = Regex("""^\s*(reboot|rm\s|pm\s+(clear|uninstall)|wipe|svc\s+power)""")
        fun isDangerous(cmd: String) = DANGEROUS.containsMatchIn(cmd)

        val TEMPLATES = listOf(
            "pm grant {pkg} android.permission.READ_LOGS",
            "appops set {pkg} SYSTEM_ALERT_WINDOW allow",
            "pm grant {pkg} android.permission.ACCESS_FINE_LOCATION",
            "am start -n {pkg}/.MainActivity",
            "am force-stop {pkg}",
            "monkey -p {pkg} -c android.intent.category.LAUNCHER 1",
            "dumpsys package {pkg} | grep -A60 'requested permissions'",
            "appops get {pkg}",
            "pidof {pkg}",
            "dumpsys meminfo {pkg}",
            "dumpsys deviceidle whitelist +{pkg}",
            "cmd package set-home-activity {pkg}/.MainActivity",
            "settings get secure enabled_notification_listeners",
            "pm list packages -3",
            "pm path {pkg}",
            "am broadcast -a ",
        )
    }
}

/** Latin keyboard without autocorrect or auto-capitalization, which mangle shell commands. (A password type would bring up HyperOS's secure keyboard.) */
val CommandKeyboard = KeyboardOptions(
    capitalization = KeyboardCapitalization.None,
    autoCorrectEnabled = false,
    keyboardType = KeyboardType.Ascii,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TerminalScreen(vm: TerminalViewModel) {
    val listState = rememberLazyListState()
    var editing by remember { mutableStateOf<Pair<Int?, QuickCommand>?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var templatesOpen by remember { mutableStateOf(false) }
    var savedOpen by remember { mutableStateOf(false) }

    /** Opens the save dialog, or the existing saved entry if this exact command is already there. */
    fun saveCommand(cmd: String) {
        val index = vm.quickCommands.indexOfFirst { it.command == cmd }
        editing = if (index >= 0) index to vm.quickCommands[index] else null to QuickCommand("", cmd)
    }

    val last = vm.entries.lastOrNull()
    LaunchedEffect(vm.entries.size, last?.output?.length) {
        if (vm.entries.isNotEmpty()) listState.scrollToItem(vm.entries.lastIndex, Int.MAX_VALUE)
    }

    fun runChecked(cmd: String) {
        if (TerminalViewModel.isDangerous(cmd)) confirm = cmd else vm.execute(cmd)
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(vm.quickCommands) { index, qc ->
                Surface(
                    shape = ButtonShape,
                    color = BtnBg,
                    border = BorderStroke(1.dp, BtnBorder),
                    modifier = Modifier.combinedClickable(
                        onClick = { runChecked(qc.command) },
                        onLongClick = { editing = index to qc },
                    ),
                ) {
                    Text(
                        qc.label,
                        Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextPrimary,
                    )
                }
            }
            item {
                Surface(
                    shape = ButtonShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                    modifier = Modifier.combinedClickable(onClick = {
                        editing = null to QuickCommand("", vm.input.text)
                    }),
                ) {
                    Text(
                        "+ Своя",
                        Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(CardShape)
                .background(DeepBg),
        ) {
            SelectionContainer(Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (vm.entries.isEmpty()) item {
                        Text(
                            "Команды выполняются на устройстве как в adb shell. Нажатие на чип сверху — выполнить, долгое нажатие — изменить. " +
                                "☆ у выполненной команды — сохранить её с названием и описанием, «Список» внизу — все сохранённые. `clear` — очистить вывод.",
                            color = Muted,
                            fontSize = 13.sp,
                        )
                    }
                    items(vm.entries) { e ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.Top) {
                                Text(
                                    "${e.cwd} $ ${e.command}",
                                    Modifier.weight(1f),
                                    color = MaterialTheme.colorScheme.primary,
                                    fontFamily = Mono,
                                    fontSize = 13.sp,
                                )
                                if (e.finished) {
                                    val saved = vm.quickCommands.any { it.command == e.command }
                                    Text(
                                        if (saved) "★" else "☆",
                                        Modifier.clickable { saveCommand(e.command) }.padding(horizontal = 8.dp),
                                        color = if (saved) MaterialTheme.colorScheme.primary else Muted,
                                        fontSize = 18.sp,
                                    )
                                }
                            }
                            if (e.output.isNotEmpty()) {
                                Text(e.output, fontFamily = Mono, fontSize = 13.sp, color = TextPrimary)
                            }
                            val code = e.exitCode
                            if (e.finished && code != null && code != 0) {
                                Text("код выхода: $code", color = Bad, fontSize = 12.sp, fontFamily = Mono)
                            }
                        }
                    }
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.weight(1f)) {
                BigButton("{ }", { templatesOpen = true }, Modifier.fillMaxWidth(), tonal = true, height = 44.dp)
                DropdownMenu(
                    expanded = templatesOpen,
                    onDismissRequest = { templatesOpen = false },
                    containerColor = CardBg,
                ) {
                    TerminalViewModel.TEMPLATES.forEach { t ->
                        val text = t.replace("{pkg}", vm.targetPackage)
                        DropdownMenuItem(
                            text = { Text(text, fontFamily = Mono, fontSize = 12.sp, color = TextPrimary) },
                            onClick = { templatesOpen = false; vm.setInput(text) },
                        )
                    }
                }
            }
            BigButton("Список", { savedOpen = true }, Modifier.weight(1f), tonal = true, height = 44.dp)
            BigButton("▲", vm::historyUp, Modifier.weight(1f), tonal = true, height = 44.dp)
            BigButton("▼", vm::historyDown, Modifier.weight(1f), tonal = true, height = 44.dp)
        }

        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MostikTextField(
                value = vm.input,
                onValueChange = { vm.input = it },
                modifier = Modifier.weight(1f),
                placeholder = "команда",
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = Mono, color = TextPrimary),
                maxLines = 4,
                keyboardOptions = CommandKeyboard.copy(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    val cmd = vm.input.text.trim()
                    if (TerminalViewModel.isDangerous(cmd)) confirm = cmd.also { vm.setInput("") } else vm.submit()
                }),
            )
            if (vm.running) {
                BigButton("Стоп", vm::stop, danger = true, height = 52.dp)
            } else {
                BigButton(
                    text = "▶",
                    onClick = {
                        val cmd = vm.input.text.trim()
                        if (TerminalViewModel.isDangerous(cmd)) confirm = cmd.also { vm.setInput("") } else vm.submit()
                    },
                    modifier = Modifier.width(56.dp),
                    height = 52.dp,
                    contentPadding = PaddingValues(0.dp),
                )
            }
        }
    }

    confirm?.let { cmd ->
        ConfirmDialog("Выполнить?", cmd, "Выполнить", { vm.execute(cmd) }, { confirm = null })
    }

    if (savedOpen) {
        SavedCommandsDialog(
            commands = vm.quickCommands,
            onPick = { savedOpen = false; vm.setInput(it.command) },
            onRun = { savedOpen = false; runChecked(it.command) },
            onEdit = { index -> editing = index to vm.quickCommands[index] },
            onDismiss = { savedOpen = false },
        )
    }

    editing?.let { (index, qc) ->
        QuickCommandDialog(
            initial = qc,
            isNew = index == null,
            onSave = { vm.saveQuick(index, it); editing = null },
            onDelete = { index?.let(vm::deleteQuick); editing = null },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun QuickCommandDialog(
    initial: QuickCommand,
    isNew: Boolean,
    onSave: (QuickCommand) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var label by remember { mutableStateOf(initial.label) }
    var command by remember { mutableStateOf(initial.command) }
    var description by remember { mutableStateOf(initial.description) }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DialogShape,
        containerColor = CardBg,
        titleContentColor = TextPrimary,
        textContentColor = TextPrimary,
        title = { Text(if (isNew) "Сохранить команду" else "Команда", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MostikTextField(label, { label = it }, Modifier.fillMaxWidth(), label = "Название")
                MostikTextField(description, { description = it }, Modifier.fillMaxWidth(), label = "Описание", singleLine = false, maxLines = 4)
                MostikTextField(
                    command,
                    { command = it },
                    Modifier.fillMaxWidth(),
                    label = "Команда",
                    singleLine = false,
                    maxLines = 4,
                    keyboardOptions = CommandKeyboard,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = Mono, color = TextPrimary),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(QuickCommand(label.trim().ifEmpty { command.trim().take(16) }, command.trim(), description.trim())) },
                enabled = command.isNotBlank(),
            ) { Text("Сохранить", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = {
            Row {
                if (!isNew) TextButton(onClick = onDelete) { Text("Удалить", color = Bad) }
                TextButton(onClick = onDismiss) { Text("Отмена", color = Muted) }
            }
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SavedCommandsDialog(
    commands: List<QuickCommand>,
    onPick: (QuickCommand) -> Unit,
    onRun: (QuickCommand) -> Unit,
    onEdit: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val shown = commands.withIndex().filter { (_, c) ->
        q.isEmpty() || listOf(c.label, c.description, c.command).any { it.contains(q, ignoreCase = true) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DialogShape,
        containerColor = CardBg,
        titleContentColor = TextPrimary,
        textContentColor = TextPrimary,
        title = { Text("Сохранённые команды", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MostikTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = "Поиск")
                if (shown.isEmpty()) Text("Ничего нет. Нажми ☆ у выполненной команды, чтобы сохранить её.", color = Muted, fontSize = 13.sp)
                LazyColumn(Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(shown, key = { it.index }) { (index, c) ->
                        Surface(
                            shape = ButtonShape,
                            color = DeepBg,
                            modifier = Modifier.fillMaxWidth().combinedClickable(onClick = { onPick(c) }, onLongClick = { onEdit(index) }),
                        ) {
                            Row(Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(c.label, fontWeight = FontWeight.Bold, color = TextPrimary)
                                    if (c.description.isNotBlank()) Text(c.description, color = Muted, fontSize = 13.sp)
                                    Text(c.command, fontFamily = Mono, fontSize = 12.sp, maxLines = 3, color = MaterialTheme.colorScheme.primary)
                                }
                                TextButton(onClick = { onEdit(index) }) { Text("✎", color = Muted) }
                                TextButton(onClick = { onRun(c) }) { Text("▶", color = MaterialTheme.colorScheme.primary) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Закрыть", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            }
        },
    )
}
