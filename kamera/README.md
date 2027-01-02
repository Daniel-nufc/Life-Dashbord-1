# Blickwinkel – Kamera, die den besten Ausschnitt findet

Eigenständige Android-App für Daniel (Galaxy S25). Ablauf wie bei den iPhone-Apps aus seinen Beispielvideos, aber komplett eigener Code:
weit anpeilen → „Ich suche deinen Ausschnitt …“ → gelber Rahmen gleitet ein, Punkte führen von der Bildmitte zum Ring →
„Handy nach links“ → automatische Zoomfahrt → grün „Perfekt. Abdrücken!“ → Filter, Rahmen, Story-Format, teilen.
Ziel (Daniels Worte): aus einem ganz normalen Alltagsblick, den nie jemand fotografiert hätte, ein Foto machen, das man posten kann.
Rahmen lässt sich auch selbst ziehen. **Alles läuft auf dem Handy, die App hat keine Internet-Berechtigung.**

## Aufbau
| Was | Wo |
|---|---|
| Ausschnitt-Suche (Regeln + KI-Note) | `composer/…/Composer.kt` |
| KI-Modelle ansprechen (ONNX Runtime) | `composer/…/Models.kt` |
| Führung: Rahmen klebt per Bewegungssensor in der Welt, Zoomfahrt, Hinweise | `composer/…/Guide.kt` |
| Filter: `Grade` (Rezept), `Look` (Auswahl und Auto), `Developer` (Berechnung) | `composer/…/Look.kt` |
| Linien im Bild finden (Horizont, Wege, Hänge) und Hilfslinien im Sucher | `composer/…/Lines.kt`, `Grid.kt` |
| Schutz vor Überbelichtung | `composer/…/LightGuard.kt` |
| Geradestellen aus der Handylage, bei Galeriefotos aus dem Bild | `composer/…/Level.kt`, `Upright.kt` |
| CameraX, Sensor, Belichtung, Auslösen | `app/…/CameraEngine.kt`, `PoseTracker.kt` |
| Eigene Regler, Farbmischer, Kurve, Effekte | `composer/…/Retouch.kt` (`Tune`, `Retoucher`), gemeinsame Bausteine in `Pixels.kt` |
| Nah und fern, Unschärfe wie von einer großen Linse | `composer/…/Depth.kt` (`Layers`, `LensBlur`), bei Menschen `Portraiture.kt`, `app/…/DepthStore.kt` |
| Aussehen: Farben, Schrift, Stiftstrich, Menü, Knöpfe | `app/…/Design.kt` |
| Einstellungen, Erklärung, Lizenzen | `app/…/Setup.kt` |
| Tagebuch auf dem Handy (Suchdauer, Fehler), zum Teilen von Hand | `app/…/Journal.kt` |
| Oberfläche Kamera, Vorbild darüber, „Allein“, Profi-Regler | `app/…/CameraScreen.kt` |
| Posen: Auswahlseite, Bilder nach „Allein“ aussuchen | `app/…/PosesScreen.kt` |
| Vorbilder laden, eigene freistellen und speichern | `app/…/Template.kt`, Bilder und Texte in `assets/vorbilder/` |
| Haltung erkennen und vergleichen, Ansagen, Zuschnitt nach Vorbild | `composer/…/Body.kt` |
| Ablauf „Allein“, Filter nach Vorbild | `composer/…/Session.kt`, Stimme in `app/…/Voice.kt` |
| Editor, Einstellungen eines Fotos, Berechnung mit Zwischenständen | `app/…/ResultScreen.kt`, `Edit.kt`, `Darkroom.kt` |
| Schätze: alte Fotos durchsuchen, Ergebnis merken | `app/…/Treasures.kt`, `TreasuresRoute.kt`, `TreasuresScreen.kt` |
| Schätze: fertige Reihen, Farben, Durchsehen, kleine Bilder | `app/…/Shelves.kt`, `ShelfScreen.kt`, `Previews.kt`, `composer/…/Hue.kt` |
| Bibliothek (Kontaktbogen, Import, Bearbeitungen merken) | `app/…/Library.kt`, `LibraryScreen.kt` |
| Doppelbelichtung | `composer/…/DoubleExposure.kt`, `app/…/DoubleScreen.kt` |
| Goldenes Licht: Sonnenstand und Seite dazu | `composer/…/Sun.kt`, `app/…/LightScreen.kt` |
| Langzeit aus einem Video | `composer/…/LongShot.kt`, Feuerwerk: `Fireworks.kt`; `app/…/Clip.kt`, `LongScreen.kt` |
| Speichern und Teilen, das zu Ende läuft und nichts doppelt ablegt | `app/…/Errands.kt` (`Errands`, `Delivery`), `Library.isSaved` |
| Beste Momente: Einzelbilder aus einem Video | `composer/…/Moments.kt`, `app/…/Moments.kt`, `Clip.kt` (`VideoScan`) |
| Ausflüge: Tage mit vielen Fotos, daraus die besten verschiedenen | `composer/…/Outing.kt`, `app/…/Outings.kt`, `OutingsScreen.kt` |
| Kurzfilm aus mehreren Videos: Stellen suchen, glätten, Ausschnitt führen, vorführen | `composer/…/Cutter.kt`, `Steady.kt`, `Projector.kt`, `Tape.kt`, `app/…/ShortScreen.kt`, `ShortFilm.kt`, `VideoTape.kt` |
| Spiegelachse finden, Symmetrisches genau in die Mitte | `composer/…/Symmetry.kt` |
| Aufträge: jede Woche drei Foto-Ideen, die App hakt sie selbst ab | `composer/…/Mission.kt` (Katalog, `Seen`), `app/…/Missions.kt`, `MissionsScreen.kt` |
| Mehrere Fotos zusammen: Karussell, Video, Feed | `app/…/Series.kt`, `PostScreen.kt`, `ReelRoute.kt`, `FeedScreen.kt`, `composer/…/Show.kt` |
| Eigene Regler für Motiv, Hintergrund, Himmel | `composer/…/Zones.kt` |
| Laden, Zuschneiden, Rahmen, Datumsstempel, Export | `app/…/PhotoStore.kt` |

`composer` ist reines Kotlin und wird auf echten Fotos geprüft:
`./gradlew :composer:test --tests '*PhotoLab*' -Pphotos.dir=/fotos -Pphotos.out=/ergebnis` (Filter-Übersicht: `-Plooks.dir=/fotos`).
Zum Prüfen **keine schon guten Fotos** nehmen, sondern zufällige Blicke, z. B. aus freien 360°-Bildern (Poly Haven, CC0) gerendert.
Testfotos nicht einchecken (Straßennamen, Kennzeichen).

## Daniels Wunsch: bei jedem Update die Bilderkennung verbessern
Bei **jeder** neuen Version auch die Erkennung ein Stück weiterbringen und nachmessen, nicht nur Neues dazubauen.
- Auslöser war eine Küche mit Adventskranz: Die App zeigte auf den Tisch, weil die festen Klassenlisten keinen Kranz kennen. Seit 0.5 sucht `Models.spot` nach frei beschriebenen Dingen.
- `words.txt`: eine Zeile je Ding, `englische Beschreibung|deutscher Name|Motivart|Wert`. Wert 0 = Alltagskram (Tisch, Spüle), Name `!` = Bildschirm. Zeile n gehört zu Vektor n in `words.bin` (512 Zahlen, float32). Nach jeder Änderung an den Beschreibungen `words.bin` mit dem Textteil von OWL-ViT neu berechnen: Mittel aus „a photo of a …“, „…“ und „a close-up photo of a …“, jeweils auf Länge 1 gebracht. Nur Wert oder Name ändern geht ohne Neuberechnung.
- Messen: `gradle :composer:test --tests '*PhotoLab.find' -Pfind.dir=/fotos -Pphotos.out=/ergebnis.tsv` schreibt alle Vorschläge als Tabelle. Verglichen wurde mit Wohnungsfotos aus LVIS (von Hand markierte Kränze, Kerzen, Blumen, Torten). Erster Vorschlag trifft ein markiertes Ding: 0.4 in 24 von 79 Fotos, 0.5 in 33 von 79; unter den drei Vorschlägen 53 bzw. 59. 100 % sind nicht das Ziel, oft ist ein Mensch oder Kamin ebenso richtig.

## Messwerte der Suche
Dauerauftrag: bei jeder Aufgabe eine Runde an der Suche, hier eintragen, nur Besseres behalten. Drei Prüfungen: **winzig** (Open Images, Motiv unter 2 % der Fläche), **fast gut** (GAIC, benoteter Zuschnitt mit etwas mehr Rand), **Dinge** (LVIS, Deko in Wohnungen). Gezählt wird, wie oft der erste Vorschlag trifft. Die Fotos liegen nicht im Repo.

| Fotos | Stand | winzig | fast gut | Dinge |
|---|---|---|---|---|
| a (zum Entwickeln) | 1.7 | 40/56 | 35/54 | 25/40 |
| a | 1.8 | 42/56 | 35/54 | 25/40 |
| a | **1.9** | **44/56** | **36/54** | 25/40 |
| e (Kontrolle) | 1.8 → **1.9** | 42 → **43/50** | – | – |
| d (nur einmal, ganz am Schluss benutzt) | 1.8 → **1.9** | 44 → **45/50** | – | – |
| b (Kontrolle) | 1.7 und 1.8 | 44/56 | 15/18 | 23/39 |
| b | **1.9** | 44/56 | 14/18 | 23/39 |
| a, b, d, e | **2.0** | wie 1.9 | wie 1.9 | wie 1.9 |
| – | **2.1** | Suche unverändert, dafür Geraderücken aus dem Bild (unten) | | |
| a, e, d | **2.2** | wie 2.1 (44/56, 43/50, 45/50) | wie 2.1 | wie 2.1 |
| b | **2.2** | 44 → **45/56** | wie 1.9 (14/18) | wie 1.9 (23/39) |
| – | **2.3** | Suche unverändert, vier Versuche verworfen (unten) | | |
| a | **2.4** | 44/56 | 36 → **38/54** | 25 → **28/40** |
| b | **2.4** | 45 → 44/56 | 14/18 | 23 → **28/39** |
| d, e | **2.4** | 45/50, 43/50 | – | – |
| c | **2.4** | – | 25 → 26/55 | – |
| c (frische Kontrolle) | 1.7 und 1.8 | 19/42 | 25/55 | 54/72 |

- **6.2, verworfen – ein zehnmal so großes Auge:** CLIP ViT-B/32 mit 256 Punkten (datacomp, Apache 2.0), weiter geübt an 17.000 neuen Fotos (PD12M: ganzes Bild gegen Stück, Motiv ganz gegen angeschnitten) und allen Noten. An 422 Szenen, die es nie gesehen hatte, half es zusammen mit dem jetzigen Auge etwas (je nach Art +0,02 bis +0,03 Noten). In der ganzen Suche an 180 neuen gewöhnlichen Szenen, zwei blinde Bewerter (einig 0,79), blieb davon nichts: erster Vorschlag 20 besser, 22 schlechter, 138 gleich. Dafür wäre die App 95 MB größer. Auch einzeln geprüft: DINOv2-S, CLIP B/16.
- **6.2 – das Auge sieht die letzten zwölf auch gespiegelt, etwas weiter und etwas enger:** an 524 Szenen in der echten Endwertung, Kreuzprobe, 64-mal besser und 45-mal schlechter, +0,025 ± 0,012 Noten. Die Blindprobe an 180 neuen Szenen kann so kleine Unterschiede nicht zeigen: 12 besser, 11 schlechter, 157 gleich.
- **6.2 – Abzug für halb abgeschnittene Leute im Feinschliff:** zwei blinde Bewerter (einig 0,9). An 91 bekannten Szenen mit Leuten 8 besser, 4 schlechter, 79 gleich; zur Bestätigung an 135 neuen Fotos mit Leuten (PD12M) 22 besser, 11 schlechter, 102 gleich, im Schnitt der geänderten +0,26 ± 0,16 Noten.
- **6.2, winzige Motive im weiten Bild** (Open Images, 142 Fotos): erster Vorschlag trifft 97-mal statt 94-mal, kein Treffer ging verloren.
- **6.2, Gegenprobe alt gegen neu an weiteren 120 neuen Szenen** (ohne den Abzug für halbe Leute): erster Vorschlag 6 besser, 8 schlechter, 106 gleich; Fernblick 4 besser, 3 schlechter.
- **6.2, verworfen – Abzug für Langweiliges:** Bei 80 Begriffen nachgesehen, ob das Auge sie zu gut bewertet (Autorad, Wand, Asphalt, Decke, Schild …). Die Abweichungen liegen fast alle unter 0,2 Noten. Autoräder bekommen von den Bewertern sogar gute Noten.
- **Stand der Dinge:** Im Schnitt hat der erste Vorschlag 3,6 bis 3,7 von 5, das Beste im Vorrat knapp 4. Mehr Noten (4.9), ein größeres Netz und andere Gewichte bewegen das nicht mehr sichtbar.
- **Womit messen (Daniels Hinweis, 1.9):** Fotos von Fotografen zeigen das Motiv schon schön, da prüft man nur „Zoom in ein fertiges Foto“. Maßgeblich sind **gewöhnliche Szenen**: zufällige Blicke aus Rundum-Aufnahmen (Poly Haven, CC0, 30 Orte × 3 Richtungen, neigen und kippen wie mit dem Handy) und Daniels eigene Fotos. Dazu gibt es keine richtige Lösung, also alle geänderten Ausschnitte ansehen und Paare blind bewerten lassen.
- **1.9 auf gewöhnlichen Szenen:** 16 von 90 ersten Vorschlägen sind anders als in 1.8. Eine Vorstufe (18 geänderte) wurde blind verglichen: 11-mal neu besser, 7-mal alt. Das ist ein Hinweis, kein Beweis.
- **1.9, behalten – feste Plätze (`SEATS`):** Ohne klares Motiv kamen fast nur 4- bis 5-fache Zooms in die Endrunde, die weiten Bilder sah die Gestaltungs-KI nie. Jetzt gehen je ein Viertel der freien Plätze an weite und mittlere Ausschnitte.
- **1.9 behalten, 2.4 entfernt – `stayWide`:** Überzeugt nichts und ist ein weiter Ausschnitt messbar schöner, gewinnt er. Seit der Geschmack mitredet, schadet die Regel: Von 16 Eingriffen auf 585 benoteten Szenen war einer besser, sieben schlechter.
- **1.9, behalten – `preferLife`:** Bei fast gleicher Note gewinnen Mensch und Tier. Sind sie im weiten Bild schon gut zu sehen (Paar im Nebel, Leuchtturm auf der Insel), bleibt es weit. Ohne diese Bremse waren es mehr Treffer bei Winzigem (92 statt 87 von 106), aber zu starke Zooms in Stimmungsbilder. Geparkte Autos zählen nicht.
- **1.9, behoben:** Gewann das weite Bild, fiel das Tier darin auch aus den weiteren Vorschlägen (`same`).
- **1.9, verworfen – größeres Erkennungsnetz (D-FINE-S statt YOLOX-nano):** erkennt für sich allein mehr (60 statt 51 von 77 Dingen), die Suche wurde damit aber nicht besser (80 statt 84 von 106), weil Wortsuche und Blickfang das meiste schon abdecken. Es sucht jetzt nur Leute im Hintergrund.
- **2.0, behalten – keine Lückenfüller (`FILLER`):** Vorschlag 2 und 3 ohne klares Motiv müssen der Gestaltungs-KI gefallen, sonst gibt es eben nur einen oder zwei. Weg sind Putzwand, kahle Äste, Betonklotz, grauer Acker. Betrifft 25 von 135 gewöhnlichen Szenen, von rund 28 gestrichenen Ausschnitten waren höchstens 2 brauchbar. Gegenprobe auf 45 nie benutzten Szenen: 10 gestrichen, davon 1 brauchbar; der erste Vorschlag bleibt überall gleich.
- **2.0, verworfen – Abzug für blassen Himmel:** sah auf den bekannten 90 Szenen gut aus (3 klar besser, keine schlechter), auf 45 frischen aber nicht (1 klar schlechter, 1 einen Hauch besser). Typisches Zurechtschneiden auf bekannte Bilder, darum immer frische Szenen gegenprüfen.
- **2.0, verworfen, weil sie fast nichts ändern:** Abzug für senkrechte Linien am Rand (1 von 90), „Motiv nur, wenn es fast so schön ist wie das weite Bild“ (1 von 135), `DULL` höher (2 bis 3 von 135).
- **2.2, behalten – zweiter Blick bei Tieren und Essen (`Models.believe`):** Auf gewöhnlichen Szenen hielt das Erkennungsnetz Büsche und Felsen für Tiere und bemooste Steine für Essen, und der beste Vorschlag zeigte dann Gestrüpp. Kennt die Wortsuche dort kein Tier, schaut sie noch einmal aus zwei Abständen aus der Nähe hin; ab 0,10 zählt es, sonst fällt es weg. Von 10 Fehlalarmen auf 270 Szenen sind 9 weg (einer bleibt: ein Baumstamm). Die 45 ganz frischen Szenen (e7) blieben gleich, dort gab es keinen solchen Fehlalarm, den die Regel erkennt.
- **Noch offen (2.2 gesehen):** Vor einer leeren Wand schlägt die Suche trotzdem irgendeine Stelle der Wand vor (Note 0,22, wird in der App als schwach behandelt). Übrige Fehlalarme kommen von der Wortsuche selbst (blaues Tuch auf einem Stein als Tier).
- **2.3, verworfen – Laterne am Tag zählt nicht, tiefer Zoom muss klar schöner sein:** ändert 15 von 315 gewöhnlichen Szenen. Nebelacker und Straße wurden etwas besser, dafür verlor die Suche die Parkbank, das verfallene Haus und den Baum am Abend. Kein Gewinn.
- **2.3, verworfen – Gestaltungs-KI mehrfach fragen (gespiegelt, etwas enger):** an 125 Fotos mit Noten von Menschen kein Unterschied (gespiegelt 20-mal besser, 20-mal schlechter). Einzelnote und Spiegelnote weichen fast so stark ab (0,025) wie die Ausschnitte eines Fotos untereinander (0,03): Kleine Abstände dieser Note sagen also wenig.
- **2.3, verworfen – Ausschnitt-Netz auch zwischen den weiten Vorschlägen entscheiden lassen:** „fast gut“ a fällt je nach Stärke von 36 auf 31 bis 34 von 54.
- **2.3, verworfen – Feinschliff mehrmals (`polish` bis zu viermal):** überall erlaubt 19-mal besser, 14-mal schlechter, aber kleine Motive rutschen heraus (winzig b 45 auf 42). Nur bei weiten Bildern erlaubt 8 zu 4 bei den Ausschnitten, 1 zu 2 bei den Motiven: zu wenig als Beweis. Die 182 übrigen GAIC-Testfotos sind alle quer und taugen für diese Prüfung nicht.
- **2.1, behalten – Geraderücken aus dem Bild (`Upright.kt`):** Fotos aus der Galerie haben keine gespeicherte Handylage und blieben bis 2.0 immer schief. Jetzt sucht `Upright` senkrechte Kanten und die Lage, zu deren Fluchtpunkt die meisten passen. Gemessen an Blicken mit bekannter Schieflage (bis 3°). Beim Bauen benutzt (180 Szenen): 56 gerichtet, Fehler im Median von 1,5° auf 0,2°, 2 schlechter. Frisch (45 Szenen): 10 gerichtet, 1,8° auf 0,1°, 1 schlechter (0,3° auf 1,2°). Bei Wiesen, Wald und Fels schweigt es, auch bei allen 9 Fotos von Daniel.
- **2.1, verworfen – waagerechte Kanten allein:** Mauer vor dem Meer, Feldrand und Flugzeugflügel sehen aus wie ein Horizont. Auf 90 fremden Szenen wurden damit 5 schlechter. Sie zählen nur noch zusammen mit mindestens drei Senkrechten (`VOICES`).
- **2.1, Schätze (`Composer.treasure`), Schwellen in 2.4 neu geeicht:** Note ab 0,70, Punkte ab 7,5 und nicht schwächer als das ganze Foto; leere Weiten müssen klar schöner sein. Trifft 23 von 180 gewöhnlichen Szenen und 4 von 9 Fotos von Daniel.
- **Offen:** Pfosten am Rand. Die Linien allein reichen nicht, vermutlich braucht es die Tiefenkarte (nah, schmal, am Rand).
- **1.8, behalten:** Flugzeuge und Drachen werden erkannt. Nur 7 von 432 Fotos ändern sich, zwei Treffer mehr, keiner weniger.
- **1.8, verworfen:** stärkere Gewichte (`NEAR` 13, `MISSED` 8, `WIDEST` 0,85, `star` auch für Menschen und Tiere). Auf a sah das stark aus (winzig 47/56), auf c nicht: winzig 18, fast gut 26, Dinge 49. Überanpassung nach gut 15 Versuchen auf denselben Fotos.
- **1.8, verworfen:** eigene Rahmen „nur ein Hauch näher“ in der Endrunde. Schadeten auf a bei fast guten Bildern (34 statt 37) und Dingen; der Feinschliff kann das schon.
- **Merken:** Gewichte sind ausgereizt, mehr bringt nur besseres Erkennen. Satz c enthält viele Passanten, die nicht das Motiv sind; für die nächste Runde einen von Hand geprüften Satz d anlegen. b und c sind für Entscheidungen verbraucht.

### 2.4: eigener Geschmack
Bis 2.3 entschied ein Netz, das an Fotografen-Fotos gelernt hat. Auf gewöhnlichen Szenen sagt es wenig (Zusammenhang mit den Noten 0,24). Darum gibt es jetzt ein zweites Urteil, das an **gewöhnlichen Szenen** gelernt ist.
- **Gelernt:** 315 zufällige Blicke aus Rundum-Aufnahmen (Poly Haven, CC0), je sechs Ausschnitte, ohne zu wissen, welcher von der App stammt, mit 0 bis 4 benotet. `taste.onnx` macht aus einem Ausschnitt 512 Zahlen, darauf ein einfacher linearer Kopf (`taste.bin`). Die Note zählt mit `TASTE_WEIGHT` = 4 neben Gestaltungs-KI und Regeln. Die Noten kommen von **einem** Bewerter, sind also Geschmack, keine Wahrheit.
- **Geprüft an Szenen, die beim Lernen nicht dabei waren** (Durchschnittsnote des ersten Vorschlags, blind):

| Szenen | ohne Geschmack | mit Geschmack | besser / schlechter |
|---|---|---|---|
| 180 frische Blicke draußen und drinnen | 3,15 | **3,34** | 45 / 15 |
| 90 Schnappschüsse mit Leuten, Tieren, Essen | 3,37 | **3,48** | 11 / 2 |
| 45 Zimmer und Straßen | 2,84 | **2,98** | 9 / 3 |

