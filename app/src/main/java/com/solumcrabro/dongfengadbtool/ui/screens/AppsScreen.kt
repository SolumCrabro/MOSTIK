package com.solumcrabro.dongfengadbtool.ui.screens

import android.app.Application
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.solumcrabro.dongfengadbtool.AdbToolApp
import com.solumcrabro.dongfengadbtool.adb.CommandResult
import com.solumcrabro.dongfengadbtool.adb.ConnectionState
import com.solumcrabro.dongfengadbtool.adb.describe
import com.solumcrabro.dongfengadbtool.ui.Bad
import com.solumcrabro.dongfengadbtool.ui.BigButton
import com.solumcrabro.dongfengadbtool.ui.BtnBg
import com.solumcrabro.dongfengadbtool.ui.ButtonShape
import com.solumcrabro.dongfengadbtool.ui.CardBg
import com.solumcrabro.dongfengadbtool.ui.CardShape
import com.solumcrabro.dongfengadbtool.ui.ConfirmDialog
import com.solumcrabro.dongfengadbtool.ui.DeepBg
import com.solumcrabro.dongfengadbtool.ui.Mono
import com.solumcrabro.dongfengadbtool.ui.MostikTextField
import com.solumcrabro.dongfengadbtool.ui.Muted
import com.solumcrabro.dongfengadbtool.ui.Ok
import com.solumcrabro.dongfengadbtool.ui.OutputDialog
import com.solumcrabro.dongfengadbtool.ui.SectionCard
import com.solumcrabro.dongfengadbtool.ui.TextPrimary
import com.solumcrabro.dongfengadbtool.ui.Warn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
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
    val runtime: Set<String> = emptySet(),
)

