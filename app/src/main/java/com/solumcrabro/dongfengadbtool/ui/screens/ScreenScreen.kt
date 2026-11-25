package com.solumcrabro.dongfengadbtool.ui.screens

import android.app.Application
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.solumcrabro.dongfengadbtool.AdbToolApp
import com.solumcrabro.dongfengadbtool.adb.ConnectionState
import com.solumcrabro.dongfengadbtool.adb.describe
import com.solumcrabro.dongfengadbtool.ui.Bad
import com.solumcrabro.dongfengadbtool.ui.BigButton
import com.solumcrabro.dongfengadbtool.ui.Muted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ScreenViewModel(app: Application) : AndroidViewModel(app) {
    private val tool = app as AdbToolApp
    private var png: ByteArray? = null
    private var autoJob: Job? = null

    init {
        // A frame from another head unit would send taps to the wrong controls.
        viewModelScope.launch {
            tool.adb.state.map { (it as? ConnectionState.Connected)?.address }.distinctUntilChanged().drop(1).collect {
                png = null
                image = null
            }
        }
    }

    var image by mutableStateOf<ImageBitmap?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var auto by mutableStateOf(false)
        private set
    var tapControl by mutableStateOf(true)

    fun capture() {
        if (loading) return
        viewModelScope.launch { captureNow() }
    }

    private suspend fun captureNow() {
        loading = true
        try {
            val bytes = tool.adb.screenshotPng()
            val bmp = withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
            if (bmp == null) {
                error = "Не удалось разобрать PNG (${bytes.size} байт)"
            } else {
                png = bytes
                image = bmp.asImageBitmap()
                error = null
            }
        } catch (e: Exception) {
            error = e.describe()
        } finally {
            loading = false
        }
    }

    fun toggleAuto() {
        auto = !auto
        autoJob?.cancel()
        if (auto) autoJob = viewModelScope.launch {
            while (isActive) {
                captureNow()
                delay(AUTO_DELAY_MS)
            }
        }
    }

    fun stopAuto() {
        auto = false
        autoJob?.cancel()
    }

    fun tap(x: Int, y: Int) = input("input tap $x $y")

    fun key(code: String) = input("input keyevent $code")

    private fun input(cmd: String) {
        viewModelScope.launch {
            runCatching { tool.adb.run(cmd) }.onFailure { error = it.describe() }
            delay(400)
            if (!auto) captureNow()
        }
    }

    /** Frame chosen when the save dialog opened; live refresh may replace [png] meanwhile. */
    private var pendingSave: ByteArray? = null

    fun prepareSave() {
        pendingSave = png
    }

    suspend fun save(uri: Uri) = withContext(Dispatchers.IO) {
        val bytes = pendingSave ?: png ?: return@withContext
        pendingSave = null
        try {
            getApplication<Application>().contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
        } catch (e: Exception) {
            error = "Не удалось сохранить: ${e.describe()}"
        }
    }

    private companion object {
        const val AUTO_DELAY_MS = 700L
    }
}

@Composable
fun ScreenScreen(vm: ScreenViewModel) {
    val scope = rememberCoroutineScope()
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        uri?.let { scope.launch { vm.save(it) } }
    }
    LaunchedEffect(Unit) { if (vm.image == null) vm.capture() }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { vm.stopAuto() } }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BigButton("Снимок", vm::capture, Modifier.weight(1f), enabled = !vm.auto)
            BigButton(if (vm.auto) "Стоп поток" else "Поток", vm::toggleAuto, Modifier.weight(1f), tonal = true)
            BigButton("💾", { vm.prepareSave(); saver.launch("gu-${System.currentTimeMillis() / 1000}.png") }, enabled = vm.image != null, tonal = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BigButton("Назад", { vm.key("KEYCODE_BACK") }, Modifier.weight(1f), tonal = true)
            BigButton("Домой", { vm.key("KEYCODE_HOME") }, Modifier.weight(1f), tonal = true)
            BigButton("Недавние", { vm.key("KEYCODE_APP_SWITCH") }, Modifier.weight(1f), tonal = true)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Нажатие по картинке = нажатие на ГУ", Modifier.weight(1f))
            Switch(vm.tapControl, { vm.tapControl = it })
        }
        vm.error?.let { Text(it, color = Bad) }

        val img = vm.image
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (img != null) {
                Image(
                    bitmap = img,
                    contentDescription = "Экран ГУ",
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(img.width.toFloat() / img.height)
                        .pointerInput(img.width, img.height, vm.tapControl) {
                            if (vm.tapControl) detectTapGestures { o ->
                                vm.tap(
                                    (o.x * img.width / size.width).toInt(),
                                    (o.y * img.height / size.height).toInt(),
                                )
                            }
                        },
                )
            } else if (!vm.loading) {
                Text("Нет снимка", color = Muted, style = MaterialTheme.typography.titleMedium)
            }
            if (vm.loading && !vm.auto) CircularProgressIndicator()
        }
        img?.let { Text("${it.width}×${it.height}", color = Muted, style = MaterialTheme.typography.bodySmall) }
    }
}