- **Ganze App 2.3 gegen 2.4, blind, 90 nie gesehene Szenen:** 46 erste Vorschläge sind anders. Davon neu besser 22, alt besser 6, gleich gut 18. An Daniels neun eigenen Fotos sind vier anders und etwa gleich gut.
- **Schneller:** Der Geschmack ist billig und wählt schon die Endrunde aus (`HEAT`, `FINALISTS`), darum muss die langsame Gestaltungs-KI weniger ansehen. Verkleinern der Bilder (`resample`) ist achtmal schneller und auf den Bildpunkt gleich. Eine Suche dauert auf dem Messrechner 3,2 statt 3,8 Sekunden; auf dem S25 nicht gemessen.
- **Weitere Vorschläge zeigen nie zweimal dasselbe (`Impression`, `TWIN`):** Die 512 Zahlen sagen auch, wie ähnlich zwei Ausschnitte aussehen. Über 0,93 ist es dasselbe Feld ein Stück weiter links und fällt weg. Lieber zwei Vorschläge als drei gleiche.
- **Niemand wird mehr geköpft (`beheads`):** Bei 81 nie gesehenen Szenen war einer Giraffe der Kopf abgeschnitten, obwohl sie ganz erkannt war; der Geschmack hatte die Regel überstimmt. Jetzt drei Punkte Abzug schon in der Vorauswahl, Nahaufnahmen bleiben erlaubt. Ändert 8 von 351 Szenen: 4 besser, 0 schlechter, 4 gleich. Schutzbilder gleich (fast gut a 40/54, winzig b 43/56).
- **Schlussprüfung 2.3 gegen 2.4 an 81 nie gesehenen Schnappschüssen** (noch ohne `beheads`): 63 praktisch gleich, von den 18 anderen 8 besser, 4 schlechter, 6 gleich.
- **„Im Foto suchen“ neu geeicht (`FIND_SCORE` 5 → 4):** Mit dem Geschmack war die alte Grenze strenger als gedacht. Jetzt rund 20 % mehr Funde; von benoteten Ausschnitten über der Grenze sind 80 % brauchbar (2.3: 71 %).
- **„Auto“ weiß jetzt, was auf dem Foto ist (`Edit.mood`):** Bisher riet der Auto-Filter die Stimmung nur aus den Farben. Bei 55 von 162 Ausschnitten (jedes dritte Foto) lag er anders als die Bilderkennung: dunkles Zimmer = Nacht, blasser Sonnenuntergang = grauer Tag (daher der Grünstich). Blindvergleich dieser 55: neu besser 24, alt besser 3, gleich 28. Schon bearbeitete Fotos behalten die alte Stimmung.
- **„Auto“ bei Abendlicht neu abgestimmt:** gelbes Licht wird golden statt grünlich, Wiesen bleiben grün statt braun. In allen acht Abendszenen schöner als vorher (nicht blind verglichen) und klar anders als „Abendrot“. Darum steht Auto dort jetzt vorn.
- **Sucht auch bei wenig Licht (`RgbImage.lit`):** Die Netze kennen fast nur helle Bilder. Ist der Sucher dunkel (mittlere Helligkeit unter 0,25), bekommt die Suche eine aufgehellte Kopie; das Foto und die Belichtung bleiben, wie sie sind. Leuchtendes begrenzt das Aufhellen. Gemessen an 76 künstlich abgedunkelten, verrauschten Szenen, gezählt wird „dasselbe Motiv wie bei Tag“: dunkel 46 → **59**, sehr dunkel 32 → **50**. Bei Tag ändert sich kein einziger Vorschlag. Die Gestaltungsnote der Ausschnitte bleibt fast gleich (+0,02 und +0,04), der Gewinn liegt im Erkennen. Echte Nachtaufnahmen vom S25 fehlen noch.
- **Schätze neu geeicht:** Der Geschmack zählt auch dort mit, darum gilt jetzt `TREASURE` = 0,78 statt 0,70. An 315 benoteten Szenen: etwa gleich viele Funde wie in 2.3 (49 statt 50), davon richtig stark 80 % statt 76 %. Mit der alten Schwelle wären es doppelt so viele und schwächere (67 %) gewesen.
- **Namen:** 27 neue Wörter, damit Schloss, Kirche oder Eidechse nicht mehr falsch beschriftet werden.
- **2.4, verworfen – alles nachgemessen, nicht noch einmal versuchen:**
  - Kopf mit 495 statt 315 Szenen neu gelernt: Schutzsätze 312 statt 316 Treffer. Mehr Noten helfen kaum noch (60 → 138 Orte: +0,03).
  - Größeres Netz für den Geschmack (TinyCLIP 39M statt 8M): 3,19 gegen 3,19.
  - Geschmack über acht leicht verschobene Ausschnitte mitteln: 9-mal besser, 7-mal schlechter.
  - **Dreimal suchen und das Beste nehmen:** Verschiebt man eine Szene um 2 bis 3 %, kommt nur in 63 % der Fälle derselbe erste Vorschlag (90 Szenen, 180 Vergleiche). Blind verglichen ist das Beste aus drei Suchen aber kaum besser als eine einzige: 7-mal besser, 5-mal schlechter, 14-mal gleich. Es schwankt also zwischen gleich guten Fotos.
  - Kopf-Schutz auch für Statuen: ändert 0 von 414 Szenen.
  - Regel gegen seitlich angeschnittene Leute und Tiere: 18 Fälle in rund 700 Szenen, fast alles Randfiguren in einer Menge, nur 2 stören wirklich.
  - Gelernte Mischung aus allen Einzelwerten statt fester Gewichte, gelernter Abzug für angeschnittene Köpfe (die App zieht dafür schon genug ab).
  - Überlappende Vorschläge zulassen, wenn sie verschieden aussehen: 4 neue, nur 1 guter.
  - **Motiv lieber größer im Rahmen** (Wunschgröße 60 → 72 %, angeschnitten strenger): auf 135 benoteten Szenen im Rechner 9-mal besser, 4-mal schlechter, auf den Schutzbildern aber „fast gut“ a 39 → 32 und winzig b 44 → 41, e 43 → 41.
  - **Quer gehaltenes Handy: Bild vor der Suche aufrecht drehen.** 25 Szenen: 7-mal besser, 3-mal schlechter. 40 frische: 6 zu 9. Zusammen 13 zu 12, also kein Gewinn. Die Netze erkennen Tiere und Dinge auch auf der Seite liegend.
  - **Feinschliff (`polish`) weglassen:** 250 Paare blind verglichen, ohne besser 74, mit besser 54, gleich 122. Das sah nach Abschaffen aus, aber „fast gut“ fällt dann von 78 auf 56 von 127. Nur bei kleinen Rahmen weglassen hielt den Schutzsätzen stand (309 statt 310) und verlor dann an frischen Szenen 6 zu 14. Auch eine Mischung mit dem Geschmack ist schlechter (303) und langsamer.
- **2.5, behalten – zweiter Blick durchs Ultraweit (größter Gewinn bisher):** Im Bild selbst ist kaum noch etwas zu holen: Nur in 11 von 460 benoteten Szenen wählt die Suche etwas Mäßiges, obwohl etwas sehr Gutes da war. Darum schaut sie jetzt über den Bildrand hinaus. Gemessen an denselben Blickrichtungen aus Rundum-Aufnahmen, einmal als normale Kamera, einmal als 0,6x gerechnet, blind verglichen:
  - 36 Orte zum Finden der Regel: 27-mal besser, 4-mal schlechter, 27-mal gleich. **30 frische Orte mit fertiger Regel: 23-mal besser, 2-mal schlechter, 40-mal gleich** (65 von 90 Szenen bekommen ein anderes Bild).
  - Nur noch weit suchen wäre schneller, verliert aber kleine Motive: 113 statt 164 von 212 gefunden. Mit der Regel sind es 160, weil ein klares Motiv im normalen Blick sofort gilt.
  - Preis: In Szenen ohne klares Motiv sucht die App zweimal. Wie lange das auf dem S25 dauert, ist noch nicht gemessen (steht im Protokoll der App).
- **2.6, behalten – schneller bei gleichem Ergebnis:** Netze, die viele kleine Ausschnitte ansehen (Erkennung, Gestaltung, Geschmack), rechnen jeden Ausschnitt auf einem Kern und dafür vier gleichzeitig. Vorher teilten sich vier Kerne jeden Ausschnitt und standen sich im Weg. Messrechner mit vier Kernen, 27 Szenen: 2,8 → 1,9 s je Suche, alle Vorschläge gleich.
  - **Früh umschalten:** Erkennt die Suche nur Umgebung (`SCENERY`), kam in 144 von 144 Szenen auch der zweite Blick. Darum schaltet die Linse schon um, während die Vorschläge aus dem normalen Blick noch entstehen (`goEarly`). Ein Kamerabild, das während der Suche gewartet hat, wird verworfen: Es stammt noch von der alten Linse. Beide Blicke zusammen, gerechnet: 6,3 → 3,7 s.
- **2.7, behalten – Fernblick als zweiter Vorschlag (`faraway`):** Vorbild ist die iPhone-App Framed. In ihren Videos sind die Rahmen sehr eng (3,4- bis 12,8-fach im Sucherbild), unsere lagen im Mittel bei 1,0- bis 1,3-fach. Darum sucht die App jetzt zusätzlich gezielt nach engen Ausschnitten (2,5- bis 5-fach).
  - Kleine Motive unter den ersten drei Vorschlägen: 185 → **201** von 212. Der erste Vorschlag ist unverändert (174 von 212).
  - Gegen den bisherigen zweiten Vorschlag, blind: 16 Szenen mit dem ersten Entwurf 6 besser, 2 schlechter, 8 gleich; 17 andere mit der fertigen Fassung 8 besser, 2 schlechter, 7 gleich. In 19 von 56 Szenen ist er der einzige zweite Vorschlag, in 20 gibt es keinen Fernblick.
  - Preis auf dem Messrechner: 2,4 → 2,9 s je Suche.
  - **Verworfen: Fernblick als erster Vorschlag.** An 49 Blicken sah es sehr gut aus (14 besser, 2 schlechter, 13 gleich), die Schlussprobe an 112 frischen fiel aber durch (4 / 6 / 11). Ein Teil des Vorsprungs kam nur daher, dass der enge Ausschnitt Motorhauben der Kartierungs-Autos wegschneidet.
  - An fünf Szenen aus den Framed-Videos trifft ein Vorschlag jetzt einen der fünf Rahmen (vorher keinen). In diesen Videos zieht allerdings meist der Mensch den Rahmen selbst.
- **Grenze:** Schwenkt man um 2 bis 4 %, kommt nur in 48 % der Fälle praktisch derselbe Vorschlag. Meist liegen mehrere Ausschnitte gleichauf. Im Sucher fällt das nicht auf, weil einmal gesucht und der Rahmen dann festgehalten wird.

### 2.8: Vorbilder (fertige Fotos)
Daniels Wunsch: sich an fertigen Fotos von Fotografen orientieren, denn so sollen die Ergebnisse aussehen. Instagram darf man nicht automatisch auslesen. Vorbild ist darum **PD12M** (12 Millionen gemeinfreie Bilder, zum Lernen gedacht): 975 der schönsten Szenenfotos gegen 664 gewöhnliche Knipsbilder aus derselben Quelle. Die Bilder selbst sind nicht im Repo.
- **Messwert „Vorbild“:** Ein linearer Kopf auf den Merkmalen von `taste.onnx` trennt beide Gruppen zu 95 % (AUC). Er steckt nicht in der App, er dient nur zum Messen.
- **Beim Ausschnitt kein Zusatzgewinn:** Allein sagt er die Noten der 495 bewerteten Szenen besser voraus als die Punkte der Suche ohne Geschmack (Zusammenhang 0,35 statt 0,23), zusammen mit dem heutigen Geschmack aber nicht (3,32 bis 3,35 statt 3,35). Auch „ganzes Foto gegen Ausschnitt daraus“ und „ähnlichstes Vorbild“ bringen nichts. Nicht noch einmal versuchen.
- **Bei Licht und Farbe großer Gewinn – „Auto“ neu abgestimmt:** Das alte Auto machte Fotos zu hell, zu flach und zu bunt. Mittelwerte an 234 gewöhnlichen Fotos (OkLab):

| | mittlere Helligkeit | Kontrast | Farbe |
|---|---|---|---|
| fertige Vorbilder | 0,562 | 0,188 | 0,045 |
| unbearbeitet | 0,577 | 0,197 | 0,040 |
| altes Auto | 0,606 | 0,178 | 0,054 |
| **neues Auto** | 0,557 | 0,192 | 0,047 |

  - Jetzt: Schatten nur halb so stark aufhellen, etwas dunkler, mehr Kontrast, weniger Buntheit, warme Lichter. Bei dunklen Szenen wird das abgeschwächt (`dim`). Am Wasser wird der Himmel nicht mehr türkis.
  - **Blind, 32 ungesehene Ausschnitte der App: 20 besser, 2 schlechter, 10 gleich.** Danach kam `dim` dazu. 44 gemischte Fotos (Menschen, Nacht, Blumen, drinnen, Daniels eigene): 11 besser, 3 schlechter, 30 gleich, zwei der drei am Wasser, das danach geändert wurde.
  - **Reihenfolge:** Bei Schnee steht jetzt Auto vor Klar (6 besser, 0 schlechter, 8 gleich). Himmel (4 / 2 / 8) und trüber Tag (4 / 4 / 2) bleiben.
  - **Mitteldunkle Fotos:** Die Tests zeigten, dass Auto dort fast nichts mehr tat. Seitdem hebt es sie leicht an (+0,05 Belichtung, blind 6 besser, 1 schlechter, 17 gleich). Mehr Kontrast bei Menschen und drinnen wurde verworfen (0 besser, 2 schlechter, 16 gleich).
  - Die Testgrenze „Auto ist deutlich anders als das Original“ sank dabei von 0,05 auf 0,04. An echten Fotos verändert das neue Auto im Mittel so viel wie das alte (0,044 zu 0,045).
  - Vorbild-Wert aller 234 Fotos: altes Auto +0,26, neues +0,36. Blind bewertet hat nur Claude, nicht Daniel.
  - **Vorsicht mit dem Messwert:** Er liebt „Kino“ (+0,81), das macht Weiß aber sichtbar gelb. Darum immer auch mit Augen prüfen.

### 2.9: Fernblick schneidet nichts mehr durch
Eingabe waren 214 gewöhnliche Fotos aus derselben gemeinfreien Quelle, die die Suche noch nie gesehen hatte. Der erste Vorschlag war meist in Ordnung, der Fernblick (zweiter Vorschlag) schnitt aber oft mitten durch Auto, Schmetterling oder Boot.
- **Behalten – zurechtrücken (`sliced`, `around`):** Schneidet der Fernblick etwas durch, das ganz hineingepasst hätte, wird er verschoben oder geweitet, bis es drauf ist. Schiffe und Züge, die zu groß sind, dürfen angeschnitten sein. **212 Fotos mit kleinen Motiven, 19 geändert, blind: 18 besser, 0 schlechter, 1 gleich.** An den 214 gewöhnlichen Fotos 9 geändert: 3 besser, 1 schlechter, 5 gleich. Der erste Vorschlag ist nirgends anders, gefunden wird gleich viel (202 von 212 unter den ersten drei).
- **Verworfen – zerschnittene Rahmen verbieten oder abwerten:** Dann rückt oft etwas Schlechteres nach (rotes Blatt statt Schmetterling, Strommast statt Dreirad).
- **Der erste Vorschlag wartet nicht mehr auf den Fernblick (`Composer.Search.far`, `CameraEngine.lookFar`):** Er erscheint, sobald er feststeht, der Fernblick reiht sich danach ein. Messrechner, 20 Fotos: 2,8 → 2,3 s bis zum ersten Rahmen, der Fernblick folgt nach 0,5 s.
- **Verworfen – Farben des ähnlichsten Vorbilds übernehmen:** Für jedes Foto die Farbstimmung des ähnlichsten von 975 fertigen Fotos (oder das Mittel aus 5 oder 15) mit `Palette`. Blauer Himmel wird dabei oft grau oder grünlich, der Vorbild-Wert ist nicht höher als mit Auto (+0,39 / +0,29 / +0,27 gegen +0,41).
- **Verworfen – Motiv aufhellen, Umgebung abdunkeln:** Fertige Fotos haben das Motiv nicht stärker hervorgehoben als Knipsbilder (Helligkeit gegen die Umgebung −0,067 zu −0,065, je rund 300 Fotos). Darum gar nicht erst gebaut.

### 3.0: Der Rand geht nicht mehr durch Wörter
Durchsicht von 126 ersten Vorschlägen an gewöhnlichen Fotos: meist gut, aber ein Fehler kam immer wieder. Der Rand ging mitten durch Schilder und Ladennamen („PETR“, „TULLAH“), bei 13 von 214 Fotos.
- **Behalten – Schrift erkennen (`Models.writing`, `Composer.torn`):** Ein kleines Netz findet Schriftzeilen, ein zweites versucht sie zu lesen. Der Feinschliff (`polish`) zieht `TORN` ab, wenn der Rand ein lesbares Wort durchschneidet, und rückt dann von selbst ein Stück weiter. Blind verglichen, erster Vorschlag: **66 frische Fotos mit Schrift (aus 1047 herausgesucht), 20 geändert: 10 besser, 1 schlechter, 9 gleich.** Beim Bauen benutzte 384 Fotos: 10 besser, 1 schlechter, 2 gleich. Der zweite Vorschlag verschiebt sich manchmal mit: frisch 3 besser, 1 schlechter; beim Bauen 0 zu 2.
- Auf 112 frischen Straßenblicken ohne auffällige Schrift ändert sich nichts. Kleine Motive: alle vier Gruppen (212 Fotos) genau wie vorher.
- **Verworfen – nur finden, nicht lesen:** Zäune, Fensterreihen und Balkongitter gelten dann auch als Schrift, an 170 frischen Straßenblicken 1 besser, 3 schlechter, 3 gleich. Die Sicherheit des ersten Netzes trennt das nicht, das Lesen schon (echte Wörter meist über 0,77, der Rest fast immer unter 0,7).
- **Verworfen – Abzug auch beim Fernblick:** Dann rückt ein ganz anderer, schwächerer Ausschnitt nach (2 besser, 4 schlechter).
- Kostet auf dem Messrechner 0,2 bis 0,3 s, dazu 13 MB in der APK.

### 3.1: Schilder als Motiv
Bisher galten Schilder nur als Störung. Die Suche zeigte dann den kahlen Baum neben dem Wegweiser, das Auto hinter der Gedenktafel oder nur die Mastspitze.
- **Behalten – Schilder aus der gelesenen Schrift (`Composer.signs`):** Zeilen dicht beieinander sind ein Schild, Tafeln übereinander gehören zum selben Pfosten. Nicht gezählt werden Verkehrsschilder, sehr kurze Texte (Tempo, Preis) und kleine Schilder unter 3,5 % der Bildfläche. Kein neues Netz, die Schrift wird seit 3.0 sowieso gelesen. Nur in der Kamera: In der Galerie wären sonst Bildschirmfotos und Zettel lauter Schilder.
- Fotos: PD12M, nach Bildbeschreibung in „Schild ist die Hauptsache“ und „Schild steht nebenbei“ getrennt, je zur Hälfte zum Bauen und für den Schlusstest. Blind, erster Vorschlag, besser/schlechter/gleich:

| | Schild Hauptsache | Schild nebenbei |
|---|---|---|
| beim Bauen (130 / 85 Fotos) | 18 / 4 / 17 | 0 / 1 / 2 |
| **ungesehen (130 / 85 Fotos)** | **10 / 3 / 21** | **1 / 0 / 3** |

- Kontrolle: 214 gewöhnliche Fotos von 2.9 und 3.0: 6 geändert, davon 4 besser, 1 schlechter, 1 gleich. Der übersehene Wegweiser ist jetzt der erste Vorschlag. Kleine Motive: alle vier Gruppen (212 Fotos) genau wie vorher.
- **Verworfen – neue Suchwörter für `spot` („hiking signpost“, „vintage shop sign“ …):** Die Kästen sitzen oft daneben, und Baustellenschilder oder Laternen werden zu Wegweisern.
- **Verworfen – auch kleine Schilder zählen lassen (ab 0,6 %):** auf Schilder-Fotos etwas mehr Treffer (23/10), auf normalen Straßen aber 2/5, weil sich Ladenschilder vor schöne Häuser drängeln.
- **Offen:** Gleich gute Schilder nebeneinander, Schrift, die das Netz nicht lesen kann (verschnörkelt, nicht lateinisch), und Schilder, die schon im Sucher angeschnitten sind.

### 3.2: Große Motive bekommen Platz
Auf 88 frisch durchgesehenen Fotos war der häufigste Fehler ein Tor, Haus oder Auto, das ganz im Bild war und trotzdem angeschnitten wurde. Grund: Der weiteste Rahmen, den die Suche prüft, ist 0,87 des Sucherbilds. Was fast den ganzen Sucher füllt, kann darin nicht mit Luft stehen.
- **Behalten – auch dann durchs Ultraweit schauen (`Suggestion.tight`):** wenn der beste Rahmen mindestens 0,75 des Sucherbilds breit ist oder das Motiv über die Hälfte davon einnimmt. Bisher gab es den zweiten Blick nur ohne klares Motiv, bei schwachen Funden und wenn etwas aus dem Bild ragt. Das weite Bild muss weiter gegen den nahen Fund gewinnen (`beats`), und der nahe bleibt als „Anderer Vorschlag“.
- Gemessen: Mitte (0,6) eines Fotos als Sucherbild, das ganze Foto als Ultraweit, blind verglichen, besser/schlechter/gleich:
  - beim Finden der Regel, 214 Fotos, große Motive: 14 / 1 / 4
  - **Schlussprobe mit fester Regel, 170 andere Fotos: 11 / 1 / 3**
  - Diese Fotos hat schon ein Mensch gerahmt, das bevorzugt das weite Bild. Darum Gegenprobe an 755 zufälligen Blicken aus Rundum-Aufnahmen. Dort greift die Regel nur 26-mal, 20-mal gewinnt das weite Bild: **12 / 2 / 6** (585 Blicke: 10 / 1 / 3, Straßen: 2 / 1 / 3).
- Kleine Motive: 15 von 212 Bildern schauen jetzt zusätzlich weit, der Rest ist unverändert.
- Preis: Von den Fotos mit einem Motiv in der Mitte sucht etwa jedes zehnte jetzt zweimal. Zeigt man einfach irgendwohin, ändert sich fast nichts, weil dort meist schon vorher weit geschaut wurde.

### 3.3: Bessere Filter-Vorschläge
Diesmal nicht der Ausschnitt, sondern das fertige Bild: erster Vorschlag aus gewöhnlichen Fotos, dazu die vorgeschlagenen Filter, alle Fassungen gemischt und ohne Namen benotet (1 bis 5, ein Bewerter).
- **Behalten – neue Reihenfolgen in `looksFor`:** Bei trübem Licht und bei Menschen stand „Klar“ vorn, machte dort aber flau oder lila; jetzt „Auto“. Drinnen steht „Leuchtend“ vorn. „Kino“ und „Porträt“ kommen nur noch halb so stark, „Dia“ am Himmel auch. „Moody“ und „Film“ werden bei trübem Licht, Menschen und drinnen nicht mehr vorgeschlagen. Auswählen kann man weiter alle.
- Gefunden an 84 Fotos, **geprüft an 44 anderen**, neu gegen alt, besser/schlechter/gleich:

| | erster Filter | alle vier zusammen |
|---|---|---|
| trübes Licht (9) | 3 / 2 / 4 | 7 / 1 / 1 |
| drinnen (9) | 5 / 2 / 2 | 6 / 0 / 3 |
| Menschen (8) | 3 / 1 / 4 | 8 / 0 / 0 |
| Himmel (9) | unverändert | 6 / 0 / 3 |
| Wasser (9) | unverändert | 7 / 0 / 2 |
| **zusammen** | **11 / 5 / 10** | **34 / 1 / 9** |

- Mittlere Note der vier Filter: 3,15 → 3,49. „Tropen“ am Wasser ist danach von 0,6 auf 0,75 gestiegen, weil es „Leuchtend“ sonst zu ähnlich sah (Test „vier klar verschiedene Filter“); diese Stärke ist nicht noch einmal benotet.
- „Unterwegs“ bekam die sanftere „Kino“-Stärke mit, ohne eigene Schlussprobe. Essen, Blumen, Herbst, Schnee und Nacht sind unverändert: zu wenige Fotos.
- **Verworfen – auch den ersten Vorschlag zurechtrücken (`sliced`, wie beim Fernblick):** 13 von 214 Fotos geändert, 3 besser, 3 schlechter, 7 gleich.

### 3.4: Vier Filter neu, Köpfe bleiben dran
- **Behalten – Kino, Film, Porträt und Moody neu abgestimmt.** Sie hatten in 3.3 die schlechtesten Noten: flau, grauer Schleier, gelbgrüner Stich. Jetzt mehr Kontrast, sauberes Weiß (`neutral`) und jeder mit eigenem Charakter: Kino blaugrüne Schatten und warme Lichter, Film weich mit Korn, Porträt hell und zart, Moody dunkel und kühl. Alt und neu nebeneinander, gemischt:

| Filter, neu gegen alt | besser | schlechter | gleich |
|---|---|---|---|
| Kino | 17 | 1 | 4 |
| Film | 18 | 2 | 2 |
| Porträt | 15 | 1 | 6 |
| Moody | 13 | 0 | 9 |
| **zusammen (22 Fotos, nicht zum Abstimmen benutzt)** | **63** | **4** | **21** |

  Mit Vorsicht zu lesen: ein Bewerter, und die alten Fassungen verrät oft ihr Gelbstich. Die erste neue Fassung gewann sogar 77 / 0 / 7 (21 Fotos), war den anderen Filtern aber zu ähnlich (Kino–Auto 8,1 statt 11,6, Film–Porträt 8,1). Die Endfassung liegt beim nächsten Nachbarn zwischen 8,9 und 14,7.
