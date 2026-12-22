# Blickwinkel – Kamera, die den besten Ausschnitt findet

Eigenständige Android-App für Daniel (Galaxy S25). Ablauf wie bei den iPhone-Apps aus seinen Beispielvideos, aber komplett eigener Code:
weit anpeilen → „Ich suche deinen Ausschnitt …“ → gelber Rahmen gleitet ein, gestrichelte Linie zeigt hin →
„Handy nach links“ → automatische Zoomfahrt → grün „Perfekt. Abdrücken!“ → Look, Rahmen, Story-Format, teilen.
Rahmen lässt sich auch selbst ziehen. **Alles läuft auf dem Handy, die App hat keine Internet-Berechtigung.**

## Aufbau
| Was | Wo |
|---|---|
| Ausschnitt-Suche (Regeln + KI-Note) | `composer/…/Composer.kt` |
| KI-Modelle ansprechen (ONNX Runtime) | `composer/…/Models.kt` |
| Führung: Rahmen klebt per Bewegungssensor in der Welt, Zoomfahrt, Hinweise | `composer/…/Guide.kt` |
| Farb-Looks | `composer/…/Look.kt` |
| CameraX, Sensor, Belichtung, Auslösen | `app/…/CameraEngine.kt`, `PoseTracker.kt` |
| Oberfläche | `app/…/CameraScreen.kt`, `ResultScreen.kt` |
| Export, weißer Rahmen, Story | `app/…/PhotoStore.kt` |

`composer` ist reines Kotlin und wird auf echten Fotos geprüft:
`./gradlew :composer:test --tests '*PhotoLab*' -Pphotos.dir=/fotos -Pphotos.out=/ergebnis`

## Foto-Regeln, die eingebaut sind
- Näher ran statt „normales Foto“; Motiv auf Drittel **oder** Mitte; ruhiger Rand, oben nichts anschneiden.
- Horizont: spannender (warmer) Himmel bekommt zwei Drittel, langweiliger ein Drittel. Wasserwaage.
- Tiefe: Vorder-, Mittel- und Hintergrund sollen sich in der Helligkeit trennen.
- Menschen: Augen aufs obere Drittel, nie an Hüfte, Knie oder Knöchel abschneiden.
- Helle Himmel werden 0,2–1,1 Blendenstufen dunkler belichtet. Look „Auto“ hebt blasse Farben an und schont Hauttöne.
- Noch nicht drin: Blickrichtung (Platz vor dem Gesicht), führende Linien.

## Modelle (`app/src/main/assets`)
| Datei | Modell | Lizenz |
|---|---|---|
| `u2netp.onnx` | U²-Net-p, huggingface.co/BritishWerewolf/U-2-Netp | Apache 2.0 |
| `yolox.onnx` | YOLOX-nano 0.1.1rc0 (Megvii), huggingface.co/skillsafe-ai/yolox-nano | Apache 2.0 |
| `nima.onnx` | NIMA MobileNet, huggingface.co/cromsc/nima-mobilenet-aesthetic | **keine Angabe** – vor einer Veröffentlichung klären oder ersetzen |

## Bauen
Android SDK wie in der `CLAUDE.md` im Hauptordner einrichten, `sdk.dir` in `kamera/local.properties`.
Der Schlüssel liegt **nicht** in Git (Daniel hat `blickwinkel-release.jks` und das Passwort, Alias `blickwinkel`).
SHA-256 des Zertifikats: `2bd5bc13906cd95fa4f4ba14e5dd20469abff0b72f58c64df6d44bac9e9a7a23` – muss gleich bleiben, sonst geht kein Update.
```bash
export BLICKWINKEL_KEYSTORE_PATH=/pfad/blickwinkel-release.jks BLICKWINKEL_KEYSTORE_PASSWORD='…'
./gradlew --parallel :composer:test :app:testDebugUnitTest :app:assembleRelease
```
Vor jedem Update `versionCode` in `app/build.gradle.kts` erhöhen.

## Stand
Version 0.1 ist der erste Prototyp. Auf einem echten Gerät ist noch nichts geprüft: Linsenwechsel beim Zoom, Bildqualität
gegenüber der Samsung-Kamera, wie fest der Rahmen klebt (`PREVIEW_DELAY_NANOS`), Geschwindigkeit der Suche.
Falls die Bildqualität nicht reicht: Idee war ein Overlay über der Samsung-Kamera (Bedienungshilfe).
