package com.solumcrabro.dongfengadbtool.ui.screens

import android.app.Application
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.solumcrabro.dongfengadbtool.AdbToolApp
import com.solumcrabro.dongfengadbtool.adb.CommandResult
import com.solumcrabro.dongfengadbtool.adb.describe
import com.solumcrabro.dongfengadbtool.ui.Bad
import com.solumcrabro.dongfengadbtool.ui.BigButton
import com.solumcrabro.dongfengadbtool.ui.ConfirmDialog
import com.solumcrabro.dongfengadbtool.ui.Mono
import com.solumcrabro.dongfengadbtool.ui.Muted
import com.solumcrabro.dongfengadbtool.ui.Ok
import com.solumcrabro.dongfengadbtool.ui.OutputDialog
import com.solumcrabro.dongfengadbtool.ui.SectionCard
import com.solumcrabro.dongfengadbtool.ui.Warn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AppDetail(
    val packageName: String,
    val versionName: String,
    val versionCode: String,
    val codePath: String,
    val lastUpdate: String,
    val requested: List<String>,
    val granted: Map<String, Boolean>,
    val overlay: String,
)

data class ActionOutput(val title: String, val result: CommandResult)

class AppsViewModel(app: Application) : AndroidViewModel(app) {
    private val tool = app as AdbToolApp
    var packages by mutableStateOf<List<String>>(emptyList())
        private set
    var showAll by mutableStateOf(false)
        private set
    var query by mutableStateOf("")
    var loading by mutableStateOf(false)
        private set
    var busy by mutableStateOf<String?>(null)
        private set
    var detail by mutableStateOf<AppDetail?>(null)
        private set
    var output by mutableStateOf<ActionOutput?>(null)

    val launcherPackage get() = tool.prefs.launcherPackage