- **Vorgeschlagene Stärke:** Kino wieder 0,7 statt 0,5 (neu mit 0,7 gegen alt mit 0,5: 13 / 2 / 7), Porträt auch (3 / 3 / 16, also gleichauf).
- **Behalten – `crowned`:** Fehlt der Person, die am größten im Rahmen steht, der Kopf, rutscht der Rahmen nach oben. Geht das nicht, fällt der Vorschlag weg. **Schlusstest an 157 ungesehenen Bildern mit Menschen: 11 geändert, 7 besser, 2 schlechter, 2 gleich**, mittlere Note der geänderten Vorschläge 1,8 → 2,9 (von 5). An 214 gewöhnlichen Szenen ändert sich genau eine, dort zum Guten.
  - Meist betrifft es den zweiten oder dritten Vorschlag. Einige der Testbilder waren Zeichnungen.
  - Zwei Zwischenstufen verworfen: Gruppen als ein Kasten (übersah einzelne ohne Kopf) und jeden Kopf retten (für jemanden im Hintergrund wurde vorn ein Gesicht angeschnitten). Dafür gibt es jetzt `Scene.people`: jeder Mensch einzeln.
- **Verworfen – zerschnittene Autos, Schilder und Statuen in weiteren Vorschlägen ganz verbieten:** 2 besser, 7 schlechter, 8 gleich. Was nachrückt, ist meist langweiliger als der Anschnitt.

### 3.5: Halbe Leute am Seitenrand
- **Behalten – `halved`:** Beim Feinschliff des Rahmens kostet es, wenn links oder rechts ein halber Mensch steht, je größer, desto mehr. Kleine am Rand und Porträts, die den Rahmen füllen, zählen nicht. Blind verglichen, alt gegen neu:

| Sammlung | geändert | besser | schlechter | gleich |
|---|---|---|---|---|
| 157 Bilder mit Menschen | 23 | 7 | 3 | 13 |
| 160 andere mit Menschen | 24 | 6 | 3 | 15 |
| 214 gewöhnliche Szenen | 3 | 2 | 0 | 1 |
| **zusammen** | **50** | **15** | **6** | **29** |

  Ein kleiner Gewinn, kein großer: Ein Bewerter, meist ändert sich nur ein schmaler Streifen am Rand, und die Zahlen reichen knapp nicht für einen sicheren Beweis. Die Stärke wurde an der ersten Sammlung gewählt, die beiden anderen bestätigen sie.
- **Verworfen – doppelt so starker Abzug (3 statt 1,5):** 6 besser, 7 schlechter, 17 gleich.

### 3.6: Stürzende Linien
- **Geändert – aufgerichtet wird nur noch auf Wunsch:** Bis 3.5 hat die App bei eigenen Aufnahmen Hauswände automatisch senkrecht gestellt. Geplant war, das auch für Galeriefotos zu tun. Blind verglichen, nur gedreht gegen gedreht und aufgerichtet, gewöhnliche Fotos mit vielen senkrechten Kanten:

| Fassung | Fotos | besser | schlechter | gleich |
|---|---|---|---|---|
| Fenster nach oben gerückt, auch bei wenigen Kanten | 28 | 5 | 4 | 19 |
| Fenster nach oben gerückt, nur bei vielen Kanten | 28 | 5 | 2 | 21 |
| Fenster nach oben gerückt, frische Fotos | 42 | 4 | 9 | 29 |
| Fenster in der Mitte (wie bis 3.5), frische Fotos | 28 | 1 | 5 | 22 |
| Fenster in der Mitte, dieselben 42 (41 auswertbar) | 41 | 3 | 11 | 27 |

  Aufrichten kostet Rand, und dort sind Turmspitzen, Füße und Schilder. Darum gleicht die App von selbst nur noch die Schieflage aus. Verglichen wurden fertige Fotos, nicht welche aus der eigenen Kamera; der Eingriff ist derselbe. Ein Bewerter.
- **Neu im Editor:** „Linien senkrecht“ (nur wenn es etwas aufzurichten gibt) und der Regler „Aufrichten“ (±14°). `Edit.upright`; fehlt der Wert, stammt die Bearbeitung von vor 3.6 und bleibt, wie sie war.
- **Neigung aus dem Bild lesen (`Upright.tilt`):** an 225 Ansichten mit bekannter Lage 66-mal sicher genug (`lean` ab 0,3), davon 8-mal über 1,5° und einmal über 3° daneben. Ist die Neigung 2° oder mehr, bleiben im Mittel 0,72° statt 4,84° übrig.
- **Verworfen – Reihenfolge der Vorschläge ändern:** Erster gegen zweiten Vorschlag, blind an 183 gewöhnlichen Fotos: Der erste ist 110-mal besser, der zweite 40-mal, 33-mal gleich. Keine der Bewertungen verrät vorher, wann der zweite besser ist.

### 3.7: Wörter auch im Fernblick

Runde an Abend- und Innenbildern (114 dunkle Fotos aus allen Sammlungen): Der erste Vorschlag sitzt meist. Der zweite, der Fernblick, schnitt aber Schrift durch („trobús“ statt „Metrobús“). Die Strafe `TORN` aus 3.0 galt nur im Feinschliff, und den bekommt der Fernblick nicht.

- **Neu:** Steckt in einem weiteren Vorschlag ein zerschnittenes, lesbares Wort (`torn` ≥ `TEAR`), rückt der Rahmen so weit, dass es ganz darin steht (`readable`). Geht das nicht, entfällt der Vorschlag. Der erste bleibt immer.
- **Blind, 130 Fotos mit Schildern: 42 anders. Ersetzt: 16 besser, 1 schlechter, 3 gleich** (Note der alten 4,2, der neuen 5,9). Bei den übrigen 22 entfiel ein Vorschlag, meist einer mit Note 3 bis 5.
- **214 Alltagsfotos:** 6 anders, 2 besser, 0 schlechter, 4 schwache Vorschläge entfallen (4, 4, 4, 5). Bewertet von einer Person.
- **Verworfen – halbe Dinge am Seitenrand:** die Regel für halbe Leute (3.5) auch für Autos, Boote, Tiere und Statuen. Nur 12 von rund 510 Fotos änderten sich: 3 besser, 4 schlechter, 5 gleich.

## So wird gesucht
1. **Verstehen:** Klassen je Bildpunkt (Baum, Haus, Statue …), Objekte im ganzen Bild und in neun Kacheln (auch weit entfernte), Blickfang, dazu frei beschriebene schöne Dinge (`spot`). Findet der erste Blick nichts Schönes, folgt ein zweiter in drei Streifen aus der Nähe.
2. **Motive bilden:** Menschen und Tiere, die zusammenstehen, werden eine Gruppe. Reihenfolge der Wichtigkeit in `Motif`. Bäume zählen nur, wenn sonst nichts da ist. Möbel und alles auf Bildschirmen zählen nicht.
3. **Ausschnitte bewerten:** Motiv ganz im Bild, passende Größe, Goldener Schnitt oder Mitte, Horizont, ruhiger Rand, kleiner Bonus für Linien, die ins Bild führen; Abzug für Wiese/Straße, leeren Himmel, Gestrüpp, Dunkelheit und Wandkanten am Rand. Der Geschmack wählt daraus die Endrunde, dann entscheiden Gestaltungs-KI, Geschmack und Regeln zusammen, aber ein gefälliger Ausschnitt vom Drumherum überstimmt das schönste Ding nicht (`missed`). Den Feinschliff (`polish`: etwas verschieben, enger, weiter) entscheidet das Ausschnitt-Netz zusammen mit den Regeln. Jeder weitere Vorschlag muss eine andere Stelle zeigen (`same`), nicht dieselbe aus anderem Abstand, und auch anders aussehen (`TWIN`).
   **Wonach suchen?** (seit 3.9, Werkzeuge → „Suche“): „Alles“ ist der Normalfall. „Mensch und Tier“ lässt nur Lebendiges zu, „Details“ nur Ausschnitte ab doppeltem Zoom (bezogen auf die 1x-Kamera), „Weite“ nur weite Ausschnitte und immer mit dem Ultraweit. Gibt es das Gewünschte nicht (`Search.granted`), schwenkt man weiter, und bei liegendem Handy werden die Pausen länger. Nach einem Neustart steht wieder „Alles“ da.
4. **Schwach?** (`Suggestion.weak`) → „Hier geht mehr. Dreh dich langsam weiter“, höchstens dreimal, dann der beste bisherige Vorschlag. **Rundum** (`Tour`): sechs Richtungen anschauen, Funde merken, zum besten zurückführen.
5. **Kein klares Motiv, schwach, ragt das Motiv aus dem Bild oder füllt es den Sucher fast aus?** (`Suggestion.wantsWide`) → nur mit der Einstellung „Ultraweit von selbst“ (`CameraEngine.ultra`, seit 4.6 aus) oder dem Wunsch „Weite“ noch mal mit dem Ultraweit suchen („Kurz still, ich schaue weiter …“). Sonst geht es höchstens zurück auf den normalen Blick (`HOME`, 1,1x). Das weite Ergebnis gewinnt, wenn es dem Geschmack nach mithalten kann (`beats`), das andere bleibt als weiterer Vorschlag, ebenso der Fernblick (`faraway`) aus dem normalen Bild. Nicht mit der Selfiekamera, nicht, wenn man selbst herangezoomt hat, und im Dunkeln nie unter 1x (dort rauscht das Ultraweit).

## Weitere Regeln
- Menschen nie an Hüfte, Knie oder Knöchel abschneiden. Helle Himmel etwas dunkler belichten.
- Fotos sind **immer gerade**: „Bereit“ gibt es erst unter 5° Schieflage, den Rest rechnet `Level.kt` heraus. Abschaltbar mit „Gerade“. Stürzende Linien richtet die App seit 4.6 bei eigenen Aufnahmen von selbst auf, bei Fotos aus der Galerie nur auf Wunsch („Linien senkrecht“, Regler „Aufrichten“), siehe Messwerte.
- **Nie überbelichten:** automatisch wird nur die Schärfe aufs Motiv gelegt, die Helligkeit kommt vom ganzen Bild (0.2 maß auf dem Motiv und ließ bei dunklen Motiven alles ausbrennen).
  `LightGuard.kt` dunkelt laufend ab, sobald über 4 % weiß sind; der Auslöser wartet höchstens 0,7 s, falls die Helligkeit noch springt.
- **Niemals automatisch auslösen.** Einzige Ausnahmen sind „Allein“ und „Shooting“ (siehe Posen), und beide starten nur auf Knopfdruck. Beim Drücken bleibt das Bild sofort stehen, Zoom und Suche halten an.
- Filter „Auto“ ist voreingestellt und muss sichtbar anders sein als das Original; alle Filter müssen sich deutlich unterscheiden (`LookTest`). Daniel mag es warm und nach Kino.
- Gibt es mehrere Vorschläge, stehen sie seit 4.4 beim Führen als **kleine Bilder** oben im Sucher (`CameraEngine.choices`), der gezeigte ist gelb umrandet, ein Tipp führt zu einem anderen. „Neu suchen“ lehnt alle gezeigten ab (`Guide.reject`) und schaut nach anderen. Erst wenn alles gezeigt wurde, geht es mit Hinweis von vorn los. Gemerkt wird zwei Minuten und nur solange die Kamera offen ist, weil der Lagesensor danach neu anfängt.
- Wer zur Seite schaut, bekommt etwas mehr Platz vor dem Gesicht (`Body.gaze`, `GAZE`). An 92 benoteten Fotos gemessen: nur bei klarem Profil und nur ein kleiner Effekt (r = 0,09).

## Posen (seit 1.4)
Daniel fand die 30 Strichmännchen „absolut quatschig“ und hat kaum Fotos von sich. Vorlage war ein Video, in dem ein Pinterest-Foto durchscheinend über der Kamera liegt. Posen sind **für Jungs**.
- **Vorbilder:** 73 echte Fotos (alle CC0, über PD12M), davon 42 Porträts, 720 × 960, dazu je eine Maske (`<id>m.webp`). `liste.txt`: `id|Gruppe|Titel|Haltung (wird vorgelesen)|Ort und Handy|Porträt|17 Körperpunkte`. Porträt (`Portrait.encode`) und Punkte müssen mit denselben Modellen berechnet sein, die in der App laufen. Keine Prominenten, keine Kinder, nur freie Lizenz.
- **Eigenes Vorbild:** aus der Galerie oder über „Teilen“ aus einer anderen App (`ACTION_SEND`). `Templates.add` schneidet auf 3:4 um die Person, stellt sie frei und merkt sich die Haltung.
- **In der Kamera:** Foto, nur Person oder Umriss, Deckkraft, Spiegeln. `CameraEngine.track` vergleicht etwa siebenmal pro Sekunde, `coach` nennt immer nur das Wichtigste. Links und rechts gelten **aus Sicht der Person**; Selfie-Kamera und Rückenansicht drehen das um (`BodyTest`). Mit Vorbild ist die automatische Suche aus.
- **„Allein“:** Handy hinstellen, Stimme (Sprachausgabe des Handys, ohne Deutsch nur Piepen und großer Text) führt in die Pose, 3-2-1, drei Runden mit je drei Bildern und kleinen Abwandlungen. Ist 60 Sekunden niemand da, hört es auf, und ohne Person im Bild wird nie ausgelöst. Die Bilder liegen bis zur Auswahl nur in der App (`files/allein`, mit Angaben daneben; beendet Android die App, kommt die Auswahl beim nächsten Start), das schärfste mit der besten Haltung steht vorn, danach öffnet sich gleich der Editor.
- **„Shooting“ (seit 1.8):** ohne Vorbild. `Motion` sagt fünf Dinge an (auf die Kamera zugehen, quer durchs Bild laufen, über die Schulter schauen …) und macht zu jedem fünf Bilder. Bei der Auswahl liegt das beste jeder Ansage vorn (`varied`), vier sind schon gewählt. Ohne Person im Bild wird nicht ausgelöst.
- **Porträts (seit 5.2):** siehe „5.2“. Gesicht und Hände statt Körper (`Portrait.kt`), Selfie-Kamera, Vorbild und Foto am Ende nebeneinander.
- **„Vorbild“ unter Ideen:** gleicher Platz und gleiche Größe wie auf dem Vorbild (`align`), dazu die Farben des Vorbilds selbst (`Palette`). Schwarz-Weiß nur bei farblosem Vorbild.

## Modelle (`app/src/main/assets`)
| Datei | Modell | Lizenz |
|---|---|---|
| `face.onnx` | YuNet 2023mar (OpenCV Zoo) | MIT |
| `facepoints.onnx`, `facetraits.onnx` | MediaPipe Face Landmarker, 478 Punkte und Gesichtsausdruck | Apache 2.0 |
| `palm.onnx`, `hand.onnx` | MediaPipe Hands, Handfläche und 21 Handpunkte, huggingface.co/opencv/palm_detection_mediapipe und handpose_estimation_mediapipe | Apache 2.0 |
| `body.onnx` | MoveNet SinglePose Lightning, huggingface.co/Xenova/movenet-singlepose-lightning | Apache 2.0 |
| `person.onnx` | MODNet (halbe Genauigkeit), huggingface.co/Xenova/modnet; die 8-Bit-Fassung schneidet Löcher in dunkle Kleidung | Apache 2.0 |
| `erase.onnx` | MI-GAN (Picsart AI Research), fertige Kette v2; Eingang Bild und Maske als 8-Bit-Zahlen, 0 = Loch | MIT |
| `u2netp.onnx` | U²-Net-p, huggingface.co/BritishWerewolf/U-2-Netp | Apache 2.0 |
| `yolox.onnx` | YOLOX-nano 0.1.1rc0 (Megvii), huggingface.co/skillsafe-ai/yolox-nano | Apache 2.0 |
| `people.onnx` | D-FINE-S (Yansong Peng u. a.), COCO, nur für Leute im Hintergrund beim Putzen, huggingface.co/onnx-community/dfine_s_coco-ONNX, 8-Bit-Fassung; Eingang 640 × 640, Farben 0–1 ohne Normierung | Apache 2.0 |
| `segment.onnx` | PP-MobileSeg-Base ADE20K (PaddleSeg), huggingface.co/srom5/pp-mobileseg-base-ade20k-onnx; Ausgang auf 128×128 Klassen gekürzt | Apache 2.0 |
| `text.onnx` | PP-OCRv5 mobile det (PaddlePaddle), huggingface.co/PaddlePaddle/PP-OCRv5_mobile_det_onnx; Farben in der Folge BGR, beide Seiten durch 32 teilbar | Apache 2.0 |
| `read.onnx` | PP-OCRv5 mobile rec, lateinische Schrift (PaddlePaddle), huggingface.co/PaddlePaddle/latin_PP-OCRv5_mobile_rec_onnx; nur die Sicherheit wird benutzt, darum keine Zeichenliste | Apache 2.0 |
| `spot.onnx`, `words.txt`, `words.bin` | OWL-ViT base/32 (Google), huggingface.co/google/owlvit-base-patch32; nur der Bildteil, auf 8 Bit verkleinert (99 MB), seit 4.1 mit einem zweiten Ausgang `sense` (die Werte vor der Wortsuche, 24 × 24 × 768). Die Wörter sind vorab in Vektoren umgerechnet | Apache 2.0 |
| `beauty.onnx`, `beauty_pos.bin` | Charm (DINOv2-small, AADB), huggingface.co/Miosp/charm-onnx; auf 8 Bit verkleinert, Positionen für 18×24 Kacheln | Apache 2.0 |
| `depth.onnx` | Depth Anything V2 **Small** (nur diese Größe ist Apache 2.0), huggingface.co/onnx-community/depth-anything-v2-small; nur MatMul auf 8 Bit (`quantize_dynamic`, QUInt8), denn `ConvInteger` kann die Laufzeit 1.22 nicht | Apache 2.0 |
| `taste.onnx` | TinyCLIP-ViT-8M-16 (Microsoft), nur der Bildteil, auf 8 Bit verkleinert (9,5 MB); macht aus einem Ausschnitt 512 Zahlen | MIT |
| `taste.bin` | der gelernte Geschmack: 512 Gewichte und ein Versatz, **selbst gelernt** (siehe „2.4: eigener Geschmack“) | eigen |
| `sparks.bin` | 20 Vektoren aus dem Textteil von TinyCLIP-ViT-8M-16-Text-3M (Microsoft): Woran `taste.onnx` ein Feuerwerk erkennt, siehe 5.9 | MIT |
| `paper.bin` | 36 Vektoren aus demselben Textteil: Woran `taste.onnx` Zettel, Kassenzettel, Tafeln und Bildschirme erkennt, siehe 6.1 | MIT |
| `eye.onnx` | „das Auge“: wie `taste.onnx`, von uns weiter gelernt, mit eingebautem Vergleich gegen 10.311 benotete Muster (14,8 MB), siehe 4.5 | MIT (TinyCLIP), Muster eigen |
| `fit.onnx` | wie `place.onnx`, weiter gelernt für den Feinschliff, siehe 4.2 | eigen |
| `place.onnx` | kleine Netze (zusammen 0,6 MB), **selbst gelernt**: benoten einen Ausschnitt danach, was OWL-ViT im ganzen Bild sieht (`sense`), siehe 4.1 | eigen |
| `crop.onnx` | GAIC (Grid Anchor based Image Cropping) mit MobileNetV2, github.com/bo-zhang-cs/GAIC-Pytorch; Gewichte in halber Genauigkeit, Eingang `image` (beliebige Größe, durch 32 teilbar) und `boxes` (x1 y1 x2 y2 in Bildpunkten) | MIT |

## Bauen
Android SDK wie in der `CLAUDE.md` im Hauptordner einrichten, `sdk.dir` in `kamera/local.properties`.
Der Schlüssel liegt **nicht** in Git (Daniel hat `blickwinkel-release.jks` und das Passwort, Alias `blickwinkel`).
SHA-256 des Zertifikats: `2bd5bc13906cd95fa4f4ba14e5dd20469abff0b72f58c64df6d44bac9e9a7a23` – muss gleich bleiben, sonst geht kein Update.
```bash
export BLICKWINKEL_KEYSTORE_PATH=/pfad/blickwinkel-release.jks BLICKWINKEL_KEYSTORE_PASSWORD='…'
./gradlew --parallel :composer:test :app:testDebugUnitTest :app:assembleRelease
```
Seit 4.1 lässt R8 beim Bauen weg, was niemand benutzt (`app/proguard-rules.pro`): 40 MB weniger. Namen bleiben lesbar, `ai.onnxruntime` muss ganz bleiben.
`-Pabi=x86_64` baut die App für den Emulator im Rechner; ohne KVM braucht eine Suche dort viele Minuten, zum Ansehen der Oberfläche reicht er.
Seit 4.3 liegen die großen Gewichte von zwölf Netzen als float16 in der Datei, dahinter je ein `Cast` zurück auf float32 (siehe 4.3). Wer ein Netz neu lernt, macht das wieder so.

Vor jedem Update `versionCode` in `app/build.gradle.kts` erhöhen.

### Ohne eigenen Rechner bauen (GitHub)
`.github/workflows/kamera.yml` testet bei jeder Änderung in `kamera/` und baut die fertige, richtig signierte APK. So kommt auch ohne Claude Code eine neue Version zustande, egal wer den Code ändert.
1. Einmalig auf github.com im Repository: Settings → Secrets and variables → Actions → „New repository secret“. `BLICKWINKEL_KEYSTORE_BASE64` = Inhalt der Datei `BLICKWINKEL_SCHLUESSEL_BASE64.txt`, `BLICKWINKEL_KEYSTORE_PASSWORD` = Inhalt der Datei `BLICKWINKEL_PASSWORT.txt`. Beide hat Daniel; sie gehören nie in den Code oder in einen Chat.
2. Code ändern und `versionCode` um eins erhöhen, sonst installiert das Handy sie nicht als Update.
3. Unter „Actions“ den Lauf „Blickwinkel-Build“ öffnen und ganz unten das Artefakt „Blickwinkel“ laden (Anmeldung nötig, nach 14 Tagen weg). In der Zip-Datei steckt die APK.

## Umfang (seit 0.3, Vorbild: Funktionsliste der iPhone-App „Framed“ 2.0.1)
Alles selbst nachgebaut, **kein fremder Code, keine fremden Namen, Vorlagen oder Grafiken**. Kein Abo, alles frei.
- Kamera: Formate 3:4, 4:5, 1:1, 9:16 (aufgenommen wird immer 3:4, der Rest ist ein änderbarer Zuschnitt; die Suche bewertet schon das Format), Rahmen verschieben und mit zwei Fingern vergrößern, Selfie-Kamera, Profi-Regler (Helligkeit, ISO, Zeit), RAW als zweite Datei, falls das Handy es anbietet.
- Editor: 20 Filter, 24 Regler, Farbmischer für 8 Farben, Kurve, Effekte, Zuschnitt, Drehen, Spiegeln, 6 Rahmen, Datumsstempel. Das Original bleibt immer unverändert, gespeichert wird nur die Einstellungsliste (`Edit.encode`).
- Bibliothek: eigene Aufnahmen und importierte Fotos (Foto-Auswahl von Android, keine Speicher-Berechtigung nötig). Direkt zu Instagram.
- Bewusst nicht drin: Bearbeiten der RAW-Datei selbst, ProRAW (gibt es nur bei Apple).
- Selfie-Kamera: Blickachse der Lage wird umgedreht (`CameraEngine.poseAt`), Analysebild und gespeichertes Foto sind gespiegelt wie die Vorschau.

## Für Instagram (seit 0.4)
Daniels Ziel: richtig starke Fotos für Instagram, möglichst ohne Regler.
- **Reiter „Ideen“**: vier Versionen zum Antippen. `Composer.propose` sucht einen weiten und einen nahen Ausschnitt (im fotografierten Format, sonst 3:4; enge heißen seit 4.9 „Kino, näher“), `looksFor` wählt vier Filter passend zur Stimmung (`Look.traits`: Nacht, goldenes Licht, Himmel, Grün, Menschen, Stadt).
- **Insta-Knopf**: `PhotoStore.forInstagram` verkleinert auf 1080 Punkte Breite und schärft leicht nach (`sharpen`). „Speichern“ und „Teilen“ behalten die volle Größe.
- **Serie**: Beim Auslösen entstehen bis zu drei Bilder in höchstens 0,9 s, `bestShot` nimmt das beste, dessen Ausschnitt noch stimmt: bei Menschen zählt die Schärfe im Gesicht, und offene Augen gehen vor. Nur ein Bild bei Blitz, RAW und langer Belichtung.
- **Augen** (`Face.kt`): YuNet findet Gesichter, zwei Netze aus MediaPipe lesen die Lider. Der Wert ist auch bei Lachen, Brille und Blick nach unten hoch, darum vergleicht `blinks` jedes Gesicht nur mit seiner offensten Aufnahme derselben Serie. Bei Profil sagt es nichts. Gilt auch für die Auswahl nach „Allein“ (`rank`).
- **Filter „Aus Bild“** (`Palette.kt`): Farben eines beliebigen Bilds oder Bildschirmfotos übernehmen (Monge-Kantorowitsch in OkLab, selbst geschrieben; der Code der Autoren ist GPL und wurde nicht benutzt). Haut wird nur halb umgefärbt, Helligkeit zu 60 %. Abstand zur Vorlage auf 40 Fotos: ohne Filter 23,7, ähnlichster fertiger Filter 14,8, so 10,2. Messen mit `-Pfaces.dir=… -Pphotos.out=…`.
- **Tipps** (`tipFor`): Gegenlicht, tiefer gehen, näher ran, zurück, ruhig halten. Immer nur einer, bei gewählter Pose keiner.
- Filter-Auswahl prüfen: `gradle :composer:test --tests '*PhotoLab.insta' -Pinsta.dir=/fotos -Pphotos.out=/ergebnis`

