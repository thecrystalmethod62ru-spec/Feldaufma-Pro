# Feldaufmaß Pro – Entwicklungsplan

Android, deutsche Oberfläche, Offline-first. Gemeinsame Objektdaten für Zeichnung, Detail, Mengen und Export. Keine automatische Doppelzählung; Freigabe vor Abrechnung.

## Verbindliche Entwicklungsreihenfolge – aktualisiert am 10.12.2026

**Feldaufmaß AI: fünf Module in der ausdrücklich bestätigten Entwicklungsreihenfolge.** Dieser Abschnitt hat Vorrang vor früheren Reihenfolgehinweisen. Bestehende Funktionen, Diagnostik und automatische Tests bleiben aktiv.

1. **Spatial AI – AR-Aufmaß:** OpenCV/ARCore-Tracking, Wiederregistrierung, Referenzpunkte, lange Trassen, automatische Speicherung/Wiederaufnahme auch nach Prozessabbruch, Bildschirmsperre und mehreren Tagen. Gräben, Breite, Tiefe, Länge, Höhen, Flächen, Leitungen, Rohre, Kabel und Formstücke. Angestrebte räumliche Abweichung höchstens 5 cm in kontrollierten Feldtests; keine Genauigkeitsgarantie. Zeichnung, Regelprofil, Querschnitt, Längsschnitt, Materialkataloge, Montage, Mengen und Projektpersistenz nur soweit für zuverlässige AR-Messung und deren Synchronisierung erforderlich weiterentwickeln. Bestätigte Messwerte schützen.
2. **Voice AI – AR-Sprachsteuerung:** Deutsch/Russisch und gemischte Fachsprache, möglichst lokale Spracherkennung und TTS; Punkte setzen, Maße/Leitungen/Materialien erfassen, Durchmesser korrigieren, Höhe fixieren, Ebenen steuern, Querschnitt aktualisieren und Messung fortsetzen. Gemeinsame typisierte Aktionen, Validierung, Undo/Redo, Rückmeldung erst nach erfolgreicher Änderung, keine erfundenen Maße. Keine unbeabsichtigte Mikrofonaktivierung.
3. **Dialog AI – Verständnis und Kontext:** natürlicher Dialog, Kontext aktueller Messung/Abschnitt/Objekt-ID, Auswahl per Fadenkreuz und Bestätigung bei Mehrdeutigkeit; komplexere Befehle, Korrekturen und Fachfragen, lokale Referenzen und freiwillige öffentliche Recherche. Computer Vision/OCR für sichtbare AR-Objekte und Markierungen, Unsicherheit anzeigen; keine vorgetäuschte Erkennung verdeckter Objekte. Lokales Modell nur nach Lizenz-, Qualitäts- und Geräteprüfung.
4. **Learning AI – überprüfbares Lernen:** Korrekturen, fehlgeschlagene Befehle und diagnostische Ergebnisse auswerten, reproduzierbare Testfälle ergänzen, Sprachvarianten und überprüfte Wissensbestände verbessern; keine selbständige ungeprüfte Änderung von Messwerten, Produktionsprofilen oder Aktionsregeln. Versionierung, Regressionstests und Rollback; Plausibilitäts- und Konfliktprüfung.
5. **Diagnostic AI – vertiefte automatische Fehlerdiagnose:** technisches Journal zu Trackingverlust, Wiederherstellung, Verschiebungen, fehlenden Punkten, Geometrie-/Mengenabweichungen, Speicherfehlern, Ausnahmen, FPS, Speicher, Temperatur und tatsächlichen Ergebnissen der Sprachaktionen; reproduzierbare Testfälle, synthetische schwierige Bedingungen und reale Feldprüfungen. Begrenztes, fehlertolerantes Journal, lokale Berichte und freiwilliger Diagnoseexport; kein automatischer Versand vertraulicher Projekt-, Sprach- oder Bilddaten. Temporärer privater Entwicklerkanal nur nach Einrichtung und Freigabe. Bereits vorhandene Diagnostik läuft ab Phase 1 weiter; notwendige Messdiagnostik und Regressionstests werden in jeder Phase direkt ergänzt. Gemeinsame Performance- und Belastungstests.

