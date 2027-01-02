# Prüfung des ausgelieferten Server-JARs

## Anlass

Beim lokalen Rollout am 02.01.2027 fiel auf: Der Java-Quellstand enthielt bereits
die Importgrößenbegrenzung, das eingecheckte `application/lib/OpenRobertaServer.jar`
jedoch noch nicht alle zugehörigen Klassen. Die bisherigen Source-Tests waren
grün, obwohl im auslieferbaren Paket `ProgramImport.class` fehlte und zwei
Importklassen veraltet waren. Die HTTP-Host-Prüfung war enthalten.

Der Paketfix ergänzt ausschließlich die folgenden drei Einträge aus einem
erfolgreichen aktuellen Maven-Build:

- `de/fhg/iais/roberta/javaServer/provider/ProgramImport.class`
- `de/fhg/iais/roberta/javaServer/provider/FullRestRequestProvider.class`
- `de/fhg/iais/roberta/javaServer/restServices/all/controller/ClientProgramController.class`

Alle übrigen JAR-Einträge bleiben inhaltlich erhalten. Es gibt keine Änderung an
Produktquellen, Bibliotheksversionen, Browserdateien, Datenbankformat oder
Roboter-Bridges. Der bereits korrigierte eingefrorene lokale Januar-Release wird
dadurch nicht verändert.

## Zwei ergänzende Nachweise

`npm run test:static-resources` kontrolliert neben dem Browser-Importverhalten
jetzt auch den Importmarker, den Ablehnungsschlüssel im Request-Reader und die
Marker-Verwendung des Endpunkts im eingecheckten JAR. Dies ist ein schneller
Strukturnachweis, kein Ersatz für die folgenden Verhaltenstests.

`npm run test:packaged-server` führt bestehende Java-Tests gegen die tatsächlich
ausgelieferten Produktklassen aus:

1. Erforderliche Sicherheitsklassen im Paket prüfen.
2. Vier bestehende Testklassen in ein temporäres Verzeichnis kompilieren.
   Als Produkt-Classpath sind ausschließlich JARs aus `application/lib` erlaubt;
   ein leeres Source-Verzeichnis verhindert implizites Kompilieren von Produktcode.
3. Die 15 JUnit-Tests mit demselben Paket-Classpath ausführen: lokale Host-Grenze,
   Bindung, Importgrenzen und Jetty/Jersey-HTTP einschließlich Chunked-Requests
   und normaler Anfragen nach einer Ablehnung.
4. Temporäre Testklassen entfernen. `target/classes`, Maven-Produktartefakte und
   `target/test-classes` werden zu keinem Zeitpunkt auf den Classpath gesetzt.

Die Tests brauchen weder Datenbank noch TCP-Port oder Roboter. Die vorhandenen
JUnit-/Hamcrest-Testabhängigkeiten müssen zuvor durch einen normalen Maven-
Testlauf im Cache liegen; das Skript lädt oder installiert nichts nach und fügt
keine Produktionsabhängigkeit hinzu. Benötigt werden Python 3 und ein JDK.
Bei mehreren Java-Installationen ist `JAVA_HOME` auf ein vollständiges JDK
mit `bin/java` und `bin/javac` zu setzen. Eine reine Java-8-JRE reicht zum
Ausführen von CodeON, aber nicht zum Kompilieren dieser Testklassen.
Für ein abweichendes Maven-Repository kann `--maven-repo <Pfad>` angegeben werden.

## CI und Negativprüfung

Die Java-11-/Java-21-Matrix führt die isolierte Paketprüfung nach der bisherigen
Server-Paketierung aus. Der Architekturgraph fordert die Prüfgruppe ausdrücklich
für Änderungen am eingecheckten Server-JAR und am Paketprüfskript an.

Mit `--server-jar <Pfad>` kann ein alter Paketstand geprüft werden. Der normale
Server-JAR-Pfad wird dabei aus dem Classpath entfernt und nicht als Fallback
hinzugefügt. Das gesicherte alte JAR wurde vor der Korrektur gezielt geprüft:
Abbruch mit fehlendem `ProgramImport.class`, Exitcode 1. Das stellt sicher, dass
vorhandene, korrekte Maven-Build-Ausgaben den Fehler nicht mehr verdecken.

Die Meldung über fehlende Testabhängigkeiten bedeutet, dass zuerst die
dokumentierten Maven-Tests auszuführen sind; sie wird nicht als bestandene
Paketprüfung oder als übersprungener Sicherheitstest gewertet.

## Rücksprung

Ausgangsstand ist `990de2f99f0728eb8e7519416dee69db7f989e0f`. Der Paketfix und
die zusätzliche Prüfgate werden gemeinsam versioniert. Ein Revert des getrennten
Änderungssatzes stellt den vorherigen GitHub-Stand her; eine Datenbankmigration
oder Änderung der bereits laufenden lokalen Installation ist nicht erforderlich.