## Galerie aufräumen (seit 0.6)
- **Nie zweimal dasselbe (seit 1.5, `Memory.kt`, Test `RepeatTest` mit nachgestellter Galerie):** Jedes entschiedene Bild wird am Inhalt wiedererkannt (`Print.id`). Genau gleiche Dateien werden zu einer Karte („5× auf dem Handy“) und zusammen entschieden. Taucht ein aussortiertes Bild als neue Datei wieder auf, wird es still vorgemerkt, ein behaltenes still behalten. Dasselbe Bild in anderer Qualität (`looksLike`) kommt ganz zum Schluss und mit Hinweis, nie ungefragt weg.
- **Doppelte (seit 1.6, `DoublesScreen.kt`, `Gallery.doubles`):** vergleicht in der ganzen Galerie alle Dateien gleicher Größe Byte für Byte. Eins bleibt (Favorit, dann Kamera-Album, Chat-Kopien nur zur Not), der Rest geht nach Androids Rückfrage in den Papierkorb, höchstens 1000 auf einmal.
- Nach Androids „erledigt“ wird nachgesehen (`Gallery.where`: in der Galerie, im Papierkorb oder weg). Was noch da ist, bleibt aussortiert.
- **Zurückgeholtes ist sicher:** Vor „Endgültig löschen“ und vor „Doppelte“ wird direkt nachgesehen. Was in der Samsung-Galerie zurückgeholt wurde, gilt als behalten. Zurückgeholtes, Favoriten und das, was bei „Doppelte“ übrig bleibt, werden nie von selbst aussortiert (`SPARED`).
- **„Fast gleich“** unter „Doppelte“ (`Series.kt`, `Gallery.closeOnes`, `SeriesBody`): Fotos, die höchstens zwei Minuten auseinander liegen und fast dasselbe zeigen, kommen als Serie dran. Verglichen werden 16 × 16 Helligkeiten ohne groben Verlauf plus Farbtöpfe, auch mit dem ersten Bild der Serie. An 213 Fotos: noch einmal abgedrückt erkannt in 97 %, Verschiedenes verwechselt in 0,8 % (messen mit `-Pseries.dir=…`). Vorgeschlagen wird das schärfste mit offenen Augen (`CameraEngine.best`), Favoriten bleiben immer. Auch hier wird nur vorgemerkt.
- „Ansehen“ neben dem Papierkorb-Knopf zeigt alles Aussortierte, Antippen holt es zurück.
Daniels Handy ist voll. Unten „Aufräumen“: `Gallery.kt` (Galerie lesen, Merkliste, Papierkorb), `Refresher.kt` (klein speichern), `CleanupScreen.kt` (Oberfläche), `CleanupRoute.kt` (Ablauf).
- Links wischen = vormerken, rechts = behalten (kommt nicht wieder). Fotos, Screenshots, Videos; Reihenfolge wählbar (größte, gemischt, neueste, älteste) und bleibt gespeichert. Vorgemerktes geht gesammelt per `createTrashRequest` in den Papierkorb, **frei wird der Platz erst durch „Endgültig löschen“** oder nach 30 Tagen.
- „Überarbeiten“: `Composer.freshen` schlägt vier Filter vor und selten einen Zuschnitt (höchstens 1,3-fach, nichts Erkanntes darf angeschnitten werden, aus, bis man ihn antippt). Prüfen: `PhotoLab.fresh` mit `-Pfresh.dir`.
- Gespeichert wird als HEIC (sonst JPEG), höchstens 4096 Punkte lang, mit Datum, Ort und Kameradaten, möglichst im selben Album. Die Datei wird wieder eingelesen und verglichen (`Refresher.same`).
- **Feste Regel von Daniel:** Ein Original darf nur weg, wenn er es ausdrücklich bestätigt (Haken im Dialog, danach die Rückfrage von Android). Die App löscht nie selbst fremde Dateien. Nicht `MANAGE_MEDIA` beantragen, das würde die Rückfrage abschalten.
- Verloren gehen beim Überarbeiten: das Video in Bewegungsfotos (die App warnt), das Favoriten-Herz und Ultra-HDR.

## Filter nach Motiv (seit 0.8)
Daniel: „Auto sieht immer gleich aus“, nicht jedes Bild soll nach Sommer aussehen. Vorher färbte Auto in allen sechs Stimmungen das Licht warm.
- `Composer.moodOf` erkennt mit der KI 13 Arten (Himmel, Wasser, Natur, Herbst, Schnee, trüber Tag, Nacht, Abendlicht, Menschen, Drinnen, Essen, Blumen, Unterwegs). `looksFor(mood, traits)` wählt vier Filter und stellt je nach Licht den passendsten nach vorne.
- **Reihenfolge seit 2.4 aus einem Blindvergleich:** 63 gewöhnliche Ausschnitte in je acht Fassungen, gemischt und ohne Namen angesehen. Fast immer gut: Leuchtend (95 %), Klar (74 %), Auto (59 %), Lecker (58 %). Meist schlecht auf Alltagsbildern: Pastell, Moody, Noir, Nachtfilm, Retro; die stehen weiter in der Liste, werden aber nicht mehr zuerst empfohlen. Gegenprobe an 36 anderen Bildern: erste Empfehlung gut 31 statt 18, schlecht 1 statt 5. Ein Bewerter, also ein Hinweis.
- `Look.AUTO` schaut nur auf Farben und Licht (`Look.traits`, `Look.autoGrade`), weil er auch ohne KI laufen muss. **Warm nur, wo das Licht warm war.**
- `Grade.neutral` rechnet den Farbstich des Lichts heraus (gelbe Lampen, blauer Schatten). Neue Filter: Klar, Frisch, Wald, Lecker.
- Prüfen: `PhotoLab.fresh` mit `-Pfresh.dir` zeigt Original, Auto und die vier Filter nebeneinander. Immer mit gemischten Fotos ansehen (drinnen, Nacht, Schnee, Essen, Haut).

## Was ein Foto schön macht (seit 1.2, gemessen)
Geprüft an 200 Fotos mit 17 000 Ausschnitten, die Menschen benotet haben (GAIC-Datensatz, nur zum Messen, nicht in der App). Zusammenhang mit der Note, 1 = perfekt:
Ausschnitt-Netz 0,78 · ruhiger Rand 0,50 · Motiv ganz drin 0,45 · Mitte 0,36 · Goldener Schnitt 0,34 · Drittelpunkt 0,18 · Linien allein etwa 0.
- Darum: Gold statt Drittel in `rate`, Abzug für unruhigen Rand mehr als verdoppelt (`EDGE`), Linien nur als kleiner Bonus. Die Gestaltungs-KI (`beauty`) vergleicht verschiedene Stellen, für den genauen Rahmen taugt sie kaum (0,17).
- Hilfslinien (Werkzeuge, merkt sich die Wahl): Goldener Schnitt, Spirale (dreht sich zum Motiv), Diagonalen, Drittel, aus. Ist der Ausschnitt bereit, zeichnen sich gefundene Linien kurz als dünne Striche ein und verschwinden wieder. Seit 2.4 gibt es im Bild **keine Pfeile** mehr: Daniel fand den Pfeil neben dem Rahmen komisch. Beim Führen gibt es nur Rahmen, Ring, Punkt und einen Satz Text; jede Zutat mehr muss sich rechtfertigen.

### 3.8: Runde mit sechs Prüfern

Sechs Prüfer sind die ganze App durchgegangen (Galerie, Editor, Kamera, mehrere Fotos, Algorithmus, Oberfläche), ein siebter danach die Korrekturen. Rund 60 Funde, alle behoben. Der schwerste steckte in einer Korrektur selbst: Bei gewähltem Format ließ sich der Ausschnitt nicht mehr verschieben.

Gemessen wurde blind an gewöhnlichen Fotos, von einem Bewerter („besser“ = neue Fassung):

| Idee | besser | schlechter | gleich | Entscheidung |
|---|---|---|---|---|
| Fernblick nachrücken: der enge Ausschnitt wird am Ende noch fein verschoben (Note des Netzes: 40 besser, 5 schlechter) | 17 | 4 | – | **behalten**, dazu 4 neue gute |
| Fernblick auf gleichmäßigem Raster, mit verschiedenen Stellen in der engeren Wahl (nur Note des Netzes) | 92 | 93 | – | verworfen |
| Nur die verschiedenen Stellen in der engeren Wahl (nur Note) | 23 | 33 | – | verworfen |
| Sechs statt vier Kandidaten in der engeren Wahl (nur Note) | 1 | 4 | – | verworfen |
| Im Foto suchen: Quadrat innerhalb des Fundes | 8 | 12 | – | verworfen |
| Im Foto suchen: die KI wählt, auf welcher Seite Luft dazukommt | 4 | 3 | 6 | verworfen, kein klarer Gewinn, kostet Zeit |
| Dunkle Fotos vor der Suche aufhellen (85 sehr dunkle, 15 anders) | 1 | 3 | 11 | verworfen |
| Große Motive genau mittig zur Wahl stellen | 4 | 4 | 8 | verworfen |
| Gegenstände und Essen halten den Blick in die 16 Kacheln nicht mehr auf | 0 | 0 | 1 | verworfen, ändert 1 von 225 Fotos |

- **Schlussprobe:** 3.7 gegen 3.8 an 225 nie benutzten Fotos, blind: 46 Ausschnitte sind anders, 15 besser, 5 schlechter, 26 gleich, dazu 3 neue brauchbare. Die Durchschnittsnote (0 bis 4) der geänderten steigt von 3,20 auf 3,47.
- **Behoben in der Erkennung:** Verdächtige Funde (`Models.believe`) werden je Art geprüft. Vorher konnte falsches Essen im Bild einen echten Vogel daneben mit aussortieren.

### 3.9: Beste Momente, Wonach suchen, schnellere Schätze

Alles blind an gewöhnlichen Fotos und Videos, von einem Bewerter.

- **Beste Momente** gegen das Bild aus der Mitte des Videos, 22 verwackelte Alltagsvideos: 9 besser, 3 schlechter, 10 gleich. Das einzige durchweg unscharfe Video hatte höchstens 0,11, das nächste 0,28, darum gilt `LEAST` = 0,15.
- **„Mensch und Tier“ prüft nach** (`Models.alive`): Das Lebendige muss auf zwei von drei vergrößerten Ausschnitten noch zu erkennen sein. Gegenprobe an 46 Funden aus unbenutzten Fotos: 33 bleiben, davon 27 echt, eine Blüte, der Rest Statuen und gemalte Menschen. Von den 13 abgelehnten waren höchstens drei echt (ein Käfer, zwei Leute im Dunkeln).
- Verworfen: Lebendiges muss mindestens 20 % des Bildes füllen (ändert 1 von 22). An „Alles“ ändert sich nichts, dort fehlten Mensch oder Tier nur in 1 von 63 Fotos.
- **Schätze schneller.** Vorher bekam jedes Foto die gründliche Suche, rund 30 in der Minute. Jetzt sieht `Composer.glance` erst kurz auf das Vorschaubild, und die besten Aussichten werden zuerst gründlich durchsucht (`Dig`). Auf dem Testrechner, der fast genau so schnell ist wie das Handy: gründlich 1,7 statt 2,2 s, kurz 0,14 s. Gerechnet sind das rund 200 angesehene Fotos in der Minute statt 30. Bis auch das letzte lohnende gründlich durchsucht ist, bleibt es insgesamt etwa doppelt so schnell.
- **Was das kostet:** An 450 Fotos (225 zum Einstellen, 225 unbenutzt) bleiben 50 von 55 Schätzen, an den unbenutzten allein 27 von 31. Unter den 20 % mit den besten Aussichten stecken zwei Drittel aller Schätze.

| Idee | Schätze behalten | Entscheidung |
|---|---|---|
| Kurzer Blick: neun mittlere Ausschnitte, davon die zwei besten auf Schönheit, 6 von 10 Fotos kommen weiter | 53 von 55 | **behalten** |
| Kurzer Blick mit 14 Ausschnitten und strenger Schwelle, ein Drittel kommt weiter | 23 von 24, unbenutzt nur 24 von 31 | verworfen |
| 30 Ausschnitte oder eine gelernte Gewichtung aus 14 Werten | nicht besser | verworfen |
| Kein dritter Blick aus nächster Nähe (`detect(quick)`) und ein Blick statt vier nach Dingen (`spot(quick)`) | 52 von 55 | **behalten**, nur bei den Schätzen |
| Auch die neun Kacheln weglassen | 23 von 24, zwei deutlich schwächer | verworfen |
| Acht statt zwölf in der engeren Wahl | 19 von 20, verlor einen der stärksten | verworfen |

- **Ein Prüfer** fand acht Fehler in der neuen Schatzsuche und beim Filmen, alle behoben. Der schwerste: „Anhalten“ konnte ausgerechnet das beste wartende Foto für immer als leer abhaken.

### 4.0: Symmetrisches genau in die Mitte, Ausflüge

Von einem Bewerter, linke und rechte Fassung gemischt. Ganz blind ist das hier nicht: Welche Fassung mittiger steht, sieht man.

- **Spiegelachse** (`Symmetry`): Beim Durchsehen der ersten Vorschläge an 225 gewöhnlichen Fotos fiel auf, dass Altäre, Laternen, Giebel und Schilder oft knapp neben der Mitte standen. Jetzt vergleicht die App die Kantenrichtungen links und rechts und rückt den Rahmen genau auf die Achse, wenn beide Hälften klar zusammenpassen (`ALIKE` 0,8 und `CLEAR` 0,1). Köpfe, Schrift und das Motiv selbst dürfen dabei nicht angeschnitten werden.
- Zum Einstellen, 450 Fotos: 48 Rahmen anders, davon 29 besser, 2 schlechter, 17 gleich.
- Schlussprobe mit der fertigen Fassung an 301 Fotos, die dafür unbenutzt waren: 15 Rahmen anders, davon 7 besser, 1 schlechter, 7 gleich. Es betrifft also nur etwa jedes zwanzigste Foto.
- Beim Bearbeiten fertiger Fotos (`propose`, `fit`) wird nur verschoben, nie enger gemacht. An 225 Fotos ändert das bei `propose` 7 Rahmen: 2 besser, 1 schlechter, 4 gleich. Schadet nicht, bringt dort aber wenig; `fit` ist nicht eigens gemessen.
- **Ausflüge:** `VARIETY` 0,8 mischt in sechs zusammengestellten Alben (64 bis 105 Fotos, mit künstlichen Serien) besser als 0, ohne schwächere Bilder zu nehmen; 1,6 ändert kaum noch etwas. Nur mit dem Auge beurteilt, echte Alben fehlten. Dauer auf dem Testrechner rund 0,08 s je Foto, ohne das Laden aus der Galerie.

### 4.1: Die Endrunde hat neu gelernt

- **Woran es lag:** Aus allen Kandidaten hätten Bewerter im Schnitt einen mit Note 4,1 gewählt, die App traf 3,5. Gute Ausschnitte waren also da, nur stand der falsche vorn: oft das halbe Bild ein wenig enger, ohne klares Motiv.
- **Gelernt an eigenen Noten:** 565 gewöhnliche Szenen (PD12M, Poly Haven) mit 5300 von Agenten benoteten Ausschnitten, darunter 2078 aus der echten Endrunde der App. Straßenbilder von Panoramax dienten nur zum Messen. Zwei Bewerter stimmen je Szene zu 0,85 überein.
- **Drei Teile** (`Composer.ranks`): `pick.bin` auf den vorhandenen Merkmalen von `taste.onnx` (kostet keine Zeit), `place.onnx` auf den Innenwerten von OWL-ViT, dazu wie bisher Zuschnitt-Netz, Gestaltung und Regeln. `place` schickt außerdem bis zu sechs eigene Ausschnitte in die Endrunde. `score` und `taste` bleiben unverändert, denn an ihnen hängen Grenzen in Schätzen, Fernblick und Tour.
- In der Kreuzprobe steigt die Übereinstimmung mit den Bewertern je Szene von 0,36 auf 0,56.
- **Schlussprobe** mit der ganzen Suche an 240 frischen Szenen, blind, jedes Paar von zwei Bewertern: 134 fast gleich, 106 anders, davon **62 besser, 34 schlechter, 10 gleich**. Note 3,37 statt 3,12, in allen Größen besser.
- Der erste Versuch gab kleinen Ausschnitten einen Bonus und gewann nur 61 zu 50: Unter einem Viertel der Breite kamen Schornsteine und Dachecken. Ohne Bonus bleibt das Verhältnis klein/mittel/groß fast wie vorher (30/42/168 statt 29/50/161).
- **Schneller:** Die Gestaltungs-KI (mit Abstand die langsamste) sieht nur noch die zwölf Besten statt achtzehn bis zwanzig, davon zuerst sechs verschiedene. In 60 Szenen blieb der erste Vorschlag immer derselbe.
- **Grenzen vor der Auswahl** (`good` in `Composer.suggest`): Bei Schätzen, „Suche im Foto“ und dem zweiten Blick zählt weiter die alte Note. Wer sie nicht schafft, darf keinen ähnlichen Ausschnitt verdrängen, sonst bliebe am Ende nichts. An 80 Szenen gegen 4.0: Schätze 4 statt 5, Funde im Foto 52 statt 50, zweiter Blick 26 statt 24.
- Verworfen: Feinschliff von Hand mit `place` und `pick` gewichtet (51 besser, 42 schlechter, an 96 Szenen kein Beweis), SigLIP 2 Base (zehnmal so groß, nicht besser), TinyCLIP 40M, die letzten Schichten von TinyCLIP nachlernen, die Umgebung des Ausschnitts mit ansehen, Tiefen-Merkmale, eine Strafe für Ausschnitte ohne Motiv.

### 4.2: Der Feinschliff ist gelernt

- **Woran es lag:** Der letzte Schritt (Rahmen etwas schieben, enger, weiter) folgte dem Zuschnitt-Netz und ein paar Regeln. Bewerter störte an den Ergebnissen am häufigsten, dass etwas am Rand angeschnitten war: Spitzen, Köpfe, Autofronten, halbe Schilder.
- **Gelernt an eigenen Noten:** 321 gewöhnliche Szenen (PD12M), je neun feine Fassungen desselben Ausschnitts, von Agenten benotet (55 Szenen doppelt, Übereinstimmung 0,93). Der beste von neun hat im Schnitt 4,59, der alte Feinschliff traf 3,86, der neue in der Kreuzprobe **4,18**.
- **`fit.onnx`** ist `place.onnx`, an diesen Szenen weiter gelernt. Dazu kommen Zuschnitt-Netz, Geschmack, Regeln und drei einfache Größen: Wie viel vom Interessanten ist drin, wie weit wird geschoben, wird ein anderes Motiv halbiert (`FIT_…` in `Composer.polish`). Er vergleicht rund 340 Fassungen, der Geschmack sieht nur die besten 16.
- **Schlussprobe** mit der ganzen Suche an 122 frischen Szenen, blind, jedes Paar von zwei Bewertern: 27 fast gleich, 95 anders, davon **51 besser, 26 schlechter, 18 gleich**. Note 3,34 statt 3,16.
- **Suche schneller:** `place` benotete jede Stelle im Raster und brauchte dafür ein Fünftel der ganzen Suche, dadurch war 4.1 langsamer als 4.0 (die Angabe „Schneller“ bei 4.1 stimmt nur für die Gestaltungs-KI allein). Jetzt schaut es erst auf jede zweite Stelle und dann nur rund um die besten genauer. In 62 Szenen blieb der erste Vorschlag 56-mal gleich oder fast gleich, die übrigen sechs waren im Ganzen gleich gut.

### 4.3: „Näher“ und „Weiter weg“, und was nichts gebracht hat

Neue Notensammlung: 238 gewöhnliche Szenen (PD12M), je neun Ausschnitte **aus der Endrunde**, von Agenten benotet (38 Szenen doppelt, Übereinstimmung 0,84). Die App wählt im Schnitt 3,60, der beste der neun hat 4,05. Alles Folgende ist daran gemessen.

- **Näher / Weiter weg:** Beim Führen und am Ziel holt ein Tipp denselben Vorschlag enger oder mit mehr drumherum. Das ist kein bloßes Zoomen, sondern der beste passende Ausschnitt aus der Endrunde, kostet also keine Rechenzeit. Blind an 56 Szenen (zwei Runden, je zwei Bewerter): Einen engeren gibt es in drei von vier Vorschlägen, einen weiteren in jedem zweiten. Im Schnitt sind sie schwächer als der gezeigte, aber in **knapp einem Drittel der Szenen ist einer davon besser**. Nimmt man immer den besten der drei, steigt die Note um 0,13, und starke Fotos (ab 4) werden 24 statt 17. Den Nachbarn auch noch den Feinschliff zu geben, änderte nichts.
- **Lernt mit (`Habit`, `Likes`, Einstellungen → „Wie nah ran“):** Die App merkt sich, welche Vorschläge fotografiert und welche übersprungen werden, und lernt daraus genau eine Zahl: wie nah man es mag. Alles bleibt auf dem Handy, „Vergessen“ löscht es, „Weit“, „Normal“ und „Nah“ stellen es fest ein.
  - **Warum nur eine Zahl:** Nachgespielt an den 238 benoteten Szenen mit erfundenen Nutzern. Wer es nah mag, bekommt nach zehn Fotos schon etwa die Hälfte dessen, was überhaupt zu lernen ist, wer keine Vorliebe hat, verliert nichts. Vorlieben für bestimmte Inhalte ließen sich auch aus 160 Fotos nicht lernen.
  - **Wie weit es gehen darf:** „Nah“ (8) macht den Rahmen ein Viertel enger bei gleicher Note (3,61 statt 3,60), „Weit“ (−6) kostet 0,06. Gelerntes bleibt zwischen −4 und 6. Mit der ganzen Suche an 31 Szenen nachgesehen: „Nah“ ändert 11 erste Vorschläge (mittlere Breite 0,56 statt 0,68), „Weit“ 10 (0,77). Gilt nur für die Kamera, nicht für „Schätze“ und „Im Foto suchen“.
  - **Nicht gelernt wird** aus eigenen Rahmen, von Hand geänderten Vorschlägen, unterwegs ausgelösten Fotos, Vorbildern und wenn nur ein Vorschlag zu sehen war.
- **Verworfen, erst schleifen, dann wählen:** An 113 Szenen sah es gut aus (24 besser, 16 schlechter), an 337 weiteren nicht mehr: 125 verschieden, davon 48 besser, 52 schlechter, 25 gleich.
- **Verworfen, Endrunde neu lernen:** Gewichte neu bestimmt, `pick` und `place` mit den neuen Noten weiter gelernt, `fit` als Stimme dazu, Vorteil für Enges, Abzug für halbe Motive, jeden Finalisten auch gespiegelt, enger und weiter ansehen. Der größte Gewinn war 0,04, das meiste lag unter 0,02. Mit dem, was die Netze heute sehen, ist die Endrunde ausgereizt.
- **Verworfen, die drei Vorschläge absichtlich mischen** (zweiter enger, dritter weiter, oder möglichst unähnlich): Der beste der drei gewinnt höchstens 0,016.
- **App 40 MB kleiner:** Zwölf Netze speichern ihre Gewichte mit halber Genauigkeit und wandeln sie beim Laden um. Gerechnet wird wie vorher, das Laden dauert gleich lang. In 21 von 23 Szenen blieb der erste Vorschlag gleich, die zwei anderen waren Gleichstände. `spot`, `depth` und `taste` bleiben, wie sie sind: Sie rechnen mit 8 Bit, dort kippt schon die kleinste Änderung Rundungen, und neun von 23 Szenen bekamen einen anderen Vorschlag.

### 4.4: Die Vorschläge zum Aussuchen

