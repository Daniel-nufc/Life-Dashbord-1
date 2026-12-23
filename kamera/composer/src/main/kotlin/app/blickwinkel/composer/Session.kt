package app.blickwinkel.composer

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/** Was beim Fotografieren ohne Helfer als Nächstes passieren soll. */
sealed interface Act {
    /** Laut sagen. */
    data class Say(val text: String) : Act
    /** Noch [left] Sekunden, mit Ton. */
    data class Count(val left: Int) : Act
    /** Jetzt mehrere Bilder machen, danach [Session.shot] aufrufen. */
    data object Shoot : Act
    /** Alles im Kasten. */
    data object Done : Act
    /** Es kam niemand ins Bild. */
    data object GiveUp : Act
}

/**
 * Regie, wenn das Handy irgendwo steht und niemand abdrückt: wartet auf die Person, sagt ihr laut, was sie ändern soll,
 * zählt herunter und macht mehrere Runden mit kleinen Abwandlungen. Gestartet wird immer von Hand.
 */
class Session(private val tip: String, private val away: Boolean, val rounds: Int = ROUNDS) {
    enum class Phase { ENTER, POSE, COUNT, SHOOT, DONE }

    var phase = Phase.ENTER
        private set
    /** Runde, 0 bis [rounds] - 1. */
    var round = 0
        private set
    private var start = 0L
    private var since = 0L
    private var goodSince = 0L
    private var seenSince = 0L
    private var saidAt = 0L
    private var said: String? = null
    private var left = 0
    private var seenAt = 0L

    fun begin(now: Long): Act {
        start = now
        since = now
        saidAt = now
        seenAt = now
        return Act.Say("Stell das Handy fest hin und geh ins Bild.")
    }

    /** Mehrmals pro Sekunde aufrufen. [coach]: null = niemand zu sehen. [speaking]: Die letzte Ansage läuft noch. */
    fun update(now: Long, coach: Coach?, speaking: Boolean): Act? {
        if (coach != null) seenAt = now
        // Einzelne Aussetzer der Erkennung zählen nicht, wer weggeht schon
        val here = now - seenAt < AWAY
        when (phase) {
            Phase.ENTER -> {
                if (coach == null) {
                    seenSince = 0
                    return if (now - since > PATIENCE) Act.GiveUp.also { phase = Phase.DONE } else null
                }
                if (seenSince == 0L) seenSince = now
                if (now - seenSince < 700 || speaking) return null
                enter(Phase.POSE, now)
                return say(tip, now)
            }
            Phase.POSE -> {
                if (coach?.ready == true) {
                    if (goodSince == 0L) goodSince = now
                } else goodSince = 0
                if (now - seenAt > PATIENCE) return Act.GiveUp.also { phase = Phase.DONE }
                if (speaking || now - saidAt < 900) return null
                val time = now - since
                // In den späteren Runden steht die Pose schon; da reicht ein Moment, um die Abwandlung zu machen
                val enough = if (round == 0) goodSince != 0L && now - goodSince > 500 else time > 2600
                if (here && (enough || round == 0 && coach != null && time > TRY_FOR)) {
                    enter(Phase.COUNT, now)
                    left = 3
                    return say(if (round > 0) "Halten." else if (enough) "Perfekt, genau so bleiben." else "Sieht gut aus, so bleiben.", now)
                }
                if (round > 0 && here) return null
                // Nicht hetzen: erst umsetzen lassen, dann die nächste Ansage
                val cue = if (coach == null) GONE else coach.cue ?: return null
                if (now - saidAt < if (cue == said) REPEAT else PAUSE) return null
                return say(cue, now)
            }
            Phase.COUNT -> {
                if (speaking || now - saidAt < 800) return null
                if (left > 0) {
                    saidAt = now
                    return Act.Count(left--)
                }
                if (!here) {
                    // Kein Foto ohne jemanden darauf
                    enter(Phase.POSE, now)
                    return say(GONE, now)
                }
                enter(Phase.SHOOT, now)
                return Act.Shoot
            }
            Phase.SHOOT, Phase.DONE -> return null
        }
    }

    /** Die Bilder dieser Runde sind gemacht. */
    fun shot(now: Long): Act {
        round++
        if (round >= rounds) {
            phase = Phase.DONE
            return Act.Done
        }
        enter(Phase.POSE, now)
        return say(VARY[if (away) 1 else 0][(round - 1) % VARY[0].size], now)
    }

