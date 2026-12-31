package com.solumcrabro.dongfengadbtool.ui.screens

import android.app.Application
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.solumcrabro.dongfengadbtool.AdbToolApp
import com.solumcrabro.dongfengadbtool.adb.ConnectionState
import com.solumcrabro.dongfengadbtool.adb.describe
import com.solumcrabro.dongfengadbtool.ui.Bad
import com.solumcrabro.dongfengadbtool.ui.BigButton
import com.solumcrabro.dongfengadbtool.ui.BtnBorder
import com.solumcrabro.dongfengadbtool.ui.CardShape
import com.solumcrabro.dongfengadbtool.ui.MostikSwitch
import com.solumcrabro.dongfengadbtool.ui.Muted
import com.solumcrabro.dongfengadbtool.ui.TextPrimary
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
        // A frame from another device would send taps to the wrong controls.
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
    DisposableEffect(Unit) { onDispose { vm.stopAuto() } }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BigButton("Снимок", vm::capture, Modifier.weight(1f), enabled = !vm.auto)
            BigButton(
                text = if (vm.auto) "Стоп поток" else "Поток",
                onClick = vm::toggleAuto,
                modifier = Modifier.weight(1f),
                tonal = !vm.auto,
                danger = vm.auto,
            )
            BigButton(
                text = "⤓",
                onClick = { vm.prepareSave(); saver.launch("screen-${System.currentTimeMillis() / 1000}.png") },
                modifier = Modifier.width(48.dp),
                enabled = vm.image != null,
                tonal = true,
                contentPadding = PaddingValues(0.dp),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BigButton("Назад", { vm.key("KEYCODE_BACK") }, Modifier.weight(1f), tonal = true)
            BigButton("Домой", { vm.key("KEYCODE_HOME") }, Modifier.weight(1f), tonal = true)
            BigButton("Недавние", { vm.key("KEYCODE_APP_SWITCH") }, Modifier.weight(1f), tonal = true)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Нажатие по картинке передаётся на устройство", Modifier.weight(1f), fontSize = 14.sp, color = TextPrimary)
            MostikSwitch(vm.tapControl, { vm.tapControl = it })
        }
        vm.error?.let { Text(it, color = Bad, fontSize = 13.sp) }

        val img = vm.image
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 210.dp)
                .clip(CardShape)
                .background(Color.Black)
                .border(1.dp, BtnBorder, CardShape),
            contentAlignment = Alignment.Center,
        ) {
            if (img != null) {
                Image(
                    bitmap = img,
                    contentDescription = "Экран устройства",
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
                Text("Экран устройства", color = Muted, fontSize = 15.sp)
            }
            if (vm.loading && !vm.auto) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        }
        img?.let { Text("${it.width}×${it.height}", color = Muted, fontSize = 13.sp) }
    }
}
