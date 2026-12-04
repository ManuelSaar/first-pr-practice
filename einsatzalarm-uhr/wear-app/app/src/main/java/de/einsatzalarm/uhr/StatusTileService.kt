package de.einsatzalarm.uhr

import android.content.Context
import android.graphics.Color
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.degrees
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
import com.google.common.util.concurrent.ListenableFuture

/**
 * Kachel neben dem Zifferblatt: Bereit-Ring, eigener Status und nächster Termin.
 * Antippen öffnet die App.
 */
class StatusTileService : TileService() {

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val cfg = Config(this)
        val snap = DiveraStore.cached(this)
        // Daten älter als 20 Minuten? Im Hintergrund nachladen (Kachel wird danach neu gezeichnet).
        if (cfg.isConfigured && (snap == null || System.currentTimeMillis() / 1000 - snap.fetchedAt > 20 * 60)) {
            DiveraStore.refreshAsync(this)
        }
        val tile = TileBuilders.Tile.Builder()
            .setResourcesVersion(RES_VERSION)
            .setFreshnessIntervalMillis(30 * 60 * 1000L)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout(cfg, snap)))
            .build()
        return done(tile)
    }

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> {
        val res = ResourceBuilders.Resources.Builder().setVersion(RES_VERSION)
        for ((id, drawable) in IMAGES) {
            res.addIdToImageMapping(
                id,
                ResourceBuilders.ImageResource.Builder()
                    .setAndroidResourceByResId(
                        ResourceBuilders.AndroidImageResourceByResId.Builder().setResourceId(drawable).build(),
                    )
                    .build(),
            )
        }
        return done(res.build())
    }

    private fun <T : Any> done(value: T): ListenableFuture<T> =
        CallbackToFutureAdapter.getFuture<T> { completer ->
            completer.set(value)
            "tile"
        }

    private fun layout(cfg: Config, snap: Snapshot?): LayoutElementBuilders.LayoutElement {
        val hb = cfg.lastHeartbeat
        val stale = hb != 0L && System.currentTimeMillis() - hb > HeartbeatWorker.WARN_AFTER_MS
        val (color, label, icon) = when {
            !cfg.isConfigured -> Triple(Ui.RED, "EINRICHTEN", "close")
            !cfg.subscribed -> Triple(Ui.RED, "NICHT BEREIT", "close")
            stale -> Triple(Ui.RED, "SERVER STILL", "warn")
            hb == 0L -> Triple(Ui.AMBER, "BEREIT", "check")
            else -> Triple(Ui.GREEN, "BEREIT", "check")
        }

        val open = ModifiersBuilders.Clickable.Builder()
            .setId("open")
            .setOnClick(
                ActionBuilders.LaunchAction.Builder()
                    .setAndroidActivity(
                        ActionBuilders.AndroidActivity.Builder()
                            .setPackageName(packageName)
                            .setClassName(MainActivity::class.java.name)
                            .build(),
                    )
                    .build(),
            )
            .build()

        val column = LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)

        // ---- Eigener Status
        val st = snap?.currentStatus
        if (st != null) {
            val stColor = Ui.parseColor(st.color, Ui.GREEN)
            column.addContent(
                LayoutElementBuilders.Row.Builder()
                    .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
                    .addContent(image("person", stColor, 14f))
                    .addContent(LayoutElementBuilders.Spacer.Builder().setWidth(dp(4f)).build())
                    .addContent(text(st.name, 12f, stColor, bold = true))
                    .build(),
            )
            column.addContent(spacer(6f))
        }

        // ---- Bereit-Kreis
        column.addContent(
            LayoutElementBuilders.Box.Builder()
                .setWidth(dp(84f))
                .setHeight(dp(84f))
                .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
                .setModifiers(
                    ModifiersBuilders.Modifiers.Builder()
                        .setBackground(
                            ModifiersBuilders.Background.Builder()
                                .setColor(argb(Ui.alpha(color, 0x30)))
                                .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(42f)).build())
                                .build(),
                        )
                        .setBorder(ModifiersBuilders.Border.Builder().setWidth(dp(3f)).setColor(argb(color)).build())
                        .build(),
                )
                .addContent(
                    LayoutElementBuilders.Column.Builder()
                        .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                        .addContent(image(icon, color, 30f))
                        .addContent(text(label, if (label.length > 8) 8f else 10f, color, bold = true))
                        .build(),
                )
                .build(),
        )

        // ---- Nächster Termin
        val next = snap?.upcoming()?.firstOrNull()
        if (next != null) {
            column.addContent(spacer(6f))
            column.addContent(
                LayoutElementBuilders.Box.Builder()
                    .setModifiers(
                        ModifiersBuilders.Modifiers.Builder()
                            .setBackground(
                                ModifiersBuilders.Background.Builder()
                                    .setColor(argb(Color.argb(30, 255, 255, 255)))
                                    .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(16f)).build())
                                    .build(),
                            )
                            .setPadding(
                                ModifiersBuilders.Padding.Builder()
                                    .setStart(dp(12f)).setEnd(dp(12f)).setTop(dp(4f)).setBottom(dp(5f))
                                    .build(),
                            )
                            .build(),
                    )
                    .addContent(
                        LayoutElementBuilders.Column.Builder()
                            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                            .addContent(
                                text(
                                    "Nächster Termin · ${Fmt.weekday(next.start).lowercase().replaceFirstChar { it.uppercase() }} " +
                                        if (next.fullday) Fmt.day(next.start) + "." else Fmt.time(next.start),
                                    8f, Ui.DIM,
                                ),
                            )
                            .addContent(text(next.title, 11f, Color.WHITE, bold = true))
                            .build(),
                    )
                    .build(),
            )
        }

        val arc = LayoutElementBuilders.Arc.Builder()
            .setAnchorAngle(degrees(0f))
            .setAnchorType(LayoutElementBuilders.ARC_ANCHOR_CENTER)
            .addContent(
                LayoutElementBuilders.ArcLine.Builder()
                    .setLength(degrees(300f))
                    .setThickness(dp(3f))
                    .setColor(argb(color))
                    .build(),
            )
            .build()

        return LayoutElementBuilders.Box.Builder()
            .setWidth(expand())
            .setHeight(expand())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .setModifiers(ModifiersBuilders.Modifiers.Builder().setClickable(open).build())
            .addContent(arc)
            .addContent(column.build())
            .build()
    }

    private fun spacer(h: Float) = LayoutElementBuilders.Spacer.Builder().setHeight(dp(h)).build()

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) =
        LayoutElementBuilders.Text.Builder()
            .setText(s)
            .setMaxLines(1)
            .setOverflow(LayoutElementBuilders.TEXT_OVERFLOW_ELLIPSIZE_END)
            .setFontStyle(
                LayoutElementBuilders.FontStyle.Builder()
                    .setSize(sp(size))
                    .setColor(argb(color))
                    .setWeight(if (bold) LayoutElementBuilders.FONT_WEIGHT_BOLD else LayoutElementBuilders.FONT_WEIGHT_NORMAL)
                    .build(),
            )
            .build()

    private fun image(id: String, tint: Int, size: Float) =
        LayoutElementBuilders.Image.Builder()
            .setResourceId(id)
            .setWidth(dp(size))
            .setHeight(dp(size))
            .setColorFilter(LayoutElementBuilders.ColorFilter.Builder().setTint(argb(tint)).build())
            .build()

    companion object {
        private const val RES_VERSION = "2"
        private val IMAGES = mapOf(
            "check" to R.drawable.ic_check,
            "close" to R.drawable.ic_close,
            "warn" to R.drawable.ic_warning,
            "person" to R.drawable.ic_person,
        )

        /** Bittet das System, die Kachel neu zu zeichnen (z. B. nach neuem Status). */
        fun requestUpdate(ctx: Context) {
            runCatching { TileService.getUpdater(ctx).requestUpdate(StatusTileService::class.java) }
        }
    }
}
