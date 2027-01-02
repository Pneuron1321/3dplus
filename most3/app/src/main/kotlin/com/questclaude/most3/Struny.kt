package com.questclaude.most3

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Parcel
import android.view.Surface

/**
 * Струны, этап 1 (заход 2): кадр игры — в эфир моста 2. Мост 2 (com.questclaude.bridge2) держит дверь
 * StrunySluzhba (разрешение уровня подписи — у обоих приложений один ключ). Раз в 2 с спрашиваем поколение;
 * сменилось — забираем поверхность развилки (или узнаём, что её нет: эфир не идёт, основа «shlem»).
 * Показ (Pokaz) рисует в неё тот же кадр, что в шлеме, — 1920×1080 с суперсэмплингом из 1440p/4K.
 */
/** Отдавать ли игру эфиру (3.2.3) — без Android, для проверки на столе. */
fun otdavatIgru(rezhim: String, oknoAktivno: Boolean): Boolean = when (rezhim) {
    "vsegda" -> true; "shlem" -> false; else -> oknoAktivno }

object Struny {
    private const val PAKET = "com.questclaude.bridge2"
    private const val KOD_POVERHNOST = 1
    private const val KOD_POKOLENIE = 2
    private const val KOD_NAZHATIE = 3                  // мост 2 2.8.40: когда он последний раз нажимал в окнах моста

    @Volatile private var dver: IBinder? = null
    @Volatile private var pokolenie = 0
    /** Поверхность кадра эфира; null — эфира нет или основа эфира — вид шлема. */
    @Volatile var poverhnost: Surface? = null; private set
    /** Для самоотчёта: что с дверью моста 2. */
    @Volatile var sostoyanie = "мост 2 не найден"; private set
    @Volatile var kadrov = 0L

    /**
     * 3.2.3 (Александр 21.11: «Мост 3 свёрнут, смотрю другое окно — а на стриме всё равно чисто Мост 3, не видно,
     * куда я смотрю»): игра уходит в эфир только когда это решено режимом. «fokus» (по умолчанию) — пока окно Моста 3
     * активно (последнее, что трогали) и не свёрнуто; перешёл к другому окну — через секунду мост 2 сам берёт вид шлема.
     * «vsegda» — игра всегда, как было до 3.2.3. «shlem» — никогда (и мосту 2 сказано: основа — вид шлема).
     */
    @Volatile var rezhim = "fokus"
    /** 3.3.4: активно ли окно — по фокусу Android И по нажатиям в окне (OknoFokus, журнал событий). */
    val fokus = OknoFokus()
    val oknoAktivno: Boolean get() = fokus.aktivno
    val REZHIMY = listOf("fokus", "vsegda", "shlem")
    fun otdavat(): Boolean = otdavatIgru(rezhim, fokus.igra(System.currentTimeMillis(), avtoSek()))

    /** 3.3.7: через сколько секунд тишины вне Моста 3 игра сама идёт в эфир; 0 — сама не переходит. */
    @Volatile var avto = AVTO
    const val AVTO = 90
    fun avtoSek() = avto
    /** Мост 2 умеет сообщать нажатия в своих окнах (2.8.40+). */
    @Volatile var nazhatiyaEst = false; private set
    fun avtoIzStroki(t: String) { t.trim().toIntOrNull()?.let { avto = it.coerceIn(0, 3600) } }

    private fun nazhatiya() {
        val b = dver ?: run { nazhatiyaEst = false; return }
        val o = zapros(b, KOD_NAZHATIE) { it.readLong() }
        nazhatiyaEst = o != null
        if (o != null && o > 0) fokus.snaruzhi(o, "окно моста")
    }

    @Volatile private var privyazan = false
    @Volatile private var popytkaMs = 0L
    private var app: Context? = null

    private val svyaz = object : ServiceConnection {
        override fun onServiceConnected(n: ComponentName?, b: IBinder?) { dver = b; pokolenie = 0; sostoyanie = "мост 2 на связи" }
        override fun onServiceDisconnected(n: ComponentName?) { dver = null; sbrosit(); sostoyanie = "мост 2 закрылся" }
        // мост 2 переустановили (обновление), пока Мост 3 открыт: эта связь мертва навсегда — привязаться заново
        override fun onBindingDied(n: ComponentName?) { dver = null; sbrosit(); otvyazat(); sostoyanie = "мост 2 обновился — переподключаюсь" }
        override fun onNullBinding(n: ComponentName?) { otvyazat(); sostoyanie = "мост 2 не отдал дверь (нужна 2.6.7+)" }
    }

    fun start(ctx: Context) {
        app = ctx.applicationContext
        privyazat()
        Thread({
            var n = 0
            while (true) {
                try {
                    Thread.sleep(400)
                    nazhatiya()
                    if (++n % 5 != 0) continue
                    if (dver == null && System.currentTimeMillis() - popytkaMs > 10_000) { otvyazat(); privyazat() }   // 3.1.4
                    proverit()
                } catch (e: InterruptedException) { break } catch (e: Exception) { }
            }
        }, "most3-struny").apply { isDaemon = true; start() }
    }

    private fun privyazat() {
        val c = app ?: return
        popytkaMs = System.currentTimeMillis()
        val i = Intent().setComponent(ComponentName(PAKET, "com.questclaude.bridge.StrunySluzhba"))
        privyazan = try { c.bindService(i, svyaz, Context.BIND_AUTO_CREATE) } catch (e: SecurityException) {
            sostoyanie = "мост 2 не пускает (подпись или старая версия моста 2 — нужна 2.6.7+)"; false
        }
        if (!privyazan && dver == null && !sostoyanie.startsWith("мост 2 не пускает")) sostoyanie = "мост 2 не найден (нужна 2.6.7+)"
    }

    private fun otvyazat() {
        if (privyazan) try { app?.unbindService(svyaz) } catch (e: Exception) { }
        privyazan = false
    }

    /** Показ не смог рисовать в поверхность (её закрыли — эфир кончился): спросить заново. */
    fun slomana() { sbrosit(); pokolenie = 0 }

    private fun sbrosit() { poverhnost = null }

    private fun proverit() {
        val b = dver ?: return
        val p = zapros(b, KOD_POKOLENIE) { it.readInt() } ?: return
        if (p == pokolenie) return
        val nova = zapros(b, KOD_POVERHNOST) { r ->
            val pk = r.readInt()
            val s = if (r.readInt() == 1) Surface.CREATOR.createFromParcel(r) else null
            pk to s
        } ?: return
        pokolenie = nova.first
        val stara = poverhnost
        poverhnost = nova.second
        if (stara != null && stara !== nova.second) Thread { Thread.sleep(500); stara.release() }.start()   // показ успеет отпустить
        sostoyanie = if (nova.second != null) "эфир берёт игру отсюда" else "мост 2 на связи, эфир на виде шлема (efir igra — взять игру)"
    }

    private fun <T> zapros(b: IBinder, kod: Int, chitat: (Parcel) -> T): T? {
        val d = Parcel.obtain(); val r = Parcel.obtain()
        return try { if (b.transact(kod, d, r, 0)) chitat(r) else null } catch (e: Exception) { null } finally { d.recycle(); r.recycle() }
    }
}
