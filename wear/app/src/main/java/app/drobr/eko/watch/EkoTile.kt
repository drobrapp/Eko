package app.drobr.eko.watch

import android.content.Context
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import androidx.concurrent.futures.CallbackToFutureAdapter
import com.google.common.util.concurrent.ListenableFuture

/** Tarjeta de Eko (deslizando desde la esfera): cómo está ahora y una frase suya. Un toque abre la app. */
class EkoTile : TileService() {

    companion object {
        private const val RES = "1"
        fun refresh(ctx: Context) { runCatching { TileService.getUpdater(ctx).requestUpdate(EkoTile::class.java) } }
        private fun <T : Any> done(v: T): ListenableFuture<T> = CallbackToFutureAdapter.getFuture { it.set(v); "eko" }

        /** Cara y frase según cómo está Eko. */
        fun face(s: Needs.State): Pair<String, String> = when (s.mood()) {
            Needs.Mood.DORMIDO -> "sueno" to "Zzz… está durmiendo"
            Needs.Mood.CONTENTO -> "contento" to listOf("¡Estoy genial!", "Hoy es un buen día", "Tralarí…").random()
            Needs.Mood.TRISTE -> "triste" to "Te echo de menos…"
            Needs.Mood.HAMBRE -> "hambre" to "Tengo hambre…"
            Needs.Mood.ABURRIDO -> "aburrido" to "Me aburro… ¿jugamos?"
            Needs.Mood.SUENO -> "sueno" to "Tengo sueño…"
            else -> "normal" to listOf("Aquí estoy", "Paseando por el valle", "Hola :)").random()
        }
        val FACES = mapOf(
            "normal" to R.drawable.eko_face_normal, "contento" to R.drawable.eko_face_contento,
            "triste" to R.drawable.eko_face_triste, "hambre" to R.drawable.eko_face_hambre,
            "aburrido" to R.drawable.eko_face_aburrido, "sueno" to R.drawable.eko_face_sueno,
        )
    }

    override fun onTileRequest(req: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val s = Needs.load(this)
        val (face, line) = face(s)
        val st = Steps.read(this)
        val open = ModifiersBuilders.Clickable.Builder().setId("open").setOnClick(
            ActionBuilders.LaunchAction.Builder().setAndroidActivity(
                ActionBuilders.AndroidActivity.Builder().setPackageName(packageName).setClassName(PermActivity::class.java.name).build()
            ).build()
        ).build()
        val col = LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .addContent(LayoutElementBuilders.Image.Builder().setResourceId(face).setWidth(dp(96f)).setHeight(dp(96f)).build())
            .addContent(LayoutElementBuilders.Spacer.Builder().setHeight(dp(4f)).build())
            .addContent(LayoutElementBuilders.Text.Builder().setText(line).setMaxLines(2)
                .setFontStyle(LayoutElementBuilders.FontStyle.Builder().setSize(sp(15f)).setColor(argb(0xFFF3ECE6.toInt())).build()).build())
            .addContent(LayoutElementBuilders.Spacer.Builder().setHeight(dp(2f)).build())
            .addContent(LayoutElementBuilders.Text.Builder().setText("${Steps.fmt(st.today)} pasos")
                .setFontStyle(LayoutElementBuilders.FontStyle.Builder().setSize(sp(12f)).setColor(argb(0xFF7FC4D8.toInt())).build()).build())
            .build()
        val root = LayoutElementBuilders.Box.Builder().setWidth(expand()).setHeight(expand())
            .setModifiers(ModifiersBuilders.Modifiers.Builder().setClickable(open).build())
            .addContent(col).build()
        val tile = TileBuilders.Tile.Builder().setResourcesVersion(RES)
            .setFreshnessIntervalMillis(30 * 60_000L)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(root)).build()
        return done(tile)
    }

    override fun onTileResourcesRequest(req: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> {
        val b = ResourceBuilders.Resources.Builder().setVersion(RES)
        for ((id, res) in FACES) b.addIdToImageMapping(id, ResourceBuilders.ImageResource.Builder()
            .setAndroidResourceByResId(ResourceBuilders.AndroidImageResourceByResId.Builder().setResourceId(res).build()).build())
        return done(b.build())
    }
}
