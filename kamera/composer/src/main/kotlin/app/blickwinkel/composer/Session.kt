package app.blickwinkel.composer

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

/** Führt durch eine Sitzung ohne Helfer. */
interface Director {
    /** Runde, 0 bis [rounds] - 1. */
    val round: Int
    val rounds: Int
    /** So viele Bilder macht eine Runde. */
    val burst: Int

    fun begin(now: Long): Act

    /** Mehrmals pro Sekunde aufrufen. [coach]: Vergleich mit dem Vorbild, [seen]: Ist jemand zu sehen? [speaking]: Die letzte Ansage läuft noch. */
    fun update(now: Long, coach: Coach?, speaking: Boolean, seen: Boolean = coach != null): Act?

    /** Die Bilder dieser Runde sind gemacht. */
    fun shot(now: Long): Act
}

/**
 * Regie, wenn das Handy irgendwo steht und niemand abdrückt: wartet auf die Person, sagt ihr laut, was sie ändern soll,
 * zählt herunter und macht mehrere Runden mit kleinen Abwandlungen. Gestartet wird immer von Hand. [near]: Porträt, eine Armlänge weg.
 */
class Session(private val tip: String, private val away: Boolean, private val near: Boolean = false, override val rounds: Int = ROUNDS) : Director {
    enum class Phase { ENTER, POSE, COUNT, SHOOT, DONE }

    var phase = Phase.ENTER
        private set
    override var round = 0
        private set
    override val burst = 3
    private var start = 0L
    private var since = 0L
    private var goodSince = 0L
    private var seenSince = 0L
    private var saidAt = 0L
    private var said: String? = null
    private var left = 0
    private var seenAt = 0L

    override fun begin(now: Long): Act {
        start = now
        since = now
        saidAt = now
        seenAt = now
        return Act.Say(if (near) "Lehn das Handy an und schau rein." else "Stell das Handy fest hin und geh ins Bild.")
    }

    override fun update(now: Long, coach: Coach?, speaking: Boolean, seen: Boolean): Act? {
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

    override fun shot(now: Long): Act {
        round++
        if (round >= rounds) {
            phase = Phase.DONE
            return Act.Done
        }
        enter(Phase.POSE, now)
        return say(VARY[if (near) 2 else if (away) 1 else 0][(round - 1) % VARY[0].size], now)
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
            listOf("Stark. Jetzt schau knapp am Handy vorbei.", "Kinn ein kleines Stück runter, Blick in die Kamera."),
        )
    }
}

/**
 * In Bewegung statt in Pose: Die App sagt an, was man tun soll, und fotografiert dabei viele Bilder. Bewegung sieht fast immer
 * echter aus als Stillhalten, und wer etwas zu tun hat, denkt nicht über seine Hände nach.
 */
class Motion(private val moves: List<String> = MOVES) : Director {
    override var round = 0
        private set
    override val rounds = moves.size
    override val burst = 5
    private var entered = false
    private var moving = false
    private var done = false
    private var since = 0L
    private var saidAt = 0L
    private var seenSince = 0L
    private var seenAt = 0L
    private var quietSince = 0L

    override fun begin(now: Long): Act {
        since = now
        saidAt = now
        seenAt = now
        return Act.Say("Stell das Handy fest hin. Geh ein paar Schritte weg, bis du ganz drauf bist.")
    }

    override fun update(now: Long, coach: Coach?, speaking: Boolean, seen: Boolean): Act? {
        if (seen) {
            seenAt = now
            if (seenSince == 0L) seenSince = now
        } else if (now - seenAt > 800) seenSince = 0
        if (speaking) quietSince = 0 else if (quietSince == 0L) quietSince = now
        if (done || moving) return null
        if (now - seenAt > Session.PATIENCE) return Act.GiveUp.also { done = true }
        if (speaking || now - saidAt < 900) return null
        if (!entered) {
            if (seenSince == 0L || now - seenSince < 700) return null
            entered = true
            return say(moves[0], now)
        }
        // Kein Foto ohne jemanden darauf. Wer durchs Bild läuft, darf aber kurz draußen sein
        if (now - seenAt > AWAY) return if (now - saidAt < Session.REPEAT) null else say("Ich sehe dich nicht. " + moves[round], now)
        // Einen Moment zum Loslaufen, dann knipsen
        if (now - quietSince < LEAD || !seen) return null
        moving = true
        return Act.Shoot
    }

    override fun shot(now: Long): Act {
        moving = false
        round++
        if (round >= rounds) {
            done = true
            round = rounds - 1
            return Act.Done
        }
        return say(moves[round], now)
    }

    private fun say(text: String, now: Long): Act {
        saidAt = now
        quietSince = 0
        return Act.Say(text)
    }

    companion object {
        const val LEAD = 1100L
        const val AWAY = 3500L
        /** Ansagen, wie Fotografen sie geben: etwas zu tun statt etwas darzustellen. */
        val MOVES = listOf(
            "Geh langsam auf die Kamera zu und schau an ihr vorbei.",
            "Lauf jetzt einmal quer durchs Bild, ganz locker, Blick nach vorn.",
            "Geh weg von der Kamera und schau dabei über die Schulter zurück.",
            "Bleib stehen und zieh deine Jacke oder deinen Ärmel zurecht. Schau nach unten.",
            "Und jetzt lach, als hätte jemand etwas richtig Dummes gesagt.",
        )
    }
}

/** Aus vielen Bildern verschiedene: erst das beste jeder Runde, dann der Rest. [order]: beste zuerst, [rounds]: Runde je Bild. */
fun varied(order: List<Int>, rounds: List<Int>): List<Int> {
    val first = order.distinctBy { rounds[it] }
    return first + (order - first.toSet())
}

/** Ordnet Bilder einer Sitzung, das beste zuerst. [match]: wie gut die Pose sitzt (0..1), [sharp]: Schärfe; nur im Vergleich miteinander wichtig. */
fun rank(match: List<Float>, sharp: List<Float>, closed: List<Float> = match.map { 0f }): List<Int> {
    val top = sharp.maxOrNull()?.coerceAtLeast(1e-3f) ?: return emptyList()
    return match.indices.sortedByDescending { match[it] + 0.8f * sqrt((sharp[it] / top).coerceIn(0f, 1f)) - 0.8f * closed[it] }
}