- **Sieht die App zu wenig, oder greift sie daneben?** Für 120 gewöhnliche Szenen haben acht Agenten als Fotografen selbst zugeschnitten, andere haben alles blind benotet (aus 4.1). In 35 davon nachgesehen, was heute in der Endrunde steht: Der beste benotete Ausschnitt ist in 27 Szenen dabei, der beste erreichbare hat im Schnitt 3,86 von möglichen 4,03. Gewählt wird im Schnitt einer mit 3,49. **Es fehlt also kaum am Sehen, sondern am Auswählen**, und dort war mit den heutigen Netzen nichts mehr zu holen (siehe 4.3). (Ein Teil des Abstands ist Zufall: Der beste von zwölf hat immer auch Glück beim Benoten.)
- **Darum die kleinen Bilder:** An den 238 benoteten Szenen aus 4.3 bekommt der erste Vorschlag im Schnitt 3,60, der beste der drei 3,83. Ein Foto, das man posten würde (ab 4), ist in 60 statt 39 von 100 Szenen dabei. Ohne Glück gerechnet (ein Bewerter wählt, ein anderer benotet, 38 Szenen) bleiben +0,12. Ein vierter oder fünfter Vorschlag bringt fast nichts mehr (3,86 und 3,87). Bisher musste man sie blind nacheinander durchtippen („Anderer Vorschlag 1/4“), jetzt sieht man alle auf einmal. Die Bilder entstehen aus dem Sucherbild der Suche und kosten ein paar Millisekunden; der Fernblick kommt nach, sobald er fertig ist.

**Von einem zweiten Prüfer gefunden und behoben (4.4):** Weg- und Zurückwechseln beim Nachtfoto ließ den Sucher schwarz; „im Kasten“ stand da, bevor das Foto fertig war; das Nachtfoto wartete nicht auf Schärfe und Helligkeit; eigene Helligkeit wurde übergangen; ein vergessener Blitz verhinderte Nacht-Selfies; mehrmals „Neu suchen“ ließ das schon Fotografierte vergessen (jetzt 40 statt 12 gemerkte Stellen). Die kleinen Bilder bleiben auch stehen, wenn der Rahmen schon sitzt. Der echte Nachtmodus ließ sich hier nicht testen, der Emulator hat keinen.

**KI schneller laden, gemessen und gelassen (4.4):** Alle zwölf Netze der Suche laden auf dem Rechner nacheinander in 1,0 Sekunden, das größte (`spot.onnx`) braucht davon ein Viertel. Zwei gleichzeitig: 0,8, vier: 0,7 Sekunden, dafür mit mehr Speicher auf einmal. Zu wenig Gewinn für das Risiko.

**Schneller hinein (4.4):** Langes Drücken aufs App-Symbol bietet Selfie, Posen und Aufräumen (`res/xml/shortcuts.xml`, `Door` in `MainActivity.kt`). Fragt Android nach einer Kamera (`STILL_IMAGE_CAMERA`), steht Blickwinkel mit zur Wahl. In den Einstellungen steht, wie der Doppeldruck auf die Seitentaste die App startet. Auf Daniels Handy noch nicht ausprobiert.

## Bearbeiten: Putzen, Suchen, Collage (seit 1.8)
- **Putzen:** Mit dem Finger über Störendes malen, beim Loslassen ist es weg. `Eraser` rechnet nur rund um die Stelle, höchstens 35 % des Bildes. Die neu gemalten Stücke liegen in `files/geputzt/<Foto>/` (`PatchStore`), das Original bleibt unberührt.
- **Leute antippen (seit 1.9):** `Bystanders` markiert Leute im Hintergrund, ein Tipp oder „Alle … weg“ putzt sie weg. Wer groß im Bild ist, ihn berührt, auf einem Tier oder Fahrrad sitzt oder in einer Menge steht, wird nie markiert. Gesucht wird erst, wenn man „Putzen“ öffnet, dafür mit dem größeren Netz und 14 Blicken (`PeopleFinder`).
- **Als Video (seit 1.9, seit 2.2 unter „Mehr daraus“):** `Reel` ist das Drehbuch (ganzes Bild, Stift zeichnet den Ausschnitt, Fahrt hinein, Filter wischt darüber, rund sechs Sekunden), `ReelMaker` zeichnet und schreibt 1080 × 1920 mit 30 Bildern als H.264 mit den Bausteinen von Android. Gespeichert nach `Movies/Blickwinkel`. Ohne Zuschnitt gibt es nur den Filterwisch.
- **3D-Bewegung (seit 2.0):** `Relief` legt ein Netz aus 48 × 64 Feldern über das fertige Foto und verschiebt die Knoten je nach Nähe (Tiefenkarte wie bei der Unschärfe, gerechnet erst beim Antippen). Das Motiv ist der Drehpunkt und bleibt fast stehen. Fünf Sekunden, Anfang = Ende, läuft also als Schleife. Nahes wird vorher etwas verbreitert und geglättet, damit sich der Hintergrund daneben dehnt und nicht der Mensch. `Film` ist die gemeinsame Grundlage beider Videos samt Speichern.
- **Schätze (seit 2.1, Fotos → „Schätze suchen“):** Schaut kurz über alle Fotos der Galerie, durchsucht zwischendurch immer das vielversprechendste gründlich und zeigt nur starke Ausschnitte, fertig mit Filter und mit dem ganzen Foto in der Ecke. Antippen öffnet den Editor, das Original bleibt unangetastet, gespeichert wird nur von Hand. Lange drücken = nicht mehr zeigen. Läuft, solange die Seite offen ist, und macht nur Pause, wenn das Handy zu warm wird. Jedes Foto wird nur einmal angesehen und höchstens einmal durchsucht (`schaetze.txt`, eine Zeile je Foto, nach dem kurzen Blick mit seiner Note, übersteht Neustart und Abbruch). Screenshots, eigene Aufnahmen und Fotos unter 2400 Punkten bleiben draußen, von mehreren Fotos innerhalb von zwei Minuten zählt nur das beste, und nach einem Fund oder zwei Fehlversuchen werden die übrigen übersprungen. Bilder ohne Aufnahmezeit gelten nie als derselbe Augenblick.
- **Aus Schätzen etwas machen (seit 4.7):** Oben auf der Seite steht der „Fund des Tages“, darunter „Fertige Reihen“ (`Shelves.of`, alles nachgerechnet, nichts gespeichert): „Deine Auswahl“, „Um diese Zeit, früher“, Themen (Bei Nacht, Goldenes Licht, Am Wasser, Gebaut, Tiere …), Ausflüge und Farben. Eine Reihe braucht mindestens vier Funde. Darin ist das Beste schon angekreuzt, daraus wird mit einem Tipp Karussell, Video, Collage, Feed, oder alle werden gespeichert. Im Video „Aufdecken“ (`RevealFilm`) ist jedes alte Foto erst ganz zu sehen, dann fährt die Kamera in den Schatz hinein. „Durchsehen“ zeigt Funde einzeln: rechts behalten (landet in „Deine Auswahl“), links weg (nur der Vorschlag, nie das Foto). Sortieren nach Güte, Farbe, neu, alt. Die kleinen Bilder liegen im Zwischenspeicher der App (`cacheDir/schaetze`, höchstens 60 MB). `schaetze.txt` hat dafür neue Zeilenarten (`+`/`-` behalten oder doch nicht, `x`/`o` versteckt oder wieder da, `!` Grenze), alte Dateien bleiben gültig.
- **Galeriefotos gerade (seit 2.1):** Beim Hereinholen und bei den Schätzen wird die Schieflage aus dem Bild gelesen, wenn sie eindeutig ist. Abschaltbar mit „Gerade“. „Überarbeiten“ beim Aufräumen rückt bewusst nichts gerade, weil dort das Original ersetzt werden kann.
- **Schrift dahinter (seit 2.2, „Mehr daraus“):** Ein Wort steht hinter dem Motiv, wie auf einem Zeitschriften-Titel. `Caption` nimmt die Tiefenkarte, sucht die Lücke zwischen vorn und hinten und dann den besten Platz: groß, ruhiger Grund, das Motiv ragt hinein, Anfang und Ende bleiben lesbar. Drei Schriften, drei Farben, mit dem Finger verschiebbar. Vorgabe ist der Monat des Fotos.
- **Stimmung (seit 2.3, unter „Effekte“):** Nebel, Schnee und Sonnenstrahlen (`Weather.kt`) rechnen mit der Tiefenkarte: Nebel liegt hinten dichter, Flocken fallen auch hinter dem Motiv, Strahlen fressen helle Stellen nicht aus. Kommt **nach** dem Filter, sonst macht Auto aus dem Nebel einen hellen Fleck.
- **Nur Motiv farbig (seit 2.3, unter „Effekte“):** Der Rest wird schwarz-weiß (`Splash`). Erscheint nur, wenn ein Motiv zwischen 1 % und 70 % der Fläche gefunden wurde. Die Motivkarte steht mit in der Tiefendatei, alte Dateien werden beim Öffnen neu berechnet.
- **Doppelbelichtung (seit 3.6, „Mehr daraus“):** Ein zweites Foto scheint in der Silhouette des Motivs durch (`DoubleExposure`, `DoubleScreen.kt`). Licht addiert sich wie auf Film: dunkle Haare und Jacken zeigen das zweite Foto, helle Haut bleibt hell. Weißer oder schwarzer Grund oder das Foto selbst, Stärke, schieben und zoomen. Ohne klares Motiv sagt die App das und geht zurück. Ganz helle Kleidung nimmt wenig vom zweiten Foto an.
- **Karussell (seit 2.2, „Mehr daraus“):** `Carousel` schneidet das ganze Foto in 2 bis 4 Seiten im Format 3:4 (bis 4.8: 4:5). „Nahtlos“ legt keine Naht durch ein Motiv, „Näher ran“ fährt in drei Seiten auf den besten Fund zu. Gespeichert als einzelne Bilder, geteilt alle zusammen in der richtigen Reihenfolge.
- **Im Foto suchen:** `Composer.finds` sucht in einem fertigen Foto wie sonst durch die Kamera und legt bis zu drei Funde unter „Ideen“. Querformat wird in drei hohen Fenstern abgesucht.
- **Feed planen (seit 3.5, Fotos → „Mehrere Fotos“ → „Feed“):** Zwei bis neun Fotos wie im Profil, drei pro Reihe, 3:4 aus der Mitte. `Feed.looks` stimmt ab, welche Filter zu den meisten passen (Auto steht vorn), „Gleich hell“ zieht die Helligkeit halb zur Mitte (nach oben höchstens 0,15, damit nichts ausbrennt), „Mischen“ (`Feed.mix`) legt Ähnliches auseinander. Zwei antippen = tauschen. Gespeichert wird das letzte zuerst, denn in dieser Reihenfolge muss man posten. Die Bearbeitungen in der Bibliothek bleiben unberührt.
- **Kurzfilm (seit 4.4, Fotos → „Kurzfilm“):** Aus ein bis zehn Videos wird ein Reel, hochkant, etwa 8 bis 30 Sekunden (aus einem kurzen Video wird es kürzer). „Ruhig“ zeigt jede Stelle knapp drei Sekunden, „Zügig“ gut anderthalb. Stellen antippen = weglassen oder wieder dazu, ein Filter für alle, auf Wunsch mit Originalton. Die Videos laufen in der Reihenfolge der Aufnahme; steht sie nicht in allen, in der des Antippens. Die Originale bleiben unberührt.
  - **Suchen (`Cutter.scan`, `takes`):** Achtmal je Sekunde ein kleines Bild, zusammen höchstens 120 Sekunden, lange Videos nur in Stücken. Verwackeltes, Dunkles, Unscharfes, schnelle Schwenks und Schnitte im Video fallen weg. Höchstens 24 Stellen sieht sich die KI an, am Anfang und am Ende, denn oft läuft jemand hinaus. Aus jedem Video kommt die beste, dann der Rest, möglichst verschieden.
  - **Glätten (`Steady`):** `LongShot` misst die Bewegung von Bild zu Bild. Am liebsten steht die Kamera danach ganz, sonst gleitet sie; höchstens 16 % enger. Am Ende wird nachgemessen: Zittert es geglättet mehr als vorher (Fischschwarm, jemand füllt das Bild), bleibt es, wie es war. Hat das Video weniger Bilder je Sekunde als der Film, fährt der Ausschnitt zwischen den Bildern weiter, sonst ruckelt jeder Schwenk.
  - **Ausschnitt (`Star`, `Follow`):** folgt einem Menschen oder Tier, das ganz zu sehen ist, am liebsten mit Gesicht, und bewegt sich nur, wenn es sonst hinausliefe. Über dem Kopf bleibt Luft.
  - **Schreiben:** ein Bild nach dem anderen in voller Größe vom Dekoder in den Encoder, 1080 × 1920. Die Vorschau hält nur kleine JPEGs.
  - **HDR (`Glow`, `Toning.of(glow)`):** Das S25 filmt ab Werk in HDR (HLG). Die App bittet den Dekoder um ein normales Bild; kann er das nicht, rechnet sie selbst um, auch PQ (HDR10). Papierweiß landet fast oben, Helleres läuft weich aus. Liefert der Dekoder nichts Brauchbares, wird es mit zehn Bit und dann mit dem Software-Dekoder versucht (`Way`).
  - **Ton (`SoundTape`):** Stücke schließen lückenlos an. Vorher lag jedes nach seiner gerundeten Zeit, das ließ 10 bis 15 Mal je Sekunde einen Wert frei und hätte geknistert (vom zweiten Prüfer gefunden).
  - **Wenn etwas schiefgeht:** Eine Stelle, die sich nicht schneiden lässt, fällt weg, der Rest bleibt. Welcher Dekoder läuft, welches Bildformat er liefert und jeder Fehler stehen im Bericht (Einstellungen → „Bericht teilen“). Derselbe Film landet nicht zweimal in der Galerie, auch nach „Zügig“ und zurück.
  - Zeitlupen laufen in normalem Tempo, falls Samsung sie nur per Zusatzangabe verlangsamt (ungeprüft).
  - Geprüft mit 28 freien Videos (nicht im Repo) neben einer Zufallsauswahl, angesehen nur von einem Agenten, nicht blind benotet. Der Zufall traf schwarze Bilder, leeren Himmel, angeschnittene Leute und dreimal dasselbe, die Auswahl kaum noch. In 48 von 59 Stellen ist es ruhiger als ungeglättet (Zittern im Mittel 3,5 statt 6,5 Punkte bei 1080 Breite, Zufall 10,8). Schwach: Tiere, die breiter sind als der Ausschnitt (dem Bullen fehlt der Kopf), Köpfe, die schon im Video fehlen, sehr wilde Handvideos und Videos mit nur 12 Bildern je Sekunde. **Im Emulator geprüft (Android 14, echter Dekoder und Encoder):** hochkant gefilmt mit Ton, 24 Bilder mit vollem Farbumfang, HDR (HLG, 10 Bit). Lage und Farben stimmen mit der Quelle überein (höchstens zwei Stufen daneben), HDR mit der Umrechnung von ffmpeg, der Ton zu 99,7 % mit dem Original, 43 ms später. **Nicht geprüft:** auf dem S25, und wie lange es dort dauert.
- **Langzeit (seit 3.7, Fotos → „Langzeit“):** Aus höchstens zehn Sekunden Video wird ein Foto, aus der Hand. `LongShot.of` legt bis zu 120 kleine Bilder aufeinander (Lucas-Kanade: Größe, Drehung, Verschiebung, Helligkeit; was sich bewegt, zählt dabei kaum), `Stack` rechnet dann in voller Größe, ein Bild nach dem anderen. „Seidig“ = Mittel im Licht, nicht in den Bildzahlen. „Lichtspuren“ = das Hellste, aber nur, wo es deutlich über dem Mittel liegt; nimmt auch die ausgelassenen Bilder, sonst werden es Punkte. „Ohne Leute“ = nur, was an der Stelle meistens zu sehen war. Filmt über die Kamera-App des Handys, das Video wird danach gelöscht. Das Ergebnis liegt wie eine Aufnahme unter „Fotos“ und öffnet sich im Editor.
  - Geprüft mit gemalten Szenen und mit zwei freien Videos (Platz mit Leuten, Raum) samt künstlichem Handwackeln: 100 von 100 und 96 von 96 Bildern passten, durchlaufende Leute sind weg, wer lange steht, bleibt als Schatten. Leerer Asphalt lässt sich nicht ausrichten, dann sagt die App Bescheid. **Nicht geprüft:** echtes Wasser, echte Autolichter, das Lesen der Videos auf dem Handy und wie lange es dort dauert.
- **Bewegungsbild (seit 4.2, Fotos → „Bewegungsbild“ oder Kamera → Werkzeuge → „Bewegung“):** Aus einem kurzen Video wird ein Foto, auf dem dieselbe Figur mehrmals zu sehen ist, etwa ein ganzer Sprung. „Wenige“ = bis 3, „Mittel“ = bis 5, „Viele“ = bis 9. `LongShot` richtet die Bilder aus, `MotionShot` sucht mit 480 Punkten Kantenlänge, was sich vom Hintergrund abhebt, und wählt Stellen, die nebeneinander passen. Ein echtes Einzelbild bleibt der Untergrund, die anderen Figuren kommen weich ausgeschnitten dazu, die spätere vorn. In Groß (höchstens 2880) werden nur die nötigen Bilder geholt.
  - Klappt es nicht, sagt die App, warum: zu kurz, Kamera bewegt, nichts bewegt sich, bleibt auf der Stelle, alles bewegt sich.
  - Geprüft mit rund 50 freien Videos (nicht im Repo). Sehr gut: Skater, Scooter-Sprung, Rollschuhe, Ball, Hochsprung. Schlecht: ein Hund ganz nah (verschmilzt zum Doppelhund), Leute dicht nebeneinander (zählen als eine Figur), Kleidung in der Farbe des Hintergrunds. **Nicht geprüft:** das Lesen der Videos auf dem Handy und wie lange es dort dauert.
- **Lebendes Foto (seit 4.3, Fotos → „Bewegungsbild | Lebendes Foto“):** Aus einem kurzen Video wird ein Foto, auf dem sich nur eine Stelle bewegt, endlos: Wasser, Flamme, Fahne, Haare. `LongShot` richtet die Bilder aus, `LivingShot` sucht das ruhigste Standbild, die Stelle, die sich gleichmäßig bewegt, und den Schnitt, an dem Anfang und Ende am besten passen; dort wird übergeblendet. Die Stelle ist gelb und lässt sich mit dem Finger ändern. „Endlos“ oder „Hin und zurück“, gespeichert als Video.
  - Klappt es nicht, sagt die App, warum. Schwenks und unregelmäßige Bewegung gehen nicht, von langen Videos zählen vier Sekunden aus der Mitte.
  - Geprüft mit 23 freien Videos (nicht im Repo): zwölf gingen, elf wurden zu Recht abgelehnt. Außerhalb der Stelle ist jeder Punkt gleich dem Standbild. Der Übergang kann kurz doppelt wirken (Laub, dünne Fäden, Schweif), dann hilft „Hin und zurück“. **Nicht geprüft:** echtes Wasser und Feuer, das Lesen und Schreiben der Videos auf dem Handy und wie lange es dort dauert.
- **Nachtfoto (seit 4.4, Kamera → Werkzeuge, nur wenn das Handy es anbietet, von Haus aus aus):** Ist es dunkel (`nightly`: Belichtungszeit mal ISO), entsteht das Foto mit dem Nachtmodus des Handys (`camera-extensions`, 75 KB, keine neuen Rechte). Der läuft nur mit Vorschau und Foto, nicht mit der Bildersuche. Darum schaltet `CameraEngine.nightShot` die Kamera erst beim Auslösen um, stellt denselben Zoom ein, nimmt **ein** Foto auf („Halt still, ich sammle Licht …“) und schaltet zurück. Reicht der Zoom des Nachtmodus nicht oder antwortet er nicht in zwölf Sekunden, gibt es ein ganz normales Foto. Blitz, RAW und Profi-Werte gehen vor. Ob es geklappt hat, steht im Fehlerbericht. **Der Nachtmodus selbst lässt sich nur auf dem Handy prüfen**, der Emulator hat keinen.
- **Goldenes Licht (seit 3.7, Kamera → Werkzeuge):** Wann es heute und in den nächsten Tagen golden und blau wird, wo die Sonne dann steht, als Bahn gezeichnet. `Sun` rechnet nach den Formeln der NOAA, ohne Internet; Grenzen wie üblich: golden von −4° bis 6°, blau von −6° bis −4°. Der Ort ist eine Stadt aus einer Liste (vorgewählt nach der Zeitzone), damit die App nicht nach dem Standort fragt.
- **Karussell aus mehreren Fotos (seit 3.8, unter „Fotos“ eins lange drücken, dann „Auswahl“):** zwei bis zehn Fotos im selben Seitenverhältnis (4:5, 3:4, 1:1 oder quer 4:3). `Composer.fit` sucht je Foto den besten Ausschnitt in genau dieser Form, mit „Ausschnitt“ verschiebt man ihn. Ein Look für alle und „Gleich hell“ wie beim Feed (`Series`).
- **Video aus mehreren Fotos (seit 3.8):** `Show` ist der Ablauf (langsame Fahrt, weicher Übergang), `ShowFilm` zeichnet, „Ruhig“ oder „Zügig“.
- **Bereiche (seit 3.8, „Regler“ → Motiv, Hintergrund, Himmel):** dieselben Regler wie fürs ganze Foto, nur für einen Teil (`ZoneRetoucher`). Die Maske folgt den Kanten im Foto; gibt es keinen Himmel oder kein klares Motiv, fehlt der Bereich.
- **Neigen, Rückgängig, Wiederholen (seit 3.8):** Neigen dreht im Uhrzeigersinn, höchstens 15°. Ein Zug am Regler ist ein Schritt (`Steps`). Was die App selbst ändert (erster Filter), ist kein Schritt und bleibt beim Rückgängigmachen erhalten.
- **Beste Momente (seit 3.9, Fotos → „Beste Momente“, oder ein Video aus einer anderen App teilen):** sucht im Video bis zu sechs Einzelbilder, die auch als Foto taugen, schon zugeschnitten und mit Filter. Viermal pro Sekunde kurz hinsehen (höchstens 240-mal), das Video in Einstellungen teilen, aus jeder das schärfste Bild, davon die sechs schönsten mit verschiedenem Inhalt. Um jedes ±0,3 Sekunden das ruhigste Bild mit offenen Augen, dann genaue Suche. Weniger als 0,7 Sekunden Abstand gilt als derselbe Augenblick, und bei einem durchweg verwackelten Video kommt lieber nichts. Das Video bleibt unangetastet, gespeichert wird nur Angekreuztes, dasselbe Bild nie zweimal. Mit „Jetzt filmen“ geht es direkt los, dieses Video löscht die App danach wieder.
- **Ausflüge (seit 4.0, Fotos → „Ausflüge“):** erkennt in der Galerie Tage und Reisen mit mindestens zehn Kamerafotos (Pause über fünf Stunden trennt, starke Tage hintereinander gehören zusammen, höchstens 16). Antippen: Die App fasst fast gleiche Fotos zusammen, nimmt aus jeder Serie das schärfste mit offenen Augen und wählt bis zu zehn aus, die gut sind und sich unterscheiden, das stärkste vorn, der Rest nach der Uhrzeit. Bis zu zehn weitere stehen als „Auch gut“ darunter. Mit einem Tipp wird daraus ein Karussell oder ein Video. Chatbilder, Downloads und Fotos ohne sichere Aufnahmezeit bleiben außen vor, die Originale unverändert.
- **Gleicher Look (seit 3.8):** Filter und Regler vom ersten Foto auf die anderen, ihr Zuschnitt bleibt.
- **Aus anderen Apps teilen (seit 3.8):** „Bearbeiten mit Blickwinkel“. Eigene Aufnahmen werden wiedererkannt, von fremden gibt es nur eine Kopie, auch beim zweiten Teilen (`Library.adopt`).
- **Collage:** zwei bis vier Fotos unter „Fotos“ wählen, als Story oder Beitrag. Gesichter werden nicht abgeschnitten (`CameraEngine.piece`, `Collage.cover`).

## Aussehen (seit 1.3)
Daniel: Knöpfe waren schwer zu finden, es fehlten Menü und Struktur, und es soll „menschlich“ aussehen, nicht nach KI.
- Idee **Kontaktbogen**: Fotografen umranden auf dem Abzug mit dem Fettstift das eine gute Bild. Darum ist alles neutral dunkel und fast eckig, und die Auswahl ist ein gelber, von Hand gezogener Strich (`handFrame`, `marked`, `underlined`). Gelb = gewählt oder hier tippen, Rot = weg, Grün = passt. Schrift Barlow. Keine Funkel-Symbole, keine Verläufe, keine Emojis.
- Unten immer drei Orte: **Fotos · Kamera · Aufräumen** (`Place`, `NavBar`). Suchen ist ein eigener Knopf neben dem Auslöser. Jeder Knopf hat ein Wort. Seltenes liegt unter „Werkzeuge“.
- Neue Seiten nur mit den Bausteinen aus `Design.kt` bauen.