**Zurückgestellt, bis der Nutzer die weitere Phase freigibt:** Ausbau von PDF A3, DXF, GAEB/REB/LV, Bautagesbericht, Nachträgen, GPS-Fotodokumentation, Schachtscheinen, Unterlagenanalyse, externen Messgeräten (Bluetooth-DISTO/GNSS-RTK), allgemeinem proaktivem Assistenten und kommerzieller Veröffentlichung/iOS. Bestehende Funktionen werden nicht entfernt; notwendige Regressionen dürfen behoben werden. AR-Referenzfotos, Diagnosedateien und Projektsicherungen bleiben ausdrücklich im aktuellen Umfang, da sie für Messung und Fehleranalyse erforderlich sind.

**Arbeitsregeln:** Android, Java-Anwendungscode, deutsche Oberfläche, bestehendes schwarz-türkises Design. Mitarbeiter-Zusammenarbeit (Abschnitt 17) bleibt eingefroren. Offline-first; keine neue kostenpflichtige Abhängigkeit oder AI-API ohne Freigabe. Automatische Tests werden mit jeder betroffenen Funktion ergänzt; bestandene Tests oder Builds nur nach tatsächlicher Bestätigung melden. Offene Feldprüfungen dürfen nicht als abgeschlossen gelten.

**Aktiver Einstieg:** Phase 1 – Spatial AI; vorhandene Diagnostik zur Fehleranalyse nutzen. Danach Voice AI, Dialog AI, Learning AI und vertiefte Diagnostic AI in dieser Reihenfolge. Keine isolierte Arbeit an Dokumentation oder Exportformaten.

### Spatial AI – kostenlose Erweiterungen (10.12.2026)

Alle sechs Erweiterungen sind freigegeben, in dieser Reihenfolge, unter Beibehaltung der bestehenden Oberfläche und Java-Anwendungsarchitektur. Keine kostenpflichtigen APIs, Cloud-Dienste, Abonnements oder obligatorische Zusatzhardware. OpenCV/ARCore bleiben Grundlage; weitere Bibliotheken oder Modellgewichte nur nach Prüfung der kommerziellen Nutzbarkeit, Lizenzpflichten, Gerätekompatibilität und Ressourcen. Keine garantierte Messgenauigkeit allein aus Algorithmusübereinstimmung.

1. Smart Scan: lokale Bildmerkmale, räumliche Verteilung, Blickwinkel, Bewegungsunschärfe, Licht und Trackingqualität bewerten; gezielt fehlende Blickrichtungen empfehlen; automatisch geeignete Referenzdaten aufnehmen, ohne die Messung zu unterbrechen.
2. Smart Recovery: passende gespeicherte Ansichten und lokale Karten finden; bei unsicherer Pose gezielte Führung anhand belastbarer Bild-/Ortskorrespondenzen, andernfalls ehrliche allgemeine Suchhinweise; zeitlich begrenzte Versuche, automatische sichere Wiederaufnahme oder manuelle Referenzregistrierung.
3. Stable Landmarks: wiederholt beobachtete, geometrisch konsistente Merkmale bevorzugen, dynamische und widersprüchliche Merkmale abwerten; ursprüngliche geprüfte Karte schützen, neue Beobachtungen zunächst vorläufig; keine semantische Klassifizierung ohne geeigneten geprüften Detektor behaupten.
4. Loop Closure: bereits besuchte Kartenabschnitte wiedererkennen, unabhängige geometrische Prüfung, Schleifenschluss als Vorschlag mit Residuen; keine automatische Verformung oder Änderung bestätigter Ist-Messwerte; reversible Registrierung.
5. Smart Point: ARCore Depth (wenn unterstützt), Oberflächen-/Ebenenqualität und OpenCV zur stabilen Zielpunkt-/Kanten-/Achsvorschau; manuelle Bestätigung, bei unsicherer Tiefe manuelle Messung, Rohdaten erhalten.
6. Hybrid Recovery: bedarfsgesteuerte Auswahl zwischen vorhandener OpenCV-Registrierung, optionalem AprilTag, Tiefen-/Geometrieprüfung und manuellen Kontrollpunkten; zusätzliche lokale Merkmalsmodelle (XFeat/ALIKED) nur als getrennt evaluierte, lizenzgeprüfte Alternative. Kein paralleler Dauerbetrieb aller Verfahren.

Jeder Schritt: automatisierte Tests mit schlechten Bedingungen, Diagnose ohne vertrauliche Bilddaten als Standard, Ressourcenbudget und reale Feldprüfung gegen unabhängige Kontrollmaße. Die bisherige 5-cm-Arbeitstoleranz und Schutzmechanismen nicht lockern. Smart Scan zuerst; bestehende Implementierungen ausbauen statt duplizieren.

