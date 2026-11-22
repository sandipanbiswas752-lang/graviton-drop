package com.beamlocal.app.features.quicktile

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.beamlocal.app.core.AppRegistry

class ReceiveTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        AppRegistry.init(applicationContext)
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        AppRegistry.init(applicationContext)
        if (AppRegistry.serverState.value.isRunning) {
            AppRegistry.stopPcLink(applicationContext)
        } else {
            runCatching { AppRegistry.startPcLink(applicationContext) }
        }
        updateTileState()
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        val state = AppRegistry.serverState.value
        tile.state = if (state.isRunning) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Graviton Drop"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (state.isRunning) "PIN ${state.pin}" else "Tap to receive"
        }
        tile.updateTile()
    }
}