package com.ddc.wear.translate.complication

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.MonochromaticImageComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.SmallImage
import androidx.wear.watchface.complications.data.SmallImageComplicationData
import androidx.wear.watchface.complications.data.SmallImageType
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import com.ddc.wear.translate.Launch
import com.ddc.wear.translate.LaunchRequest
import com.ddc.wear.translate.R
import com.ddc.wear.translate.TranslateApplication
import com.ddc.wear.translate.data.Languages

/**
 * Watch face complication: one tap on the watch face and the app is listening. Shows the language
 * translated into (short text), the pair (long text), or just the icon.
 */
class TranslateComplicationService : SuspendingComplicationDataSourceService() {

    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        build(type, source = Languages.deviceLanguage(), target = if (Languages.deviceLanguage() == "en") "es" else "en", tapAction = null)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val settings = (applicationContext as TranslateApplication).container.settings.value
        val tapAction = PendingIntent.getActivity(
            this,
            0,
            Launch.intent(this, LaunchRequest.VOICE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return build(request.complicationType, settings.source, settings.target, tapAction)
    }

    /** Internal so that every supported type can be built in tests. */
    internal fun build(type: ComplicationType, source: String, target: String, tapAction: PendingIntent?): ComplicationData? {
        val catalog = (applicationContext as TranslateApplication).container.catalog
        fun name(code: String) = if (code == Languages.AUTO) getString(R.string.detect_short) else catalog.name(code)
        val pair = "${name(source)} → ${name(target)}"
        val glyph = MonochromaticImage.Builder(Icon.createWithResource(this, R.drawable.ic_translate)).build()
        val description = PlainComplicationText.Builder(getString(R.string.complication_description, pair)).build()

        return when (type) {
            ComplicationType.SHORT_TEXT ->
                ShortTextComplicationData.Builder(
                    text = PlainComplicationText.Builder(Languages.shortLabel(target)).build(),
                    contentDescription = description,
                )
                    .setMonochromaticImage(glyph)
                    .setTapAction(tapAction)
                    .build()

            ComplicationType.LONG_TEXT ->
                LongTextComplicationData.Builder(
                    text = PlainComplicationText.Builder(pair).build(),
                    contentDescription = description,
                )
                    .setTitle(PlainComplicationText.Builder(getString(R.string.complication_title)).build())
                    .setMonochromaticImage(glyph)
                    .setTapAction(tapAction)
                    .build()

            ComplicationType.MONOCHROMATIC_IMAGE ->
                MonochromaticImageComplicationData.Builder(glyph, description)
                    .setTapAction(tapAction)
                    .build()

            ComplicationType.SMALL_IMAGE ->
                SmallImageComplicationData.Builder(
                    smallImage = SmallImage.Builder(
                        Icon.createWithResource(this, R.drawable.logo_translate),
                        SmallImageType.ICON,
                    ).build(),
                    contentDescription = description,
                )
                    .setTapAction(tapAction)
                    .build()

            else -> null
        }
    }

    companion object {
        /** Asks the watch faces to draw the complication again: the language pair changed. */
        fun refresh(context: Context) {
            try {
                ComplicationDataSourceUpdateRequester
                    .create(context, ComponentName(context, TranslateComplicationService::class.java))
                    .requestUpdateAll()
            } catch (e: Exception) {
                // No watch face shows it (or we are in a test): nothing to refresh.
            }
        }
    }
}
