package app.drobr.eko.watch

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.SmallImage
import androidx.wear.watchface.complications.data.SmallImageComplicationData
import androidx.wear.watchface.complications.data.SmallImageType
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService

/** Eko en la esfera: un iconito con su cara (o su humor en texto corto), si la esfera admite complicaciones. */
class EkoComplication : SuspendingComplicationDataSourceService() {

    companion object {
        fun refresh(ctx: Context) {
            runCatching { ComplicationDataSourceUpdateRequester.create(ctx, ComponentName(ctx, EkoComplication::class.java)).requestUpdateAll() }
        }
        private fun word(m: Needs.Mood) = when (m) {
            Needs.Mood.CONTENTO -> "Feliz"; Needs.Mood.TRISTE -> "Triste"; Needs.Mood.HAMBRE -> "Hambre"
            Needs.Mood.ABURRIDO -> "Aburrido"; Needs.Mood.SUENO -> "Sueño"; Needs.Mood.DORMIDO -> "Zzz"; else -> "Eko"
        }
    }

    private fun tap(): PendingIntent = PendingIntent.getActivity(this, 5, Intent(this, PermActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun build(type: ComplicationType, s: Needs.State): ComplicationData? {
        val (face, line) = EkoTile.face(s)
        val desc = PlainComplicationText.Builder("Eko: $line").build()
        return when (type) {
            ComplicationType.SMALL_IMAGE -> SmallImageComplicationData.Builder(
                SmallImage.Builder(Icon.createWithResource(this, EkoTile.FACES.getValue(face)), SmallImageType.PHOTO).build(), desc
            ).setTapAction(tap()).build()
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(PlainComplicationText.Builder(word(s.mood())).build(), desc)
                .setMonochromaticImage(MonochromaticImage.Builder(Icon.createWithResource(this, R.drawable.eko_mono)).build())
                .setTapAction(tap()).build()
            else -> null
        }
    }

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? =
        build(request.complicationType, Needs.load(this))

    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        build(type, Needs.State(FloatArray(4) { 90f }, false, 0L))
}
