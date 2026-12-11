package com.ddc.wear.translate.tile

import android.content.ComponentName
import android.content.Context
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.LayoutElementBuilders.LayoutElement
import androidx.wear.protolayout.ModifiersBuilders.Clickable
import androidx.wear.protolayout.layout.androidImageResource
import androidx.wear.protolayout.layout.imageResource
import androidx.wear.protolayout.material3.ButtonDefaults.filledTonalButtonColors
import androidx.wear.protolayout.material3.ColorScheme
import androidx.wear.protolayout.material3.IconButtonStyle
import androidx.wear.protolayout.material3.MaterialScope
import androidx.wear.protolayout.material3.buttonGroup
import androidx.wear.protolayout.material3.icon
import androidx.wear.protolayout.material3.iconButton
import androidx.wear.protolayout.material3.iconEdgeButton
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.modifiers.LayoutModifier
import androidx.wear.protolayout.modifiers.clickable
import androidx.wear.protolayout.modifiers.contentDescription
import androidx.wear.protolayout.types.argb
import androidx.wear.protolayout.types.layoutString
import androidx.wear.tiles.Material3TileService
import androidx.wear.tiles.RequestBuilders.TileRequest
import androidx.wear.tiles.TileBuilders.Tile
import androidx.wear.tiles.TileService
import androidx.wear.tiles.tile
import androidx.wear.tiles.timeline
import androidx.wear.tiles.timelineEntry
import com.ddc.wear.translate.Launch
import com.ddc.wear.translate.LaunchRequest
import com.ddc.wear.translate.MainActivity
import com.ddc.wear.translate.R
import com.ddc.wear.translate.TranslateApplication
import com.ddc.wear.translate.data.Languages

/** What the tile shows: the language pair, by name ("French → English") or by code when the names are long. */
data class TileContent(val source: String, val target: String) {
    val title: String
        get() = "$source → $target"
}

/** Brand colours of the tile when the watch has no dynamic theme (same palette as the app). */
internal val TileColorScheme = ColorScheme(
    primary = 0xFFA8C7FA.argb,
    primaryDim = 0xFF7CACF8.argb,
    primaryContainer = 0xFF0842A0.argb,
    onPrimary = 0xFF062E6F.argb,
    onPrimaryContainer = 0xFFD3E3FD.argb,
    secondary = 0xFFC7DAF7.argb,
    secondaryDim = 0xFF9EBBEA.argb,
    secondaryContainer = 0xFF2B4778.argb,
    onSecondary = 0xFF0A2A57.argb,
    onSecondaryContainer = 0xFFD9E7FF.argb,
    tertiary = 0xFFC5C4FF.argb,
    tertiaryDim = 0xFFA9A8FF.argb,
    tertiaryContainer = 0xFF3F3E8F.argb,
    onTertiary = 0xFF1E1D62.argb,
    onTertiaryContainer = 0xFFE3E2FF.argb,
    surfaceContainerLow = 0xFF22252C.argb,
    surfaceContainer = 0xFF2D3139.argb,
    surfaceContainerHigh = 0xFF424751.argb,
    onSurface = 0xFFEFF2FA.argb,
    onSurfaceVariant = 0xFFC3C7D1.argb,
    outline = 0xFF8D919B.argb,
    outlineVariant = 0xFF5A5E67.argb,
    background = 0xFF000000.argb,
    onBackground = 0xFFFFFFFF.argb,
    error = 0xFFF2B8B5.argb,
    errorDim = 0xFFEC928E.argb,
    errorContainer = 0xFF8C1D18.argb,
    onError = 0xFF410E0B.argb,
    onErrorContainer = 0xFFF9DEDC.argb,
)

/** Names longer than this, taken together, give way to the language codes. */
private const val MAX_TITLE_LENGTH = 16

/**
 * "Translate" tile: the home screen of the app in one glance. The big microphone starts
 * listening straight away; the keyboard and the conversation are one tap away too.
 */
class TranslateTileService : Material3TileService(defaultColorScheme = TileColorScheme) {

    override suspend fun MaterialScope.tileResponse(requestParams: TileRequest): Tile =
        tile(timeline = timeline(timelineEntry(tileLayout(content(this@TranslateTileService)))))

    companion object {
        /** The language pair as the tile words it. */
        fun content(context: Context): TileContent {
            val container = (context.applicationContext as TranslateApplication).container
            val settings = container.settings.value
            val catalog = container.catalog
            val detect = context.getString(R.string.detect_short)
            fun name(code: String) = if (code == Languages.AUTO) detect else catalog.name(code)
            fun short(code: String) = if (code == Languages.AUTO) detect else Languages.shortLabel(code)
            val names = TileContent(name(settings.source), name(settings.target))
            return if (names.source.length + names.target.length <= MAX_TITLE_LENGTH) {
                names
            } else {
                TileContent(short(settings.source), short(settings.target))
            }
        }

        /** Asks the watch to draw the tile again: the language pair changed. */
        fun refresh(context: Context) {
            try {
                TileService.getUpdater(context).requestUpdate(TranslateTileService::class.java)
            } catch (e: Exception) {
                // No tile host on this device (or in tests): nothing to refresh.
            }
        }
    }
}

private fun Context.launch(request: LaunchRequest?): Clickable =
    clickable(
        action = ActionBuilders.launchAction(
            ComponentName(this, MainActivity::class.java),
            if (request == null) emptyMap() else mapOf(Launch.EXTRA_REQUEST to ActionBuilders.stringExtra(request.name)),
        ),
        id = request?.name ?: "open",
    )

/** Draws [content]. Kept apart from the service so that it can be rendered in tests. */
fun MaterialScope.tileLayout(content: TileContent): LayoutElement {
    val context = context
    return primaryLayout(
        titleSlot = { text(content.title.layoutString, maxLines = 1) },
        mainSlot = {
            buttonGroup {
                buttonGroupItem {
                    shortcut(
                        R.drawable.ic_keyboard,
                        context.getString(R.string.action_type),
                        context.launch(LaunchRequest.KEYBOARD),
                    )
                }
                buttonGroupItem {
                    shortcut(
                        R.drawable.ic_forum,
                        context.getString(R.string.conversation),
                        context.launch(LaunchRequest.CONVERSATION),
                    )
                }
            }
        },
        bottomSlot = {
            iconEdgeButton(
                onClick = context.launch(LaunchRequest.VOICE),
                modifier = LayoutModifier.contentDescription(context.getString(R.string.action_speak)),
                iconContent = { icon(imageResource(androidImageResource(R.drawable.ic_mic))) },
            )
        },
        // Anywhere else: the app as it was left.
        onClick = context.launch(null),
    )
}

private fun MaterialScope.shortcut(iconRes: Int, description: String, onClick: Clickable): LayoutElement =
    iconButton(
        onClick = onClick,
        modifier = LayoutModifier.contentDescription(description),
        width = expand(),
        height = expand(),
        colors = filledTonalButtonColors(),
        style = IconButtonStyle.largeIconButtonStyle(),
        iconContent = { icon(imageResource(androidImageResource(iconRes))) },
    )