## Tiefe (seit 1.3)
Daniels Beispiel: ein halb verdecktes blaues Auto weit hinten an der Straße, davor unscharfe Blätter.
- **Zweimal hinsehen** (`Models.confirm`): Ein schwacher Verdacht auf Mensch, Tier, Auto oder Boot zählt nur, wenn zwei verschiedene Netze ihn aus der Nähe bestätigen.
- **Rahmen aus Nahem** (`Scene.look`, `Composer.framed`): Was viel näher ist als das Motiv, darf am Rand stehen und gibt dort einen Bonus; mitten davor kostet es. Der Fokus geht auf das Motiv, nicht auf die Bildmitte (`CameraEngine.aim`).
- **Unschärfe** im Editor (Effekte, antippen = dort scharf) und als Schalter im Abzug (im Editor als Version „Tiefe“), wenn sich das Motiv klar abhebt (`Layers.clear`). Hintergrund und Vordergrund werden getrennt gerechnet, sonst bekommt das Motiv einen Schein.
- Aus Büchern (H. R. Poore, Pictorial Composition; Barnet Book of Photography, beide gemeinfrei) wurden 20 Regeln übersetzt und an 200 Fotos mit Noten von Menschen gemessen. Fast alles kann das Ausschnitt-Netz schon. Übrig blieb: wenig Nahes im Weg (zusätzlich +0,06), Einrahmung (allein 0,18). Eingebaut ist nur das.

### 4.5: Ein neues Auge

- **Ausgangspunkt:** 4.4 hatte gezeigt, dass gute Ausschnitte meist gefunden, aber nicht ausgewählt werden, und dass die vorhandenen Netze dafür nicht mehr hergeben. Also braucht es ein Netz, das besser hinsieht.
- **Geübt an 8.600 neuen Fotos** (PD12M, gemeinfrei), ohne Noten: Welches ist das ganze Foto, welches nur ein Stück davon? Wo ist das Motiv ganz im Bild, wo am Rand angeschnitten? Grundlage ist TinyCLIP, gemittelt aus drei Durchgängen. Gerade die zweite Frage half viel.
- **Benotet an neuen Szenen:** 288 gewöhnliche Szenen, je zehn Ausschnitte, sechs blinde Bewerter (36 Szenen doppelt, Übereinstimmung 0,81). Zusammen mit den früheren sind es 1.091 Szenen und 10.311 benotete Ausschnitte. Jeder steckt als Muster in `eye.onnx`; ein neuer Ausschnitt bekommt eine gute Note, wenn er den guten Mustern ähnelt. Das trifft besser als die bisherige einfache Gewichtung (Übereinstimmung mit den Bewertern im Schnitt 0,57 statt 0,48, immer an Szenen gemessen, die beim Lernen fehlten).
- **`Models.eye` entscheidet jetzt** in der Vorrunde, in der Endrunde (`Composer.ranks`, dazu `place` und das Zuschnitt-Netz), im Feinschliff und im Fernblick. `pick.bin` ist weg. `taste` bleibt für Grenzen, die an seiner Skala hängen.
- **Fernblick:** Die Regeln, die dort bisher vorsortierten, lagen öfter falsch als richtig (Übereinstimmung −0,12). Jetzt sortiert `place` vor, das Auge wählt.
- **Schlussprobe** mit der ganzen Suche an 238 Szenen, die nie zum Lernen oder Einstellen dienten, blind, jedes Paar von zwei Bewertern:
  - Erster Vorschlag: 108 fast gleich, 130 anders, davon **72 besser, 50 schlechter, 8 gleich** (Note 3,32 statt 3,20). Der Gewinn liegt bei kleinen und mittleren Ausschnitten (37 zu 17), bei weiten steht es 35 zu 33.
  - Fernblick: 144 anders, davon **83 besser, 52 schlechter, 9 gleich** (3,43 statt 3,17), Fehlgriffe 3 statt 12. Danach nur noch kleine Korrekturen aus der Gegenprüfung, nicht noch einmal benotet.
  - Feinschliff allein: 65 besser, 49 schlechter, 8 gleich, jedes Paar nur von einem Bewerter. In der Kreuzprobe 4,22 statt 4,17.
- **Nicht besser geworden:** Vorschläge unter der Grenze `WEAK` sind mit 37 statt 28 von 238 etwas häufiger (dort sucht die App noch einmal im Ultraweit). Grobe Fehlgriffe vorn (Note 2 und darunter) bleiben etwa gleich, 7 statt 8. Gruppen werden manchmal noch am Rand angeschnitten.
- **Gleich schnell wie 4.4:** Erst dauerte die Suche ein Fünftel länger. Jetzt sieht sich das Auge jeden Ausschnitt nur einmal an, und der Mustervergleich läuft im Netz selbst (eine halbe statt fünf Millisekunden, dieselben Noten).
- **Was mehr Noten brächten:** Doppelt so viele benotete Szenen erhöhten die Übereinstimmung zuletzt nur um 0,016. Das ganze Netz direkt an den Noten zu üben, machte es schlechter.

### 4.6: Gerade, ohne Weitwinkel-Look, gleich fertig
Anlass: Daniel hat 4.5 draußen ausprobiert. „Sah trotzdem schief aus“, „als ob es mit 0,6 geschossen hat“, und nach dem Foto soll gleich das fertige Bild schön dastehen.

- **Warum es schief aussah:** Der Horizont stand waagerecht, aber das Handy schaute 7 bis 16 Grad nach oben, darum kippten Häuser und Laternen. Seit 3.6 wurde das nur auf Wunsch ausgeglichen.
- **Neu – aufgerichtet wird von selbst, ohne dass Bild verloren geht:** Der normale Blick ist jetzt 1,1x. Beim Auslösen geht die Kamera um so viel zurück, wie das Geraderücken kosten wird (`stepBack`, `Tilt.cost`), nie bis zu einer anderen Linse. `Tilt.room` merkt sich, was im Sucher war, `Leveling` schneidet genau darauf zurück und rückt das Fenster so, dass oben und unten gleich viel drinbleibt. `Tilt.free` richtet nur so weit auf, wie die Reserve reicht.
- **Nur wo wirklich etwas kippt** (`Upright.lines`): Die Lage vom Sensor wird an den Kanten im Bild geprüft und nachgestellt. An 160 nachgestellten Aufnahmen aus 16 Panoramen: in den vier Szenen ohne Häuser (Parks, Teich bei Nacht) nie, in Stadtszenen meist. Die Schieflage stimmt danach auf 0,28 statt 0,65 Grad.
- **Blindvergleiche, nur gerade gerückt gegen aufgerichtet** (je Paar zwei Bewerter, gezählt sind Urteile):

| Fassung | Paare | besser | schlechter | gleich |
|---|---|---|---|---|
| ohne Reserve, Fenster nach oben gerückt | 40 | 8 | 72 | 0 |
| ohne Reserve, höchstens 5 % Rand | 51 | 17 | 58 | 27 |
| mit Reserve, Fenster in der Mitte, Panoramen | 30 | 35 | 21 | 4 |
| mit Reserve, Fenster in der Mitte, echte Fotos | 70 | 49 | 65 | 26 |
| mit Reserve, oben und unten gleich viel, echte Fotos | 90 | 82 | 98 | 0 |

  Ehrlich gelesen: Schöner macht es ein Foto im Schnitt nicht, es ist gleichauf. Es bleibt drin, weil Daniel es ausdrücklich gerade haben will und es jetzt nichts mehr kostet. Bei den verlorenen Paaren fehlten meist Turmspitzen; danach kam noch die Regel dazu, dass bei steilem Blick lieber weniger aufgerichtet wird (`free` prüft mit `cost`), nicht noch einmal benotet. Bei den echten Fotos wurde die Lage aus dem Bild geraten, das Handy misst sie.
- **Ultraweit nur noch auf Wunsch:** In 2.5 gewann der zweite, weitere Blick die Blindvergleiche. Daniel will den Look nicht, also ist er aus und lässt sich unter Einstellungen wieder anschalten.
- **Suche, probiert und verworfen – noch mehr Noten fürs Auge:** 240 frische gewöhnliche Szenen, je neun Ausschnitte, vier blinde Bewerter (24 Szenen doppelt, Übereinstimmung 0,86). 4.5 wählt dort Note 3,70, das Beste im Vorrat hätte 4,06, der Durchschnitt 3,09; nur 3 von 240 waren daneben (Note 2 und darunter). Mitgelernt stieg die Kreuzprobe auf 3,72. In der Schlussprobe an 240 anderen Szenen, drei Bewerter, blieb davon nichts: erster Vorschlag 28 besser, 25 schlechter, 187 gleich, Fernblick 26 zu 25. `eye.onnx` bleibt deshalb das von 4.5. Ebenso ohne Gewinn: `place` mitlernen, Breite als eigenes Merkmal, jeden Ausschnitt zusätzlich gespiegelt ansehen. **Mehr Noten derselben Art bringen nichts mehr.** Was die Bewerter am häufigsten nannten: angeschnittene Motive und Reste am Rand.
- **Probiert und verworfen – Bonus für Abendlicht:** Anlass war Daniels Lieblingsfoto (Straße mit Sonnenuntergang); dort nimmt die Suche als Erstes die Laterne vor blauem Himmel, die Straße mit Abendhimmel steht an dritter Stelle. Versucht: in der Endrunde ein Bonus dafür, wie viel von der Glut am Himmel der Ausschnitt mitnimmt. An 49 neuen Abendszenen (zwei Bewerter, Übereinstimmung 0,87) sah es mit 5 zu 2 noch gut aus, in der Schlussprobe an 60 anderen gewann es 2 und verlor 6 von 10 geänderten: Es nahm vor allem mehr leeren Himmel mit. Auch ohne Bonus liegt die Wahl bei Abendszenen bei Note 3,86, ohne Fehlgriff.
- **Der Abzug (`RevealScreen.kt`):** Nach dem Auslösen liegt das Foto wie ein Abzug da und entwickelt sich einmal sichtbar von roh zu fertig. Darunter steht in Worten, was die App gemacht hat, dazu die fertigen Fassungen zum Antippen („Auto“ vorn), „Bearbeiten“, „Speichern“, „Instagram“. Halten zeigt das Original. Vorbild war der Ablauf in den Videos der iPhone-App. Laut deren Store-Seite wählt man dort den Look nach dem Foto selbst; dass er hier schon angewandt ist, ist unsere Zutat.

### 4.7: Schätze schneller, und was man damit macht
Anlass: Bei Daniel waren 5500 Fotos angesehen, 1557 warteten noch auf die gründliche Suche, und das dauerte viel zu lange.

- **Kürzere Suche je Foto (`Composer.treasure`):** Bei Querfotos nur noch das Fenster mit den besten Aussichten, acht statt zwölf in der Endrunde, ohne die doppelte Vorrunde, und Feinschliff nur, wenn das Ergebnis überhaupt ein Schatz werden kann. An den 132 aussichtsreichsten von 443 Szenen (vier Kerne, allein): mit Fund 1,88 statt 2,71 s, ohne Fund 1,69 statt 2,48 s.
- **Sie findet dabei mehr:** 50 statt 30 Schätze, 28 der 30 alten sind noch dabei (22 davon an derselben Stelle), von der stärkeren Hälfte 14 von 15. Grund: Bisher wurde erst der beste Ausschnitt gewählt und dann geprüft, ob er ein Schatz ist; jetzt wird unter denen gewählt, die einer sind. 18 der neuen selbst angesehen (nicht blind): fast alle stark, zwei schwach (angeschnittenes Fahrrad, beliebige Hausecke).
- **Zwei gründliche Suchen zugleich (`Dig.DIGGERS`):** Eine allein lastet nicht alle Kerne aus. Auf vier Kernen bringt es fast nichts (1,64 statt rund 1,7 s je Foto), schadet aber auch nicht; auf den acht des Handys noch nicht gemessen. Wird es warm, sucht nur noch einer.
- **Schluss, wenn es sich nicht mehr lohnt (`Dig.floor`):** Unter den letzten 50 höchstens drei Funde, dann bleibt der Rest liegen. In den Messdaten von 3.9 stecken 86 % des besten Viertels in den aussichtsreichsten 15 bis 20 %; bisher wurden rund 60 % gründlich durchsucht. Gezählt wird erst, wenn alle Fotos kurz angesehen sind, sonst bricht die Suche bei wenigen, spät kommenden guten Fotos zu früh ab (vom Prüfer gefunden). „Auch in den … schwächeren suchen“ macht trotzdem weiter.
- **Kurzer Blick:** Erst der billige Geschmack, die teure Gestaltungs-KI nur für die zwei besten Stellen und nur, wenn der Geschmack nicht klar dagegen ist. Das spart sie bei 34 % der Fotos und kostet 1,1 % der besten Schätze.
- Am Suchen durch die Kamera ändert sich nichts. Angeschnittene Motive am Rand sind weiter die häufigste Schwäche; ein erster Versuch mit dem Wissen aus Kästen und Karten (46 Szenen) zeigte keinen klaren Gewinn.

### 4.8: Hält auch ohne Updates
Anlass: Daniels Abo endet am 6. Januar 2027, danach gibt es vorerst keine Updates. Zwei Prüfer haben gesucht, was dann nicht mehr zu beheben wäre; ein dritter hat den Umbau zweimal gegengelesen (zwölf Funde, alle behoben oder bewusst gelassen). Test: `SafetyTest`.

- **Voller Speicher:** Ein Foto, das nicht mehr in die Galerie passt, bleibt in `filesDir/gerettet` und kommt beim nächsten Öffnen nach (`CameraEngine.rescue`). Die Meldungen nennen jetzt den Grund. RAW schaltet sich unter 200 MB aus, halbe Dateien verschwinden wieder.
- **Kamera hängt oder startet nicht:** kein Absturz mehr, sondern ein Neustart der Kamera (`again`). Lehnt das Handy Vorschau, höchste Auflösung und Bildanalyse zusammen ab, geht wenigstens das Fotografieren ohne Suche.
- **Absturz beim Öffnen (`Starts`):** nach zweien hintereinander ein sparsamer Start ohne KI. Fehlt die KI-Bibliothek ganz, läuft der Rest weiter.
- **Android nummeriert die Galerie neu (`Moving`):** Bearbeitungen, Lage, geputzte Stellen und Schätze finden über Name und Größe zu ihren Fotos zurück, auch wenn Android 21 Tage dafür braucht. Bisher wären sie auf fremden Fotos gelandet.
- **Neues Handy (`Backup`):** Einstellungen, „Jetzt sichern“ und „Einlesen“. Was am neuen Handy schon da ist, bleibt; nur Fehlendes kommt dazu. Neue Ablagen mit Nutzerdaten dort eintragen.
- **Weniger Platz:** Tiefenkarten gepackt und auf 80 MB begrenzt (vorher unbegrenzt, 250 KB je Foto).
- „Beste Momente“ fragt, bevor ein frisch gefilmtes Video verworfen wird.

### 4.9: Jedes Feature noch einmal überdacht
Daniels Wunsch: jedes vorhandene Feature prüfen und besser machen oder als gut stehen lassen. Vier Prüfer haben je einen Bereich durchgesehen, die lohnendsten Funde sind gebaut, danach haben die Prüfer die Arbeit der jeweils anderen gegengelesen (17 Funde, alle behoben).

| Bereich | besser geworden | bewusst gelassen |
|---|---|---|
| Kamera | Antippen zeigt Ring und Sonne (heller, dunkler) und hält 6 Sekunden. Zu früh abgedrückt: Der gelbe Rahmen steht als Fassung „Rahmen“ unter dem Foto (`sightedCrop`). Timer piept. Nachtfoto ist ein Tipp, nicht bei Menschen und Bewegung. Nur ISO oder nur Zeit: Der andere Wert gleicht aus (`balanced`). Schärfe folgt Menschen und Tieren wieder. | genaue Umschaltstelle zum 3x-Tele und früheres Freigeben des Auslösers (erst am Handy messen, die Zeit steht jetzt im Tagebuch), Bildschirmblitz |
| Editor | Filter im Abzug ändern den Ausschnitt nicht mehr, enger ist nur „Näher“. „Hochkant“ aus Querfotos (`Edit.tall`). Der Ausschnitt folgt genau dem Finger (`dragged`), Gitter beim Neigen. Startformat 3:4. „Schrift dahinter“ stellt Menschen genau frei. Papier und Kameradaten passen in 3:4, Story mit unscharfem eigenen Foto dahinter. | Filter selbst, Regler, Putzen |
| Fotos, Schätze, Video | Enge Ausschnitte werden scharf geladen (`Edit.side`). Unberührte Fotos bekommen in Beitrag, Collage und Video „Auto“, gespeichert wird das nicht (`shared`). „Als erstes“ setzt das Titelbild. Der Beitrag beginnt in der Form, bei der am wenigsten wegfällt. „Zügig“ mit harten Schnitten, Filterreihe auch im Video. Höchstens zwei Funde je Tag vorausgewählt. Die Seite „Fotos“ beginnt mit dem Fund des Tages statt mit acht Kacheln. | Kurzfilm, Lebendes Foto, Ausflüge |
| Aufräumen | „Raster“: antippen, was weg soll, mit einem Knopf in den Papierkorb. Danach fragt die App gleich, ob der Platz wirklich frei werden soll. Oben steht der freie Speicher. Schnelles Schnipsen reicht. „Doppelte“ beginnt mit genau gleichen. | Videos verkleinern (zu heikel für die Originale) |

- **Raster und Doppelte:** Im Raster verschwindet nichts von selbst; schon Entschiedenes trägt ein Schild. Bleibt von zwei gleichen Dateien eine unangetippt, ist sie geschützt (`Gallery.spare`) und wird auch später nicht von selbst aussortiert (`RepeatTest.rasterLaesstDieZweiteKopie`).
- **Suche: zweimal hinsehen.** Das Auge sieht die letzten Kandidaten zusätzlich gespiegelt an und mittelt. An 1355 benoteten Szenen (Kreuzprobe) wählt es damit 111-mal besser und 78-mal schlechter, im Schnitt +0,018 ± 0,007 Noten. In der ganzen Suche änderte sich an 5 von 60 Szenen der Sieger deutlich. Verworfen: Noten mit denen der Nachbar-Ausschnitte glätten (−0,013), nur die Muster spiegeln (+0,006, im Rauschen).

### 5.0: Die App lernt weiter, auch ohne Updates
Nach dem 6.1.2027 kann niemand mehr den Algorithmus verbessern. Darum lernt die App jetzt selbst dazu, nur auf dem Handy und nur aus dem, was man ohnehin tut.

- **Filter** (`composer/Flair.kt`): Gezählt wird nur ein Filter, den man selbst antippt oder anders einstellt (`Edit.picksLook`) und mit dem man das Foto dann speichert oder teilt, je Foto einmal, getrennt nach Stimmung. Zweimal den zweiten Vorschlag genommen, und er steht vorn; ein ganz anderer Filter braucht vier Fotos. Andere Stimmungen geben nur einen kleinen Schubs und drehen allein nichts um, sonst sähen bald alle Fotos gleich aus. Auch die Stärke wandert je Stimmung mit. „Auto“ bleibt immer dabei. Anzeige und „Filter vergessen“ in den Einstellungen, gesichert wird es mit „Jetzt sichern“.
- **Schätze** (`composer/Appeal.kt`, `Impressions.kt`): Ab 10 Entscheidungen beim Durchsehen (mindestens 3 von jeder Sorte) rückt nach vorn, was Behaltenem ähnlich wirkt. Grundlage sind die 512 Zahlen, die das Geschmacks-Netz ohnehin je Ausschnitt rechnet.

Gemessen an FLICKR-AES (24 echte Leute mit eigenen Noten 1 bis 5, 5400 Fotos; nur zum Messen, nichts daraus steckt in der App). Zahl = wie gut die Reihenfolge zu den eigenen Noten passt (Rangkorrelation), gerechnet in der besseren Hälfte der Fotos, denn nur solche werden Schätze:

| Entscheidungen | vorher | nachher | besser / schlechter |
|---|---|---|---|
| 10 | 0,32 | 0,37 | 21 / 3 |
| 20 | 0,33 | 0,40 | 22 / 2 |
| 40 | 0,34 | 0,45 | 22 / 2 |

Gegenprobe mit den Entscheidungen fremder Leute: Auch die helfen, nur weniger (bei 20: +0,05 statt +0,08). Gut ein Drittel ist also wirklich eigener Geschmack.

**Vom Prüfer gefunden und behoben (10):** Zuerst zählten auch bloß stehen gelassene Vorschläge und Filter, die ein Fund mitbrachte; nach sechs trüben Himmeln hätte „Auto“ auch bei klarem vorn gestanden. Die gelernte Reihenfolge der Schätze ging bei jedem Betreten kurz verloren und sprang. Umgeordnet wird jetzt nur nach dem Durchsehen und nach der Suche, und erst, wenn man oben steht. Das Ansehen der Funde pausiert im Hintergrund und bei Hitze.

**Was nichts brachte:** das „Auge“ zusätzlich in die Schätze-Note zu mischen (0,452 → höchstens 0,455). Der Geschmacks-Anteil von 0,12 in der Note war schon genau der beste (0: 0,416; 0,06: 0,444; **0,12: 0,452**; 0,2: 0,442). In der Kamera lernt die App weiterhin nur „Wie nah ran“; Inhalte ließen sich dort auch aus 160 Fotos nicht lernen (siehe 4.3).

### 5.1: Was allen gefällt, und ein Selbsttest
- **Schätze besser sortiert (`Crowd`, `appeal.bin`, 2 KB):** Die Note der Suche vergleicht Ausschnitte im selben Foto gut, ganz verschiedene Fotos nur mäßig. Aus den eigenen Noten für 1071 gewöhnliche Szenen (je Szene der Mittelwert ihrer Ausschnitte, ohne Panoramax) ist jetzt gelernt, welche Fotos überhaupt gefallen: eine lineare Gewichtung der 512 Zahlen des Geschmacks-Netzes. Sie kommt beim Anzeigen zur Note dazu, gilt also auch für schon gefundene Schätze, ohne neue Suche. Danach erst zählt das eigene Wischen (`Appeal.notes`).
  - Gemessen an FLICKR-AES (echte Leute, nur zum Messen). Eingestellt an 24 Leuten, dann festgelegt und **einmal** an 20 anderen mit 3747 anderen Fotos geprüft:

| Schlussprobe, 20 Leute | vorher | nachher | besser / schlechter |
|---|---|---|---|
| alle Fotos | 0,387 | 0,469 | 19 / 1 |
| nur die bessere Hälfte | 0,290 | **0,437** | 18 / 2 |
| dazu 20-mal gewischt | 0,382 | 0,439 | 19 / 1 |
| dazu 40-mal gewischt | 0,383 | 0,461 | 18 / 2 |

  (Die zwei letzten Zeilen haben einen eigenen Ausgangswert, weil dort nach der neuen Note ausgewählt und ein Teil der Fotos zum Wischen gebraucht wird.)
  - Auf den Mittelwert je Szene kommt es an: Aus Unterschieden innerhalb der Szenen gelernt, bringt es fast nichts (0,340 statt 0,447). Mehr Szenen helfen noch (270: 0,435; 540: 0,443; 1071: 0,454).
  - Welche Fotos überhaupt Schätze werden und was die Kamera vorschlägt, ist unverändert.
- **Selbsttest (`Check.kt`, Einstellungen):** prüft Motivsuche, Kamera, Lagesensor, Galerie und Speicher und sagt, was zu tun ist. Das Ergebnis steht auch im Bericht. Gedacht für die Zeit ohne Updates.
- **Fehler aus der 5.0 behoben (gefunden von einem zweiten Prüfer):** Wer unter „Fertig“ einen Vorschlag antippte, wurde meist nicht als Wahl gezählt, weil jeder Vorschlag auch einen eigenen Ausschnitt mitbringt; jetzt zählt er (`Likes.chose`), auch über „Rückgängig“ hinweg. Der „Fund des Tages“ auf der Startseite kennt jetzt auch das Weggewischte. „Schätze“ steht schon beim Öffnen richtig sortiert statt kurz danach umzuspringen, und beim ersten Mal zeigt eine Zeile, wie weit das Sortieren ist.
- **Rundung je nach Prozessor:** Die 8-Bit-Netze laufen auf Prozessoren ohne VNNI über. Von sechs Proben bei GitHub lief eine auf so einem (EPYC 7763), und nur dort nahm die Suche im gemalten Testbild einen weiteren Rahmen (Breite 0,78 statt 0,43). Handys mit ARM sollten genau rechnen; ob das S25 es tut, zeigt der Selbsttest: `Motivsuche gut (… 0.0992 0.3005 0.4325)`.

