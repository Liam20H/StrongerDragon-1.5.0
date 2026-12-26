# StrongerDragon 1.5.0

Paper-Minecraft-Plugin mit verstärkten Enderdrachen und geschützter Drachenei-Weitergabe.

## Funktionen

- Konfigurierbare Multiplikatoren für Gesundheit und Schaden
- Dauerhaftes Glowing für Spieler mit dem Drachenei
- Schutz beim Aufheben innerhalb von 10 Blöcken
- Dracheneier dürfen nicht in Container gelegt werden
- Weitergabe per Fallenlassen
- Dracheneier werden beim Ausloggen gedroppt
- Regelmäßige Träger- und Besitzerwechsel-Meldungen
- `/strongerdragon egg`, `/sd egg`, Reload und Multiplikator-Befehle

## Befehle

```text
/strongerdragon reload
/strongerdragon health <multiplikator>
/strongerdragon damage <multiplikator>
/strongerdragon egg
```

## Build

```bash
mvn clean package
```

Die fertige Datei liegt danach unter `target/StrongerDragon-1.5.0.jar`.
