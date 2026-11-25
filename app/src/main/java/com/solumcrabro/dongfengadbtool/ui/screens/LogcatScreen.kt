package com.solumcrabro.dongfengadbtool.ui.screens

import android.app.Application
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.solumcrabro.dongfengadbtool.AdbToolApp
import com.solumcrabro.dongfengadbtool.adb.ShellEvent
import com.solumcrabro.dongfengadbtool.adb.describe
import com.solumcrabro.dongfengadbtool.ui.Bad
import com.solumcrabro.dongfengadbtool.ui.BigButton
import com.solumcrabro.dongfengadbtool.ui.Mono
import com.solumcrabro.dongfengadbtool.ui.Muted
import com.solumcrabro.dongfengadbtool.ui.Warn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LogcatViewModel(app: Application) : AndroidViewModel(app) {
    private val tool = app as AdbToolApp
    private val all = ArrayDeque<String>()
    private val pending = ArrayList<String>()
    private val lock = Any()
    private var partial = StringBuilder()
    private var job: Job? = null

    var visible by mutableStateOf<List<String>>(emptyList())
        private set
    var running by mutableStateOf(false)
        private set
    var paused by mutableStateOf(false)
        private set
    var status by mutableStateOf<String?>(null)
        private set
    var packageFilter by mutableStateOf(tool.prefs.launcherPackage)
    var onlyPackage by mutableStateOf(false)
    var textFilter by mutableStateOf("")
        private set
    var level by mutableStateOf("V")

    init {
        viewModelScope.launch {
            while (isActive) {
                delay(FLUSH_MS)
                if (!paused) flush()
            }
        }
    }

    fun start() {
        stop()
        clearLocal()
        val cmd = buildCommand()
        status = null
        running = true
        job = viewModelScope.launch {
            try {
                tool.adb.stream(cmd).collect { e ->
                    when (e) {
                        is ShellEvent.Out -> accept(e.text)
                        is ShellEvent.Err -> accept(e.text)
                        is ShellEvent.Exit -> status = "logcat завершился (код ${e.code})"
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                status = e.describe()
            } finally {
                running = false
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    fun togglePause() {
        paused = !paused
        if (!paused) flush()
    }

    fun clear() {
        clearLocal()
        viewModelScope.launch { runCatching { tool.adb.run("logcat -c") } }
    }

    private fun clearLocal() {
        synchronized(lock) {
            all.clear()
            pending.clear()
            partial.setLength(0)
        }
        visible = emptyList()
    }

    fun updateTextFilter(value: String) {
        textFilter = value
        recompute()
    }

    suspend fun save(uri: Uri) = withContext(Dispatchers.IO) {
        val snapshot = synchronized(lock) { all.toList() }
        try {
            getApplication<Application>().contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { w ->
                snapshot.forEach { w.appendLine(it) }
            }
        } catch (e: Exception) {
            status = "Не удалось сохранить: ${e.describe()}"
        }
    }

    private fun buildCommand(): String {
        val lvl = "*:$level"
        if (!onlyPackage || packageFilter.isBlank()) return "exec logcat -v time -T $TAIL $lvl"
        val p = AppsViewModel.q(packageFilter.trim())
        return """
            pid=${'$'}(pidof -s $p)
            if [ -z "${'$'}pid" ]; then echo "Процесс ${packageFilter.trim()} не запущен" >&2; exit 1; fi
            echo "pid ${'$'}pid"
            exec logcat -v time -T $TAIL --pid=${'$'}pid $lvl
        """.trimIndent()
    }

    private fun accept(chunk: String) {
        synchronized(lock) {
            partial.append(chunk)
            var idx = partial.indexOf("\n")
            while (idx >= 0) {
                pending += partial.substring(0, idx).trimEnd('\r')
                partial.delete(0, idx + 1)
                idx = partial.indexOf("\n")
            }
            if (pending.size > MAX_LINES) pending.subList(0, pending.size - MAX_LINES).clear()
        }
    }

    private fun flush() {
        val changed = synchronized(lock) {
            if (pending.isEmpty()) return@synchronized false
            all.addAll(pending)
            pending.clear()
            while (all.size > MAX_LINES) all.removeFirst()
            true
        }
        if (changed) recompute()
    }

    private fun recompute() {
        val f = textFilter.trim()
        val snapshot = synchronized(lock) { all.toList() }
        visible = if (f.isEmpty()) snapshot else snapshot.filter { it.contains(f, ignoreCase = true) }
    }

    override fun onCleared() {
        stop()
    }

    companion object {
        private const val MAX_LINES = 5_000
        private const val TAIL = 500
        private const val FLUSH_MS = 250L
        val LEVELS = listOf("V", "D", "I", "W", "E")
        private val LEVEL_RE = Regex("""^\S+ \S+ ([VDIWEF])/""")
        fun levelOf(line: String) = LEVEL_RE.find(line)?.groupValues?.get(1)
    }
}

@Composable
fun LogcatScreen(vm: LogcatViewModel) {
    val listState = rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        uri?.let { scope.launch { vm.save(it) } }
    }
    LaunchedEffect(vm.visible.size, vm.visible.lastOrNull(), vm.paused) {
        if (!vm.paused && vm.visible.isNotEmpty()) listState.scrollToItem(vm.visible.lastIndex)
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (vm.running) BigButton("Стоп", vm::stop, Modifier.weight(1f), danger = true)
            else BigButton("Старт", vm::start, Modifier.weight(1f))
            BigButton(if (vm.paused) "Дальше" else "Пауза", vm::togglePause, tonal = true)
            BigButton("Очистить", vm::clear, tonal = true)
            BigButton("💾", { saver.launch("logcat-${System.currentTimeMillis() / 1000}.txt") }, tonal = true)
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                vm.packageFilter, { vm.packageFilter = it }, Modifier.weight(1f),
                label = { Text("Пакет") }, singleLine = true, keyboardOptions = CommandKeyboard, textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono),
            )
            FilterChip(vm.onlyPackage, { vm.onlyPackage = !vm.onlyPackage }, label = { Text("Только он") }, modifier = Modifier.padding(top = 8.dp))
        }
        OutlinedTextField(
            vm.textFilter, vm::updateTextFilter, Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            label = { Text("Фильтр по тексту / тегу") }, singleLine = true,
        )
        LazyRow(
            Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(LogcatViewModel.LEVELS) { l ->
                FilterChip(vm.level == l, { vm.level = l }, label = { Text(l) })
            }
        }
        Text(
            vm.status ?: "Строк: ${vm.visible.size}" + if (vm.running) " · пакет/уровень применяются при старте" else "",
            Modifier.padding(horizontal = 12.dp),
            color = if (vm.status != null) Bad else Muted,
            style = MaterialTheme.typography.bodySmall,
        )
        SelectionContainer(Modifier.weight(1f)) {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
                items(vm.visible) { line ->
                    Text(
                        line,
                        fontFamily = Mono,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        color = when (LogcatViewModel.levelOf(line)) {
                            "E", "F" -> Bad
                            "W" -> Warn
                            "D", "V" -> Muted
                            else -> Color.Unspecified
                        },
                    )
                }
            }
        }
    }
}
