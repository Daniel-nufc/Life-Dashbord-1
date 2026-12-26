package app.blickwinkel.composer

import kotlin.random.Random

/** Etwas auf einem Foto. [name] wie in words.txt, falls bekannt; [sure]: wie sicher (0..1), [size]: Anteil am Bild. */
class Thing(val name: String?, val motif: Motif, val sure: Float, val size: Float)

/** Was auf einem Foto zu sehen ist, siehe [Composer.sees]. [sky] und [water]: Anteil am Bild, [glow]: farbiger Abendhimmel, [symmetric]: links wie rechts, mit der Mitte genau in der Mitte. */
class Seen(
    val things: List<Thing> = emptyList(), val mood: Mood = Mood.CITY, val sky: Float = 0f, val water: Float = 0f,
    val glow: Boolean = false, val dark: Boolean = false, val symmetric: Boolean = false,
) {
    /** So viele Menschen, die jeder mindestens [size] vom Bild füllen. */
    fun people(size: Float) = things.count { it.motif == Motif.PERSON && it.name == null && it.sure >= 0.5f && it.size >= size }

    val inside get() = mood == Mood.INDOOR

    internal companion object {
        /** So dunkel sind Foto und Himmel, wenn draußen die Laternen an sind. */
        const val DARK = 0.45f
        const val DARK_SKY = 0.36f
        /** So schwarz ist er nur nachts, egal wie hell die Laternen den Platz machen. */
        const val BLACK_SKY = 0.2f
        /** So nah an der Bildmitte steht die Achse, wenn jemand es symmetrisch wollte. */
        const val MIDDLE = 0.04f
    }
}

/** Worum es geht. Die drei Aufträge einer Woche sind möglichst verschieden. */
enum class Theme { ANIMAL, PLANT, TOWN, STREET, LIGHT, HOME, PEOPLE, SHAPE }

/**
 * Ein Foto-Auftrag. Geschafft ist er, wenn eins von [names] oder [motifs] deutlich genug zu sehen ist ([sure], [size]) und [also] stimmt.
 * Ohne beide zählt nur [also].
 * [months]: Monate, in denen es das gibt. [luck]: Dafür muss auch noch das Wetter mitspielen.
 */
