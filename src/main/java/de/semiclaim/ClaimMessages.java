package de.semiclaim;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

/** Localized player messages and lightweight sound feedback. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The plugin reference is an internal service dependency.")
public final class ClaimMessages {

  private static final Map<String, String> DE = Map.ofEntries(
      Map.entry("created",
          "<green>Claim <white>%s</white> erstellt. Kosten: <aqua>%d Diamanten</aqua>."),
      Map.entry("expanded",
          "<green>Chunk zu <white>%s</white> hinzugefügt. <gray>(%d Diamanten)"),
      Map.entry("too-close",
          "<red>Zu nah an einem fremden Claim. Nächster freier Chunk: <white>%s, %s</white>."),
      Map.entry("not-enough", "<red>Du brauchst %d Diamanten für diesen Chunk."),
      Map.entry("not-owner", "<red>Das ist nicht dein Claim."),
      Map.entry("player-unknown",
          "<red>Dieser Spieler hat noch nie auf diesem Server gespielt. Prüfe den Namen."),
      Map.entry("transfer-self", "<red>Du bist bereits der Besitzer dieses Claims."),
      Map.entry("transfer-success",
          "<green>Claim <white>%s</white> wurde mit allen Chunks an "
              + "<white>%s</white> übertragen."),
      Map.entry("transfer-received",
          "<green>Du besitzt jetzt Claim <white>%s</white>, übertragen von <white>%s</white>."),
      Map.entry("transfer-failed",
          "<red>WorldGuard konnte die Regionen nicht aktualisieren. "
              + "Die Übergabe wurde abgebrochen."),
      Map.entry("transfer-request-sent",
          "<green>Transfer von <white>%s</white> an <white>%s</white> angefragt. "
              + "Der Spieler muss innerhalb von 60 Sekunden <white>/accept</white> eingeben."),
      Map.entry("transfer-request-received",
          "<yellow><white>%s</white> möchte dir den Claim <white>%s</white> übertragen. "
              + "Nutze innerhalb von 60 Sekunden <white>/accept</white> oder "
              + "<white>/deny</white>."),
      Map.entry("transfer-expired", "<red>Die Transferanfrage ist abgelaufen."),
      Map.entry("transfer-no-request", "<red>Du hast keine offene Transferanfrage."),
      Map.entry("transfer-denied", "<red>Die Transferanfrage wurde abgelehnt."),
      Map.entry("transfer-denied-self", "<yellow>Du hast den Transfer abgelehnt."),
      Map.entry("transfer-limit",
          "<red>Der Empfänger hat nicht genug freie Claim oder Regionsplätze."),
      Map.entry("transfer-online", "<red>Der Empfänger muss online sein."),
      Map.entry("transfer-raid", "<red>Transfers sind während eines laufenden Raids gesperrt."),
      Map.entry("claim-creation-disabled",
          "<red>Das Erstellen neuer Claims ist derzeit deaktiviert."),
      Map.entry("feature-disabled", "<red>Diese Funktion ist derzeit deaktiviert."),
      Map.entry("protected", "<red>Dieser Claim ist außerhalb der Raidphase geschützt."),
      Map.entry("occupy-first",
          "<red>Dieser Chunk ist noch nicht vollständig eingenommen."),
      Map.entry("created-name", "<green>Claim-Name gesetzt: <white>%s</white>."),
      Map.entry("chunk-name", "<green>Chunk-Name gesetzt: <white>%s</white>."),
      Map.entry("trusted", "<green><white>%s</white> wurde dem Claim hinzugefügt."),
      Map.entry("untrusted", "<yellow><white>%s</white> wurde aus der Freigabe entfernt."),
      Map.entry("chunk-trusted",
          "<green><white>%s</white> hat jetzt Zugriff auf Chunk <white>%s</white>."),
      Map.entry("chunk-untrusted",
          "<yellow><white>%s</white> hat keinen Zugriff mehr auf Chunk <white>%s</white>."),
      Map.entry("not-trusted", "<red>Dieser Spieler hatte hier keine Freigabe."),
      Map.entry("already-trusted", "<red>Du kannst dem Besitzer keinen Zugriff zuweisen."),
      Map.entry("role-promoted", "<green>%s ist jetzt %s."),
      Map.entry("role-received", "<green>Du bist jetzt %s in <white>%s</white>."),
      Map.entry("role-demoted", "<yellow>%s ist jetzt %s."),
      Map.entry("role-lost", "<yellow>Deine Rolle in <white>%s</white> wurde geaendert."),
      Map.entry("role-cannot-promote", "<red>Diese Rolle kann nicht weiter befoerdert werden."),
      Map.entry("role-cannot-demote", "<red>Dieser Spieler hat keine Rolle zum Zurückstufen."),
      Map.entry("region-left", "<yellow>Du hast <white>%s</white> verlassen."),
      Map.entry("station-trusted",
          "<green><white>%s</white> darf den Arbeitsplatz in diesem Chunk verwenden."),
      Map.entry("noise-alert",
          "<red>⚠ Unbekannte Person macht Lärm in <yellow>%s</yellow> bei "
              + "<yellow>%d, %d, %d</yellow>."),
      Map.entry("raid-start",
          "<red><bold>THE TRUCE IS BROKEN</bold><newline><white>Your Claims are vulnerable."),
      Map.entry("raid-end",
          "<green><bold>THE TRUCE IS RESTORED</bold><newline><white>Claims are protected again."),
      Map.entry("raid-start-title", "<red><bold>DER WETTFRIEDEN IST VORBEI</bold>"),
      Map.entry("raid-start-subtitle", "<white>Deine Claims können angegriffen werden."),
      Map.entry("raid-end-title", "<green><bold>DER WETTFRIEDEN IST ZURÜCK</bold>"),
      Map.entry("raid-end-subtitle", "<white>Deine Claims sind wieder geschützt."),
      Map.entry("raid-warning", "<gold>Die Raidphase beginnt in <white>%s</white>."),
      Map.entry("raid-ending", "<gold>Die Raidphase endet in <white>%s</white>."),
      Map.entry("language", "<green>Sprache: Deutsch."),
      Map.entry("help", "<aqua>/claim</aqua> Chunk claimen • /claim menu Menü/Übersicht • "
          + "/claim border Rand anzeigen/ausblenden • /claim create Name • /claim expand • "
          + "/claim rename Name • /claim chunkname Name|clear<newline>"
          + "/claim trust Spieler • /claim untrust Spieler • /claim workstation Spieler • "
          + "/claim unworkstation Spieler<newline>"
          + "/claim main • /claim protection • /claim delete Chunk + Rückerstattung • "
          + "/claim deleteall ganzer Claim • /claim input Text für Menüeingaben • "
          + "/claim auto • /promote Spieler [Region] • /demote Spieler [Region] • "
          + "/region leave [Region] • /transfer Spieler [Region] • "
          + "/accept • /deny<newline>"
          + "/unclaim [region|all] • /unclaim confirm|decline • "
          + "/enterleave messages all|region|none • "
          + "/area create|extend|remove|rename|merge|trust|untrust<newline>"
          + "/claim language de|en|auto • /raid • /trade • /sell • /order • /service • "
          + "/serverinfo"),
      Map.entry("claim-rules",
          "<gold>Claim-Regeln:<newline><gray>Jeder neue Chunk kostet %d Diamanten. "
              + "Angrenzende eigene Chunks erweitern denselben Claim.<newline>"
              + "Der Abstand zu fremden Claims beträgt %d Chunks "
              + "(quadratisch, pro Welt).<newline>"
              + "Vertraute haben normalen Regionszugriff. Private Bereiche brauchen "
              + "eine eigene Freigabe.<newline>"
              + "/claim delete entfernt nur den Chunk unter dir und erstattet die Kosten. "
              + "/unclaim region|all braucht eine Bestätigung.<newline>"
              + "Außerhalb der Raidzeiten sind fremde Claims geschützt; mit /claim menu "
              + "verwaltst du deine Chunks.<newline>Limit pro Welt: %d Chunks und %d Regionen."),
      Map.entry("claim-chunk-limit", "<red>Du hast das Limit von %d Chunks in %s erreicht."),
      Map.entry("claim-region-limit", "<red>Du hast das Limit von %d Regionen in %s erreicht."),
      Map.entry("occupation",
          "<gold>Besetzung: <white>%d%%</white> • Noch <white>%s</white> • Hauptchunk: "
              + "<white>%s</white>"),
      Map.entry("captured",
          "<red>Der Hauptchunk von <white>%s</white> wurde eingenommen!"),
      Map.entry("decayed", "<gray>Claim <white>%s</white> ist nach langer Inaktivität verfallen."),
      Map.entry("logout-resurface",
          "<yellow>Du wurdest nach längerer Abwesenheit auf die Oberfläche gebracht."),
      Map.entry("border-on",
          "<green>Der äußere Claim-Rand wird jetzt nur dir mit Partikeln angezeigt."),
      Map.entry("border-off", "<yellow>Claim-Rand ausgeblendet."),
      Map.entry("borders-help", "<red>Nutze /borders show oder /borders hide."),
      Map.entry("claim-warnings-help", "<red>Nutze /claim warnings on oder /claim warnings off."),
      Map.entry("claim-warnings-on", "<green>Raid-Warnungen für Claims sind eingeschaltet."),
      Map.entry("claim-warnings-off", "<yellow>Raid-Warnungen für Claims sind ausgeschaltet."),
      Map.entry("border-access",
          "<red>Nur Besitzer und voll vertraute Spieler können die Claim-Grenze anzeigen."),
      Map.entry("vault", "<green>Region Vault geöffnet."),
      Map.entry("protection-enabled", "<green>Zusätzlicher Raid-Schutz aktiviert."),
      Map.entry("protection-disabled", "<yellow>Zusätzlicher Raid-Schutz deaktiviert."),
      Map.entry("protection-captured",
          "<red>Der Hauptchunk wurde eingenommen. Extra Schutz kehrt nach der Raidphase zurück."),
      Map.entry("vault-cost",
          "<red>Für den Raid-Schutz müssen %d %s im Region Vault liegen."),
      Map.entry("raid-on",
          "<red>Raid-Modus aktiv. Abbau sofort möglich. Besetzung: 2min pro Chunk, 2min im "
              + "Hauptchunk; ohne Raider langsamer Rückgang. /raid erneut bricht ab."),
      Map.entry("raid-mode-actionbar", "<gold>Raid-Modus aktiv</gold>"),
      Map.entry("raid-off",
          "<green>Raid-Modus abgebrochen. Du kannst ihn in dieser Raidphase nicht wieder "
              + "aktivieren."),
      Map.entry("workstation", "<red>Du brauchst eine Freigabe für diesen Arbeitsplatz."),
      Map.entry("deleted", "<green>Claim gelöscht."),
      Map.entry("main-set", "<green>Dieser Chunk ist jetzt der Hauptchunk."),
      Map.entry("no-claim", "<red>Hier ist kein passender Claim."),
      Map.entry("not-connected",
          "<red>Dieser Chunk grenzt nicht an deinen Claim. Nutze <white>/claim create <Name>"
              + "</white> für ein neues Gebiet."),
      Map.entry("already-claimed", "<red>Dieser Chunk ist bereits geclaimed."),
      Map.entry("region-merge-raid",
          "<red>Verbundene Regionen können während eines laufenden Raids nicht "
              + "zusammengeführt werden."),
      Map.entry("region-vault-merge-full",
          "<red>Die Region Vaults haben zusammen mehr Inhalt als ein Vault aufnehmen kann. "
              + "Leere zuerst Platz."),
      Map.entry("dimension", "<red>Claims sind nur im Overworld und Nether verfügbar."),
      Map.entry("nether-protection",
          "<red>Zusätzlicher Raid-Schutz ist für Nether-Claims nicht verfügbar."),
      Map.entry("protection-size", "<red>Raid-Schutz benötigt mindestens %d verbundene Chunks."),
      Map.entry("main-required", "<red>Lege zuerst mit /claim main einen Hauptchunk fest."),
      Map.entry("raid-closed",
          "<red>Der Raid-Modus kann nur während der Raidphase aktiviert werden."),
      Map.entry("raid-used", "<red>/raid kann pro Raidphase nur einmal aktiviert werden."),
      Map.entry("main-last",
          "<gold>Besetze erst alle anderen geschützten Chunks, bevor du den Hauptchunk "
              + "angreifst."),
      Map.entry("raid-border-first", "<red>Beginne am Claim Rand und arbeite dich nach innen vor."),
      Map.entry("raid-occupied",
          "<red>Chunk <white>%d, %d</white> in deinem Claim wurde geraidet!"),
      Map.entry("raid-attacked",
          "<red>Dein Claim <white>%s</white> wird geraidet! Hauptchunk bei "
              + "X <white>%d</white>, Z <white>%d</white>."),
      Map.entry("raid-bossbar",
          "<red>Raid: <white>%s</white> • <white>%d%%</white> • Chunks <white>%d/%d</white>"),
      Map.entry("raid-mode-required", "<red>Aktiviere den Raid-Modus zuerst mit /raid."),
      Map.entry("break-chance",
          "<gold>Raid Alert beim Abbauen! <white>Bruchchance: %d%%</white>"),
      Map.entry("break-chance-after-alert", "<white>Bruchchance: %d%%</white>"),
      Map.entry("control-protected", "<red>Diese Steuerung ist während des Raids gesperrt."),
      Map.entry("language-help",
          "<red>Nutze /claim language de, en oder auto für deine Client-Sprache."),
      Map.entry("language-auto", "<green>SemiClaim verwendet jetzt deine Minecraft-Sprache."),
      Map.entry("command-prompt", "<gray>Führe <white>%s</white> aus."),
      Map.entry("unclaimed",
          "<green>Chunk <white>%s (%d, %d)</white> entclaimt. "
              + "<aqua>%d Diamanten</aqua> erstattet."),
      Map.entry("unclaim-failed",
          "<red>Chunk konnte nicht sicher entclaimt werden. Es wurden keine Daten geändert."),
      Map.entry("deleted-all",
          "<green>Der gesamte Claim wurde entfernt (%d Chunks). "
              + "<aqua>%d Diamanten</aqua> erstattet."),
      Map.entry("action-cancelled", "<yellow>Aktion abgebrochen."),
      Map.entry("input-not-pending", "<red>Es gibt keine offene SemiClaim-Eingabe."),
      Map.entry("empty-input", "<red>Die Eingabe darf nicht leer sein."),
      Map.entry("language-en", "<green>Language: English."),
      Map.entry("bed-foreign-claim", "<red>Du kannst in diesem fremden Claim kein Bett nutzen."),
      Map.entry("home-not-set", "<red>Du hast noch kein Bett als Home gesetzt."),
      Map.entry("home-foreign-claim", "<red>Dein Home liegt inzwischen in einem fremden Claim."),
      Map.entry("home-no-safe-location",
          "<red>Neben diesem Bett ist kein sicherer Platz fÃ¼r dein Home frei."),
      Map.entry("home-countdown", "<light_purple>Teleport in <white>%d</white> Sekunden …"),
      Map.entry("combat-tagged", "<red>Während eines Kampfes ist das gerade nicht möglich."),
      Map.entry("home-saved", "<green>Dein Home wurde bei diesem Bett gesetzt."),
      Map.entry("home-cancelled", "<red>Teleport abgebrochen."),
      Map.entry("home-cancel-cooldown",
          "<red>Du kannst /home in %d Sekunden wieder nutzen."),
      Map.entry("home-cancel-cooldown-start",
          "<red>Teleport abgebrochen. Du kannst /home in %d Sekunden wieder nutzen."),
      Map.entry("stable-already-filled", "<red>Dieser Portable Stable enthält bereits ein Pferd."),
      Map.entry("stable-claim-denied",
          "<red>Du darfst Pferde in diesem Claim nicht einlagern oder ausladen."),
      Map.entry("stable-own-horse-only",
          "<red>Du kannst nur dein eigenes gezähmtes Pferd einlagern."),
      Map.entry("stable-store-failed", "<red>Das Pferd konnte nicht sicher gespeichert werden."),
      Map.entry("stable-stored", "<green>Dein Pferd wurde im Portable Stable eingelagert."),
      Map.entry("stable-empty", "<red>Dieser Portable Stable ist leer."),
      Map.entry("stable-no-space", "<red>Hier ist nicht genug Platz für das Pferd."),
      Map.entry("stable-deployed", "<green>Dein Pferd wurde ausgeladen."));

  private static final Map<String, String> EN = Map.ofEntries(
      Map.entry("created",
          "<green>Claim <white>%s</white> created. Cost: <aqua>%d diamonds</aqua>."),
      Map.entry("expanded", "<green>Chunk added to <white>%s</white>. <gray>(%d diamonds)"),
      Map.entry("too-close",
          "<red>Too close to another player's claim. Nearest free chunk: <white>%s, %s</white>."),
      Map.entry("not-enough", "<red>You need %d diamonds for this chunk."),
      Map.entry("not-owner", "<red>You do not own this claim."),
      Map.entry("player-unknown",
          "<red>This player has never joined this server. Check the name."),
      Map.entry("transfer-self", "<red>You already own this claim."),
      Map.entry("transfer-success",
          "<green>Claim <white>%s</white> and all its chunks were transferred to "
              + "<white>%s</white>."),
      Map.entry("transfer-received",
          "<green>You now own claim <white>%s</white>, transferred by <white>%s</white>."),
      Map.entry("transfer-failed",
          "<red>WorldGuard could not update the regions. "
              + "The transfer was cancelled."),
      Map.entry("transfer-request-sent",
          "<green>Transfer of <white>%s</white> to <white>%s</white> requested. "
              + "They must enter <white>/accept</white> within 60 seconds."),
      Map.entry("transfer-request-received",
          "<yellow><white>%s</white> wants to transfer claim <white>%s</white> to you. "
              + "Use <white>/accept</white> or <white>/deny</white> within 60 seconds."),
      Map.entry("transfer-expired", "<red>The transfer request expired."),
      Map.entry("transfer-no-request", "<red>You have no pending transfer request."),
      Map.entry("transfer-denied", "<red>The transfer request was declined."),
      Map.entry("transfer-denied-self", "<yellow>You declined the transfer."),
      Map.entry("transfer-limit",
          "<red>The recipient does not have enough available claim or region slots."),
      Map.entry("transfer-online", "<red>The recipient must be online."),
      Map.entry("transfer-raid", "<red>Transfers are disabled while a claim is being raided."),
      Map.entry("claim-creation-disabled", "<red>Creating new claims is currently disabled."),
      Map.entry("feature-disabled", "<red>This feature is currently disabled."),
      Map.entry("protected", "<red>This claim is protected outside the raid phase."),
      Map.entry("occupy-first",
          "<red>This chunk is not fully occupied yet."),
      Map.entry("created-name", "<green>Claim named <white>%s</white>."),
      Map.entry("chunk-name", "<green>Chunk named <white>%s</white>."),
      Map.entry("trusted", "<green><white>%s</white> is trusted in this claim."),
      Map.entry("untrusted", "<yellow><white>%s</white> no longer has access here."),
      Map.entry("chunk-trusted",
          "<green><white>%s</white> now has access to chunk <white>%s</white>."),
      Map.entry("chunk-untrusted",
          "<yellow><white>%s</white> no longer has access to chunk <white>%s</white>."),
      Map.entry("not-trusted", "<red>This player did not have access here."),
      Map.entry("already-trusted", "<red>You cannot grant access to the claim owner."),
      Map.entry("role-promoted", "<green>%s is now %s."),
      Map.entry("role-received", "<green>You are now %s in <white>%s</white>."),
      Map.entry("role-demoted", "<yellow>%s is now %s."),
      Map.entry("role-lost", "<yellow>Your role in <white>%s</white> has changed."),
      Map.entry("role-cannot-promote", "<red>This role cannot be promoted further."),
      Map.entry("role-cannot-demote", "<red>This player has no role to demote."),
      Map.entry("region-left", "<yellow>You left <white>%s</white>."),
      Map.entry("station-trusted",
          "<green><white>%s</white> can use the workstation in this chunk."),
      Map.entry("noise-alert",
          "<red>⚠ Someone is making noise in <yellow>%s</yellow> at "
              + "<yellow>%d, %d, %d</yellow>."),
      Map.entry("raid-start",
          "<red><bold>THE TRUCE IS BROKEN</bold><newline><white>Your Claims are vulnerable."),
      Map.entry("raid-end",
          "<green><bold>THE TRUCE IS RESTORED</bold><newline><white>Claims are protected again."),
      Map.entry("raid-start-title", "<red><bold>THE TRUCE IS OVER</bold>"),
      Map.entry("raid-start-subtitle", "<white>Your claims can be attacked."),
      Map.entry("raid-end-title", "<green><bold>THE TRUCE IS RESTORED</bold>"),
      Map.entry("raid-end-subtitle", "<white>Your claims are protected again."),
      Map.entry("raid-warning", "<gold>The raid phase starts in <white>%s</white>."),
      Map.entry("raid-ending", "<gold>The raid phase ends in <white>%s</white>."),
      Map.entry("language", "<green>Language: German."),
      Map.entry("help", "<aqua>/claim</aqua> claim chunk • /claim menu open menu/overview • "
          + "/claim border toggle border • /claim create Name • /claim expand • "
          + "/claim rename Name • /claim chunkname Name|clear<newline>"
          + "/claim trust Player • /claim untrust Player • /claim workstation Player • "
          + "/claim unworkstation Player<newline>"
          + "/claim main • /claim protection • /claim delete chunk + refund • "
          + "/claim deleteall entire claim • /claim input text for menu input • "
          + "/claim auto • /promote player [region] • /demote player [region] • "
          + "/region leave [region] • /transfer player [region] • "
          + "/accept • /deny<newline>"
          + "/unclaim [region|all] • /unclaim confirm|decline • "
          + "/enterleave messages all|region|none • "
          + "/area create|extend|remove|rename|merge|trust|untrust<newline>"
          + "/claim language de|en|auto • /raid • /trade • /sell • /order • /service • "
          + "/serverinfo"),
      Map.entry("claim-rules",
          "<gold>Claim rules:<newline><gray>Each new chunk costs %d diamonds. "
              + "Adjacent chunks you own expand the same claim.<newline>"
              + "Keep %d chunks of square distance from other owners, "
              + "checked per world.<newline>"
              + "Trusted access covers the region; private areas need a separate grant.<newline>"
              + "/claim delete removes your current chunk and refunds its cost. "
              + "/unclaim region|all requires confirmation.<newline>"
              + "Other players' claims are protected outside raid windows; use /claim menu "
              + "to manage your chunks.<newline>Limit per world: %d chunks and %d regions."),
      Map.entry("claim-chunk-limit", "<red>You reached the limit of %d chunks in %s."),
      Map.entry("claim-region-limit", "<red>You reached the limit of %d regions in %s."),
      Map.entry("occupation",
          "<gold>Occupation: <white>%d%%</white> • <white>%s</white> left • main chunk: "
              + "<white>%s</white>"),
      Map.entry("captured", "<red>The main chunk of <white>%s</white> was captured!"),
      Map.entry("decayed", "<gray>Claim <white>%s</white> decayed after prolonged inactivity."),
      Map.entry("logout-resurface",
          "<yellow>After being away, you were moved to the surface of this location."),
      Map.entry("border-on",
          "<green>The outer claim border is now shown to you with particles."),
      Map.entry("border-off", "<yellow>Claim border hidden."),
      Map.entry("borders-help", "<red>Use /borders show or /borders hide."),
      Map.entry("claim-warnings-help", "<red>Use /claim warnings on or /claim warnings off."),
      Map.entry("claim-warnings-on", "<green>Claim raid warnings are enabled."),
      Map.entry("claim-warnings-off", "<yellow>Claim raid warnings are disabled."),
      Map.entry("border-access",
          "<red>Only the owner and fully trusted players can show this claim border."),
      Map.entry("vault", "<green>Region Vault opened."),
      Map.entry("protection-enabled", "<green>Extra raid protection enabled."),
      Map.entry("protection-disabled", "<yellow>Extra raid protection disabled."),
      Map.entry("protection-captured",
          "<red>The main chunk was captured. Extra protection returns after this raid phase."),
      Map.entry("vault-cost", "<red>The Region Vault needs %d %s to activate raid protection."),
      Map.entry("raid-on",
          "<red>Raid mode active. Mining is immediate. Occupation: 2m per chunk, 2m in the main "
              + "chunk; progress slowly decays without raiders. /raid again cancels it."),
      Map.entry("raid-mode-actionbar", "<gold>Raid mode active</gold>"),
      Map.entry("raid-off",
          "<green>Raid mode cancelled. You cannot reactivate it during this raid phase."),
      Map.entry("workstation", "<red>You do not have permission to use this workstation."),
      Map.entry("deleted", "<green>Claim deleted."),
      Map.entry("main-set", "<green>This chunk is now the main chunk."),
      Map.entry("no-claim", "<red>No matching claim here."),
      Map.entry("not-connected",
          "<red>This chunk does not connect to your claim. Use <white>/claim create <Name>"
              + "</white> to start a separate region."),
      Map.entry("already-claimed", "<red>This chunk is already claimed."),
      Map.entry("region-merge-raid",
          "<red>Connected regions cannot be merged during an active raid."),
      Map.entry("region-vault-merge-full",
          "<red>The combined Region Vaults exceed one vault's capacity. "
              + "Make room first."),
      Map.entry("dimension", "<red>Claims are available only in the Overworld and Nether."),
      Map.entry("nether-protection",
          "<red>Extra raid protection is unavailable for Nether claims."),
      Map.entry("protection-size", "<red>Raid protection requires at least %d connected chunks."),
      Map.entry("main-required", "<red>Set a main chunk first with /claim main."),
      Map.entry("raid-closed",
          "<red>Raid mode can only be enabled during the raid phase."),
      Map.entry("raid-used", "<red>/raid can only be enabled once per raid phase."),
      Map.entry("main-last",
          "<gold>Occupy every other protected chunk before attacking the main chunk."),
      Map.entry("raid-border-first", "<red>Start at the claim border and advance inward."),
      Map.entry("raid-occupied",
          "<red>Chunk <white>%d, %d</white> in your claim has been raided!"),
      Map.entry("raid-attacked",
          "<red>Your claim <white>%s</white> is being raided! Main chunk at "
              + "X <white>%d</white>, Z <white>%d</white>."),
      Map.entry("raid-bossbar",
          "<red>Raid: <white>%s</white> • <white>%d%%</white> • Chunks <white>%d/%d</white>"),
      Map.entry("raid-mode-required", "<red>Activate raid mode first with /raid."),
      Map.entry("break-chance",
          "<gold>Raid alert while mining! <white>Break chance: %d%%</white>"),
      Map.entry("break-chance-after-alert", "<white>Break chance: %d%%</white>"),
      Map.entry("control-protected", "<red>This control is locked during raids."),
      Map.entry("language-help",
          "<red>Use /claim language de, en, or auto to follow your client language."),
      Map.entry("language-auto", "<green>SemiClaim now follows your Minecraft language."),
      Map.entry("command-prompt", "<gray>Run <white>%s</white>."),
      Map.entry("unclaimed",
          "<green>Chunk <white>%s (%d, %d)</white> unclaimed. <aqua>%d diamonds</aqua> refunded."),
      Map.entry("unclaim-failed",
          "<red>The chunk could not be safely unclaimed. No claim data was changed."),
      Map.entry("deleted-all",
          "<green>The entire claim was removed (%d chunks). <aqua>%d diamonds</aqua> refunded."),
      Map.entry("action-cancelled", "<yellow>Action cancelled."),
      Map.entry("input-not-pending", "<red>There is no pending SemiClaim input."),
      Map.entry("empty-input", "<red>Input cannot be empty."),
      Map.entry("language-en", "<green>Language: English."),
      Map.entry("bed-foreign-claim", "<red>You cannot use a bed in this foreign claim."),
      Map.entry("home-not-set", "<red>You have not set a bed as your home yet."),
      Map.entry("home-foreign-claim", "<red>Your home is now inside another player's claim."),
      Map.entry("home-no-safe-location",
          "<red>There is no safe space beside this bed for your home."),
      Map.entry("home-countdown", "<light_purple>Teleporting in <white>%d</white> seconds …"),
      Map.entry("combat-tagged", "<red>You cannot do that while combat tagged."),
      Map.entry("home-saved", "<green>Your home was set to this bed."),
      Map.entry("home-cancelled", "<red>Teleport cancelled."),
      Map.entry("home-cancel-cooldown",
          "<red>You can use /home again in %d seconds."),
      Map.entry("home-cancel-cooldown-start",
          "<red>Teleport cancelled. You can use /home again in %d seconds."),
      Map.entry("stable-already-filled", "<red>This Portable Stable already contains a horse."),
      Map.entry("stable-claim-denied",
          "<red>You cannot store or deploy horses in this claim."),
      Map.entry("stable-own-horse-only", "<red>You can only store your own tamed horse."),
      Map.entry("stable-store-failed", "<red>The horse could not be stored safely."),
      Map.entry("stable-stored", "<green>Your horse was stored in the Portable Stable."),
      Map.entry("stable-empty", "<red>This Portable Stable is empty."),
      Map.entry("stable-no-space", "<red>There is not enough room for the horse here."),
      Map.entry("stable-deployed", "<green>Your horse was deployed."));

  private final SemiClaim plugin;

  /** Creates the message helper for the plugin instance. */
  public ClaimMessages(SemiClaim plugin) {
    this.plugin = plugin;
  }

  /** Formats a localized message without sending it. */
  public String render(Player player, String key, Object... values) {
    String language = language(player);
    Map<String, String> localized = language.equals("en") ? EN : DE;
    String template = localized.getOrDefault(key, key);
    return values.length == 0 ? template : String.format(template, values);
  }

  /** Returns a fixed player choice or the current detected client language. */
  public String language(Player player) {
    if (plugin.getStore().hasLanguage(player.getUniqueId())) {
      return plugin.getStore().getLanguage(player.getUniqueId());
    }
    return detectedLanguage(player.getLocale());
  }

  private String detectedLanguage(String locale) {
    return locale != null && locale.toLowerCase(java.util.Locale.ROOT).startsWith("de")
        ? "de" : "en";
  }

  /** Returns whether the player's selected or detected language is English. */
  public boolean isEnglish(Player player) {
    return language(player).equals("en");
  }

  /** Creates the localized global announcement for a player's first server join. */
  public Component firstJoinAnnouncement(Player viewer, String playerName, long ordinal) {
    String firstLine = isEnglish(viewer)
        ? playerName + " joined the game for the first time."
        : playerName + " ist zum ersten Mal dem Server beigetreten.";
    String secondLine = isEnglish(viewer)
        ? "They are " + ordinal + " to join."
        : "Das ist der " + ordinal + ". Spieler, der jemals beigetreten ist.";
    return Component.text(firstLine, NamedTextColor.GRAY)
        .append(Component.newline())
        .append(Component.text(secondLine, NamedTextColor.GRAY))
        .decoration(TextDecoration.BOLD, false);
  }

  /** Sends a localized chat message to a player. */
  public void send(Player player, String key, Object... values) {
    de.semiclaim.PlatformText.sendRich(player, render(player, key, values));
  }

  /** Plays a soft success sound. */
  public void success(Player player) {
    player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.55f, 1.25f);
  }

  /** Plays a low error sound. */
  public void failure(Player player) {
    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.55f, 0.75f);
  }

  /** Plays a short alert sound. */
  public void alert(Player player) {
    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.6f, 1.4f);
  }
}
