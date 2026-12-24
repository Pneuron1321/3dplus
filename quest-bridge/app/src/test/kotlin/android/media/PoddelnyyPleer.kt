package android.media

import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * Проигрыватель понарошку для GolosTest: «звучит» столько миллисекунд, сколько байт в файле, и помнит, когда начал и кончил.
 * Настоящий MediaPlayer на столе — заглушка без звука и без конца.
 */
class MediaPlayer {
    interface OnCompletionListener { fun onCompletion(mp: MediaPlayer) }
    interface OnErrorListener { fun onError(mp: MediaPlayer, what: Int, extra: Int): Boolean }

    private var konec: OnCompletionListener? = null
    private var put = ""
    @Volatile private var ostanovlen = false
    @Volatile var nachal = 0L
    @Volatile var konchil = 0L

    fun setAudioAttributes(a: AudioAttributes) {}
    fun setDataSource(p: String) { put = p }
    fun setOnCompletionListener(l: OnCompletionListener?) { konec = l }
    fun setOnErrorListener(l: OnErrorListener?) {}
    fun prepare() {}
    fun start() {
        if (ostanovlen) throw IllegalStateException("уже остановлен")
        nachal = System.currentTimeMillis(); vse += this
        val dlina = java.io.File(put).length()
        thread(isDaemon = true) {
            while (!ostanovlen && System.currentTimeMillis() - nachal < dlina) Thread.sleep(5)
            konchil = System.currentTimeMillis()
            if (!ostanovlen) konec?.onCompletion(this)
        }
    }
    fun stop() { ostanovlen = true }
    fun release() {}
    val zvuchit: Boolean get() = nachal > 0 && konchil == 0L && !ostanovlen

    companion object { val vse = CopyOnWriteArrayList<MediaPlayer>() }
}

class AudioAttributes {
    class Builder {
        fun setContentType(t: Int) = this
        fun setUsage(u: Int) = this
        fun setAllowedCapturePolicy(p: Int) = this
        fun build() = AudioAttributes()
    }

    companion object {
        const val CONTENT_TYPE_SPEECH = 1
        const val CONTENT_TYPE_MUSIC = 2
        const val USAGE_MEDIA = 1
        const val USAGE_ASSISTANT = 16
        const val ALLOW_CAPTURE_BY_ALL = 1
        const val ALLOW_CAPTURE_BY_SYSTEM = 2
    }
}