    private fun enter(p: Phase, now: Long) {
        phase = p
        since = now
        goodSince = 0
    }

    private fun say(text: String, now: Long): Act {
        said = text
        saidAt = now
        return Act.Say(text)
    }

    companion object {
        const val ROUNDS = 3
        const val PATIENCE = 60_000L
        const val AWAY = 1800L
        private const val GONE = "Ich sehe dich nicht mehr. Komm zurück ins Bild."
        const val TRY_FOR = 24_000L
        const val PAUSE = 2600L
        const val REPEAT = 5000L
        /** Kleine Änderungen, die Fotografen zwischen zwei Bildern ansagen. */
        private val VARY = listOf(
            listOf("Stark. Jetzt schau an der Kamera vorbei.", "Einmal ausatmen, Schultern locker. Und ein kleines Lächeln."),
            listOf("Stark. Jetzt dreh den Kopf ein bisschen zur Seite.", "Und jetzt einen kleinen Schritt, ganz langsam."),
        )
    }
}

/** Ordnet Bilder einer Sitzung, das beste zuerst. [match]: wie gut die Pose sitzt (0..1), [sharp]: Schärfe; nur im Vergleich miteinander wichtig. */
fun rank(match: List<Float>, sharp: List<Float>): List<Int> {
    val top = sharp.maxOrNull()?.coerceAtLeast(1e-3f) ?: return emptyList()
    return match.indices.sortedByDescending { match[it] + 0.8f * sqrt((sharp[it] / top).coerceIn(0f, 1f)) }
}

/** Der Filter, der [photo] den Farben und dem Licht von [model] am nächsten bringt, mit Stärke. */
fun lookLike(photo: RgbImage, model: RgbImage): Pair<Look, Float> {
    val small = shrink(photo)
    val want = Tone(shrink(model))
    var best = Look.AUTO to 0.9f
    var least = Float.MAX_VALUE
    for (l in Look.entries) for (amount in floatArrayOf(0.6f, 0.95f)) {
        if (l == Look.ORIGINAL && amount < 0.9f) continue
        val px = small.pixels.copyOf()
        if (l != Look.ORIGINAL) Developer(l, small, small.width, small.height).apply(px, 0, amount)
        val got = Tone(RgbImage(small.width, small.height, px))
        // Schwarz-Weiß nur, wenn auch das Vorbild keine Farbe hat
        val d = want.distance(got) + if (want.gray != got.gray) 1f else 0f
        if (d < least) {
            least = d
            best = l to amount
        }
    }
    return best
}

private fun shrink(img: RgbImage): RgbImage {
    val k = 110f / maxOf(img.width, img.height)
    return img.resample(Frame.FULL, maxOf(1, Math.round(img.width * k)), maxOf(1, Math.round(img.height * k)))
}

/** Farbstimmung in Zahlen: Helligkeitsverteilung, dazu mittlerer Farbstich und Buntheit der dunklen, mittleren und hellen Stellen. */
private class Tone(img: RgbImage) {
    private val light = FloatArray(3)
    private val a = FloatArray(3)
    private val b = FloatArray(3)
    private val chroma = FloatArray(3)

    init {
        val lab = Array(img.pixels.size) { FloatArray(3).also { o -> Ok.fromRgb(img.pixels[it], o) } }
        lab.sortBy { it[0] }
        for (k in 0..2) {
            val part = lab.sliceArray(lab.size * k / 3 until maxOf(lab.size * (k + 1) / 3, lab.size * k / 3 + 1).coerceAtMost(lab.size))
            for (p in part) {
                light[k] += p[0] / part.size
                a[k] += p[1] / part.size
                b[k] += p[2] / part.size
                chroma[k] += hypot(p[1], p[2]) / part.size
            }
        }
    }

    val gray get() = chroma.average() < 0.012

    fun distance(o: Tone): Float {
        var d = 0f
        for (k in 0..2) d += 0.6f * abs(light[k] - o.light[k]) + 2.2f * hypot(a[k] - o.a[k], b[k] - o.b[k]) + 1.6f * abs(chroma[k] - o.chroma[k])
        return d
    }
}