class Mission(
    val id: String, val theme: Theme, val title: String, val tip: String, val names: Set<String> = emptySet(), val motifs: Set<Motif> = emptySet(),
    val size: ClosedFloatingPointRange<Float> = SEEN..1f, val sure: Float = SURE, val months: Set<Int> = ALWAYS, val luck: Boolean = false, private val also: (Seen) -> Boolean = { true },
) {
    fun met(s: Seen) = also(s) && (names.isEmpty() && motifs.isEmpty() || s.things.any { (it.name in names || it.motif in motifs) && it.sure >= sure && it.size in size })

    /** Gibt es bald nicht mehr, soll also vorher drankommen. */
    val seasonal get() = months.size < 12 && !luck

    companion object {
        /** So viele gibt es jede Woche. */
        const val WEEKLY = 3
        /** An 200 gewöhnlichen Fotos eingestellt: Darunter hält die Wortsuche auch mal ein Denkmal für einen Brunnen. */
        private const val SURE = 0.3f
        /** Ein Zehntel der Breite und der Höhe. Kleineres hat man meist nicht gemeint, sondern nur mit drauf. */
        private const val SEEN = 0.01f
        private val ALWAYS = (1..12).toSet()
        private val WARM = (4..10).toSet()
        private val AUTUMN = setOf(9, 10, 11)
        private val WINTER = setOf(12, 1, 2)
        private val ADVENT = setOf(12)
        /** Was im Grünen nicht stört. */
        private val ALIVE = setOf(Motif.FLOWER, Motif.TREE, Motif.ANIMAL)
        /** Von innen hält die Wortsuche gern das ganze Zimmer für ein Gebäude. */
        private val outside = { s: Seen -> !s.inside }

        val all = listOf(
            Mission("vogel", Theme.ANIMAL, "Ein Vogel", "Bleib stehen und zoome ran. Wer hinläuft, fotografiert nur noch, wie er wegfliegt.", setOf("Vogel", "Ente", "Schwan", "Reiher", "Möwe", "Eule", "Greifvogel")),
            Mission("wasservogel", Theme.ANIMAL, "Ente, Schwan oder Möwe", "Halt das Handy so tief wie möglich, knapp über das Wasser.", setOf("Ente", "Schwan", "Möwe", "Reiher")),
            Mission("hund", Theme.ANIMAL, "Ein Hund", "Geh in die Hocke, bis du mit ihm auf Augenhöhe bist.", setOf("Hund")),
            Mission("katze", Theme.ANIMAL, "Eine Katze", "Warte, bis sie dich ansieht, und tippe zum Scharfstellen auf ihr Auge.", setOf("Katze")),
            Mission("krabbeln", Theme.ANIMAL, "Etwas mit mehr als vier Beinen", "Morgens ist es kühl, da halten Käfer und Bienen länger still.", setOf("Käfer", "Marienkäfer", "Spinne", "Biene", "Schmetterling", "Libelle"), months = WARM),
            Mission("eichhoernchen", Theme.ANIMAL, "Ein Eichhörnchen", "Setz dich im Park auf eine Bank und warte. Es kommt eher zu dir als du zu ihm.", setOf("Eichhörnchen")),
            Mission("grosstier", Theme.ANIMAL, "Ein Tier, das größer ist als du", "Nimm nur den Kopf ins Bild, von der Seite, mit ruhigem Hintergrund.", setOf("Pferd", "Kuh"), size = 0.03f..1f),

            Mission("bluete", Theme.PLANT, "Eine Blüte, ganz nah", "Geh immer näher ran, bis der Hintergrund verschwimmt.", setOf("Blüte", "Blumen", "Blumenstrauß"), size = 0.12f..1f, months = (3..9).toSet()),
            Mission("laub", Theme.PLANT, "Herbstlaub", "Fotografier gegen die Sonne, dann leuchten die Blätter von innen.", months = setOf(10, 11)) { s -> s.mood == Mood.AUTUMN || s.things.any { it.name == "Herbstlaub" && it.sure >= SURE && it.size >= 0.05f } },
            Mission("pilz", Theme.PLANT, "Ein Pilz", "Leg das Handy fast auf den Boden und schau zu ihm hoch.", setOf("Pilz"), months = AUTUMN),
            Mission("kuerbis", Theme.PLANT, "Ein Kürbis", "Such dir einen vor dunklem Hintergrund, dann knallt das Orange.", setOf("Kürbis"), months = AUTUMN),
            Mission("gruen", Theme.PLANT, "Nichts als Grün", "Füll das ganze Bild mit Blättern oder Wiese. Kein Himmel, kein Weg.", months = WARM) { s -> s.mood == Mood.GREEN && s.sky < 0.02f && s.things.none { it.motif !in ALIVE && it.sure >= SURE && it.size >= 0.02f } },
            Mission("topf", Theme.PLANT, "Eine Zimmerpflanze", "Dreh dich so, dass das Fenster seitlich ist. Dann bekommen die Blätter Schatten.", setOf("Pflanze", "Kaktus"), size = 0.05f..1f),

            Mission("turm", Theme.TOWN, "Ein Turm", "Stell dich dicht davor und schau steil nach oben.", setOf("Turm", "Kirchturm", "Uhrturm", "Leuchtturm", "Funkmast"), size = 0.03f..1f, also = outside),
            Mission("hochhaus", Theme.TOWN, "Etwas sehr Hohes", "Such eine Lücke zwischen den Häusern, durch die man es ganz sieht.", setOf("Hochhaus", "Riesenrad"), size = 0.05f..1f, also = outside),
            Mission("kirche", Theme.TOWN, "Kirche, Dom oder Schloss", "Geh weiter zurück, bis über dem Dach genug Himmel ist.", setOf("Kirche", "Dom", "Schloss", "Kirchturm"), size = 0.05f..1f, sure = 0.25f, also = outside),
            Mission("altbau", Theme.TOWN, "Ein Haus mit Gesicht", "Stell dich genau davor und halt das Handy gerade, dann kippen die Wände nicht.", setOf("Altbau", "Haus", "Hütte"), size = 0.3f..0.97f, sure = 0.4f) { !it.inside && it.sky > 0.02f },
            Mission("bruecke", Theme.TOWN, "Eine Brücke", "Geh runter ans Ufer. Von unten sieht jede Brücke größer aus.", setOf("Brücke", "Steg"), setOf(Motif.BRIDGE), size = 0.05f..1f),
            Mission("statue", Theme.TOWN, "Jemand aus Stein", "Lauf einmal herum und nimm die Seite, auf die Licht fällt.", setOf("Statue", "Skulptur"), size = 0.03f..1f),
            Mission("brunnen", Theme.TOWN, "Ein Brunnen, der läuft", "Drück oft ab. Wasser sieht jedes Mal anders aus.", setOf("Brunnen"), size = 0.03f..1f, sure = 0.4f, months = (5..9).toSet()),
            Mission("treppe", Theme.TOWN, "Eine Treppe", "Fotografier von ganz unten oder ganz oben. Dann ziehen dich die Stufen ins Bild.", setOf("Treppe"), size = 0.05f..1f),

            Mission("graffiti", Theme.STREET, "Graffiti", "Stell dich gerade davor und lass etwas Straße mit drauf, dann sieht man, wie groß es ist.", setOf("Graffiti"), size = 0.05f..1f),
            Mission("fahrrad", Theme.STREET, "Ein Fahrrad", "Such eins, das vor einer ruhigen Wand steht.", setOf("Fahrrad", "Radfahrer"), size = 0.05f..1f),
            Mission("bahn", Theme.STREET, "Eine Bahn", "Such dir auf dem Gehweg eine Stelle an einer Kurve. Da siehst du sie ganz.", setOf("Straßenbahn", "Lok"), size = 0.05f..1f),
            Mission("schlitten", Theme.STREET, "Ein Oldtimer oder ein Motorrad", "Geh tief, bis auf die Höhe der Scheinwerfer.", setOf("Oldtimer", "Motorrad"), size = 0.08f..1f),
            Mission("boot", Theme.STREET, "Ein Boot", "Lass vor dem Boot mehr Wasser als dahinter, dann hat es Platz zum Fahren.", setOf("Boot", "Segelboot"), size = 0.02f..1f),
            Mission("wind", Theme.STREET, "Fahne, Drachen oder Luftballon", "Warte auf die Böe und drück dann mehrmals ab.", setOf("Flagge", "Drachen", "Luftballon")),
            Mission("bank", Theme.STREET, "Eine leere Bank", "Lass viel Platz drumherum. Die Leere macht das Bild.", setOf("Bank"), size = 0.02f..1f, sure = 0.4f) { it.people(0.01f) == 0 },

            Mission("abendhimmel", Theme.LIGHT, "Himmel mit Farbe", "Die besten Farben kommen oft erst, wenn die Sonne schon weg ist. Bleib noch zehn Minuten.") { it.glow },
            Mission("laterne", Theme.LIGHT, "Eine Laterne, wenn es dunkel wird", "Warte auf die halbe Stunde, in der sie schon brennt und der Himmel noch blau ist.", setOf("Laterne")) { it.dark },
            Mission("nacht", Theme.LIGHT, "Draußen bei Nacht", "Leg das Handy auf ein Geländer oder eine Mauer, dann verwackelt nichts.") { s -> s.dark && !s.inside && !s.glow && s.sky > 0.05f },
            Mission("neon", Theme.LIGHT, "Leuchtschrift", "Geh nach dem Regen los. In der Pfütze hast du sie doppelt.", setOf("Neonschild"), size = 0.02f..1f),
            Mission("kerze", Theme.LIGHT, "Kerzenlicht", "Mach alle anderen Lampen aus und geh nah ran.", setOf("Kerze", "Kerzen", "Teelicht", "Adventskranz"), months = setOf(10, 11, 12, 1, 2)),
            Mission("weite", Theme.LIGHT, "Ganz viel Himmel", "Unten nur ein schmaler Streifen Erde, der Rest gehört den Wolken.") { it.sky > 0.6f && !it.dark },
            Mission("wasser", Theme.LIGHT, "Wasser, so weit es geht", "Geh tief ans Ufer. Je flacher du schaust, desto mehr spiegelt es.") { it.water > 0.25f },
            Mission("schnee", Theme.LIGHT, "Frischer Schnee", "Geh früh raus, bevor alle durchgelaufen sind.", months = WINTER, luck = true) { it.mood == Mood.SNOW && it.sky < 0.3f && it.water < 0.2f },
            Mission("schneemann", Theme.PLANT, "Ein Schneemann", "Knie dich hin. Von oben sieht selbst der größte klein aus.", setOf("Schneemann"), months = WINTER, luck = true),

            Mission("baum", Theme.HOME, "Ein Weihnachtsbaum", "Mach das Deckenlicht aus, dann leuchtet nur noch der Baum.", setOf("Weihnachtsbaum"), size = 0.05f..1f, months = ADVENT),
            Mission("advent", Theme.HOME, "Etwas Weihnachtliches", "Such dir ein einziges Teil heraus, nicht den ganzen Tisch.", setOf("Adventskranz", "Kranz", "Weihnachtsdeko", "Weihnachtsstern", "Weihnachtspyramide", "Nussknacker", "Lebkuchenhaus", "Weihnachtsschmuck", "Krippe"), months = ADVENT),
            Mission("essen", Theme.HOME, "Etwas Leckeres", "Entweder genau von oben oder ganz nah. Und räum vorher den Tisch leer.", motifs = setOf(Motif.FOOD), size = 0.06f..1f, sure = 0.5f),
            Mission("kuchen", Theme.HOME, "Kuchen oder Kekse", "Fotografier das angeschnittene Stück. Innen ist es schöner als außen.", setOf("Torte", "Kuchen", "Cupcake", "Kekse", "Gebäck", "Lebkuchenhaus"), size = 0.03f..1f),
            Mission("tasse", Theme.HOME, "Kaffee oder Kakao", "Stell die Tasse vor etwas Dunkles, dann sieht man sie dampfen.", setOf("Kaffee"), size = 0.03f..1f),
            Mission("sneaker", Theme.HOME, "Deine Sneaker", "Zieh sie an, stell dich auf einen schönen Boden und schau senkrecht runter.", setOf("Sneaker"), size = 0.03f..1f),
            Mission("musik", Theme.HOME, "Gitarre oder Klavier", "Nimm nur ein Stück davon, Saiten oder Tasten reichen.", setOf("Gitarre", "Klavier"), size = 0.05f..1f),
            Mission("kindheit", Theme.HOME, "Etwas aus deiner Kindheit", "Setz es ans Fenster und geh auf seine Höhe.", setOf("Teddy", "Spielzeug", "Figur", "Nussknacker"), size = 0.03f..1f),

            Mission("portraet", Theme.PEOPLE, "Ein Mensch, der das Bild füllt", "Such euch Schatten oder ein Fenster. Pralle Sonne macht harte Gesichter.", also = { it.people(0.3f) in 1..2 }),
            Mission("zwei", Theme.PEOPLE, "Zwei auf einem Bild", "Lass sie miteinander reden und drück ab, wenn sie lachen.", also = { it.people(0.04f) == 2 }),
            Mission("winzig", Theme.PEOPLE, "Ein Mensch, winzig in der Weite", "Schick jemanden weit weg und zoome nicht hinterher.", also = { s -> s.sky > 0.3f && s.people(0.001f) in 1..2 && s.people(0.02f) == 0 && s.things.none { it.motif == Motif.VEHICLE && it.sure >= 0.5f } }),
            Mission("sport", Theme.PEOPLE, "Etwas Sportliches", "Leg den Ball auf den Boden und das Handy gleich daneben.", setOf("Ball", "Schläger", "Pokal", "Surfer", "Radfahrer")),

            Mission("symmetrie", Theme.SHAPE, "Etwas ganz Symmetrisches", "Türen, Brücken, Bahnsteige: Stell dich ganz genau in die Mitte.") { it.symmetric },
            Mission("gross", Theme.SHAPE, "Etwas Kleines ganz groß", "Geh so nah ran, wie die Kamera noch scharf stellt, und dann einen Hauch zurück.", setOf(
                "Blüte", "Pilz", "Käfer", "Marienkäfer", "Biene", "Schmetterling", "Libelle", "Spinne", "Schnecke", "Kerze", "Teelicht", "Figur", "Weihnachtsschmuck", "Kekse", "Cupcake", "Spielzeug", "Obst", "Ball",
            ), size = 0.2f..1f),
            Mission("uhr", Theme.SHAPE, "Eine Uhr", "Warte auf eine Uhrzeit, die dir gefällt.", setOf("Uhr", "Standuhr", "Uhrturm"), size = 0.02f..1f),
            Mission("rund", Theme.SHAPE, "Etwas Rundes", "Setz es genau in die Mitte und lass rundherum gleich viel Platz.", setOf("Ball", "Uhr", "Globus", "Kranz", "Adventskranz", "Riesenrad", "Luftballon", "Pizza", "Heißluftballon"), size = 0.04f..1f),
        )

        private val ids = all.associateBy { it.id }

        fun byId(id: String): Mission? = ids[id]
    }
}