class AppLook(val label: String, val icon: ImageBitmap?)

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

    /** Labels and icons by package; filled in the background after the list loads. */
    val looks = mutableStateMapOf<String, AppLook>()
    private var looksJob: Job? = null

    init {
        // Another device has other apps behind the same package names.
        viewModelScope.launch {
            tool.adb.state.map { (it as? ConnectionState.Connected)?.address }
                .distinctUntilChanged()
                .drop(1)
                .collect { address ->
                    looks.clear()
                    if (address != null && packages.isNotEmpty()) refresh()
                }
        }
        // An open app card must not act on another device that has the same package.
        viewModelScope.launch {
            tool.adb.state.map { (it as? ConnectionState.Connected)?.address }
                .filterNotNull()
                .distinctUntilChanged()
                .drop(1)
                .collect { detail = null }
        }
    }

    /** Icons are optional: on any failure the list keeps letter badges. */
    private fun loadLooks(pkgs: List<String>) {
        looksJob?.cancel()
        looksJob = viewModelScope.launch {
            try {
                for (chunk in pkgs.chunked(LOOKS_CHUNK)) {
                    val meta = tool.adb.appMeta(tool.iconHelper, chunk, ICON_PX)
                    val decoded = withContext(Dispatchers.Default) {
                        meta.mapValues { (_, m) ->
                            AppLook(m.label, m.icon?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() })
                        }
                    }
                    looks.putAll(decoded)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    fun toggleAll() {
        showAll = !showAll
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            loading = true
            try {
                val r = tool.adb.run(if (showAll) "pm list packages" else "pm list packages -3")
                packages = r.output.lineSequence()
                    .map { it.removePrefix("package:").trim() }
                    .filter { it.isNotEmpty() }
                    .sorted()
                    .toList()
                if (!r.ok) output = ActionOutput("pm list packages", r)
                loadLooks(packages)
            } catch (e: Exception) {
                output = ActionOutput("Ошибка", CommandResult("", -1, e.describe()))
            } finally {
                loading = false
            }
        }
    }

    fun open(pkg: String) {
        if (TerminalViewModel.isValidPackage(pkg)) tool.prefs.lastPackage = pkg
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
                val r = tool.adb.install(file, "${pkg ?: "app"}.apk") { sent, total ->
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

        private const val ICON_PX = 96
        private const val LOOKS_CHUNK = 40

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

        /** Special permissions that `pm grant` refuses; they are switched through their app-op instead. */
        val APPOP_PERMISSIONS = mapOf(
            "android.permission.SYSTEM_ALERT_WINDOW" to "SYSTEM_ALERT_WINDOW",
            "android.permission.REQUEST_INSTALL_PACKAGES" to "REQUEST_INSTALL_PACKAGES",
            "android.permission.WRITE_SETTINGS" to "WRITE_SETTINGS",
            "android.permission.PACKAGE_USAGE_STATS" to "GET_USAGE_STATS",
        )

        fun permissionScript(pkg: String, perm: String, grant: Boolean): String {
            val p = q(pkg)
            APPOP_PERMISSIONS[perm]?.let { op ->
                return "appops set $p $op ${if (grant) "allow" else "default"} && appops get $p $op"
            }
            return if (grant) "pm grant $p ${q(perm)} && echo '✓ выдано'" else "pm revoke $p ${q(perm)} && echo '✓ отозвано'"
        }

        fun parseDetail(pkg: String, dump: String, overlay: String): AppDetail {
            fun field(name: String) = Regex("""\b$name=(\S+)""").find(dump)?.groupValues?.get(1) ?: ""
            val requested = mutableListOf<String>()
            val granted = mutableMapOf<String, Boolean>()
            val runtime = mutableSetOf<String>()
            var inRequested = false
            var requestedIndent = 0
            var runtimeIndent = -1
            val grantRe = Regex("""^\s+([\w.]+): granted=(true|false)""")
            for (line in dump.lineSequence()) {
                val indent = line.indexOfFirst { !it.isWhitespace() }.takeIf { it >= 0 } ?: continue
                val trimmed = line.trim()
                if (trimmed == "requested permissions:") {
                    inRequested = true
                    requestedIndent = indent
                    continue
                }
                if (runtimeIndent >= 0 && indent <= runtimeIndent) runtimeIndent = -1
                if (trimmed == "runtime permissions:") {
                    runtimeIndent = indent
                    continue
                }
                if (inRequested) {
                    if (indent <= requestedIndent) inRequested = false
                    else requested += trimmed.substringBefore(':').substringBefore(',').trim()
                }
                grantRe.find(line)?.let { m ->
                    val name = m.groupValues[1]
                    granted[name] = (granted[name] ?: false) || m.groupValues[2] == "true"
                    if (runtimeIndent >= 0) runtime += name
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
                runtime = runtime,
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
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BigButton(
                    "Установить APK",
                    { picker.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream", "*/*")) },
                    Modifier.weight(1f),
                    enabled = vm.busy == null,
                )
                BigButton("Обновить", vm::refresh, tonal = true)
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MostikTextField(
                    value = vm.query,
                    onValueChange = { vm.query = it },
                    modifier = Modifier.weight(1f),
                    placeholder = "Поиск пакета",
                    keyboardOptions = CommandKeyboard,
                )
                BigButton(
                    text = "Системные",
                    onClick = vm::toggleAll,
                    tonal = !vm.showAll,
                )
            }
            if (vm.loading || vm.busy != null) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = BtnBg,
                )
                vm.busy?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = Muted, fontSize = 12.sp) }
            }
            val filtered by remember {
                derivedStateOf {
                    val q = vm.query.trim()
                    vm.packages.filter { it.contains(q, ignoreCase = true) || vm.looks[it]?.label?.contains(q, ignoreCase = true) == true }
                }
            }
            Text(
                "Пакетов: ${filtered.size}",
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = Muted,
                fontSize = 13.sp,
            )
            // Item keys would otherwise keep the previously first package in view after reloading.
            val listState = rememberLazyListState()
            LaunchedEffect(vm.packages) { listState.scrollToItem(0) }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(filtered, key = { it }) { pkg ->
                    val look = vm.looks[pkg]
                    val label = look?.label.orEmpty()
                    Surface(
                        shape = CardShape,
                        color = CardBg,
                        modifier = Modifier.fillMaxWidth().clickable { vm.open(pkg) },
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppIcon(look = look, fallbackName = label.ifBlank { pkg })
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                if (label.isNotBlank()) {
                                    Text(
                                        label,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    pkg,
                                    fontFamily = Mono,
                                    fontSize = if (label.isNotBlank()) 12.sp else 14.sp,
                                    color = if (label.isNotBlank()) Muted else TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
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
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BigButton("← Назад", vm::close, tonal = true, height = 42.dp)
        }

        val look = vm.looks[d.packageName]
        SectionCard {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(look = look, fallbackName = look?.label?.ifBlank { d.packageName } ?: d.packageName, sizeDp = 56)
                SelectionContainer(Modifier.weight(1f)) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        if (!look?.label.isNullOrBlank()) {
                            Text(look!!.label, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                        }
                        Text(d.packageName, fontSize = 14.sp, fontFamily = Mono, color = if (look?.label.isNullOrBlank()) TextPrimary else Muted)
                        if (d.versionName.isNotEmpty()) Text("Версия ${d.versionName} (${d.versionCode})", fontSize = 13.sp, color = Muted)
                        if (d.lastUpdate.isNotEmpty()) Text("Обновлено: ${d.lastUpdate}", fontSize = 12.sp, color = Muted)
                        if (d.codePath.isNotEmpty()) Text(d.codePath, fontSize = 11.sp, color = Muted, fontFamily = Mono)
                    }
                }
            }
            if (vm.busy != null) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = BtnBg,
                )
                Text(vm.busy ?: "", color = Muted, fontSize = 12.sp)
            }
        }

        SectionCard("Отладка") {
            BigButton(
                "Выдать всё для отладки",
                { vm.action("Выдача разрешений", AppsViewModel.grantAllScript(d)) },
                Modifier.fillMaxWidth(),
                enabled = idle && (d.requested.isNotEmpty() || d.versionName.isNotEmpty()),
            )
            Text(
                "Все запрошенные разрешения через pm grant, READ_LOGS, поверх окон и исключение из оптимизации батареи.",
                color = Muted,
                fontSize = 12.sp,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BigButton("READ_LOGS", { vm.action("READ_LOGS", "pm grant $p android.permission.READ_LOGS") }, enabled = idle, tonal = true, height = 42.dp)
                BigButton("Поверх окон", { vm.action("Поверх окон", "appops set $p SYSTEM_ALERT_WINDOW allow && appops get $p SYSTEM_ALERT_WINDOW") }, enabled = idle, tonal = true, height = 42.dp)
                BigButton("Сделать домашним", { vm.action("Домашний экран", AppsViewModel.setHomeScript(d.packageName)) }, enabled = idle, tonal = true, height = 42.dp)
            }
        }

        SectionCard("Управление") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BigButton("Запустить", { vm.action("Запуск", AppsViewModel.launchScript(d.packageName)) }, enabled = idle, height = 42.dp)
                BigButton("Перезапустить", { vm.action("Перезапуск", "am force-stop $p && " + AppsViewModel.launchScript(d.packageName)) }, enabled = idle, tonal = true, height = 42.dp)
                BigButton("Остановить", { vm.action("Остановка", "am force-stop $p && echo остановлено") }, enabled = idle, tonal = true, height = 42.dp)
                BigButton("dumpsys", { vm.action("dumpsys package", "dumpsys package $p") }, enabled = idle, tonal = true, height = 42.dp)
                BigButton("Очистить данные", {
                    confirm = "Очистить все данные ${d.packageName}?" to { vm.action("Очистка данных", "pm clear $p") }
                }, enabled = idle, danger = true, height = 42.dp)
                BigButton("Удалить", {
                    confirm = "Удалить ${d.packageName} с устройства?" to { vm.uninstall(d.packageName) }
                }, enabled = idle, danger = true, height = 42.dp)
            }
        }

        SectionCard("Разрешения (${d.requested.size})") {
            Text("Поверх окон: ${d.overlay.ifBlank { "—" }}", fontFamily = Mono, fontSize = 12.sp, color = TextPrimary)
            Text(
                "«Выдать» — через pm grant для опасных и отладочных разрешений. Особые (поверх окон, установка, " +
                    "настройки, статистика) переключаются через appops.",
                color = Muted,
                fontSize = 12.sp,
            )
            if (d.requested.isEmpty()) Text("Нет запрошенных разрешений", color = Muted, fontSize = 13.sp)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                d.requested.forEach { perm ->
                    val g = d.granted[perm]
                    val short = perm.removePrefix("android.permission.")
                    val appop = perm in AppsViewModel.APPOP_PERMISSIONS
                    fun set(grant: Boolean) = vm.action(
                        (if (grant) "Выдать " else "Отозвать ") + short,
                        AppsViewModel.permissionScript(d.packageName, perm, grant),
                    )
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(ButtonShape)
                            .background(DeepBg)
                            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            when (g) { true -> "✓"; false -> "✗"; null -> "·" },
                            color = when (g) { true -> Ok; false -> Bad; null -> Warn },
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        Text(short, fontFamily = Mono, fontSize = 12.sp, color = TextPrimary, modifier = Modifier.weight(1f))
                        when {
                            appop -> {
                                TextButton({ set(true) }, enabled = idle) { Text("Разрешить", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary) }
                                TextButton({ set(false) }, enabled = idle) { Text("Сброс", fontSize = 12.sp, color = Muted) }
                            }
                            perm in d.runtime && g == true ->
                                TextButton({ set(false) }, enabled = idle) { Text("Отозвать", fontSize = 12.sp, color = Bad) }
                            g != true -> TextButton({ set(true) }, enabled = idle) { Text("Выдать", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary) }
                        }
                    }
                }
            }
        }
    }

    confirm?.let { (text, onConfirm) ->
        ConfirmDialog("Точно?", text, "Да", onConfirm) { confirm = null }
    }
}

@Composable
private fun AppIcon(look: AppLook?, fallbackName: String, sizeDp: Int = 44) {
    val shape = RoundedCornerShape(12.dp)
    val icon = look?.icon
    if (icon != null) {
        Image(
            bitmap = icon,
            contentDescription = null,
            modifier = Modifier.size(sizeDp.dp).clip(shape),
        )
    } else {
        val letter = fallbackName.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
        Box(
            Modifier
                .size(sizeDp.dp)
                .clip(shape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                letter,
                fontSize = (sizeDp * 0.45f).sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