## 1 – Kernfunktionen
- [ ] Interaktiver Zeichnungseditor
- [ ] Zentrale Projektdatenbank
- [ ] Kollisionsprüfung und Vermeidung von Doppelzählung
- [ ] Rückgängig/Wiederholen und Änderungshistorie
- [ ] Mehrere Projekte und Sicherungen

## 2 – Abrechnung und Zeichnung
- [ ] GAEB / REB / LV
- [ ] Professioneller PDF- und DXF-Export
- [ ] Zeichnungsebenen
- [ ] Automatischer Längsschnitt

## 3 – Dokumentation
- [ ] GPS-Fotodokumentation
- [ ] KI-Unterlagenanalyse mit Freigabe und Datenschutz
- [ ] Bautagesbericht
- [ ] Nachtragsvorschläge mit menschlicher Prüfung

## 4 – Erweiterungen
- [ ] Bluetooth-Laserdistanzmesser
- [ ] GNSS-RTK mit Genauigkeitsangabe
- [ ] Zusammenarbeit mit Rollen, Konfliktlösung und Offline-Synchronisierung — PAUSIERT (Abschnitt 17; keine Entwicklung bis zur ausdrücklichen Freigabe)

## Abnahmekriterien
Jede Funktion benötigt Build, Tests und Geräteprüfung. Geometrische Mengen sind keine freigegebenen Abrechnungsmengen. Keine ungeprüfte automatische Zuordnung oder Übermittlung vertraulicher Unterlagen.

- [ ] GPS-Koordinaten mit Trassenpunkten verknüpfen und den zugehörigen Zeichnungspunkt beim Verschieben des Kartenpunkts automatisch aktualisieren.

## Rohrleitungsbau – Montage (eigenständiges Modul)
- [ ] Montagezeichnung mit Stationierung, Rohrlängen, Winkeln und Verbindungspunkten; Verknüpfung zur Trasse.
- [ ] Rohre mit DN, Außendurchmesser, Werkstoff, SDR und PN; Formstücke und Armaturen mit individuellen Eigenschaften.
- [ ] Verbindungsregister mit Schweiß-, Steck- und Flanschverbindungen, eindeutigen IDs und Fotodokumentation.
- [ ] Materialliste aus bestätigten Montageobjekten, getrennt von Erdbaumengen und Soll-Planung.
- [ ] Prüfprotokolle für Druckprüfung, Spülung und Desinfektion als Dokumentation, keine automatische technische Freigabe.
- [ ] Projektbezogene Offline-Speicherung, Bearbeitung, Sicherung und PDF-Export.

### Implementierter Umfang im Android-Stand

- Unter **Werkzeuge → Rohrleitungsbau – Montage** lassen sich Standardformstücke anlegen, nachträglich bearbeiten, einer Tiefbau-Station zuordnen und entfernen. Eine Bestätigung des Einbaus übernimmt das Formstück in die Materialliste. Anzahl, Typ, DN und Werkstoff erscheinen im PDF.
- Projektleitungen übernehmen DN bzw. Kabeltyp, Außendurchmesser, Werkstoff, SDR, PN und gemessene Einbaulänge ins Montageaufmaß. Bestätigte Längen werden pro Spezifikation in Metern summiert.
- Bei der Bildanalyse können beschriftete Standardformstücke aus geprüftem OCR-Text in den Editor übernommen werden. DN und Station werden nur bei eindeutiger Angabe vorgeschlagen. Quellzeile und Dateibezeichnung bleiben am Formstück.
- Der Montageplan nutzt die eingegebenen Abschnittslängen und die Richtungen der Trassenskizze. Er zeigt nummerierte Positionen und erzeugt ein PDF mit Verzeichnis. Fehlende Stationen und uneindeutige seitliche Versätze an Ecken bleiben zur Prüfung offen.
- Das Verbindungsregister speichert Schweiß-, Steck- und Flanschverbindungen mit beständiger Kennung, eigener Nummer und zugeordneten Projektfotos. Der PDF-Bericht enthält die Verbindungseinträge und Fotoseiten.
- Der metrische DXF-Export enthält die Ebenen MONTAGE und VERBINDUNGEN mit Positionsmarkierungen und Beschriftung.
- Druckprüfung, Spülung und Desinfektion lassen sich mit Datum, Leitungsabschnitt, ausführender Person, Messwerten und Ergebnis dokumentieren und als PDF ausgeben.
- Die ZIP-Wiederherstellung unterstützt Mehrrohrprofile mit Positionsfixierung, Abzweigungen, Montageobjekte, Registerfotos und Überlappungseinstellungen.

