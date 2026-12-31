# Lokale HTTP-Host-Grenze — 31.12.2026

## Anlass und Verhalten

Die Bindung an `127.0.0.1` verhindert Zugriffe über externe
Netzwerkschnittstellen. Sie verhindert allein jedoch nicht, dass eine fremde
Domain nach einer DNS-Änderung auf den lokalen Webserver zeigt.

`LoopbackHostHandler` schützt deshalb zentral die statischen Webseiten und alle
REST-Endpunkte, bevor diese an die bisherigen Handler weitergereicht werden.
Er erlaubt genau einen Host-Header mit `localhost` (ohne Beachtung der
Großschreibung), `127.0.0.1` oder `[::1]`. Ein optionaler Port muss aus
ASCII-Ziffern bestehen und zwischen 1 und 65535 liegen. Es gibt keine
DNS-Auflösung und keine frei konfigurierbare Ausnahmeliste.

Die vom HTTP-Parser bestimmte Serveradresse wird ebenfalls geprüft, damit
absolute Request-URLs mit fremder Authority nicht durch einen lokalen
Host-Header legitimiert werden. Forwarded-Header erweitern die Allowlist nicht.

Abgewiesene Anfragen erhalten HTTP 403 und einen festen Text ohne Spiegelung
der Eingabe; die Antwort darf nicht gecacht werden. Manche ungültigen oder
doppelten HTTP-Header weist bereits Jetty mit HTTP 400 ab. Auch HTTP/1.0 ohne
Host ist nicht mehr erlaubt. Browser, normale lokale Starter und die
HTTP-Clients mit den dokumentierten lokalen URLs senden einen Host-Header.

## Umfang

- Alle fünf Robotersysteme nutzen dieselbe HTTP-Grenze.
- Browserdateien, Compiler, Datenbankformat, Bridges und Roboterbefehle werden
  durch diesen Änderungssatz nicht angepasst.
- Es werden keine Produktionsabhängigkeiten hinzugefügt oder aktualisiert.
- Diese Host-Prüfung ist keine vollständige Origin-/CSRF-Prüfung und kein Schutz
  vor lokalen Schadprogrammen. Sie ersetzt nicht die Loopback-Bindung.
- Reverse-Proxys, LAN-Domainnamen, beliebige Loopback-Aliasse und öffentlicher
  Betrieb werden nicht unterstützt.

## Regressionen und Paketierung

`LoopbackHostHandlerTest` verwendet den echten Jetty-HTTP-Parser über einen
`LocalConnector` im Speicher. Er benötigt weder Datenbank noch TCP-Port oder
Roboter. Er prüft gültige lokale Host-/Port-Kombinationen, beide geschützten
Routenbereiche, fehlende/doppelte/ungültige Header, fremde absolute URLs,
Forwarded-Header und normale lokale Anfragen nach einer Ablehnung.
Die Roboternamen in den Handler-Routen sind Testdaten; die wirkliche
Plugin-Kompatibilität wird zusätzlich mit den bestehenden aktiven
Roboter-/LEGACY-Tests geprüft.

Die neue Testsuite gehört zur bestehenden LEGACY-/Import-Prüfgruppe im
Architekturgraph und zur Java-11-/Java-21-CI. Der statische Local-only-Test
kontrolliert zusätzlich die Einbindung in `ServerStarter` und die enthaltenen
Klassen im eingecheckten Laufzeit-JAR.

Der Server-Reaktor wird aus den Quellen paketiert. Für das ausgelieferte
`application/lib/OpenRobertaServer.jar` werden nur die beiden geänderten bzw.
neuen Produktklassen übernommen; alle anderen ZIP-Einträge bleiben inhaltlich
erhalten. Dies hält frühere lokale Ressourcen und die vorhandene Paketierung
unverändert. Der Vergleich der beiden Klassen mit dem erfolgreichen Build
gehört zur lokalen Abnahme. Das eigentliche Maven-Build-JAR ist zusätzlich ein
Prüfartefakt, wird aber nicht als vollständiger Ersatz fremder Paketstände benutzt.

## Sicherung, Rücksprung und Auslieferung

Bei der anschließenden CI-Nachprüfung war das im Parent-POM eingetragene alte
Fraunhofer-/Netmedia-Plugin-Repository nicht erreichbar. Für alle neun dort
explizit versionierten Plugins wurde die jeweilige unveränderte POM-Version
bei Maven Central mit HTTP 200 verifiziert. Der zusätzliche Repository-Eintrag
wurde deshalb in einem getrennten Build-Commit entfernt; Maven nutzt seine
bisher bereits vorhandene Standardquelle Central. Plugin-/Bibliotheksversionen
und Prüfgates wurden dafür nicht geändert. Diese Build-Bereinigung verändert
die HTTP-Prüfung nicht.

Ausgangspunkt ist Commit `c6be5c6a32f9d90e8771eccb86448e6d3401f9b2` bzw. das Tag
`codeon-preview-2026-11-07`. Vor der Änderung wurde eine vollständige lokale
Git-Bundle-Sicherung erstellt und verifiziert. Die Änderung entsteht auf einem
eigenen Sicherheitsbranch.

Ein Rücksprung des Quell-/GitHub-Stands erfolgt durch Revert dieses getrennten
Commits. Die Datenbank benötigt keine Migration oder Wiederherstellung.
Ein bestehender eingefrorener lokaler Release wird durch Commit oder Push
nicht automatisch aktualisiert. Eine spätere lokale Übernahme muss deshalb
ausdrücklich als Rollout mit Prüfung und Rücksprung beschrieben werden.

Lokal bestanden: sechs neue Host-Tests; 20 gezielte Server-/LEGACY-/Importtests
einschließlich dieser sechs Tests; der aktive Roboter-Reaktor mit 158 gemeldeten
Tests (ein bereits deaktivierter `NonsequentialTest` übersprungen, keine Fehler);
neun Host-/Bindungstests nochmals mit dem eingecheckten JAR unter Java 8;
Architekturgraph, Local-only-Paketkontrolle, Browserressourcen-/Importverträge,
Sensor-Toolboxes, Cozmo-/Apitor-/3D-Simulation und Code-Buddy-Sicherheitsprüfung.

Ein zusätzlicher HTTP-Smoke-Test startete das paketierte JAR unter Java 8 auf
einem getrennten Loopback-Port mit eigener leerer Datenbank: lokale Host-Angaben
lieferten HTTP 200, die reguläre Initialisierung meldete alle fünf Systeme, und
ein fremder Host wurde sowohl für die Startseite als auch für `/rest/init` mit
HTTP 403 abgewiesen. Die Testinstanz wurde anschließend sauber beendet.

Lokale Testergebnisse und der konkrete PR werden nach Abschluss im externen
Arbeitsprotokoll `outputs/CodeON-HTTP-Host-20261231` festgehalten. Hardwaretests
oder ein vollständiger Browsertest werden durch die genannten Tests nicht
behauptet.
