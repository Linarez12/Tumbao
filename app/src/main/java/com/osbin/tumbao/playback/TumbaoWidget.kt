package com.osbin.tumbao.playback

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.KeyEvent
import android.widget.RemoteViews
import androidx.core.graphics.drawable.toBitmap
import androidx.media3.common.Player
import coil.imageLoader
import coil.request.ImageRequest
import coil.size.Scale
import com.osbin.tumbao.R
import com.osbin.tumbao.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Widget de la pantalla de inicio: portada, canción y controles. */
class TumbaoWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) = WidgetUpdater.push(ctx)
}

object WidgetUpdater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var title = "Tumbao"; private var artist = "Toca para abrir"; private var playing = false
    private var art: Bitmap? = null; private var artFor: String? = null

    @androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
    private fun button(ctx: Context, code: Int): PendingIntent {
        val i = Intent(Intent.ACTION_MEDIA_BUTTON)
            .setComponent(ComponentName(ctx, androidx.media3.session.MediaButtonReceiver::class.java))
            .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, code))
        return PendingIntent.getBroadcast(ctx, code, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    fun onPlayer(ctx: Context, p: Player) {
        val item = p.currentMediaItem
        title = item?.mediaMetadata?.title?.toString() ?: "Tumbao"
        artist = item?.mediaMetadata?.artist?.toString() ?: "Toca para abrir"
        playing = p.isPlaying
        val url = item?.mediaMetadata?.artworkUri?.toString()
        if (url != null && url != artFor) {
            artFor = url
            scope.launch {
                val r = ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(url).size(200).scale(Scale.FILL).allowHardware(false).build())
                art = r.drawable?.toBitmap(200, 200)
                push(ctx)
            }
        }
        push(ctx)
    }

    fun push(ctx: Context) {
        val mgr = AppWidgetManager.getInstance(ctx)
        val ids = mgr.getAppWidgetIds(ComponentName(ctx, TumbaoWidget::class.java))
        if (ids.isEmpty()) return
        val v = RemoteViews(ctx.packageName, R.layout.widget_player).apply {
            setTextViewText(R.id.w_title, title)
            setTextViewText(R.id.w_artist, artist)
            art?.let { setImageViewBitmap(R.id.w_art, it) } ?: setImageViewResource(R.id.w_art, R.mipmap.ic_launcher)
            setImageViewResource(R.id.w_play, if (playing) R.drawable.ic_w_pause else R.drawable.ic_w_play)
            setOnClickPendingIntent(R.id.w_play, button(ctx, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
            setOnClickPendingIntent(R.id.w_next, button(ctx, KeyEvent.KEYCODE_MEDIA_NEXT))
            setOnClickPendingIntent(R.id.w_prev, button(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS))
            setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(ctx, 1, Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        mgr.updateAppWidget(ids, v)
    }
}
