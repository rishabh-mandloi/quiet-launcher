package dev.quiet.launcher

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager

/** A socket on the TV, as Quiet shows it. [id] is the socket's own, whatever is plugged in. */
internal data class TvPort(val id: String, val label: String, val number: String?)

/**
 * The TV's HDMI and other video sockets. Streaming sticks and boxes have none, and nothing is
 * shown for them. The TV's own tuner is left out: its Live TV app covers that.
 */
internal object Inputs {

    /** An input as the TV lists it. [parentId] is set for a device that named itself over HDMI. */
    data class Listed(val id: String, val parentId: String?, val label: String?)

    private val sockets = setOf(
        TvInputInfo.TYPE_HDMI,
        TvInputInfo.TYPE_DISPLAY_PORT,
        TvInputInfo.TYPE_DVI,
        TvInputInfo.TYPE_VGA,
        TvInputInfo.TYPE_COMPONENT,
        TvInputInfo.TYPE_COMPOSITE,
        TvInputInfo.TYPE_SVIDEO,
        TvInputInfo.TYPE_SCART,
    )

    fun load(ctx: Context): List<TvPort> {
        val manager = ctx.getSystemService(TvInputManager::class.java) ?: return emptyList()
        // Each maker supplies its own inputs: one that can't be read is left out.
        return ports(
            manager.tvInputList.mapNotNull { info ->
                runCatching {
                    if (!info.isPassthroughInput || info.type !in sockets || info.isHidden(ctx)) return@runCatching null
                    val label = info.loadCustomLabel(ctx)?.takeIf { it.isNotBlank() } ?: info.loadLabel(ctx)
                    Listed(info.id, info.parentId, label?.toString()?.trim())
                }.getOrNull()
            },
        )
    }

    /**
     * One entry per socket. A console that names itself is listed by the TV as well as the socket
     * it is in; the socket then takes the console's name, and keeps its own id, so a favourite
     * stays put when the console is off or something else is plugged in.
     */
    fun ports(listed: List<Listed>): List<TvPort> {
        val ids = listed.mapTo(HashSet()) { it.id }
        val devices = listed.filter { it.parentId != null && it.parentId in ids }.groupBy { it.parentId }
        return listed.filter { it.parentId == null || it.parentId !in ids }.map { socket ->
            val own = socket.label?.takeIf { it.isNotEmpty() } ?: "Input"
            val device = devices[socket.id]?.singleOrNull()?.label?.takeIf { it.isNotEmpty() }
            TvPort(socket.id, device ?: own, Regex("\\d+$").find(own)?.value)
        }
    }

    /** Shows what is plugged into the socket. The TV's own Live TV app or input screen answers it. */
    fun intent(port: TvPort): Intent =
        Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(port.id))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

/**
 * The icon for an input: an HDMI-like socket on slate, with the socket's number, as two inputs
 * would otherwise look the same.
 */
internal class InputIcon(private val number: String?) : Drawable() {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF3EFE8.toInt()
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF3EFE8.toInt()
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    override fun draw(canvas: Canvas) {
        val s = bounds.width().toFloat()
        canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.drawColor(0xFF3B4650.toInt())
        // The socket: wide, with its lower corners cut.
        val top = s * if (number == null) 0.38f else 0.25f
        fun x(f: Float) = s * f
        fun y(f: Float) = top + s * f
        line.strokeWidth = s * 0.045f
        canvas.drawPath(
            Path().apply {
                moveTo(x(0.24f), y(0f))
                lineTo(x(0.76f), y(0f))
                lineTo(x(0.76f), y(0.12f))
                lineTo(x(0.67f), y(0.22f))
                lineTo(x(0.33f), y(0.22f))
                lineTo(x(0.24f), y(0.12f))
                close()
            },
            line,
        )
        canvas.drawLine(x(0.36f), y(0.09f), x(0.64f), y(0.09f), line)
        if (number != null) {
            text.textSize = s * 0.27f
            canvas.drawText(number, s / 2f, s * 0.80f, text)
        }
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE
}
