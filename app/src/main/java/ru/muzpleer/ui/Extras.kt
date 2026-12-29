package ru.muzpleer.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.muzpleer.PlayerViewModel
import ru.muzpleer.data.Station
import ru.muzpleer.update.Updater

/** Открыть системный экран «Доступ ко всем файлам». false — на этой прошивке его нет. */
fun openFileAccess(ctx: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
    val pages = listOf(
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + ctx.packageName)),
        Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
    )
    return pages.any { runCatching { ctx.startActivity(it) }.isSuccess }
}

/** Выбор папки системным окном; на магнитолах без него — подсказка. */
@Composable
fun rememberFolderPicker(vm: PlayerViewModel): () -> Unit {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.addTree(uri)
    }
    return {
        runCatching { launcher.launch(null) }.onFailure {
            Toast.makeText(ctx, "На этом устройстве нет системного выбора папки", Toast.LENGTH_LONG).show()
        }
    }
}

fun openLink(ctx: Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure {
        Toast.makeText(ctx, url, Toast.LENGTH_LONG).show()
    }
}

/** Бумажная полоска над списком: сообщение, действие и, если можно убрать, крестик. */
@Composable
private fun Notice(icon: ImageVector, text: String, action: String?, onAction: () -> Unit, onClose: (() -> Unit)?) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Tape.Paper)
            .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Tape.Brown, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, Modifier.weight(1f).padding(vertical = 8.dp), fontSize = 14.5.sp, color = Tape.Ink)
        if (action != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                action,
                Modifier.clip(RoundedCornerShape(10.dp)).background(Tape.Ink).clickable(onClick = onAction)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                color = Tape.Paper, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            )
        }
        if (onClose != null) IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Скрыть", tint = Tape.Brown) }
        else Spacer(Modifier.width(10.dp))
    }
}

@Composable
fun UpdateNotice(vm: PlayerViewModel) {
    val ctx = LocalContext.current
    val state by Updater.state.collectAsState()
    var hidden by rememberSaveable { mutableStateOf(false) }
    if (hidden) return
    when (val s = state) {
        is Updater.State.Available ->
            Notice(Icons.Rounded.SystemUpdate, "Доступна новая версия плеера.", "Обновить", vm::downloadUpdate) { hidden = true }
        is Updater.State.Loading -> Notice(Icons.Rounded.SystemUpdate, "Скачиваю обновление… ${s.percent} %", null, {}, null)
        Updater.State.Ready ->
            Notice(Icons.Rounded.SystemUpdate, "Обновление скачано.", "Установить", { Updater.install(ctx) }) { hidden = true }
        is Updater.State.Failed -> Notice(Icons.Rounded.SystemUpdate, s.text, "Ещё раз", vm::checkUpdate) { hidden = true }
        else -> {}
    }
}

@Composable
fun UsbNotice(onAllow: () -> Unit, onClose: () -> Unit) =
    Notice(Icons.Rounded.Usb, "Флешка подключена. Чтобы найти на ней музыку, разрешите доступ ко всем файлам.", "Разрешить", onAllow, onClose)

/** Значок станции: цветной кружок с буквами. Светлый ободок отделяет его от фона в обеих темах, у играющей — красное кольцо. */
@Composable
private fun StationBadge(station: Station, current: Boolean) {
    val fill = Color(station.color)
    // Буквы не растут вместе с размером текста: иначе не поместятся в кружок.
    val size = with(LocalDensity.current) { (if (station.badge.length > 1) 14.dp else 18.dp).toSp() }
    Box(
        Modifier.size(40.dp).then(if (current) Modifier.border(2.5.dp, Tape.Red, CircleShape) else Modifier)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(34.dp).background(fill, CircleShape).border(1.5.dp, Tape.Cream, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                station.badge, fontSize = size, lineHeight = size, fontWeight = FontWeight.Bold, maxLines = 1,
                color = if (fill.luminance() > 0.21f) Tape.CreamInk else Color.White,
            )
        }
    }
}

/** Станция одной строкой. */
@Composable
fun StationRow(station: Station, current: Boolean, status: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(14.dp))
            .then(if (current) Modifier.background(Tape.Paper) else Modifier)
            .clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StationBadge(station, current)
        Spacer(Modifier.width(12.dp))
        Text(
            station.name, fontSize = 18.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (current) FontWeight.Bold else FontWeight.Medium, color = if (current) Tape.Red else Tape.Ink,
        )
        if (current && status != null) {
            Spacer(Modifier.width(12.dp))
            Text(status, Modifier.weight(1f), fontSize = 14.sp, color = Tape.Brown, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Неброская строка в самом низу настроек. */
@Composable
fun SupportRow() {
    val ctx = LocalContext.current
    Row(
        Modifier.padding(start = 16.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Помощь проекту",
            Modifier.clip(RoundedCornerShape(8.dp)).clickable { openLink(ctx, "https://dalink.to/olegche") }
                .padding(horizontal = 8.dp, vertical = 10.dp),
            fontSize = 13.5.sp, color = Tape.Brown,
        )
        Row(
            Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xFF1F7FB8)).clickable { openLink(ctx, "https://t.me/ZeroCool77") }
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.AutoMirrored.Rounded.Send, null, tint = Color.White, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text("Контакты", fontSize = 13.5.sp, color = Color.White)
        }
    }
}