    fun toggleAll() {
        showAll = !showAll
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            loading = true
            try {
                val r = tool.adb.run(if (showAll) "pm list packages" else "pm list packages -3")
                val launcher = launcherPackage
                packages = r.output.lineSequence()
                    .map { it.removePrefix("package:").trim() }
                    .filter { it.isNotEmpty() }
                    .sortedWith(compareBy({ it != launcher }, { it }))
                    .toList()
                if (!r.ok) output = ActionOutput("pm list packages", r)
            } catch (e: Exception) {
                output = ActionOutput("Ошибка", CommandResult("", -1, e.describe()))
            } finally {
                loading = false
            }
        }
    }

    fun open(pkg: String) {
        detail = AppDetail(pkg, "", "", "", "", emptyList(), emptyMap(), "")
        loadDetail(pkg)
    }

    fun close() {
        detail = null
    }

    private fun loadDetail(pkg: String) {
        viewModelScope.launch {
            try {
                val dump = tool.adb.run("dumpsys package ${q(pkg)}").output
                val overlay = tool.adb.run("appops get ${q(pkg)} SYSTEM_ALERT_WINDOW").text
                // The user may have closed the card or opened another package meanwhile.
                if (detail?.packageName == pkg) detail = parseDetail(pkg, dump, overlay)
            } catch (e: Exception) {
                if (detail?.packageName == pkg) output = ActionOutput("Ошибка", CommandResult("", -1, e.describe()))
            }
        }
    }

    fun action(title: String, command: String, refreshList: Boolean = false) {
        val pkg = detail?.packageName ?: return
        viewModelScope.launch {
            busy = title
            try {
                val r = tool.adb.run(command)
                output = ActionOutput(title, r)
                if (refreshList) {
                    detail = null
                    refresh()
                } else {
                    loadDetail(pkg)
                }
            } catch (e: Exception) {
                output = ActionOutput(title, CommandResult("", -1, e.describe()))
            } finally {
                busy = null
            }
        }
    }

    fun uninstall(pkg: String) {
        viewModelScope.launch {
            busy = "Удаление"
            try {
                output = ActionOutput("Удаление $pkg", tool.adb.uninstall(pkg))
                detail = null
                refresh()
            } catch (e: Exception) {
                output = ActionOutput("Удаление", CommandResult("", -1, e.describe()))
            } finally {
                busy = null
            }
        }
    }

    fun install(uri: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            busy = "Установка APK"
            val file = tool.adb.tempFile("install.apk")
            try {
                val pkg = withContext(Dispatchers.IO) {
                    ctx.contentResolver.openInputStream(uri)!!.use { input ->
                        file.outputStream().use { input.copyTo(it) }
                    }
                    ctx.packageManager.getPackageArchiveInfo(file.path, PackageManager.GET_META_DATA)?.packageName
                }
                val r = tool.adb.install(file) { sent, total ->
                    busy = if (sent < total) "Отправка APK: ${sent * 100 / total.coerceAtLeast(1)}%" else "Установка APK"
                }
                output = ActionOutput(if (pkg != null) "Установка $pkg" else "Установка APK", r)
                refresh()
                if (r.ok && pkg != null) open(pkg)
            } catch (e: Exception) {
                output = ActionOutput("Установка APK", CommandResult("", -1, e.describe()))
            } finally {
                file.delete()
                busy = null
            }
        }
    }

    companion object {
        fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

        /** `monkey` exits 0 even when the package has no launcher activity, so check its output too. */
        fun launchScript(pkg: String): String {
            val p = q(pkg)
            return "out=\$(monkey -p $p -c android.intent.category.LAUNCHER 1 2>&1); rc=\$?; " +
                "echo \"\$out\" | tail -n 2; case \"\$out\" in *aborted*|*'No activities'*) exit 1;; esac; exit \$rc"
        }

        /** Grants every requested permission that `pm grant` accepts, plus overlay appop and Doze whitelist. */
        fun grantAllScript(d: AppDetail): String {
            val p = q(d.packageName)
            val perms = (d.requested + "android.permission.READ_LOGS").distinct().joinToString(" ")
            return """
                for perm in $perms; do
                  if pm grant $p ${'$'}perm 2>/dev/null; then echo "✓ ${'$'}{perm#android.permission.}"; fi
                done
                appops set $p SYSTEM_ALERT_WINDOW allow && echo "✓ SYSTEM_ALERT_WINDOW (appops)"
                dumpsys deviceidle whitelist +${d.packageName} >/dev/null 2>&1 && echo "✓ без оптимизации батареи (deviceidle)"
                true
            """.trimIndent()
        }

        fun setHomeScript(pkg: String): String {
            val p = q(pkg)
            return """
                c=${'$'}(cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME -p $p | tail -n 1)
                case "${'$'}c" in */*) ;; *) echo "У $pkg нет HOME-активности" >&2; exit 1;; esac
                echo "Компонент: ${'$'}c"
                cmd package set-home-activity "${'$'}c"
            """.trimIndent()
        }

        fun parseDetail(pkg: String, dump: String, overlay: String): AppDetail {
            fun field(name: String) = Regex("""\b$name=(\S+)""").find(dump)?.groupValues?.get(1) ?: ""
            val requested = mutableListOf<String>()
            val granted = mutableMapOf<String, Boolean>()
            var inRequested = false
            var requestedIndent = 0
            val grantRe = Regex("""^\s+([\w.]+): granted=(true|false)""")
            for (line in dump.lineSequence()) {
                val indent = line.indexOfFirst { !it.isWhitespace() }.takeIf { it >= 0 } ?: continue
                val trimmed = line.trim()
                if (trimmed == "requested permissions:") {
                    inRequested = true
                    requestedIndent = indent
                    continue
                }
                if (inRequested) {
                    if (indent <= requestedIndent) inRequested = false
                    else requested += trimmed.substringBefore(':').substringBefore(',').trim()
                }
                grantRe.find(line)?.let { m ->
                    val name = m.groupValues[1]
                    granted[name] = (granted[name] ?: false) || m.groupValues[2] == "true"
                }
            }
            return AppDetail(
                packageName = pkg,
                versionName = field("versionName"),
                versionCode = field("versionCode"),
                codePath = field("codePath"),
                lastUpdate = Regex("""lastUpdateTime=(.+)""").find(dump)?.groupValues?.get(1)?.trim() ?: "",
                requested = requested.distinct(),
                granted = granted,
                overlay = overlay.trim(),
            )
        }
    }
}