Offen für die Abnahme sind unter anderem die Prüfung der Symbole an Normvorlagen, die Erkennung unbeschrifteter Symbole und Linien aus Handskizzen sowie die Feldprüfung mit Messgeräten.

### Umfang Formstückkatalog
- [ ] Nur Standardformstücke: Bögen 11,25°/22,5°/30°/45°/90°, T-Stücke, Kreuzstücke, Reduzierungen, Muffen, Flansche, Endkappen und Schieber. Keine Herstellerkataloge oder Sonderformstücke.
- [ ] Normgerechte Symbole anhand zugänglicher Normvorlagen prüfen; DN und Werkstoff editierbar, Drehung und Spiegelung möglich.

### Montageplan aus Handskizze
- [ ] Handskizze per Kamera, Galerie oder PDF importieren; zuschneiden und ausrichten.
- [ ] Leitungsverlauf, Abzweige, Standardformstücke, Verbindungen und handschriftliche Maße als überprüfbare Vorschläge erkennen.
- [ ] Unbekannte Maße als 'Maß fehlt' kennzeichnen; keine erfundenen Maße oder automatische Ist-Abrechnung.
- [ ] Bestätigte Vorschläge in editierbare Montagezeichnung mit Bemaßung, Legende und Materialliste überführen; Originalskizze als Quelle behalten.

### Gemeinsames Datenmodell Tiefbau / Rohrleitungsbau
- [ ] Gemeinsame stabile Trassen- und Stations-IDs; Montageobjekte mit Trassenabschnitt, Station, seitlichem Versatz und Höhenlage verknüpfen.
- [ ] Gemeinsame GPS-Referenz und gegenseitige Objektauswahl in Tiefbauzeichnung, Montagezeichnung und Regelprofil.
- [ ] Bei Geometrieänderungen abhängige Positionen neu berechnen; Konflikte und verlorene Referenzen zur Prüfung markieren, bestätigte Ist-Maße nicht stillschweigend ändern.
- [ ] Mehrere Leitungen je Graben unterstützen; getrennte Erdbaumengen und Montagemateriallisten ohne Doppelzählung.
- [ ] Gemeinsame Projektpersistenz, Sicherung und kombinierter oder separater Planexport.


## 5 – Kommerzialisierung und Schutz geistigen Eigentums (geplant)

Priorität bleibt die fachliche Fertigstellung der Android-App einschließlich Build-, Geräte- und Mengenprüfung. Dieser Block ist eine Planung, keine Freigabe zur Einführung kostenpflichtiger Funktionen oder zur Wiederaufnahme der pausierten Zusammenarbeit (Abschnitt 17).

### Produktschutz
- [ ] Sichtbarkeit des GitHub-Repositorys prüfen und privaten Zugriff sicherstellen; bereits veröffentlichte Kopien und Geheimnisse gesondert bewerten.
- [ ] Rechte am Quellcode, Drittanbieter-Lizenzen und Herkunft verwendeter Inhalte dokumentieren; arbeitsvertragliche Pflichten und Rechte an der privaten Entwicklung prüfen.
- [ ] Release-Build mit R8, sicherer Signierung, geschützter Schlüsselverwaltung und Integritätsprüfung vorbereiten; keine geheimen Schlüssel im APK.
- [ ] Markenrecherche und Schutzfähigkeit von Name, Logo und gegebenenfalls Design prüfen. Keine absolute Kopiersicherheit versprechen.

### Geschäftsmodell und Markteinführung
- [ ] Zielgruppen und Wettbewerb im deutschen Tiefbau/Leitungsbau untersuchen; Zeitersparnis und Zahlungsbereitschaft mit Pilotanwendern validieren.
- [ ] Tarife, Testphase, Einzel- und Firmenlizenzen nach Pilotphase festlegen; Preise bleiben bis zur Freigabe unverbindlich.
- [ ] Offline-taugliche Lizenzprüfung, Wiederherstellung von Käufen und geeigneten Zahlungsweg planen; bestehende Projektdaten auch bei Lizenzablauf sicher zugänglich halten.
- [ ] Gewerbe, Steuern, Datenschutz, Impressum, AGB und Verträge fachlich prüfen; keine vertraulichen Baustellendaten ohne Berechtigung verarbeiten.
- [ ] Geschlossene Betatests mit Freigabe der Mengenberechnung, anschließend Google Play Release, Website, deutschsprachige Produktunterlagen und Vertrieb.
- [ ] Support, Fehlerberichte, Datensicherung, Updateprozess und laufende Kosten einplanen.
- [ ] Firmenfunktionen und iOS erst nach gesonderter Freigabe; Zusammenarbeit bleibt pausiert.