/**
 * Die drei Aufträge einer Woche; dieselben Angaben ergeben immer dieselben. [done]: was schon dran war, in dieser Reihenfolge, das Älteste
 * zuerst. Erst wenn sonst nichts mehr passt, was sich von den anderen unterscheidet, kommt etwas davon wieder. Wer die Auswahl behalten
 * will, muss sie sich merken: Mit einem längeren [done] fällt sie anders aus.
 */
fun missions(week: Long, month: Int, done: Set<String>): List<Mission> {
    val fits = Mission.all.filter { month in it.months }.shuffled(Random(week))
    val (old, fresh) = fits.partition { it.id in done }
    val out = mutableListOf<Mission>()
    // Ohne Schnee sollen nicht gleich zwei von dreien unmöglich sein
    fun other(all: List<Mission>) = all.filter { m -> m !in out && out.none { it.theme == m.theme || it.luck && m.luck } }
    // Was es nur jetzt gibt, hat Vorrang, aber nur einmal: Drei Weihnachtsaufträge in einer Woche wären öde
    fresh.filter { it.seasonal }.minByOrNull { it.months.size }?.let { out += it }
    while (out.size < Mission.WEEKLY) {
        // Von der Art, von der noch am meisten übrig ist: Sonst blieben am Ende nur Türme und Treppen
        val next = other(fresh).maxByOrNull { m -> fresh.count { it.theme == m.theme } }
            // Lieber etwas Altes von anderer Art als Laub, Pilz und Kürbis in einer Woche
            ?: done.firstNotNullOfOrNull { id -> other(old).find { it.id == id } } ?: fresh.firstOrNull { it !in out } ?: old.firstOrNull { it !in out } ?: break
        out += next
    }
    return out
}