### 5.2: Porträt-Posen wie im Video
Daniels Wunsch nach einem Video: Ein Porträt liegt durchscheinend über der Selfie-Kamera, man stellt es nach, und am Ende liegen Vorbild und Foto nebeneinander. Für Jungs, jugendlich, passend für Social Media; Ganzkörper nur nebenbei.
- **Ablauf:** Posen öffnen, Bild antippen, die Selfie-Kamera geht von selbst an. Regler für die Deckkraft direkt unter dem Bild, Vorbild wechseln links vom Auslöser. Oben an der Linse steht immer nur eine Ansage, bis „Passt. Abdrücken!“ kommt. Ausgelöst wird nie von selbst.
- **Beide Hände im Bild:** Halten geht dann nicht. Die App sagt „Handy anlehnen“ und zählt nach dem Auslösen 5 Sekunden.
- **Spiegel:** hintere Kamera. Das Handy gehört zur Pose, darum heißt es „Näher an den Spiegel“ statt „Handy näher ran“. Verdeckt das Handy das halbe Gesicht, sagt die App nichts zur Drehung.
- **Blitz bei Selfies:** Der Bildschirm leuchtet warmweiß und ganz hell, danach gilt wieder die eingestellte Helligkeit.
- **Eigene Vorbilder:** bis zu 12 auf einmal. Zugeschnitten wird nur um Kopf und Hände, wenn das Gesicht danach groß genug ist, sonst bleibt die ganze Person.
- **Farben vom Vorbild** wirken auf Porträts sanfter, wenn das Vorbild sehr bunt ist (`Palette.gentle`), sonst wurden weiße Wände rosa.
- **Gemessen an den 42 Vorbildern** (jedes gegen sein eigenes Bild, die echte Selfie-Kamera kann das nicht ersetzen): „Passt“ bei 42 von 42, dunkel 40, halb so groß 41, stark verrauscht 38. Zu weit weg oder verschoben: 0. Mit 15 Grad schiefem Kopf waren es vor der Änderung 35, jetzt 9 (`VISIBLE`). Ein fremdes Vorbild passt in 78 von 1722 Paaren, meist weil beide gerade in die Kamera schauen.
- **Suche, nebenbei geprüft, nichts geändert:** An 33 benoteten Alltagsszenen mit erkanntem Gesicht erklärt der Platz in Blickrichtung nichts mehr (r = 0,04). Angeschnittene Köpfe stören leicht (r = −0,19), aber der Sieger schneidet nur in 2 von 33 Szenen einen an, und ein Abzug änderte eine einzige Wahl. Im Lauf mit der echten Suche (27 Szenen, 73 Vorschläge) trafen 4 Rahmen ein Gesicht, davon 2 ein echtes. Zu wenig für eine neue Regel.
- Ein zweiter Agent hat gegengelesen und 12 Punkte gefunden, darunter: Bildschirm blieb nach einem Blitz-Selfie voll hell. Behoben (dauert ein Import über 30 Sekunden, läuft er allerdings im Hintergrund zu Ende); ein Vorbild mit Wasserzeichen und vier weitere sind raus.

### 5.3: Posen am Stück
- **„Nächste Pose“ im Abzug (`after`):** zurück in die Kamera, das nächste Vorbild liegt schon drüber. Reihenfolge wie auf der Seite „Posen“, nur dieselbe Art mit derselben Kamera (`Template.like`), was es schon als Foto gibt, kommt zuletzt.
- **„Neben dem Vorbild“ lässt sich speichern und teilen:** Dann heißen die Knöpfe „Beide sichern“ und „Instagram“ und meinen das Paarbild (`Duo.kt`, zwei Abzüge auf Papier, nichts abgeschnitten).
- **Merken:** lange auf ein Vorbild drücken oder Schalter im Sucher unter „Vorbild“. Gemerkte stehen oben unter „Gemerkt“ (Einstellung `gemerkt`, wandert in die Sicherung mit, beide Listen werden vereinigt).
- **Haken** auf Vorbildern, zu denen es ein Foto gibt (`Library.posed`). Liegt das Foto im Papierkorb, ist der Haken weg.
- **Von einem Prüfer gefunden und behoben:** „Nächste Pose“ sprang zwischen Selfie- und hinterer Kamera; „Finger reden mit“ galt als Pose mit einer Hand; der Hinweis zu Licht und Kleidung war bei Posen mit beiden Händen nie zu lesen (steht jetzt unter „Vorbild“); „Allein“ ließ sich mitten im Countdown starten; eine Fernbedienung wartete auch dann 5 Sekunden, wenn „Passt“ schon dastand; „Beide sichern“ legte bei jedem Tipp eine neue Datei an; ein Import über 30 Sekunden tauchte erst später auf.
- **Auf einem laufenden Android durchgespielt** (Emulator, ein Porträt vor der Selfie-Kamera): Vorbild wählen, „Passt“, auslösen, Abzug mit „Farben vom Vorbild“, „Neben dem Vorbild“, „Beide sichern“, „Nächste Pose“, Merken, Haken nach Neustart. Dafür waren die KI-Netze in einer eigenen Testfassung stillgelegt und Wartezeiten verlängert, denn ohne KVM rechnet schon ein Gesicht Minuten. **Nicht geprüft** ist also weiter: wie flüssig die Ansagen auf dem Handy kommen. Dabei gefunden und behoben: Beim Umschalten auf „Neben dem Vorbild“ sprangen die Knöpfe unter dem Finger weg.
- Zum Nachmachen: Das ATD-Abbild zeichnet erst nach `setprop debug.hwui.drawing_enabled 1`; `hide_error_dialogs` muss 0 bleiben, sonst beendet Android jede App nach 5 Sekunden Rechnen; `thread=multi` hängt sich auf; ohne `*.onnx` ist die Testfassung 33 MB groß.
- **Suche, gemessen ohne Änderung: Springt der Vorschlag, wenn das Handy ein bisschen wackelt?** 60 gewöhnliche Fotos, jedes zweimal gesucht, um 3 % verschoben: 23-mal fast derselbe Ausschnitt, 23-mal derselbe Ort etwas anders geschnitten, 14-mal ein ganz anderer. Von diesen 14 sind angesehen (nicht blind) in 12 beide gut, etwa Turmspitze oder ganzes Haus, Statue oder Türmchen; in 7 steht der andere als zweiter oder dritter Vorschlag da. Zwei Fälle sind beide schwach (Baggersee, Kirchendach). Es ist also Wahl unter Gleichwertigem. Über verschobene Ausschnitte zu mitteln hat schon früher nichts verbessert (siehe Messwerte), darum bleibt es so.

### 5.4: Der Zoom kommt zum Vorbild (Daniels Rückmeldung vom Handy, 30.12.2026)
- Viele Vorbilder sind herangezoomt aufgenommen. In der Selfie-Kamera hätte Daniel dafür rund dreifach zoomen müssen, die Zoomleiste war dort aber absichtlich ausgeblendet. Das war falsch.
- **Auto-Zoom (`reach` in `Portrait.kt`, `fit` in `CameraEngine.kt`):** Bei jedem Porträt-Vorbild fährt der Zoom so weit, bis das Gesicht so groß ist wie dort, höchstens dreifach (gut 1000 Punkte Breite, so viel wie Instagram zeigt). Er bewegt sich nur bei mehr als 15 % Unterschied und nach zwei gleichen Messungen, hält das Gesicht ganz im Bild und zeigt wieder alles, wenn es verschwunden ist. Danach zoomt er nicht mehr ganz so weit, damit er nicht pendelt. Beim Auslösen, an einer angetippten Stelle und beim Stillhalten für „Allein“ steht er.
- **Zoomleiste auch bei Selfies**, „Auto“ ganz vorn. Wer selbst zoomt (Leiste oder zwei Finger), behält das bis zum nächsten Vorbild.
- **Gemessen** mit den echten Netzen: alle 42 Porträts verkleinert, als sähe die Selfie-Kamera sie am ausgestreckten Arm (Gesicht 16 bis 24 % der Bildhöhe). Nötig waren meist 1,3- bis 3-fach, 41 von 42 landeten in ein oder zwei Schritten bei der richtigen Größe oder am Anschlag (zwei sehr nahe Vorbilder, dort sagt die App weiter „Handy näher ran“). Einmal (Gegenlicht) war das Gesicht danach nicht mehr zu erkennen.
- Im Bericht steht bei jedem Foto mit Vorbild der Zoom und wie weit die Kamera kann („Zoom 1,8 von 8,0 auto“).

### 5.5: Auto-Zoom gegengeprüft, Gesichter im Dunkeln
- **Ein zweiter Prüfer fand zehn Fehler im Auto-Zoom der 5.4, alle behoben.** Der wichtigste: Nach jeder Pause, jedem Foto und jedem „Nächste Pose“ durfte der Zoom nur noch 80 % so weit wie zuvor, bis wieder „Handy näher ran“ dastand. Jetzt sinkt die Grenze nur, wenn das Gesicht durch das Heranzoomen selbst verloren ging. Die Entscheidung steckt als reine Rechnung in `FaceZoom.kt` und ist mit einer gespielten Kamera getestet (`FaceZoomTest`).
- Ansagen: Während der Fahrt steht „Moment, ich zoome“ statt „Handy näher ran“. Sitzt das Gesicht am Rand und bremst dadurch den Zoom, kommt zuerst „höher halten“ (`zooms` in `coach`).
- In der letzten Sekunde des Timers, beim Antippen einer Stelle, beim Zählen in „Allein“ und bei „Passt“ fährt der Zoom nicht mehr los. Meldet die Kamera nach dem Start noch einen anderen Zoom als bestellt, wartet er.
- **Gesichter und Hände im Dunkeln:** Fürs Verfolgen wurde das Kamerabild verkleinert, indem Bildpunkte ausgelassen wurden. Jetzt werden sie gemittelt (`readRgb`), das halbiert das Rauschen. Gemessen an 41 Vorbildern, verkleinert und künstlich verdunkelt (Rauschen am Rechner nachgebildet, also nur ein Anhaltspunkt):

| | Gesicht gefunden vorher | jetzt | Hände vorher | jetzt |
|---|---|---|---|---|
| hell | 41/41 | 41/41 | 19/19 | 19/19 |
| Dämmerung | 41 | 41 | 18 | 18 |
| dunkel | 37 | **40** | 13 | **15** |
| Nacht | 18 | **32** | 3 | **10** |
| Gegenlicht | 39 | **40** | 16 | **19** |
| starkes Gegenlicht | 37 | **39** | 9 | **13** |

- **Verworfen – aufhellen wie bei der Suche (`lit`):** für Gesichter schlechter (dunkel 15 statt 23 von 28), es verstärkt das Rauschen. **Verworfen – zweiter Versuch mit geglättetem Bild, wenn keins gefunden wurde:** nur 3 Gesichter mehr bei doppelter Rechenzeit.

### 5.6: Weicher Hintergrund bei Porträts
- **Eine Person bleibt ganz scharf** (`Portraiture.kt`): Bisher entschied allein die Entfernung. Eine Hand weit vor dem Gesicht verschwamm, beim Blick über die Schulter sogar das Gesicht, und an den Haaren blieb ein heller Saum. Jetzt stellt `person.onnx` die Person frei (`Layers.person`, viel feiner als die Tiefenkarte), und die Karte rückt an sie heran. Das gilt nur, wenn die Aufteilung in Flächen dort auch einen Menschen sieht; sonst bleibt alles wie vorher. Wer direkt daneben steht, bleibt mit scharf.
- **Schalter „Unschärfe“ im Abzug** statt der Fassung „Tiefe“ ganz hinten in der Reihe: Er verbindet sich mit jedem Filter und merkt sich eigene Stärke und Schärfe aus dem Editor (`Backdrop`). Er steht nur da, wenn hinter der Person etwas los ist (`unrest`), vor einer glatten Wand sähe man keinen Unterschied. „Neben dem Vorbild“ heißt jetzt „Vergleichen“, damit alle drei Knöpfe in eine Zeile passen.
- Antippen im Editor meint bei einer Person die ganze Person. Karten von vor 5.6 werden beim Öffnen einmal neu gerechnet (`Layers.looked`), dann lässt sich das Foto auch noch einmal speichern.
- **Gemessen** an 56 Porträts (42 Vorbilder, 14 andere aus PD12M), dazu 19 Schnappschüsse nur angesehen:

| | vorher | jetzt |
|---|---|---|
| Hand zu mindestens 30 % unscharf (20 Fotos mit Händen) | 7 | **0** |
| Gesicht zu mindestens 30 % unscharf | 2 | **0** |
| Unschärfe angeboten | 33 | 28 |

  Angeboten wird sie seltener, weil knapp die Hälfte vor einer glatten Wand steht. Kostet am Rechner rund 0,3 Sekunden mehr, auf dem Handy nicht gemessen.
- **Bekannte Grenze:** Sehr schmale Dinge direkt neben dem Körper, die nicht zur Person zählen (ein Stock, ein Kabel), können mit weich werden. Ist die Person ganz weggeschnitten, wird trotzdem der Rest weich.
- **Geprüft, nichts geändert:** Schneidet „Näher“ und der Zuschnitt fürs Hochformat bei Porträts Köpfe an? Von 74 Bildern mit erkanntem Gesicht verlor eins etwas Haar, keins das Kinn. Die Suche nach dem Ausschnitt ist unverändert.

### 5.7: Licht aufs Gesicht, keine unscharfen Funde
- **Gesichter werden durch Filter nicht mehr dunkler** (`FaceLight.kt`): Ein Filter richtet sich nach dem ganzen Bild. Vor heller Wand oder Himmel drehte er alles herunter und das Gesicht gleich mit. Jetzt misst die App das Gesicht im unbearbeiteten Foto und hebt genau die Tonwerte drumherum an; Schwarz, Weiß und der helle Hintergrund bleiben. Mit „Auto“ wird es nie dunkler als aufgenommen (bis zu einer mittleren Helligkeit), bei Gegenlicht höchstens 0,16 heller, andere Filter dürfen 0,04 darunter bleiben. Es zählt nur der Abstand zum Hintergrund, nicht, wie hell die Haut ist. Fast schwarze Gesichter gelten als gewollter Schattenriss.
- **Gemessen** an 161 Fotos mit nahem Gesicht (PD12M und Vorbilder), Filter „Auto“:

| | vorher | jetzt |
|---|---|---|
| Gesicht dunkler als aufgenommen (111 nicht schon helle Gesichter) | 19 | **0** |
| Gesicht danach unter Helligkeit 0,5 | 21 | 13 |
| Gesicht oder Hintergrund fast ausgebrannt | 5 / 6 | 5 / 6 |

- Der Wert steht in der Bearbeitung (`Edit.face`), wie die Stimmung. **Alte Fotos ändern sich nicht von selbst**, erst wenn jemand dort den Filter wechselt; nur die Stärke zu ändern zählt nicht. Bei „Im Foto suchen“ und „Schätze“ zählt nur, wer im Ausschnitt zu sehen ist (`FaceLight.NONE`). Beim Vorbild und bei eigenen Filtern höchstens 0,12, sonst würde aus einem dunklen Look ein flacher.
- **Noch ohne Licht aufs Gesicht:** Kurzfilme, Galerie-Fotos, die ungeöffnet in Collage oder Beitrag landen, und „Gleicher Look“ auf nie geöffnete Fotos.
- **Suche in fertigen Fotos: nichts Unscharfes mehr** (`crispness`, `CRISP`): „Schätze“ und „Im Foto suchen“ zoomten manchmal in den unscharfen Hintergrund. Die Kamera stellt dort neu scharf, ein fertiges Foto kann das nicht. Verglichen wird an den deutlichsten Kanten der Sprung zum Nachbarpunkt mit dem über vier Punkte, das hängt nicht vom Kontrast ab. Schwelle an 119 frischen Szenen gesucht: alle 4 Ausschnitte darunter sichtbar unscharf. Verwischte Bewegung vor scharfem Boden (ein auffliegender Vogel) erkennt sie nicht. **Schlussprobe an 120 nie angesehenen Szenen: genau die 2 unscharfen Ausschnitte fallen heraus (0,39 und 0,40).** Knapp wird es bei einem Gewölbe mit weichen, runden Kanten (0,50), danach kommt lange nichts (0,54). Kostet 15 ms je Fund. Die Suche in der Kamera ist unverändert.
- **Verworfen – Reste am Rand wegrücken:** Farbflächen finden, die der Rand nur anschneidet, und den Rahmen um bis zu 6 % rücken, bis sie weg sind. 32 von 92 Szenen ändern sich. In 16 angesehenen Paaren wurden etwa zwei etwas sauberer, mehr verloren dafür ein Stück vom Motiv (Fahrrad, Blüte, Baumkrone). Der gelernte Feinschliff wägt das schon besser ab. Nicht blind bewertet, das Bild war deutlich genug.
- **Die Suche an 119 frischen Alltagsszenen durchgesehen:** kaum klare Fehlgriffe (`rd084` unscharf, ein leerer Aufzug, eine kahle Wüste).

### 5.8: Neues App-Symbol
- **Die Glaskugel:** Fotografen halten so eine Kugel vor die Kamera, und darin steht die Welt auf dem Kopf, also buchstäblich ein anderer Blickwinkel. Vor ihr liegen nur zwei Farbflächen, Nachtblau und Orange. In der Kugel sind sie vertauscht. Die Tischkante ist um 14 Grad gekippt.
- **Nicht gezeichnet, sondern gerechnet:** `werkzeuge/logo.py` schickt mit Mitsuba echte Lichtstrahlen durchs Glas, auch der Lichtfleck auf dem Tisch und der Farbsaum am Rand kommen daher. Andere Farben: nur `WAND` und `TISCH` ändern und neu rechnen.
- `mipmap-xxxhdpi/ic_launcher_foreground.webp` ist das Symbol, `drawable-nodpi/logo_gross.webp` dasselbe groß für den Startbildschirm (`ic_start.xml`), `ic_launcher_monochrome.xml` das Zeichen in Handyfarben. Geprüft von `ScreenshotTest.appSymbol`.
- Verworfen: ein flaches Auge aus einem Winkel (Daniel: soll modern und echt aussehen, nicht nach KI), Kugel vor Sonnenuntergang (sah aus wie ein Stockfoto), Gelb auf Schwarz (Daniel: nicht nur irgendwie gelb), Blau mit Gelb (erinnert an IKEA), Orange mit Weiß (erinnert an einen Pokéball).
- **Suche, geprüft, nichts geändert:** Braucht die Fassung „Näher“ auch die Schärfeprüfung aus 5.7? 107 Ausschnitte aus gewöhnlichen Szenen: Keiner zoomt in Unscharfes, die drei niedrigsten Werte (0,43 bis 0,49) sind fast ganze Fotos, die überall weich sind. „Beste Momente“ benutzt die Prüfung schon über `finds`.

### 5.9: Feuerwerk (Silvester 2026)
- **Kamera → Werkzeuge → „Langzeit“ kann Feuerwerk.** Aus einem Video von zehn Sekunden sucht `Fireworks.find` das Stück (0,5 bis 1,5 Sekunden), in dem die Funken die schönsten Linien ziehen, und legt nur das übereinander. „Mehrere Raketen“ nimmt bis zu drei Stücke, wenn sie an verschiedenen Stellen am Himmel sind. Breite weiße Flecken und Rauch zählen dagegen.
- **Ohne Stativ und ohne Haus im Bild:** Am schwarzen Himmel ist nichts Festes, woran sich die Bilder ausrichten ließen. Dann wird das Zittern der Hand an den Funken selbst geschätzt (`shake`): Was gleichmäßig wandert, sind fallende Funken und bleibt, was zuckt, ist die Hand und geht raus.
- **Gemessen an 16 Ausschnitten aus echten Feuerwerk-Videos** (archive.org, frei lizenziert, nicht im Repo): Die alte „Langzeit“ lehnte 11 davon ganz ab, jetzt gibt es 16 von 16 Mal ein Bild. Künstlich zugefügtes Zittern: Der Fehler sinkt auf rund die Hälfte (23,0 → 12,9, 14,4 → 7,6, 30,7 → 23,6, 10,8 → 5,9, 19,4 → 7,9).
- **Gegenprobe an 20 Nachtvideos ohne Feuerwerk:** Zuerst kam bei 13 trotzdem „Feuerwerk“ zuerst. Mit `shapes` (dunkle Umrisse sprechen für Straße und Häuser) und dem Suchen auf ausgerichteten Bildern sind es 7: Autofahrten durch die Scheibe, wo vorher gar kein Bild ging, und zwei Reels mit Leuchtreklame und Schnitten. „Lichtspuren“ steht dann daneben.
- **Verworfen:** Hochpass je Farbe (Rot wurde Türkis), den Dunst dämpfen (graue Flecken).
- **Schwach:** schnelle Schwenks mitten im Stück, Fontänen am Boden mit Leuten daneben.
- **„Auto“ lässt den Nachthimmel schwarz** (`void` in `Look.kt`): Leeres, glattes Schwarz wurde beim Aufhellen grau (Helligkeit 13 → 38 von 255, jetzt 20). Aufgehellt wird weiter, was heller ist als der Himmel, also die Stadt darunter. Ein erster Versuch nahm das Aufhellen im ganzen Bild zurück; das machte dunkle Städte schlechter und flog raus.
- **Feuerwerk heißt jetzt Feuerwerk:** In 7 neuen Szenen mit Feuerwerk (PD12M) saßen die Ausschnitte, aber die Namen waren „Spinne“, „Brunnen“, „Laterne“ oder fehlten. Neue Wörter für OWL-ViT halfen nur halb. Jetzt vergleicht `taste.onnx` den fertigen Ausschnitt mit `sparks.bin` (ein Vektor für Feuerwerk, 19 zum Vergleich, aus dem Textteil von TinyCLIP): 31 von 35 Ausschnitten erkannt, kein Fehlalarm bei rund 190 anderen. Die Ausschnitte selbst ändern sich nicht.
- **Gegengeprüft** von einem zweiten Agenten, zehn Funde, alle behoben oder bewusst gelassen: endloser Ladekreis nach einem Fehler, wandernde Laternen als „Funken“, Videos mit fehlenden Bildern.
- **Nicht auf dem Handy geprüft:** Feuerwerk-Videos vom S25 und wie lange es dort rechnet.

### 6.0: Lichtschrift (Silvester 2026)
- **Mit Wunderkerze oder Handylicht „2027“ in die Luft schreiben, ein Freund filmt:** Kamera → Werkzeuge → „Langzeit“ macht daraus ein Foto mit der ganzen Schrift. `LightWriting.find` verfolgt das hellste neue Licht von Bild zu Bild. Eine Hand bewegt sich weiter, wie sie gerade unterwegs war; Funken, Reklame und Autos leuchten mal hier, mal da.
- **Von selbst lesbar:** Für die Kamera steht die Schrift seitenverkehrt. Wandert das Licht im Bild von rechts nach links, dreht die App das Foto um. „Spiegeln“ dreht es zurück.
- **Ausgerichtet ohne das Licht:** Die normale Ausrichtung (`LongShot.of`) ließ sich vom Licht mitziehen und warf 16 bis 40 von 90 Bildern weg, dann fehlte eine Ziffer. `LightWriting.still` blendet das Licht aus und richtet sich nach den Lampen dahinter. Erst von Bild zu Bild, damit die Hand auch langsam wandern darf, dann noch zweimal jedes Bild gegen das Übliche in dieser Lage. Ohne den ersten Schritt fiel die Ausrichtung bei langsamem Wandern still ganz aus.
- **Gemessen an 12 selbst gerechneten Videos** (Wunderkerze oder Handylicht vor echten Nachtvideos, mit Wackeln, verschieden schnell, auch gespiegelt und als Herz): 10 erkannt, bei allen 10 sind alle Ziffern da. In einem davon rutscht die erste Ziffer, weil dort der Hintergrund schwenkt und die aufgemalte Schrift nicht mit. Nicht erkannt: „2027“ in 2,5 Sekunden (dann ist „Lichtschrift“ nur antippbar) und Schrift vor einer Straße voller Autos (dort zeigt „Lichtspuren“ dasselbe Bild).
- **Gegenprobe:** 42 echte Videos ohne Schrift (20 Feuerwerk, 20 Nacht, 2 Wunderkerzen unscharf): kein Fehlalarm. Der erste Versuch hatte 7.
- **Kein echtes Video:** Frei lizenzierte Aufnahmen von Lichtschrift ließen sich nicht finden. Wie es mit einer echten Wunderkerze und dem S25 aussieht, ist offen.
- **Alle Videos für „Langzeit“ und „Bewegung“ zählen jetzt bis 13 statt 10 Sekunden:** Selbst gefilmt sind es bis zu zwölf, bei zehn fehlten Anfang und Ende und damit vielleicht eine Ziffer. Ist ein Video aus der Galerie länger, sagt die App das dazu.
- **Gegengeprüft** von einem zweiten Agenten, acht Funde, sieben behoben: Ausrichtung bei wandernder Hand, ein Test, der das gar nicht prüfte, fehlende Sekunden, doppelte Rechnerei, unstimmige Texte. Gelassen: Bei Feuerwerk ohne festen Halt bleiben rund 60 MB mehr im Speicher.
- **Suche, angesehen, nichts geändert:** 41 weitere neue Szenen (Winter, Nacht, Tiere). Fast alle Ausschnitte sitzen; schwach sind ein Baumstamm, ein Zaun und ein rechts angeschnittenes Haus, ein Opossum heißt „Hase“.