### Freigabekriterien
Keine kommerzielle Veröffentlichung ohne geprüfte Release-Signierung, Lizenz- und Datenschutzkonzept, reproduzierbare Builds, Gerätetests und nachvollziehbare ingenieurtechnische Mengenprüfung.

## Regelprofil – bestätigter Kontexteditor (29.11.2026)
- [ ] Nach Auswahl im Radialmenü im Hochformat die beiden Parameter-/Abschnittspanels durch einen gemeinsamen ausklappbaren Kontexteditor ersetzen. Zeichnung, Legende, Register und untere Werkzeugleiste bleiben sichtbar und unverändert.
- [ ] Referenz: bestätigter Entwurf „Kabel hinzufügen“ mit Griff, türkisfarbener Überschrift, Schließen, zweispaltigen Eingabefeldern, Lageauswahl, Schutzrohr-Schalter sowie Abbrechen und Übernehmen. Achstiefe eindeutig als Tiefe bis Kabelachse bezeichnen.
- [ ] Position aus Berührung übernehmen; Links/Mitte/Rechts nur bei ausdrücklicher Auswahl. Vorschau ohne Speichern, Abbrechen verwirft Entwurf, Übernehmen validiert und speichert. Danach ursprüngliche Panels wiederherstellen.
- [ ] Gleiche Gestaltung für Rohrleitung, Schutzrohr und weitere Kontextaktionen. Querformat separat abstimmen. Sechssektoriges Radialmenü und bestehende Grabenverfüllung-Zugänge beibehalten.

## AR-Aufmaß – bestätigte Erweiterung (01.12.2026)

Android / Java, deutsche Oberfläche, Offline-first. Bestehendes schwarz-türkises Design beibehalten. Keine neue Hardware voraussetzen; GNSS-RTK und Sprachassistent bleiben separate, nicht freigegebene Entwicklungsphasen. AR-Messwerte bleiben bis zur Prüfung vorläufig.

### Phase A – Projektpersistenz und Wiederaufnahme (Priorität)
- [ ] **Referenzpunkte:** dauerhaft identifizierbare, benannte Kontrollpunkte mit lokalen 3D-Koordinaten, optionaler GPS-Referenz und dokumentierter Messqualität; stabile IDs statt Listenindizes.
- [ ] **AR-Aufmaß fortsetzen:** projektbezogene automatische und manuelle Speicherung von Trassen-, Hilfs-, Objekt- und Referenzpunkten, Namen, Kalibrierung, Messhistorie und Koordinatenbezug; Wiederöffnung nach Tagen, Wiederregistrierung anhand mindestens zweier eindeutig identifizierter, ausreichend weit auseinanderliegender Punkte, vorzugsweise zusätzlicher unabhängiger Kontrollpunkt; Abweichung anzeigen, Bestätigung verlangen, bei unzureichender Qualität keine Vermischung der Sitzungen. Fortsetzen an beiden Enden und Einfügen in bestehende Abschnitte; Abzweigungen explizit unterscheiden.
- [ ] **Fotoreferenz:** projektbezogene Offline-Fotos der Referenzpunkte mit Beschreibung und eindeutiger Zuordnung; Original erhalten, Export und Sicherung berücksichtigen.
- [ ] **Qualitätsanzeige:** Trackingstatus, Registrierungsrestfehler, Kontrollpunktgeometrie, Messmethode und Warnungen anzeigen; keine Zentimetergenauigkeit ohne belastbare Prüfung behaupten.
- [ ] **Kontrollmessung:** bekannte horizontale Referenzstrecke per Maßband oder Bluetooth-Laser erfassen, Roh- und Kontrollmaß vergleichen, Korrekturfaktor und Abweichung dokumentieren; keine stillschweigende Änderung bestätigter Ist-Maße.

### Phase B – Messgeometrie und Tiefbaumengen
- [ ] **Höhenmessung:** relative Höhenunterschiede, Höhenprofile und Gefälle mit klarer Trennung von lokalen und amtlichen Höhen; Bezugspunkt und Qualitätsstatus dokumentieren.
- [ ] **Flächenmessung:** geschlossene, editierbare Polygone; horizontale Projektionsfläche eindeutig ausweisen, Selbstüberschneidungen prüfen und Flächen als vorläufige Messwerte übernehmen.
- [ ] **Automatische Grabenvermessung:** Ober- und Unterkanten sowie Sohlenpunkte erfassen, Breite, Tiefe und Querschnitt vorschlagen; mehrere Abschnitte und Sohlen berücksichtigen, manuelle Korrektur und Bestätigung ermöglichen; Synchronisierung mit Regelprofil und Mengen ohne Doppelzählung.

