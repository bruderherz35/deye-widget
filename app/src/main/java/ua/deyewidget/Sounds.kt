package ua.deyewidget

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Built-in melodies and playback. A sound is stored as a string: "raw:<name>", "uri:<uri>" or "none". */
object Sounds {
    data class Choice(val key: String, val title: String)

    val SAD = listOf(
        Choice("raw:sad_trombone", "Сумний тромбон (ва-ва-ва-вааа)"),
        Choice("raw:sad_bells", "Сумні дзвіночки"),
        Choice("raw:sad_sigh", "Тихе зітхання"),
    )
    val HAPPY = listOf(
        Choice("raw:happy_fanfare", "Фанфари"),
        Choice("raw:happy_chimes", "Веселі дзвіночки"),
        Choice("raw:happy_marimba", "Маримба"),
    )
    const val NONE = "none"

    fun title(ctx: Context, key: String): String {
        (SAD + HAPPY).firstOrNull { it.key == key }?.let { return it.title }
        if (key == NONE) return "Без звуку"
        if (key.startsWith("uri:")) {
            return try {
                RingtoneManager.getRingtone(ctx, Uri.parse(key.removePrefix("uri:")))?.getTitle(ctx)
                    ?: "Мелодія з телефону"
            } catch (e: Exception) {
                "Мелодія з телефону"
            }
        }
        return key
    }

    private fun uriOf(ctx: Context, key: String): Uri? = when {
        key.startsWith("raw:") -> {
            val id = ctx.resources.getIdentifier(key.removePrefix("raw:"), "raw", ctx.packageName)
            if (id == 0) null else Uri.parse("android.resource://${ctx.packageName}/$id")
        }
        key.startsWith("uri:") -> Uri.parse(key.removePrefix("uri:"))
        else -> null
    }

    /** Plays the sound. If [block] is true, waits until it finishes (max 12 s). */
    fun play(ctx: Context, key: String, loud: Boolean, block: Boolean) {
        val uri = uriOf(ctx, key) ?: return
        val latch = CountDownLatch(1)
        try {
            val mp = MediaPlayer()
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(if (loud) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            mp.setDataSource(ctx, uri)
            mp.setOnCompletionListener { it.release(); latch.countDown() }
            mp.setOnErrorListener { p, _, _ -> p.release(); latch.countDown(); true }
            mp.prepare()
            mp.start()
        } catch (e: Exception) {
            latch.countDown()
        }
        if (block) latch.await(12, TimeUnit.SECONDS)
    }
}
