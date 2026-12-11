package com.ddc.wear.translate

import android.app.Application
import com.ddc.wear.translate.complication.TranslateComplicationService
import com.ddc.wear.translate.tile.TranslateTileService
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class TranslateApplication : Application() {
    /** Created on first use: the tile and the complication start the process without the UI. */
    val container: AppContainer by lazy {
        AppContainer(this).also { container ->
            // The tile and the complication name the language pair: redraw them when it changes.
            container.scope.launch {
                container.settings.state
                    .map { it.source to it.target }
                    .distinctUntilChanged()
                    .drop(1)
                    .collect {
                        TranslateTileService.refresh(this@TranslateApplication)
                        TranslateComplicationService.refresh(this@TranslateApplication)
                    }
            }
        }
    }
}