### Phase C – Wiederfinden und Visualisierung
- [ ] **AR-Bestandsansicht:** gespeicherte Trassen, Objekte und Referenzpunkte nach erfolgreicher Wiederregistrierung in der Kamera darstellen; bei fehlender oder unsicherer Registrierung keine scheinbar exakte Lage anzeigen.
- [ ] **AR-Absteckung:** gespeicherte Punkte auswählen, Richtung und Abstand zur Zielposition anzeigen; nur als Orientierungshilfe, keine freigegebene geodätische Absteckung ohne unabhängige Kontrolle.

### Abnahme
- [ ] Automatisierte Tests für Speicherung/Wiederherstellung, Koordinatentransformation, fehlerhafte Zuordnung, Einfügen/Fortsetzen, Rückgängig/Wiederholen, Kalibrierung, Flächen und Höhen.
- [ ] Geräte- und Feldtests über mehrere Tage, unterschiedliche Geräte und Entfernungen; Vergleich mit unabhängigen Kontrollmessungen; Fehlergrenzen dokumentieren.
- [ ] Projektwechsel, Offline-Betrieb, Prozessabbruch, Sicherung und Wiederherstellung ohne Datenverlust prüfen.
- [ ] Bestätigte Zeichnungsdaten, Regelprofil, Mengen und Export konsistent halten; keine ungeprüfte automatische Abrechnung.

### Phase D – AR-Leitungsaufmaß und verdeckte Verbindungen (bestätigt)
- [ ] Mehrere Rohre und Kabel unabhängig voneinander im AR-Koordinatenraum erfassen; vorhandene Kataloge und stabile Projektleitungs-IDs verwenden. Achse und sichtbare Oberfläche unterscheiden; Durchmesser aus Katalog, keine ungeprüfte automatische Erkennung.
- [ ] Manuelle Punktaufnahme zuerst; halbautomatische Konturverfolgung und automatische Erkennung erst nach Feldtests.
- [ ] Formstücke, Abzweige, Muffen, Schweiß-, Steck- und Flanschverbindungen mit stabiler ID, Leitung, Station, Lage, Tiefe, Typ, DN und optionalem Foto dokumentieren. Bestehende Montage- und Verbindungskataloge wiederverwenden.
- [ ] Verdeckte Verbindung setzen: (1) Station/Abstand entlang bekannter Leitung, (2) AR-Oberflächenpunkt mit manuell angegebener Tiefe, (3) manuelle Zeichnungsposition, (4) Übernahme aus Bestandsplan mit Quellenangabe.
- [ ] Herkunft und Status getrennt speichern: Gemessen, Abgeleitet, Vermutet. Keine unsichtbare Verbindung als direkt gemessen ausweisen; unbekannte Tiefe bleibt unbekannt. Nachträgliche Korrektur mit Herkunftsnachweis.
- [ ] Gemessene Position türkis, abgeleitete gestrichelt gelb, vermutete gestrichelt grau; Legende auch in Exporten. AR kann nicht durch Erdreich sehen; keine Freigabe zur Ortung oder zum sicheren Aushub allein aus AR.
- [ ] Synchronisierung mit Zeichnungsebene, Regelprofil, Längsschnitt, Mengen, Montage und AR-Bestandsansicht ohne Doppelzählung; Stückzahlen erst nach Bestätigung übernehmen.
- [ ] Offline-Persistenz, Wiederregistrierung, Undo/Redo, Projektbackup und Feldprüfung; keine neuen Geräte voraussetzen.

## Feldaufmaß AI – bestätigte Erweiterung (10.12.2026)

**Kernfunktion zuerst:** Zeichnung, Regelprofil, Mengen, Speicherung und AR müssen auch ohne KI funktionieren. Java im Android-Anwendungscode; Offline-first, deutsche Oberfläche, bestehendes Design. Keine ungeprüfte Geometrieänderung. Zusammenarbeit (Abschnitt 17) bleibt pausiert.

