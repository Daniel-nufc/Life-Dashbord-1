# Namen bleiben lesbar: Die App ist nicht geheim, und Fehlermeldungen sollen verständlich sein
-dontobfuscate
# Die native Bibliothek sucht diese Klassen und Felder beim Namen
-keep class ai.onnxruntime.** { *; }

# Der Bericht in den Einstellungen nennt Datei und Zeile eines Fehlers. Ohne das stünde dort nur eine Kennung von R8
-keepattributes SourceFile,LineNumberTable