@Composable
fun AppsScreen(vm: AppsViewModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(vm::install)
    }
    LaunchedEffect(Unit) { if (vm.packages.isEmpty()) vm.refresh() }

    val d = vm.detail
    if (d != null) {
        BackHandler(onBack = vm::close)
        AppDetailScreen(vm, d)
    } else {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BigButton("Установить APK", {
                    picker.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream", "*/*"))
                }, Modifier.weight(1f), enabled = vm.busy == null)
                BigButton("Обновить", vm::refresh, tonal = true)
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    vm.query, { vm.query = it }, Modifier.weight(1f),
                    placeholder = { Text("Поиск пакета") }, singleLine = true, keyboardOptions = CommandKeyboard,
                )
                FilterChip(vm.showAll, vm::toggleAll, label = { Text("Системные") })
            }
            if (vm.loading || vm.busy != null) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                vm.busy?.let { Text(it, Modifier.padding(horizontal = 12.dp), color = Muted) }
            }
            val filtered = remember(vm.packages, vm.query) {
                vm.packages.filter { it.contains(vm.query.trim(), ignoreCase = true) }
            }
            Text(
                "Пакетов: ${filtered.size}",
                Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                color = Muted, style = MaterialTheme.typography.bodySmall,
            )
            LazyColumn(Modifier.fillMaxSize()) {
                items(filtered, key = { it }) { pkg ->
                    Column(Modifier.fillMaxWidth().clickable { vm.open(pkg) }.padding(horizontal = 16.dp, vertical = 14.dp)) {
                        Text(
                            pkg,
                            fontFamily = Mono,
                            fontWeight = if (pkg == vm.launcherPackage) FontWeight.Bold else FontWeight.Normal,
                            color = if (pkg == vm.launcherPackage) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface,
                        )
                        if (pkg == vm.launcherPackage) Text("наш лаунчер", color = Muted, fontSize = 12.sp)
                    }
                    HorizontalDivider()
                }
            }
        }
    }

    vm.output?.let { o ->
        OutputDialog(o.title, o.result.text.ifBlank { if (o.result.ok) "Готово" else "" }, o.result.ok) { vm.output = null }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppDetailScreen(vm: AppsViewModel, d: AppDetail) {
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    val p = AppsViewModel.q(d.packageName)
    val idle = vm.busy == null

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BigButton("← Назад", vm::close, tonal = true)
        }
        SelectionContainer {
            Column {
                Text(d.packageName, style = MaterialTheme.typography.titleLarge, fontFamily = Mono)
                if (d.versionName.isNotEmpty()) Text("Версия ${d.versionName} (${d.versionCode})", color = Muted)
                if (d.lastUpdate.isNotEmpty()) Text("Обновлено: ${d.lastUpdate}", color = Muted)
                if (d.codePath.isNotEmpty()) Text(d.codePath, color = Muted, fontFamily = Mono, fontSize = 12.sp)
            }
        }
        if (vm.busy != null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(vm.busy ?: "", color = Muted)
        }

        SectionCard("Отладка") {
            BigButton(
                "Выдать всё для отладки",
                { vm.action("Выдача разрешений", AppsViewModel.grantAllScript(d)) },
                Modifier.fillMaxWidth(), enabled = idle && d.requested.isNotEmpty() || idle && d.versionName.isNotEmpty(),
            )
            Text(
                "Все запрошенные разрешения, которые можно выдать через pm grant, READ_LOGS, поверх окон и исключение из оптимизации батареи.",
                color = Muted, style = MaterialTheme.typography.bodySmall,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BigButton("READ_LOGS", { vm.action("READ_LOGS", "pm grant $p android.permission.READ_LOGS") }, enabled = idle, tonal = true)
                BigButton("Поверх окон", { vm.action("Поверх окон", "appops set $p SYSTEM_ALERT_WINDOW allow && appops get $p SYSTEM_ALERT_WINDOW") }, enabled = idle, tonal = true)
                BigButton("Сделать домашним", { vm.action("Домашний экран", AppsViewModel.setHomeScript(d.packageName)) }, enabled = idle, tonal = true)
            }
        }

        SectionCard("Управление") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BigButton("Запустить", { vm.action("Запуск", AppsViewModel.launchScript(d.packageName)) }, enabled = idle)
                BigButton("Перезапустить", { vm.action("Перезапуск", "am force-stop $p && " + AppsViewModel.launchScript(d.packageName)) }, enabled = idle)
                BigButton("Остановить", { vm.action("Остановка", "am force-stop $p && echo остановлено") }, enabled = idle, tonal = true)
                BigButton("Очистить данные", {
                    confirm = "Очистить все данные ${d.packageName}?" to { vm.action("Очистка данных", "pm clear $p") }
                }, enabled = idle, danger = true)
                BigButton("Удалить", { confirm = "Удалить ${d.packageName} с ГУ?" to { vm.uninstall(d.packageName) } }, enabled = idle, danger = true)
                BigButton("dumpsys", { vm.action("dumpsys package", "dumpsys package $p") }, enabled = idle, tonal = true)
            }
        }

        SectionCard("Разрешения (${d.requested.size})") {
            Text("Поверх окон: ${d.overlay.ifBlank { "—" }}", fontFamily = Mono, fontSize = 12.sp)
            if (d.requested.isEmpty()) Text("Нет запрошенных разрешений", color = Muted)
            d.requested.forEach { perm ->
                val g = d.granted[perm]
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when (g) { true -> "✓"; false -> "✗"; null -> "·" },
                        color = when (g) { true -> Ok; false -> Bad; null -> Warn },
                        modifier = Modifier.padding(end = 8.dp),
                    )
                    Text(perm.removePrefix("android.permission."), fontFamily = Mono, fontSize = 12.sp)
                }
            }
        }
    }

    confirm?.let { (text, onConfirm) ->
        ConfirmDialog("Точно?", text, "Да", onConfirm) { confirm = null }
    }
}