### Spatial AI
- [x] OpenCV/ARCore-Wiederherstellung, manuelle Ersatzregistrierung, getrennte vorläufige Referenzkarten und Vergleich mit Originalkarte (Code/Build; Feldabnahme offen).
- [x] Originalpunktbestand, Übergangsvorschau, dynamische Prüftoleranz 1–5 cm und historische Kartenbeziehung (keine automatische Zusammenführung).
- [ ] Sichere, reversible Kartenabstimmung; Undo/Redo, provenance je Messpunkt und Feldkontrollen.
- [ ] Adaptive Strategiewahl; XFeat, ALIKED/LightGlue und eigene visuelle Modelle zunächst nur im Schattenbetrieb, Lizenzprüfung für Code und Gewichte.

### Learning AI
- [x] Lokales Lernjournal, kumulative Statistik, freiwilliger JSON-Export und Offline-Import mit Deduplizierung.
- [ ] Unabhängig gelabelte, gruppengetrennte Replay-Fälle, experimentelle Parameterwahl und Regressionstests; keine Freigabe allein aus visuellen Treffern.
- [ ] Nachtlernen bei Ladebetrieb und Leerlauf, Ressourcenlimit, Pause bei aktiver Messung.
- [ ] Versionierte, überprüfte kommerzielle Profile, lokales Lernen und sicherer Rollback.

### Voice AI / Dialog AI (nach stabiler Spatial/Learning-Phase)
- [ ] Zentraler Mikrofonzugang, lokale Spracherkennung Deutsch/Russisch, gemischte Fachsprache, Vosk/Whisper evaluieren; TTS.
- [ ] Freier Dialog mit kleiner lokaler LLM (z.B. Qwen nach Lizenz-/Geräteprüfung), Projektkontext, Gedächtnis und Fachwortschatz.
- [ ] Freigegebene Java-Funktionen für AR, Zeichnung, Regelprofil, Mengen, LV und Bautagesbericht; keine erfundenen Maße; Bestätigung kritischer Aktionen.

### Diagnostic AI (neu bestätigt)
- [ ] Begrenzter, fehlertoleranter Ereignisringpuffer für alle Hauptmodule, Ausnahmen, Speicher-/Trackingfehler, Performance und KI-Ergebnisse; keine vertraulichen Inhalte standardmäßig.
- [ ] Problem melden: freiwillige Beschreibung und zeitlicher Diagnosekontext, später optional per Sprache.
- [ ] Diagnosepaket exportieren: Version, technische Ereignisse, Leistungswerte, Lernstatistik; OpenCV-Traces, Screenshots und Projektdaten nur nach separater ausdrücklicher Auswahl. Keine automatische Übertragung; lokale Vorschau und Löschmöglichkeit.
- [ ] Regressionstests, Schutz gegen Diagnosefehler, Speichergrenzen, Datenschutz und Geräteprüfung; kein KI-Ausfall darf Kernfunktionen blockieren.

### Kommerzielle Freigabe
- [ ] Drittanbieterregister, vollständige Lizenztexte/NOTICE, Rechte an Trainingsdaten und Datenschutz. Keine privaten Baustellendaten in ausgelieferten Modellen.
- [ ] Geprüfte Release-Profile, Geräte- und Feldtests, keine Garantie absoluter Zentimetergenauigkeit ohne Kontrollmessung.

### Autonome Test-KI – Erweiterung
- [x] Deterministischer synthetischer PnP-Szenariogenerator und automatische CI-Replays mit schwierigen Bedingungen (Implementierung; Abnahme offen).
- [ ] Automatisierte Android-UI-Abläufe, Prozess-/Tracking-Unterbrechungen, Wiederherstellung, Mengen-/Persistenzprüfungen, reale Referenzaufnahmen mit unabhängigen Kontrollmaßen.
- [ ] Fehlerberichte mit reproduzierbarem Seed, sichere Profilbewertung und Export über Diagnostic AI. Kein automatischer Produktionswechsel nach synthetischen Tests.

### Automatischer Start und Entwicklungsreihenfolge
- [x] Leichtgewichtige Diagnostic-AI-Grundfunktion beim App-Prozessstart, Ereignisringpuffer und freiwilliger ZIP-Export mit optionaler Problembeschreibung (Implementierung; Geräteabnahme offen).
- [ ] Bestehende automatische Builds/Regressionstests bleiben aktiv. Fachfunktionen der vereinbarten AI-Roadmap zuerst implementieren; erweiterte Feld-, UI- und Belastungsabnahme danach. Keine automatische Mikrofon-/Kameraaktivierung außerhalb der benötigten Funktionen.
- [ ] Weitere Diagnosequellen (Speicherung, Mengen, Regelprofil, Zeichnung, KI, Performance, optional getrennt freigegebene Replay-Daten) anschließen; vollständige Fehlerdiagnose noch offen.