### 6.1: Dein Jahr (1.1.2027)
- **Fotos → „Ausflüge“ → „Dein 2026“:** die besten zehn Fotos des Jahres als Karussell oder Video. Ein Jahr gibt es ab 30 Kamerafotos aus mindestens drei Monaten (`Outings.of`), das laufende erst im Dezember. Von Dezember bis Februar steht es obenan, sonst hinter den Ausflügen. Fotos bis vier Uhr früh zählen zum Tag davor, das Feuerwerk an Neujahr also noch zum alten Jahr.
- **Auswahl (`Highlights.Year`):** Angesehen werden höchstens 900 Vorschaubilder, genau bewertet 200, jeder Monat bekommt gleich viele Plätze, Favoriten aus der Galerie sind immer dabei und zählen 0,1 mehr. Jedes weitere Foto aus demselben Monat muss 0,1 besser sein.
- **Video:** der Reihe nach, vorn „MEIN 2026“ über ein paar kurzen Bildern, danach steht der Monat auf jedem Foto. „Mit Monaten“ schaltet die Schrift ab. Sie steht so hoch, dass Instagrams Name und Knöpfe sie nicht verdecken.
- **Zettel bleiben draußen:** Arbeitsblätter, Hefte, Kassenzettel, Tafeln und Bildschirme erkennt `taste.onnx` jetzt an `paper.bin` (nur Vergleich mit Worten, nicht geübt). Sie werden in Ausflügen und im Jahr nicht mehr angekreuzt, solange es genug anderes gibt, und kommen bei „Schätze“ ganz zuletzt dran.
- **Gemessen:** 63 von 64 selbst gebauten Zetteln auf Tischen erkannt, von 896 gewöhnlichen Fotos keins verwechselt. Bei 180 Archivbildern (PD12M, Commons) trifft es Briefe, Formulare, Kassenzettel und beschriebene Tafeln; Menschen vor einer Tafel meist nicht, so soll es sein. **Echte Arbeitsblätter vom Handy waren nicht dabei.**
- **Gegenprobe an 270 heiklen Fotos** (Schilder, Graffiti, Läden, Cafés, Plaketten, Wände): fünf gelten als Zettel, darunter drei, die welche sind. Falsch sind zwei Kreidetafeln vor Cafés; darum werden Zettel bei „Schätze“ nicht verworfen, nur nach hinten gestellt.
- **Zwei zusammengestellte Jahre** mit je rund 790 Fotos, ungleich auf die Monate verteilt, mit Serien, Zetteln und Favoriten: 10 und 9 verschiedene Monate unter den zehn Fotos, mit der Auswahl für Ausflüge nur 5 und 8. Die Bilder wirken gleich gut. Rechenzeit auf zwei Kernen hier 40 Sekunden; auf dem Handy nicht gemessen.
- **Gegengeprüft** von einem zweiten Agenten, sechs Funde, alle behoben. Der wichtigste: „Schätze“ hätte ganze Jahre als Ausflug gezeigt, womöglich mit Absturz (`Outings.trips` liefert nur Ausflüge). Außerdem sucht die App in vollen Jahren jetzt neben den gewählten Fotos nach dem schärferen und dem mit offenen Augen, und neue Favoriten führen zu einer neuen Auswahl.

### 6.2: Aufgeräumt, und ein stiller Fehler in der Suche (2.1.2027)
**Layout**
- **Gezogene Kachel behoben:** Bei „Schätze“ (Fotos) bestimmte das Vorschaubild mit seiner Pixelhöhe, wie hoch die Kachel wurde. Jetzt zählt nur noch der Text (`matchParentSize`), geprüft mit `ScreenshotTest.kachelnBleibenFlach`.
- **Alle Bildschirme automatisch geprüft:** `LayoutCheck.kt` sucht in jedem Bildschirmfoto der Tests nach Texten, die übereinander liegen, abgeschnitten sind oder mitten im Wort umbrechen. Andere Größen: `gradle :app:testDebugUnitTest --tests '*ScreenshotTest' -Pschirm=w360dp-h780dp:1.3`. Gelaufen mit 360 × 740 bei Schrift 1,3, 360 × 780 bei 1,0 und 800 × 1200 bei 1,1. Zwei Meldungen sind Fehlalarme („23_timer_laeuft“, „91_lebend_weniger“).
- Dabei und bei der Gegenprüfung gefunden und behoben: abgeschnittene Sortierung beim Aufräumen, „Vorher/Nachher“ über dem Hinweis, abgeschnittene Knöpfe unter dem Sucher, zu lange Hinweise, Kacheln nach „Auswählen“ verschwunden, „Tippe „Suchen““, obwohl der Knopf „Details“ hieß.

**Suche**
- **Stiller Fehler seit 4.9:** Der gespiegelte zweite Blick wurde für die Endrunde ausgerechnet, aber nicht verwendet: `rank` nahm die Note von vorher. Gewirkt hat er nur im Feinschliff und im Fernblick. Jetzt zählt er.
- **Dazu etwas weiter und etwas enger (`Models.eyeSteady`):** Jeder der letzten zwölf wird zusätzlich mit dem Faktor 1,05 und 0,95 angesehen, gerade und gespiegelt. Messwerte oben. Größe der App und Suchzeit bleiben gleich.
- **Belichtung und Motiv** gehören jetzt zum fertigen Rahmen. Vorher blieb ein Foto 0,7 Blenden dunkler, auch wenn der Feinschliff den Abendhimmel hinausgeschoben hatte.
- **Fernblick:** wird nicht mehr fast so breit wie das ganze Bild, um ein langes Banner lesbar zu halten (`FAR_WIDEST`), wird nach so einem Schritt neu benotet und kennt den Namen seines Motivs. Dadurch sucht die Kamera am Ziel nicht unnötig ein zweites Mal.
- **Leute im Fernseher** zählen nicht mehr als echte Menschen. Vorher konnte der Rahmen hochrutschen, um den Kopf des Nachrichtensprechers zu retten.
- Kleineres: „Lieber das Lebendige“ beachtet das gewählte Format, „Details“ bleibt beim Retten eines Wortes eng, gleiche Ausschnitte sieht das Auge nur einmal an.
- **Halbe Leute am Rand:** Seit dem gelernten Feinschliff (4.2) kostete eine halb abgeschnittene Person nichts mehr, wenn sie zur eigenen Gruppe gehörte. Jetzt gibt es dafür wieder einen Abzug (`FIT_HALVED`), das ist die deutlichste Verbesserung in 6.2.
- **Testbild für den Selbsttest** ist jetzt ein rotes Häuschen statt eines blassen Strandflecks. Der alte Fleck lag zu knapp zwischen nah und weit (`PROBED`).

## Stand
Version 6.2: Layout aufgeräumt, stiller Fehler in der Suche behoben, siehe oben. Alle 569 Tests grün. Auf dem Handy noch nicht geprüft.
Version 6.1: Dein Jahr, Zettel bleiben draußen, siehe oben. Alle 565 Tests grün. Auf dem Handy noch nicht geprüft, vor allem: wie lange die Suche bei Tausenden Fotos dauert.
Version 6.0: Lichtschrift, siehe oben. Alle 559 Tests grün. Auf dem Handy noch nicht geprüft, vor allem: eine echte Wunderkerze und wie lange es rechnet.
Version 5.9: Feuerwerk aus einem Video, schwarzer Nachthimmel in „Auto“. Alle 555 Tests grün.
Version 5.7: Licht aufs Gesicht, keine unscharfen Funde mehr, siehe oben. Alle 547 Tests grün. Auf dem Handy noch nicht geprüft, vor allem: wie Selfies im Gegenlicht mit „Auto“ wirken.
Version 5.6: weicher Hintergrund bei Porträts, siehe oben. Alle 536 Tests grün. Auf dem Handy noch nicht geprüft, vor allem: wie lange die Unschärfe braucht und wie die Haarkanten bei echten Selfies aussehen.
Version 5.5: Auto-Zoom gegengeprüft, Gesichter im Dunkeln, siehe oben. Alle 527 Tests grün. Die Posen benutzt Daniel schon auf dem Handy, der Auto-Zoom ist dort noch nicht bestätigt.
Version 5.1: „Schätze“ besser sortiert, Selbsttest, siehe oben. 501 Tests grün. Auf dem Handy noch nicht geprüft.
Version 5.0: lernt Filter und Geschmack bei „Schätze“ auf dem Handy, siehe oben. Alle 494 Tests grün. Auf dem Handy noch nicht geprüft.
Version 4.9: jedes Feature überdacht, siehe oben. Alle 476 Tests grün. Auf dem Handy noch nicht geprüft, vor allem: ob „Rahmen“ genau dort liegt, wo der gelbe Rahmen war, und ob man das Piepen aus ein paar Metern hört.
Version 4.8: App für lange Zeit ohne Updates abgesichert, Sicherung für ein neues Handy. Die Suche ist unverändert. Alle 451 Tests grün. Auf dem Handy noch nicht geprüft; voller Speicher, Neunummerierung und Startabsturz nur in Tests nachgestellt.
Version 4.7: „Schätze“ sucht schneller, findet mehr und hört auf, wenn es sich nicht mehr lohnt; aus den Funden werden fertige Reihen für Karussell, Video, Collage und Feed, dazu Durchsehen per Wischen und ein Fund des Tages. Auswahl der Ausschnitte in der Kamera wie in 4.5. Alle 440 Tests grün. Auf dem Handy noch nicht geprüft, vor allem: das Tempo der Schätze-Suche und ob das Handy dabei warm wird.
Version 4.5: neues Auge für Auswahl, Fernblick und Feinschliff, geübt an neuen Fotos. Alle 406 Tests grün, auch `RepeatTest`. Der war bei 4.4 sehr wahrscheinlich nur rot, weil er bei voll ausgelastetem Rechner zu kurz wartete (5 statt jetzt 15 Sekunden). Auf dem Handy noch nicht geprüft.
Version 4.4: „Kurzfilm“ aus mehreren Videos, Vorschläge als kleine Bilder zum Antippen, Nachtfoto, Einstiege vom App-Symbol. 405 Tests, im vollen Lauf einer rot (`RepeatTest.aussortiertesAnsehen`), bei der ersten Wiederholung ein anderer (`schonBehaltenesInSerien`), beide mit „noch 2“ fehlt; danach sieben Durchgänge der Klasse grün. Ursache offen, der Code dahinter ist seit 4.1 unverändert. Auf dem Handy noch nicht geprüft.
Version 4.3: „Näher“ und „Weiter weg“, „Lebendes Foto“, lernt mit, wie nah man es mag („Wie nah ran“), rund 40 MB kleiner. Alle 373 Tests grün. Auf dem Handy noch nicht geprüft.
Version 4.2: gelernter Feinschliff (schneidet seltener etwas am Rand an), „Bewegungsbild“, schnellere Suche. Alle 351 Tests grün. Oberfläche im Emulator gesehen, auf dem Handy noch nicht geprüft.
Version 4.0: „Ausflüge“ (aus einem Tag mit vielen Fotos direkt ein Beitrag), Symmetrisches steht genau in der Mitte. Alle 313 Tests grün. Auf dem Gerät noch nicht geprüft.
Version 3.8: Karussell und Video aus mehreren Fotos, Regler für Motiv, Hintergrund und Himmel, Neigen, Rückgängig, Gleicher Look, Timer, Fotos aus anderen Apps bearbeiten. Rund 60 Fehler behoben, der Fernblick rückt fein nach. Alle 283 Tests grün. Auf dem Gerät noch nicht geprüft.
Version 3.7: „Langzeit“ (ein Foto aus einem kurzen Video) und „Goldenes Licht“ (Sonnenzeiten ohne Internet). Der Fernblick schneidet keine Wörter mehr durch. Alle 253 Tests grün. Auf dem Gerät noch nicht geprüft.
Version 3.6: Doppelbelichtung, „Linien senkrecht“ und „Aufrichten“ im Editor. Von selbst wird nur noch die Schieflage ausgeglichen, das spart Rand. Alle 241 Tests grün. Auf dem Gerät noch nicht geprüft.
Version 3.5: „Feed planen“ (bis zu neun Fotos wie im Profil, ein Look für alle) und weniger halbe Leute am Bildrand. Alle 232 Tests grün. Auf dem Gerät noch nicht geprüft.
Version 3.4: vier Filter neu abgestimmt, abgeschnittene Köpfe kommen zurück ins Bild. Alle 226 Tests grün. Auf dem Gerät noch nicht geprüft.
Version 3.3: bessere Filter-Vorschläge bei trübem Licht, drinnen, Menschen, Himmel und Wasser. Alle 225 Tests grün. Auf dem Gerät noch nicht geprüft.
Version 3.2: Große Motive wie Autos, Tore und Türme bekommen durchs Ultraweit Platz drumherum. Alle 225 Tests grün. Auf dem Gerät noch nicht geprüft.
Version 3.1: Schilder sind jetzt Motive (Wegweiser, Straßenschild, Ladenschild). Alle 225 Tests grün. Auf dem Gerät noch nicht geprüft.
Version 3.0: Der Rand schneidet keine lesbaren Wörter mehr durch, wenn es sich vermeiden lässt. Alle 224 Tests grün. Auf dem Gerät noch nicht geprüft.
Version 2.9: Der Fernblick zeigt Motive ganz, der erste Vorschlag erscheint früher. Alle 223 Tests grün. Auf dem Gerät noch nicht geprüft, vor allem: ob „Anderer Vorschlag 1/2“ einen Moment nach dem Rahmen sauber dazukommt.
Version 2.8: „Auto“ an fertigen Fotografen-Fotos ausgerichtet (dunkler, mehr Kontrast, ruhigere Farben), bei Schnee steht Auto vorn. Schon mit Auto bearbeitete Fotos sehen beim nächsten Öffnen etwas anders aus. Alle 221 Tests grün. Auf dem Gerät noch nicht geprüft.
Version 2.7: Der erste „andere Vorschlag“ ist jetzt ein Fernblick, ein enger Ausschnitt aus der Weite. Alle 220 Tests grün. Auf dem Gerät noch nicht geprüft.
Version 2.6: gleiche Vorschläge, ein Drittel schneller, und das Ultraweit schaltet früher um. Alle 219 Tests grün. Auf dem Gerät noch nicht geprüft.
Version 2.5: zweiter Blick durchs Ultraweit, wenn der normale kein klares Motiv zeigt. Alle 218 Tests grün. Auf dem Gerät noch nicht geprüft, vor allem: wie lange beide Suchen zusammen dauern und wie sich das Umschalten der Linse anfühlt.
Version 2.4: gelernter Geschmack in der Suche, schneller, mehr Erkennung bei wenig Licht, niemand wird geköpft, ruhiger Sucher ohne Pfeil, „Anderer Vorschlag 1/4“, „Auto“ richtet sich nach dem Erkannten. Alle 215 Tests grün. Auf dem Gerät noch nicht geprüft, vor allem: wie lange die Suche auf dem S25 dauert, ob echte Abendfotos wie in der Nachbildung erkannt werden und wie sich der ruhigere Rahmen in der Hand anfühlt.
Version 2.3: Nebel, Schnee, Sonnenstrahlen und „Nur Motiv farbig“. Suche unverändert (vier Versuche gemessen und verworfen). Alle 204 Tests grün. Auf dem Gerät noch nicht geprüft, auch nicht: ob Instagram die Karussell-Seiten (2.2) als einen Beitrag annimmt und ob beim Tippen von „Schrift dahinter“ genug Foto zu sehen bleibt.
Version 2.1: Schätze aus der Galerie, Galeriefotos werden gerade gerückt. Alle 186 Tests grün. Auf dem Gerät noch nicht geprüft.
Version 2.0: 3D-Bewegung als zweites Video, keine schwachen Lückenfüller mehr bei den Vorschlägen. Auf dem Gerät noch nicht geprüft.
Version 1.9: Als Video, Leute im Hintergrund antippen, ausgewogenere Suche, 16 neue Wörter für kleine Tiere. Auf dem Gerät noch nicht geprüft, vor allem ob das Video auf dem S25 sauber läuft (Farben, Dauer) und wie lange das Finden der Leute dauert.
Version 1.8: Putzen, Im Foto suchen, Shooting, Collage. Auf dem Gerät noch nicht geprüft, vor allem wie lange Putzen und „Im Foto suchen“ dauern, ob das Shooting die Person sicher sieht und ob die Ansagen gut zu hören sind.
Version 1.7: offene Augen in Serien, Filter „Aus Bild“, „Fast gleich“ beim Aufräumen. Auf dem Gerät noch nicht geprüft, vor allem wie lange die Auswahl nach dem Auslösen jetzt dauert und wie schnell die Suche nach Serien in einer großen Galerie ist.
Version 1.6: „Doppelte“ unter Aufräumen, „Neu suchen“ zeigt etwas anderes statt derselben Stelle, dazu gut 25 Fehler aus einer gegenseitigen Prüfung in zwei Durchgängen. Auf dem Gerät noch nicht geprüft.
**Fehler in 1.5:** Nach dem Papierkorb meldete die App wohl „ließen sich nicht löschen“. Android findet eine Datei unter ihrer Nummer auch im Papierkorb, die nachgestellte Galerie im Test nicht. 1.6 erkennt solche Fälle beim Öffnen und trägt sie nach.
Version 1.5: Aufräumen zeigt kein Foto mehr zweimal. Daniel bekam dasselbe Foto fünfmal, obwohl es schon gelöscht war. Bis 1.4 merkte sich die App nur die Nummer der Datei, nicht das Bild, und prüfte nicht, ob Android wirklich gelöscht hat. Auf dem Gerät noch nicht bestätigt, welche der beiden Ursachen es war.
Version 1.4: Posen mit echten Vorbildern, „Allein“, Auswahl, Editor nach Vorbild, Platz in Blickrichtung. Auf dem Gerät noch nicht geprüft, vor allem Stimme, Ansagen aus ein paar Metern Entfernung und wie schnell die Haltung verfolgt wird. Alltagsfotos unverändert (38 und 59 von 79, Doppelte 0 von 63); bei Profilblick ist in 70 % statt 63 % der ersten Vorschläge vor dem Gesicht mindestens so viel Platz wie dahinter.
Version 1.3: neues Aussehen mit Menü, Tiefe, Unschärfe, eigenes Symbol. Auf dem Gerät noch nicht geprüft, vor allem Dauer der Suche und der Unschärfe. Alltagsfotos: erster Vorschlag trifft 38 von 79 (1.2: 39), irgendeiner 59 (57), Doppelte 0 von 63. Die Gestaltungs-KI rechnet vier Rahmen auf einmal, das ist ein Drittel schneller.
Version 1.2: Daniel bekam fast jedes Foto zweimal. Auf dem Gerät noch nicht geprüft. Vier Ursachen, alle behoben:
- Naher und weiter Rahmen derselben Stelle galten als zwei Vorschläge (`Composer.same`; in Testsuchen 104 von 148, jetzt 2 von 93 beim zweiten Vorschlag).
- Der zweite Blick lief auch, wenn das Motiv schon klar war (jetzt nur bei `Suggestion.open`).
- Nach dem Foto schlug die Suche dieselbe Stelle wieder vor. Jetzt merkt sich `Guide.remember` die Richtung für zwei Minuten: „Das hast du schon. Dreh dich weiter“. Stern, Zoom, Format und Rundum löschen das Gedächtnis.
- Teilen und Insta legten jedes Mal eine Kopie in die Galerie. Jetzt geht das über den Zwischenspeicher (`PhotoStore.share`, FileProvider), und zweimal Speichern derselben Fassung ergibt nur eine Datei (`Library.isSaved`). Original und gespeicherte Fassung liegen weiter beide in der Galerie.
- Erkennung: erster Vorschlag trifft 39 statt 34 von 79 Alltagsfotos.
Version 1.1: Versteckte Motive (Daniels Wunsch nach einem Video, in dem im Weitwinkel nur Palmen und Pier zu ahnen sind und erst aus der Nähe ein Musiker auftaucht). Auf dem Gerät noch nicht geprüft, vor allem der zweite Blick und die Dauer der Suche.
- Suche: Kleines in der Ferne bekommt einen engen Rahmen (`CLOSER`, `NEAR`), feine Umrisse vor hellem Himmel zählen als interessant (`outline`), die Dinge-Erkennung sieht in 16 kleine Kacheln, wenn sonst nichts Deutliches da ist, und 33 neue Wörter für draußen.
- Zweiter Blick: Führt ein Vorschlag um mehr als das 2,2-Fache heran, wertet `CameraEngine.lookCloser` am Ziel noch einmal aus (`Composer.closer`). Weitergeführt wird nur zu Mensch, Tier, Statue, Boot usw. und nur bei klarem Gewinn (`Guide.refine`). Abdrücken geht jederzeit, von Hand verschoben wird nichts mehr umgelenkt.
Version 1.0 (nach 0.9): Auto steht in beiden Filterlisten immer ganz vorne (Daniels Wunsch), auch wenn etwas anderes empfohlen ist (`withAuto`). Die Listen aus dem Composer beginnen weiter mit der Empfehlung, umsortiert wird erst in der Oberfläche.
Version 0.9: Neue Aufnahmen bekommen in `ResultRoute` gleich den empfohlenen Filter (`Library.isNew`, nur Filter, nie der Ausschnitt; einmal je Foto). Vorher-Nachher-Strich (`Compare`) auch dort, deckungsgleich über `Darkroom.before`. Erkennung: Viele kleine Speisen zählen zusammen als Essen.
Version 0.8: Filter passend zum Motiv statt immer warm. Aufräumen funktioniert laut Daniel auf dem Gerät.
Version 0.7: Daniel sah beim Aufräumen nur Blickwinkel-Fotos. Ursache nicht sicher (Teilfreigabe oder Sortierung), darum: Anleitung zum vollen Zugriff bei Teilfreigabe, eigene Fotos stehen hinten, Album-Auswahl.
Version 0.6: Galerie aufräumen. Auf dem Gerät noch nicht geprüft, vor allem HEIC, Papierkorb-Rückfrage und Aufnahmeort (in Tests nicht nachstellbar).
Version 0.5: Erkennung schöner Dinge mit Namen, zweiter Blick aus der Nähe, Rundumblick. Die APK ist durch das neue Modell deutlich größer; die Modelle werden eingeblendet statt kopiert (`noCompress`). Auf dem Gerät noch nicht geprüft, vor allem Dauer der Suche und Speicher.
Version 0.4: fertige Versionen, Insta-Größe, Serie, Tipps. Seit 0.3: Editor, Bibliothek, Posen, Selfie-Kamera, Formate, Profi-Regler. Auf dem Gerät noch nicht geprüft, vor allem Serie, Selfie-Kamera, ISO/Zeit und RAW.
Version 0.2.1: Schutz vor Überbelichtung (Daniel hatte mit 0.2 einmal ein massiv überbelichtetes Foto). Auf dem Gerät noch nicht bestätigt.
Version 0.2: neue Motivsuche, 17 Filter mit Stärke-Regler, Geradestellen, sofortiger Auslöser. Version 0.1 lief bei Daniel auf dem S25 gut.
Noch nicht auf dem Gerät geprüft: Dauer der Suche mit den größeren Modellen, Auslöser, Geradestellen mit echter Handylage, Querformat, Bildqualität gegenüber der Samsung-Kamera.
Falls die Bildqualität nicht reicht: Idee war ein Overlay über der Samsung-Kamera (Bedienungshilfe).
