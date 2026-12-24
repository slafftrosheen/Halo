package com.halo.app.ui.toolkit

import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.halo.app.MainActivity
import com.halo.app.ui.shell.HaloScreenCatalog
import com.halo.app.language.uiText

abstract class InstrumentTile(private val destination: String,private val request: Int) : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply { state = Tile.STATE_INACTIVE; updateTile() }
    }

    override fun onClick() {
        super.onClick()
        val open = Runnable {
            if (destination !in HaloScreenCatalog.screens) return@Runnable
            val intent = Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(HaloScreenCatalog.EXTRA_SCREEN,destination)
            if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this,request,intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }
        if (isLocked) unlockAndRun(open) else open.run()
    }
}

class ScanTile : InstrumentTile("scan",845310)
class RecordTile : InstrumentTile("record",845311)
class SheetsTile : InstrumentTile("sheets",845312)
class PlannerTile : InstrumentTile("planner",845313)

@Composable
internal fun PinInstrumentTile(available: List<ToolkitTool>) {
    if (Build.VERSION.SDK_INT < 33) return
    val types = mapOf("scan" to ScanTile::class.java,
        "record" to RecordTile::class.java,
        "sheets" to SheetsTile::class.java,
        "planner" to PlannerTile::class.java)
    val choices = available.filter { it.route in types }
    if (choices.isEmpty()) return
    val context = LocalContext.current
    val service = context.getSystemService(StatusBarManager::class.java) ?: return
    var open by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    TextButton({ open = !open }) { Text(uiText("Pin to Quick Settings")) }
    if (open) choices.forEach { tool ->
        val label = stringResource(tool.title)
        TextButton({
            open = false
            result = null
            try {
                service.requestAddTileService(ComponentName(context,types.getValue(tool.route)),label,
                    Icon.createWithResource(context,tool.symbol),context.mainExecutor) { status ->
                    result = when(status) {
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "Tile added"
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "Already pinned"
                        else -> "Tile was not added"
                    }
                }
            } catch (_: Exception) { result = "Tile was not added" }
        }) { Text(label) }
    }
    result?.let { Text(uiText(it),style = MaterialTheme.typography.bodySmall) }
}