- [x] Automatische lokale Lernwartung per Android JobScheduler bei Laden, Leerlauf und ausreichender Batterie/Speicher; höchstens 64 Projekte pro Durchlauf, Bericht in Diagnose, keine Änderung von Messwerten oder Produktionsprofilen. Geräteabnahme offen. Hintergrundaufgaben sind nicht zeitgenau garantiert; nach App-Start erneut geplant. Echtes Modelltraining und kontrollierte Profilfreigabe bleiben offen.

### Temporärer Diagnosekanal für die Entwicklung
- [x] Externes PC-Bridge-Werkzeug für Debug-APKs (ADB run-as, allowlist, private GitHub-Zielprüfung, GH-CLI-Authentifizierung nur auf dem PC). Kein Netzwerk-Uploader im APK; Einrichtung und Geräteprüfung offen.
- [ ] Separates privates Diagnose-Repository einrichten und Verbindung freigeben. Öffentliches Quellrepo niemals für Gerätedaten verwenden.
- [ ] Optionaler, gesondert freigegebener Replay-Export und direkter Debug-Transport nach Datenschutz-/Sicherheitsprüfung; vor Release entfernen bzw. nicht einbauen.

- [x] Stabile Java-Allowlist für zunächst zehn sichere Navigations-/Hilfsaktionen, explizite deutsche/russische Sprach- und Textbefehle, Projektprüfung und technische Diagnose ohne Sprachinhalt. Bestehende Diktatfunktionen bleiben erhalten. Lokale LLM und echte Offline-Spracherkennung noch nicht integriert; keine direkte Modell-Ausführung.

- [x] Typisierte AI-Vorschläge für Standard-Grabenbreite/-tiefe, Deutsch/Russisch mit Einheiten, expliziter Geltungsbereich, Projekt-/Änderungsprüfung und Bestätigungsdialog. Keine Veränderung gespeicherter Ist-Abschnitte. Leitungs- und Abschnittsbefehle folgen getrennt.

### LLM Machbarkeitsprüfung vor weiterer Integration
- [x] Entwickler-PC-Probe für echtes lokales CPU-Modell parallel zu AR, debug-only FPS-Telemetrie, synthetische deutsch/russische Dialogaufgaben; keine Aktionen aus Modellantworten. Geräteausführung und Auswertung offen. Keine Kotlin-Anwendungsdateien oder Modellgewichte im APK.
- [ ] Modell laden und auf Zielgerät ausführen, Ressourcen und Antworten prüfen; danach Java-kompatible Runtime integrieren, Objektkontext (stabile ID), bestätigte Durchmesser-/Querschnittsänderungen ohne Rohdatenverlust, Sprachdialog.

- [x] Automatischer Entwickler-Installer für gepinntes ARM64-CPU-llama.cpp und Qwen-GGUF, SHA-256-Prüfung vor und nach ADB-Transfer; Geräteausführung offen. Kein Modell im APK.

- [x] Strukturierter lokaler LLM-Benchmark mit 4 Smoke-/12 erweiterten Fällen, exakter JSON-Prüfung, Modell-SHA-256 und AR-Ressourcenbericht; keine Ausführung von Modellbefehlen. Zielgeräte-Ergebnisse offen.

- [x] AR-Objektkontext für AI: vorhandene Leitungen anhand des Fadenkreuzes vorschlagen (nur aktuelle Tracking-Projektion), eindeutige ID nach expliziter Auswahl merken, überlappende Kandidaten nicht automatisch entscheiden, AI-Markierung ohne Wechsel des Messmodus. Kontext sitzungsbezogen; keine Sprachänderungen oder automatische Erkennung neuer physischer Rohre. Geräteprüfung offen.

- [x] AI-Rohrdurchmesser im aktiven AR-Entwurf per deutsch/russischem Text, explizite Bestätigung, Katalogserie unverändert, stabile IDs/Rohmesspunkte erhalten, Undo/Redo über vorhandenen Checkpoint. AR und neu geöffneter Querschnitt verwenden korrigierten Katalog. Verknüpfte Profile, Formstücke und bereits importierte Projektleitungen werden vorsorglich blockiert; gemeinsame Änderung und Voice-Adapter folgen. Geräteprüfung offen.
