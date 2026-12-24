package de.semiclaim.menu;

import de.semiclaim.SemiClaim;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/** Bilingual server guide with native Paper dialogs and a Bukkit inventory fallback. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The plugin reference is an internal service dependency.")
public final class ServerInfoMenu implements Listener {

  private static final int BUTTON_WIDTH = 150;
  private static final Pattern ROLE_LABEL = Pattern.compile(
      "(?i)(?<![\\p{L}\\p{N}_])(?:Co-Owners?(?:'s)?|Owners?(?:'s)?|Managers?"
          + "|Moderators?|Trusted|Vertraut(?:e|en|er)?|Verwalter(?:n|in|innen)?"
          + "|Mitbesitzer(?:n|in|innen)?|Besitzer(?:n|in|innen)?)(?![\\p{L}\\p{N}_])");
  private static final Set<String> COMMAND_SUBCOMMANDS = Set.of(
      "auto", "border", "break", "cancel", "claims", "confirm", "create", "decline",
      "delete", "expand", "hand", "help", "input", "language", "leave", "menu",
      "profile", "rename", "search", "selling", "services", "orders", "status",
      "transfer", "trust", "untrust", "unworkstation", "warnings", "workstation");

  private final SemiClaim plugin;
  private Object paperRenderer;
  private Method paperOpenMethod;

  /** Creates the server guide. */
  public ServerInfoMenu(SemiClaim plugin) {
    this.plugin = plugin;
    loadPaperRenderer();
  }

  private void loadPaperRenderer() {
    try {
      Class<?> rendererType = Class.forName("de.semiclaim.menu.PaperServerInfoRenderer");
      paperRenderer = rendererType.getConstructor().newInstance();
      paperOpenMethod = rendererType.getMethod("open", Player.class, String.class,
          Component.class, List.class, String.class, Consumer.class);
    } catch (ReflectiveOperationException | LinkageError ignored) {
      paperRenderer = null;
      paperOpenMethod = null;
    }
  }

  /** Opens the guide landing page. */
  public void open(Player player, int requestedPage) {
    openGuide(player);
  }

  /** Opens only the rules page without taking players through the guide. */
  public void openRules(Player player) {
    boolean english = isEnglish(player);
    List<Section> sections = english
        ? List.of(
            section("1. Respect others",
                "No hate speech, harassment or targeted toxicity."),
            section("2. No cheating",
                "No hacks, X-Ray, unfair exploits or information mods.",
                "Cosmetic and quality of life mods and recording tools are allowed.",
                "Ask staff first if you are unsure."),
            section("3. No lag machines",
                "Do not intentionally harm server performance."),
            section("4. No spam or advertising",
                "Keep chat readable and do not advertise."),
            section("5. No flooding or lavacasting",
                "The limited map size does not allow it."),
            section("6. Duping limits",
                "Vanilla duping is allowed only for TNT, string and carpet."),
            section("7. Mojang and Microsoft rules apply",
                "Chat, signs, books, names and symbols must follow their community rules."))
        : List.of(
            section("1. Respekt",
                "Keine Hassrede, Belästigung oder gezielten Beleidigungen."),
            section("2. Keine Cheats",
                "Keine Hacks, Röntgenmods, unfairen Exploits oder Informationsmods.",
                "Kosmetikmods, Komfortmods und Aufnahmeprogramme sind erlaubt.",
                "Frag das Team, wenn du unsicher bist."),
            section("3. Keine Lagmaschinen",
                "Beeinträchtige die Serverleistung nicht absichtlich."),
            section("4. Kein Spam und keine Werbung",
                "Halte den Chat lesbar und wirb nicht."),
            section("5. Kein Flooding und kein Lavacasting",
                "Die begrenzte Weltgröße lässt das nicht zu."),
            section("6. Grenzen fürs Duplizieren",
                "Vanilla Duplizieren ist nur bei TNT, Fäden und Teppichen erlaubt."),
            section("7. Regeln von Mojang und Microsoft",
                "Chat, Schilder, Bücher, Namen und Symbole müssen deren Regeln einhalten."));
    show(player, english ? "Server Rules" : "Serverregeln", sections,
        List.of(button(english ? "Back to Server Guide" : "Zurück zur Serverübersicht",
            "guide", NamedTextColor.WHITE, BUTTON_WIDTH)),
        english ? "Close" : "Schließen");
  }

  /** A dialog is plain text, so a language change takes effect the next time it is opened. */
  public void refreshLocale(Player player) {
    // Native dialogs cannot be inspected for the currently open page. Avoid reopening closed pages.
  }

  @SuppressFBWarnings(value = "DB_DUPLICATE_BRANCHES",
      justification = "PvP and Discord are intentionally named the same in both locales.")
  private void openGuide(Player player) {
    boolean english = isEnglish(player);
    List<Section> sections = english
        ? List.of(section("Core Idea",
            "This SMP balances frequent player encounters with uninterrupted stories.",
            "There is no intended way to play. Build, raid, trade, explore, "
                + "roleplay or live as a nomad."))
        : List.of(section("Grundidee",
            "Dieser SMP verbindet häufige Begegnungen mit ungestörten Geschichten.",
            "Es gibt keine vorgeschriebene Spielweise. Baue, raide, handle, "
                + "erkunde oder lebe als Nomade."));
    List<GuideButton> actions = List.of(
        button(english ? "Getting Started" : "Erste Schritte", "welcome",
            NamedTextColor.GREEN, BUTTON_WIDTH),
        button(english ? "Claims & Vigil" : "Claims und Vigil", "claims/1",
            NamedTextColor.WHITE, BUTTON_WIDTH),
        button(english ? "Raid Protection" : "Raidschutz", "raid-protection",
            NamedTextColor.WHITE, BUTTON_WIDTH),
        button(english ? "Travel & World" : "Reisen und Welt", "travel/1",
            NamedTextColor.WHITE, BUTTON_WIDTH),
        button(english ? "PvP" : "PvP", "pvp", NamedTextColor.WHITE, BUTTON_WIDTH),
        button(english ? "Communication" : "Kommunikation", "communication",
            NamedTextColor.WHITE, BUTTON_WIDTH),
        button(english ? "Trading" : "Handel", "trade/1", NamedTextColor.WHITE, BUTTON_WIDTH),
        button(english ? "Discord" : "Discord", "discord",
            NamedTextColor.WHITE, BUTTON_WIDTH),
        button(english ? "Rules" : "Regeln", "rules",
            NamedTextColor.WHITE, BUTTON_WIDTH),
        button(english ? "Server Settings" : "Servereinstellungen", "settings/1",
            NamedTextColor.WHITE, BUTTON_WIDTH),
        button(english ? "Latest Update" : "Letzte Änderungen", "latest",
            NamedTextColor.WHITE, 300));
    show(player, english ? "Vigil Guide" : "Vigil Übersicht", sections, actions,
        english ? "Close" : "Schließen");
  }

  private void openWelcome(Player player) {
    boolean english = isEnglish(player);
    int localRadius = Math.max(0, plugin.getConfig().getInt("chat.local-radius-blocks", 128));
    List<Section> sections = english
        ? List.of(
            section("Welcome to Vigil",
                "Vigil is a survival server built around frequent player "
                    + "encounters and uninterrupted stories.",
                "Most mechanics are designed to be easy to understand through play."),
            section("Protecting your base",
                "/claim costs " + cost() + " diamonds for a new chunk.",
                "/claim trust <player> gives another player access to your claim.",
                "Claims can be raided during the configured raid windows.",
                "Outside raids, mining in a foreign claim is slower."),
            section("Exploring the world",
                "Elytras are disabled. Nether travel and player built transport are useful.",
                "/home returns you to the bed saved as your home."),
            section("Meeting other players",
                "Local chat reaches players within " + localRadius
                    + " blocks in the same world.",
                "Voice chat depends on the server's voice chat plugin.",
                "/trade lists player made offers and services."),
            section("A few things to remember",
                "Read the rules before playing.",
                "Claims protect property, not players. You can be attacked in any claim."),
            section("You are ready to start",
                "Use /serverinfo for this guide and /rules to read the rules directly."))
        : List.of(
            section("Willkommen bei Vigil",
                "Vigil ist ein Survivalserver mit häufigen Begegnungen und Raum "
                    + "für eigene Geschichten.",
                "Die meisten Mechaniken lassen sich leicht im Spiel verstehen."),
            section("Schütze deine Basis",
                "/claim kostet für einen neuen Chunk " + cost() + " Diamanten.",
                "/claim trust <Spieler> gibt einer Person Zugriff auf deinen Claim.",
                "Während der eingestellten Raidzeiten können Claims geraidet werden.",
                "Außerhalb eines Raids dauert der Abbau in fremden Claims länger."),
            section("Erkunde die Welt",
                "Elytren sind deaktiviert. Netherreisen und selbst gebaute Wege helfen dir.",
                "/home bringt dich zu dem Bett zurück, das als dein Home gespeichert ist."),
            section("Lerne andere kennen",
                "Der lokale Chat erreicht Spieler im Umkreis von " + localRadius
                    + " Blöcken in derselben Welt.",
                "Der Sprachchat braucht das Voice Chat Plugin des Servers.",
                "/trade zeigt Angebote und Dienstleistungen anderer Spieler."),
            section("Denk an ein paar Dinge",
                "Lies vor dem Spielen die Regeln.",
                "Claims schützen Besitz, aber keine Spieler. Du kannst überall "
                    + "angegriffen werden."),
            section("Du kannst loslegen",
                "Mit /serverinfo öffnest du diese Übersicht und mit /rules direkt die Regeln."));
    List<GuideButton> actions = List.of(
        button(english ? "Server Rules" : "Serverregeln", "rules",
            NamedTextColor.WHITE, BUTTON_WIDTH),
        button(english ? "Join Discord" : "Discord öffnen", "command/discord",
            NamedTextColor.WHITE, BUTTON_WIDTH),
        button(english ? "Back to Server Guide" : "Zurück zur Serverübersicht", "guide",
            NamedTextColor.WHITE, 300));
    show(player, english ? "Welcome to Vigil" : "Willkommen bei Vigil", sections, actions,
        english ? "Start Playing" : "Losspielen");
  }

  private void openClaims(Player player, int page) {
    int current = Math.max(1, Math.min(page, 7));
    boolean english = isEnglish(player);
    String[] titles = english
        ? new String[] {"Claims & Regions", "Claim Commands", "Vigil Raid Mechanics",
            "Raid Protection", "Raiding Protected Claims", "Region Management", "Private Areas"}
        : new String[] {"Claims und Regionen", "Claim Befehle", "Vigil Raidmechaniken",
            "Raidschutz", "Geschützte Claims raiden", "Region verwalten", "Private Bereiche"};
    final String title = titles[current - 1] + " — " + current + "/7";
    final List<Section> sections = claimPage(player, current, english);
    List<GuideButton> actions = new ArrayList<>();
    actions.add(button(english ? "← Previous" : "← Zurück",
        "claims/" + Math.max(1, current - 1), NamedTextColor.WHITE, BUTTON_WIDTH));
    actions.add(button(english ? "Next →" : "Weiter →", "claims/" + Math.min(7, current + 1),
        NamedTextColor.WHITE, BUTTON_WIDTH));
    if (current == 1) {
      String[] labels = english
          ? new String[] {"1. Claims & Regions", "2. Claim Commands",
              "3. Vigil Raid Mechanics", "4. Raid Protection",
              "5. Raiding Protected Claims", "6. Region Management", "7. Private Areas"}
          : new String[] {"1. Claims und Regionen", "2. Claim Befehle",
              "3. Vigil Raidmechaniken", "4. Raidschutz",
              "5. Geschützte Claims raiden", "6. Region verwalten", "7. Private Bereiche"};
      for (int index = 0; index < labels.length; index++) {
        actions.add(button(labels[index], "claims/" + (index + 1),
            NamedTextColor.WHITE, BUTTON_WIDTH));
      }
    }
    actions.add(button(english ? "Back to Claims & Vigil" : "Zurück zu Claims und Vigil",
        "claims/1", NamedTextColor.WHITE, BUTTON_WIDTH));
    actions.add(button(english ? "Back to Server Guide" : "Zurück zur Serverübersicht",
        "guide", NamedTextColor.WHITE, BUTTON_WIDTH));
    show(player, title, sections, actions, english ? "Close" : "Schließen",
        pageBody(player, "claims", current, 7, sections));
  }

  private List<Section> claimPage(Player player, int page, boolean english) {
    int cost = cost();
    int gap = Math.max(0, plugin.getConfig().getInt("claim.minimum-gap-chunks", 3));
    int decayDays = Math.max(0, plugin.getConfig().getInt("claim.decay-days", 22));
    int chunkLimit = Math.max(0, plugin.getConfig().getInt("claim.max-chunks-per-world", 350));
    int regionLimit = Math.max(0, plugin.getConfig().getInt("claim.max-regions-per-world", 4));
    return switch (page) {
      case 1 -> english
          ? List.of(
              section("Claims & Regions",
                  "One claim chunk is 16 by 16 blocks. Connected chunks form one region.",
                  "Claims are available in the Overworld and Nether, but not the End.",
                  "Claims protect buildings and containers, not players."),
              section("Claim Costs & Limits",
                  "Each new chunk costs " + cost + " diamonds.",
                  "The " + gap + " chunk gap from another owner's claim is measured as a square, "
                      + "per world.",
                  "Adjacent chunks connected to your own claim do not use the gap rule.",
                  "The limit is " + chunkLimit + " chunks and " + regionLimit
                      + " regions per player, per world.",
                  "A claim expires after " + decayDays
                      + " days when its owner and fully trusted players are all offline.",
                  "Buildings remain after expiry, but claim protection is removed."),
              section("Most Important Commands",
                  "/claim claims your current chunk.",
                  "/claim menu opens claim settings and the chunk overview.",
                  "/claim help explains the claim commands."))
          : List.of(
              section("Claims und Regionen",
                  "Ein Claim Chunk ist 16 mal 16 Blöcke groß. Verbundene Chunks "
                      + "bilden eine Region.",
                  "Claims sind in der Overworld und im Nether möglich, aber nicht im Ende.",
                  "Claims schützen Gebäude und Behälter, aber keine Spieler."),
              section("Kosten und Grenzen",
                  "Jeder neue Chunk kostet " + cost + " Diamanten.",
                  "Der Abstand von " + gap
                      + " Chunks zu Claims anderer Besitzer wird quadratisch je Welt gemessen.",
                  "Eigene angrenzende Chunks umgehen die Abstandsregel.",
                  "Das Limit liegt bei " + chunkLimit + " Chunks und " + regionLimit
                      + " Regionen pro Spieler und Welt.",
                  "Ein Claim verfällt nach " + decayDays
                      + " Tagen, wenn Besitzer und voll vertraute Spieler alle offline sind.",
                  "Gebäude bleiben nach dem Verfall stehen, aber der Schutz endet."),
              section("Wichtige Befehle",
                  "/claim beansprucht den Chunk an deiner Position.",
                  "/claim menu öffnet Einstellungen und die Chunk Übersicht.",
                  "/claim help erklärt die Claim Befehle."));
      case 2 -> english
          ? List.of(
              section("Claiming",
                  "/claim claims the current chunk and charges diamonds from your inventory.",
                  "/claim expand adds an adjacent chunk to your connected claim.",
                  "/claim menu opens the claim dashboard and chunk list."),
              section("Owner Commands",
                  "/claim rename <name> renames the region.",
                  "/claim chunkname <name> names the current chunk.",
                  "/transfer <player> [region] requests ownership of the selected claim.",
                  "/region transfer is also supported.",
                  "The online recipient has 60 seconds to use /accept or /deny.",
                  "Transfers are disabled during the raid phase.",
                  "/claim delete removes only the current chunk and refunds its diamonds."),
              section("Access & Boundaries",
                  "/claim trust <player> grants full claim access.",
                  "/claim workstation <player> grants workstation only access in this chunk.",
                  "/claim untrust and /claim unworkstation remove those permissions.",
                  "/claim border toggles your private boundary particles.",
                  "/borders show|hide sets the boundary preference directly.",
                  "/claim warnings on|off toggles raid warning messages.",
                  "/claim help lists the available commands."))
          : List.of(
              section("Claims setzen",
                  "/claim beansprucht den Chunk und nimmt Diamanten aus deinem Inventar.",
                  "/claim expand fügt einen angrenzenden Chunk zum Claim hinzu.",
                  "/claim menu öffnet das Claim Menü und die Chunk Liste."),
              section("Befehle für Besitzer",
                  "/claim rename <Name> benennt die Region um.",
                  "/claim chunkname <Name> benennt den aktuellen Chunk.",
                  "/transfer <Spieler> [Region] fragt die Übergabe dieses Claims an.",
                  "/region transfer wird ebenfalls unterstützt.",
                  "Der Empfänger hat 60 Sekunden für /accept oder /deny.",
                  "Während der Raidphase sind Übergaben gesperrt.",
                  "/claim delete entfernt nur den aktuellen Chunk und erstattet Diamanten."),
              section("Zugriff und Grenzen",
                  "/claim trust <Spieler> gibt Zugriff auf den gesamten Claim.",
                  "/claim workstation <Spieler> erlaubt Arbeitsplatz Zugriff in diesem Chunk.",
                  "/claim untrust und /claim unworkstation entziehen diese Freigaben.",
                  "/claim border schaltet deine privaten Grenzpartikel um.",
                  "/borders show|hide setzt die Grenzanzeige direkt.",
                  "/claim warnings on|off schaltet Raid Warnmeldungen um.",
                  "/claim help listet verfügbare Befehle auf."));
      case 3 -> english
          ? List.of(
              section("Vigil Raid Window",
                  "Raid windows are configured separately for weekdays and weekends.",
                  "The configured time zone handles daylight saving time.",
                  "Mining is possible during a raid, but the break chance and "
                      + "mining fatigue still apply.",
                  "Raiders see a gold action-bar warning with the current "
                      + "break chance while mining.",
                  "Extra-protected claims require occupation before mining, ordinary placement, "
                      + "or protected container access at Y "
                      + plugin.getConfig().getInt("raid.protection.minimum-y", 50) + " and above.",
                  "Below that height, the occupation restriction does not apply."),
              section("Raid Alerts",
                  "A raid alert can warn the claim owner and fully trusted players.",
                  "Alerts do not reveal who is raiding.",
                  "Raid mode removes the raider's invisibility effect."),
              section("Claim Outcome",
                  "Raid progress falls slowly when raiders leave a chunk.",
                  "Raids do not remove a player's claim.",
                  "Capturing a protected main chunk disables extra protection "
                      + "until the raid ends."))
          : List.of(
              section("Vigil Raidzeiten",
                  "Raidzeiten werden getrennt für Wochentage und Wochenende eingestellt.",
                  "Die Zeitzone berücksichtigt die Sommerzeit.",
                  "Während eines Raids ist Abbau möglich, aber Abbauchance und "
                      + "Abbaubremse gelten weiter.",
                  "Beim Abbauen zeigt die Actionbar einen goldenen Raid Hinweis "
                      + "mit der aktuellen Chance.",
                  "Ohne Extraschutz braucht es vor dem Abbau keine Besetzung."),
              section("Raid Warnungen",
                  "Besitzer und voll vertraute Spieler können eine Raid Warnung erhalten.",
                  "Die Warnung nennt den Raider nicht.",
                  "Im Raidmodus verschwindet der Unsichtbarkeitseffekt des Raiders."),
              section("Ende eines Raids",
                  "Der Fortschritt sinkt langsam, wenn Raider einen Chunk verlassen.",
                  "Ein Raid entfernt nicht den Besitz eines Claims.",
                  "Nach Einnahme des geschützten Hauptchunks ruht der Extraschutz "
                      + "bis zum Phasenende."));
      case 4 -> english
          ? List.of(
              section("What is Raid Protection?",
                  "The extra occupation protection is available in the Overworld only.",
                  "The claim needs at least "
                      + plugin.getConfig().getInt("raid.protection.minimum-chunks", 24)
                      + " chunks and a designated main chunk."),
              section("Requirements",
                  "The Region Vault needs diamonds or netherite ingots.",
                  "Cost is one resource per chunk, with a minimum of "
                      + plugin.getConfig().getInt(
                          "raid.protection.activation-minimum-cost", 24) + "."),
              section("Main Chunk",
                  "The main chunk is captured last when extra protection is active.",
                  "Defenders can damage attackers to reduce occupation progress.",
                  "The owner keeps the claim. Extra protection returns when the raid phase ends.",
                  "Eligible attackers share the vault according to their raid contributions."))
          : List.of(
              section("Was ist Raidschutz?",
                  "Der zusätzliche Besetzungsschutz ist nur in der Overworld verfügbar.",
                  "Der Claim braucht mindestens "
                      + plugin.getConfig().getInt("raid.protection.minimum-chunks", 24)
                      + " Chunks und einen festgelegten Hauptchunk."),
              section("Voraussetzungen",
                  "Diamanten oder Netheritebarren werden aus dem Region Vault genommen.",
                  "Pro Chunk wird eine Einheit benötigt, mindestens jedoch "
                      + plugin.getConfig().getInt(
                          "raid.protection.activation-minimum-cost", 24) + "."),
              section("Hauptchunk",
                  "Bei aktivem Extraschutz wird der Hauptchunk zuletzt eingenommen.",
                  "Verteidiger können Angreifer verletzen und so den Fortschritt senken.",
                  "Der Besitzer behält den Claim. "
                      + "Der Extraschutz kehrt nach der Raidphase zurück.",
                  "Berechtigte Raider teilen den Vault Inhalt nach ihrem Beitrag auf."));
      case 5 -> english
          ? List.of(
              section("Starting the Raid",
                  "/raid enables or cancels your raider mode during a raid window.",
                  "Once cancelled, raider mode cannot be enabled again during that window.",
                  "For extra-protected claims, capture chunks from the border inward."),
              section("Occupation",
                  "Normal chunks take " + plugin.getConfig().getInt(
                      "raid.occupation.chunk-seconds", 45)
                      + " seconds by default; the main chunk takes "
                      + plugin.getConfig().getInt("raid.occupation.main-chunk-seconds", 120)
                      + " seconds.",
                  "Progress rises while raiders are in the chunk and slowly falls when they leave.",
                  "The boss bar shows progress across the whole region."),
              section("Unoccupied Chunks",
                  "Extra-protected claims block mining, ordinary placement, and protected "
                      + "containers at Y "
                      + plugin.getConfig().getInt("raid.protection.minimum-y", 50) + " and above.",
                  "Water, cobwebs, ladders, and scaffolding remain available for approach.",
                  "Below that height, the occupation restriction does not apply."))
          : List.of(
              section("Raid starten",
                  "/raid schaltet den Raidmodus während eines Raidfensters ein oder aus.",
                  "Nach dem Abbruch lässt sich der Raidmodus in diesem Zeitfenster "
                      + "nicht erneut starten.",
                  "Bei Extraschutz erobern Raider die Chunks vom Rand nach innen."),
              section("Besetzung",
                  "Normale Chunks dauern standardmäßig " + plugin.getConfig().getInt(
                      "raid.occupation.chunk-seconds", 45) + " Sekunden, der Hauptchunk "
                      + plugin.getConfig().getInt("raid.occupation.main-chunk-seconds", 120)
                      + " Sekunden.",
                  "Fortschritt steigt bei anwesenden Raidern und sinkt langsam nach ihrem Weggang.",
                  "Die Bossleiste zeigt den Fortschritt der ganzen Region."),
              section("Nicht besetzte Chunks",
                  "Bei Extraschutz sind Abbau, normales Setzen und Behälter ab Y "
                      + plugin.getConfig().getInt("raid.protection.minimum-y", 50)
                      + " bis zur Einnahme gesperrt.",
                  "Wasser, Spinnennetze, Leitern und Gerüste bleiben zum Vorrücken erlaubt.",
                  "Unterhalb dieser Höhe gilt die Besetzungsregel nicht."));
      case 6 -> english
          ? List.of(
              section("Member Roles",
                  "Trusted members have normal region access. Private areas need a separate grant.",
                  "Managers can manage members and areas, access all areas, and "
                      + "deposit into the vault.",
                  "Co-Owners can expand and rename the region, configure Raid Protection, "
                      + "and withdraw vault resources.",
                  "Only the owner can transfer or unclaim the full region, or appoint "
                      + "and remove Co-Owners."),
              section("Co-Owners",
                  "Co-Owners pay for new chunks themselves; those chunks count toward "
                      + "the region owner's limits.",
                  "Co-Owners cannot unclaim, transfer, or appoint other Co-Owners."),
              section("Inactivity",
                  "The owner or any fully trusted player being online resets the claim timer.",
                  "Workstation only access does not count as full trust."),
              section("Boundaries",
                  "Owners and fully trusted players can privately toggle the outer claim boundary.",
                  "Each player controls their own boundary display."))
          : List.of(
              section("Mitgliedsrollen",
                  "Besitzer haben volle Kontrolle, auch über Umbenennen, Übergabe und Löschen.",
                  "Vertraute Mitglieder haben normalen Regionszugriff. Private Bereiche "
                      + "brauchen eine eigene Freigabe.",
                  "Verwalter verwalten Mitglieder und Bereiche, haben Zugriff auf alle "
                      + "Bereiche und können in den Speicher einzahlen.",
                  "Mitbesitzer können die Region erweitern und umbenennen, Raidschutz "
                      + "einstellen und Ressourcen entnehmen.",
                  "Nur Besitzer können die ganze Region übertragen oder entclaimen sowie "
                      + "Mitbesitzer einsetzen und entfernen."),
              section("Mitbesitzer",
                  "Mitbesitzer bezahlen neue Chunks selbst. Sie zählen zum Limit des "
                      + "Regionsbesitzers.",
                  "Mitbesitzer können nicht entclaimen, übertragen oder weitere "
                      + "Mitbesitzer einsetzen."),
              section("Inaktivität",
                  "Der Timer wird zurückgesetzt, sobald Besitzer oder voll "
                      + "vertraute Spieler online sind.",
                  "Arbeitsplatz Zugriff zählt nicht als volles Vertrauen."),
              section("Grenzen",
                  "Besitzer und voll vertraute Spieler können den äußeren Claim "
                      + "Rand für sich anzeigen.",
                  "Jeder Spieler schaltet seine eigene Grenzanzeige um."));
      case 7 -> english
          ? List.of(
              section("Private Areas",
                  "Owners, Managers, and Co-Owners can divide a region into named areas.",
                  "Trusted players only access an area when they receive a separate area grant.",
                  "/area create, extend, remove, rename, and merge manage area chunks.",
                  "/area trust <player> [area] and /area untrust <player> [area] manage access.",
                  "Area commands use the region you are standing in."))
          : List.of(
              section("Private Bereiche",
                  "Besitzer, Verwalter und Mitbesitzer können eine Region in benannte "
                      + "Bereiche aufteilen.",
                  "Vertraute Spieler erhalten Zugriff auf einen Bereich erst nach einer "
                      + "eigenen Freigabe.",
                  "/area create, extend, remove, rename und merge verwalten die Chunks.",
                  "/area trust <Spieler> [Bereich] und /area untrust <Spieler> "
                      + "[Bereich] verwalten den Zugriff.",
                  "Area Befehle verwenden die Region, in der du stehst."));
      default -> throw new IllegalArgumentException("Unknown claims page " + page);
    };
  }

  private void openTravel(Player player, int page) {
    int current = Math.max(1, Math.min(page, 4));
    boolean english = isEnglish(player);
    String[] titles = english
        ? new String[] {"Exploration", "Horses & Portable Stables",
            "Minecarts & Railways", "Home & Stasis"}
        : new String[] {"Erkundung", "Pferde und Portable Stable",
            "Minecarts und Schienen", "Home und Stasis"};
    List<Section> sections = switch (current) {
      case 1 -> english
          ? List.of(
              section("Exploration",
                  "Claims can be created in the Overworld and Nether, not the End.",
                  "Overworld and Nether portal coordinates use a 1:1 ratio.",
                  "Elytras are disabled by default.",
                  "End City shulkers follow the server's Minecraft behavior."),
              section("Transportation",
                  "Horses and player built roads and railways remain useful for travel.",
                  "Player-ridden minecarts can reach 24 blocks per second; "
                      + "rail design still matters."),
              section("Teleportation",
                  "/home returns you to your saved bed after a warmup.",
                  "Home teleport time is configurable."))
          : List.of(
              section("Erkundung",
                  "Claims sind in der Overworld und im Nether möglich, nicht im Ende.",
                  "Portal Koordinaten zwischen Overworld und Nether sind im Verhältnis 1:1.",
                  "Elytren sind standardmäßig deaktiviert.",
                  "Shulker in Endstädten verhalten sich wie in der Serverversion vorgesehen."),
              section("Reisen",
                  "Pferde, selbst gebaute Straßen und Schienen helfen bei längeren Wegen.",
                  "Von Spielern gefahrene Minecarts erreichen bis zu 24 Blöcke pro Sekunde; "
                      + "die Schienen bleiben entscheidend."),
              section("Teleportation",
                  "/home bringt dich nach einer Wartezeit zu deinem gespeicherten Bett.",
                  "Die Home Wartezeit lässt sich einstellen."));
      case 2 -> english
          ? List.of(
              section("Horse Armor",
                  "Damage reduction: leather 70%, copper 73%, iron 75%, gold 80%, "
                      + "diamond 85%, netherite 90%.",
                  "Armored horses also gain 10% movement speed by default."),
              section("Portable Stable",
                  "Craft with one saddle in the center and eight diamonds around it.",
                  "Right click your own tamed horse with an empty stable to store it.",
                  "Right click a clear block with the filled stable to release it.",
                  "Each stable can hold one horse."))
          : List.of(
              section("Pferderüstung",
                  "Schadensreduktion: Leder 70%, Kupfer 73%, Eisen 75%, Gold 80%, "
                      + "Diamant 85%, Netherite 90%.",
                  "Gerüstete Pferde erhalten standardmäßig 10% mehr Bewegungsgeschwindigkeit."),
              section("Portable Stable",
                  "Rezept: ein Sattel in der Mitte und außen acht Diamanten.",
                  "Rechtsklick mit dem leeren Stable auf dein eigenes gezähmtes Pferd.",
                  "Mit dem gefüllten Stable kannst du das Pferd auf freiem Block ausladen.",
                  "Jeder Stable kann ein Pferd aufnehmen."));
      case 3 -> english
          ? List.of(
              section("Minecart Travel",
                  "Player-ridden minecarts can reach 24 blocks per second; "
                      + "rail design still matters.",
                  "Explosive minecarts use the configured blast radius and shared "
                      + "chain block limit.",
                  "The current chain limit is "
                      + plugin.getConfig().getInt("explosions.tnt-minecart-chain-max-blocks", 12)
                      + " blocks per nearby chain."))
          : List.of(
              section("Reisen mit Minecarts",
                  "Von Spielern gefahrene Minecarts erreichen bis zu 24 Blöcke pro Sekunde; "
                      + "die Schienen bleiben entscheidend.",
                  "TNT Minecarts nutzen den eingestellten Explosionsradius und ein "
                      + "gemeinsames Blocklimit.",
                  "Das aktuelle Limit beträgt "
                      + plugin.getConfig().getInt("explosions.tnt-minecart-chain-max-blocks", 12)
                      + " Blöcke pro naher Kette."));
      case 4 -> english
          ? List.of(
              section("Home",
                  "Setting a bed also saves your one home.",
                  "/home teleports after "
                      + Math.max(1, plugin.getConfig().getInt("home.warmup-seconds", 30))
                      + " seconds by default.",
                  "Moving or taking damage does not cancel the home teleport."),
              section("Stasis",
                  "Ender pearls teleport immediately, including from stasis chambers.",
                  "SemiClaim does not add a pearl teleport delay."))
          : List.of(
              section("Home",
                  "Ein gesetztes Bett speichert auch dein einziges Home.",
                  "/home teleportiert standardmäßig nach "
                      + Math.max(1, plugin.getConfig().getInt("home.warmup-seconds", 30))
                      + " Sekunden.",
                  "Bewegung und Schaden brechen den Home Teleport nicht ab."),
              section("Stasis",
                  "Enderperlen teleportieren sofort, auch aus Stasis Kammern.",
                  "SemiClaim fügt keine Wartezeit für Perlen Teleports hinzu."));
      default -> throw new IllegalArgumentException("Unknown travel page " + page);
    };
    List<GuideButton> actions = pageActions(player, "travel", "Travel & World",
        "Reisen und Welt", current, 4, titles, "guide");
    show(player, titles[current - 1] + " — " + current + "/4", sections, actions,
        isEnglish(player) ? "Close" : "Schließen",
        pageBody(player, "travel", current, 4, sections));
  }

  private void openTrade(Player player, int page) {
    int current = Math.max(1, Math.min(page, 3));
    boolean english = isEnglish(player);
    final String[] titles = english
        ? new String[] {"Trading Overview", "Selling & Buying Orders",
            "Services & Team Recruitment"}
        : new String[] {"Handelsübersicht", "Verkauf und Kaufaufträge", "Dienste und Teams"};
    List<Section> sections = switch (current) {
      case 1 -> english
          ? List.of(
              section("Trading",
                  "The Trade view helps players find buyers, sellers and service providers.",
                  "Items and currency are exchanged directly between players, never "
                      + "in the Trade view."),
              section("Commands",
                  "/trade opens the market. /t is an alias.",
                  "/trade selling, /trade orders and /trade services open a category.",
                  "/t search <text> searches listings, services and player names."),
              section("Discord Trade Forum",
                  "Use /discord for the current server invite, if a Discord plugin is installed."))
          : List.of(
              section("Handel",
                  "Die Handelsübersicht hilft Käufern, Verkäufern und Dienstleistern.",
                  "Items und Währung werden zwischen Spielern getauscht, nie in der "
                      + "Handelsübersicht."),
              section("Befehle",
                  "/trade öffnet den Markt. /t ist eine Abkürzung.",
                  "/trade selling, /trade orders und /trade services öffnen eine Kategorie.",
                  "/t search <Text> sucht Anzeigen, Dienste und Spielernamen."),
              section("Handelsforum auf Discord",
                  "Nutze /discord für die aktuelle Einladung, falls ein Discord "
                      + "Plugin installiert ist."));
      case 2 -> english
          ? List.of(
              section("Selling Items",
                  "/sell lists the exact item in your hand as negotiable.",
                  "/sell hand <amount|shulker> [price] [currency] uses the item in your hand.",
                  "/sell <item> <amount|shulker> [price] [currency] creates a generic listing.",
                  "The generic form does not require the item to be in your inventory."),
              section("Buying Orders",
                  "/order <item> <amount|shulker> [price] [currency] creates an order.",
                  "/order hand <amount|shulker> [price] [currency] uses your held "
                      + "item as an example.",
                  "Currencies are diamond and netherite."))
          : List.of(
              section("Items verkaufen",
                  "/sell stellt das Item in deiner Hand verhandelbar ein.",
                  "/sell hand <Anzahl|shulker> [Preis] [Währung] nutzt das Item in deiner Hand.",
                  "/sell <Item> <Anzahl|shulker> [Preis] [Währung] erstellt eine "
                      + "allgemeine Anzeige.",
                  "Für eine allgemeine Anzeige muss das Item nicht in deinem Inventar liegen."),
              section("Kaufaufträge",
                  "/order <Item> <Anzahl|shulker> [Preis] [Währung] erstellt einen Kaufauftrag.",
                  "/order hand <Anzahl|shulker> [Preis] [Währung] nutzt das Item in "
                      + "deiner Hand als Beispiel.",
                  "Verfügbare Währungen sind Diamant und Netherit."));
      case 3 -> english
          ? List.of(
              section("Offering Services",
                  "/service <service[,service...]> [price|team] [currency] offers services.",
                  "Leave out the price for a negotiable offer.",
                  "Use team instead of a price when looking for a team."),
              section("Available Services",
                  "Miner, Excavator, Lumberjack, Farmer, Fisherman, Blacksmith, Enchanter, Brewer,",
                  "Librarian, Builder, Architect, Interior Designer, Terraformer, Landscaper,",
                  "Redstone Engineer, Engineer, Demolitionist, Road Builder, Bridge Builder,",
                  "Merchant, Transporter, Cartographer, Guide, Explorer, Scout, Spy, Detective,",
                  "Guard, Security, Bodyguard, Defender, PvPer, Mercenary, Raider, Assassin,",
                  "Bounty Hunter, Strategist, Diplomat, Recruiter, Event Host, Entertainer,",
                  "Musician and Comedian."),
              section("Trade Profile",
                  "/trade profile manages, renews and removes your listings.",
                  "Listings last " + plugin.getConfig().getInt("trade.listing-lifetime-days", 14)
                      + " days by default."))
          : List.of(
              section("Dienste anbieten",
                  "/service <Dienst[,Dienst...]> [Preis|team] [Währung] bietet Dienste an.",
                  "Ohne Preis ist das Angebot verhandelbar.",
                  "Mit team suchst du nach einem Team."),
              section("Verfügbare Dienste",
                  "Miner, Excavator, Lumberjack, Farmer, Fisherman, Blacksmith, Enchanter, Brewer,",
                  "Librarian, Builder, Architect, Interior Designer, Terraformer, Landscaper,",
                  "Redstone Engineer, Engineer, Demolitionist, Road Builder, Bridge Builder,",
                  "Merchant, Transporter, Cartographer, Guide, Explorer, Scout, Spy, Detective,",
                  "Guard, Security, Bodyguard, Defender, PvPer, Mercenary, Raider, Assassin,",
                  "Bounty Hunter, Strategist, Diplomat, Recruiter, Event Host, Entertainer,",
                  "Musician und Comedian."),
              section("Trade Profil",
                  "/trade profile verwaltet, verlängert und löscht deine Anzeigen.",
                  "Anzeigen laufen standardmäßig "
                      + plugin.getConfig().getInt("trade.listing-lifetime-days", 14)
                      + " Tage."));
      default -> throw new IllegalArgumentException("Unknown trade page " + page);
    };
    List<GuideButton> actions = pageActions(player, "trade", "Trading", "Handel",
        current, 3, titles, "guide");
    if (current == 1) {
      actions.add(button(english ? "Open Marketplace" : "Markt öffnen", "command/trade",
          NamedTextColor.WHITE, BUTTON_WIDTH));
    }
    show(player, titles[current - 1] + " — " + current + "/3", sections, actions,
        english ? "Close" : "Schließen", pageBody(player, "trade", current, 3, sections));
  }

  private void openSettings(Player player, int page) {
    int current = Math.max(1, Math.min(page, 2));
    boolean english = isEnglish(player);
    final String[] titles = english
        ? new String[] {"Server Settings", "Performance & Technical Limits"}
        : new String[] {"Servereinstellungen", "Leistung und Technik"};
    List<Section> sections;
    if (current == 1) {
      sections = english
          ? List.of(
              section("World & Server",
                  "Server software: " + Bukkit.getName() + ".",
                  "Server version: " + Bukkit.getBukkitVersion() + ".",
                  "Server view distance: " + Bukkit.getViewDistance() + " chunks.",
                  "Simulation distance: " + Bukkit.getSimulationDistance() + " chunks.",
                  "Claim limit: " + plugin.getConfig().getInt("claim.max-chunks-per-world", 350)
                      + " chunks and "
                      + plugin.getConfig().getInt("claim.max-regions-per-world", 4)
                      + " regions per player, per world.",
                  "Local chat radius: "
                      + plugin.getConfig().getInt("chat.local-radius-blocks", 128) + " blocks."),
              section("Your Settings",
                  "Claim border particles are off by default and are shown only to you.",
                  "Owners and fully trusted players can toggle the boundary in a "
                      + "claim they can access.",
                  "Use /claim language auto, /claim language de or /claim language en."))
          : List.of(
              section("Welt und Server",
                  "Serverprogramm: " + Bukkit.getName() + ".",
                  "Serverversion: " + Bukkit.getBukkitVersion() + ".",
                  "Server Sichtweite: " + Bukkit.getViewDistance() + " Chunks.",
                  "Simulationssichtweite: " + Bukkit.getSimulationDistance() + " Chunks.",
                  "Claim Limit: " + plugin.getConfig().getInt("claim.max-chunks-per-world", 350)
                      + " Chunks und "
                      + plugin.getConfig().getInt("claim.max-regions-per-world", 4)
                      + " Regionen pro Spieler und Welt.",
                  "Lokaler Chat Radius: "
                      + plugin.getConfig().getInt("chat.local-radius-blocks", 128) + " Blöcke."),
              section("Deine Einstellungen",
                  "Claim Grenzpartikel sind zuerst aus und nur für dich sichtbar.",
                  "Besitzer und voll vertraute Spieler können die Grenze in "
                      + "zugänglichen Claims umschalten.",
                  "Nutze /claim language auto, /claim language de oder /claim language en."));
    } else {
      sections = english
          ? List.of(
              section("Server Software",
                  "This plugin is built against Paper 26.3 API.",
                  "The running server software and version above come from the server itself.",
                  "ShreddedPaper may process some mechanics differently from standard Paper."),
              section("Technical Limitations",
                  "Claim roles and private areas are stored in SemiClaim's claim data.",
                  "Discord raid alerts require a separate Discord integration and account linking.",
                  "Server view settings and player rendering distance are separate values."),
              section("Report Problems",
                  "Report unexpected behavior with steps to reproduce and relevant coordinates."))
          : List.of(
              section("Serverprogramm",
                  "Dieses Plugin wird gegen die Paper 26.3 API gebaut.",
                  "Serverprogramm und Version oben stammen direkt vom Server.",
                  "ShreddedPaper kann einzelne Mechaniken anders verarbeiten als Paper."),
              section("Technische Grenzen",
                  "Claim Rollen und private Bereiche werden in den SemiClaim Daten gespeichert.",
                  "Raidmeldungen auf Discord brauchen eine eigene Discord Anbindung "
                      + "und Kontoverknüpfung.",
                  "Server Sichtweite und die Sichtweite des Spielers sind verschiedene Werte."),
              section("Fehler melden",
                  "Melde Probleme mit Schritten zum Nachstellen und den betroffenen Koordinaten."));
    }
    List<GuideButton> actions = new ArrayList<>();
    actions.add(button(english ? "← Previous" : "← Zurück",
        "settings/" + Math.max(1, current - 1), NamedTextColor.WHITE, BUTTON_WIDTH));
    actions.add(button(english ? "Next →" : "Weiter →", "settings/" + Math.min(2, current + 1),
        NamedTextColor.WHITE, BUTTON_WIDTH));
    actions.add(button(english ? "Back to Server Guide" : "Zurück zur Serverübersicht",
        "guide", NamedTextColor.WHITE, 300));
    show(player, titles[current - 1] + " — " + current + "/2", sections, actions,
        english ? "Close" : "Schließen", pageBody(player, "settings", current, 2, sections));
  }

  private void openRaidProtection(Player player) {
    openClaims(player, 4);
  }

  private void openPvp(Player player) {
    boolean english = isEnglish(player);
    List<Section> sections = english
        ? List.of(
            section("PvP",
                "PvP is enabled, including inside claimed chunks.",
                "Claim owners can be attacked in their own claims.",
                "Claims protect property, not players."),
            section("Combat Limits",
                "Totems can be found but do not activate.",
                "Maces are disabled.",
                "Spear damage is capped at 5 points per player per tick and "
                    + "cannot kill with a hit.",
                "End Crystal and Respawn Anchor damage is capped at one heart. "
                    + "Their blasts do not break blocks.",
                "TNT destroys at most "
                    + plugin.getConfig().getInt("explosions.tnt-max-blocks", 12) + " blocks.",
                "Nearby TNT minecarts share a "
                    + plugin.getConfig().getInt("explosions.tnt-minecart-chain-max-blocks", 12)
                    + " block limit.",
                "Explosion damage is capped at five hearts per player in its configured window.",
                "Riptide has a five second cooldown above sea level and during combat.",
                "Combat tags last " + plugin.getConfig().getInt("combat.tag-seconds", 10)
                    + " seconds."))
        : List.of(
            section("PvP",
                "PvP ist auch in geclaimten Chunks aktiv.",
                "Claim Besitzer können im eigenen Claim angegriffen werden.",
                "Claims schützen Besitz, aber keine Spieler."),
            section("Grenzen im Kampf",
                "Totems können gefunden werden, lösen aber nicht aus.",
                "Maces sind deaktiviert.",
                "Speerschaden ist auf 5 Punkte pro Spieler und Tick begrenzt "
                    + "und kann nicht töten.",
                "End Kristalle und Respawn Anker ziehen höchstens ein Herz ab. "
                    + "Ihre Explosionen zerstören keine Blöcke.",
                "TNT zerstört höchstens "
                    + plugin.getConfig().getInt("explosions.tnt-max-blocks", 12) + " Blöcke.",
                "Nahe TNT Minecarts teilen sich ein Limit von "
                    + plugin.getConfig().getInt("explosions.tnt-minecart-chain-max-blocks", 12)
                    + " Blöcken.",
                "Explosionsschaden ist im eingestellten Zeitfenster auf fünf Herzen begrenzt.",
                "Riptide hat über Meereshöhe und im Kampf fünf Sekunden Abklingzeit.",
                "Der Kampfstatus dauert " + plugin.getConfig().getInt("combat.tag-seconds", 10)
                    + " Sekunden."));
    show(player, english ? "PvP & Combat" : "PvP und Kampf", sections,
        List.of(button(english ? "Back to Server Guide" : "Zurück zur Serverübersicht",
            "guide", NamedTextColor.WHITE, 300)),
        english ? "Close" : "Schließen");
  }

  private void openCommunication(Player player) {
    boolean english = isEnglish(player);
    int localRadius = Math.max(0, plugin.getConfig().getInt("chat.local-radius-blocks", 128));
    List<Section> sections = english
        ? List.of(
            section("Local Chat",
                "Public chat and join or leave messages reach players within " + localRadius
                    + " blocks in the same world.",
                "Use /msg <player> <message> for a private message if provided by that plugin."),
            section("Voice Chat",
                "Simple Voice Chat is a separate server plugin, not part of SemiClaim."),
            section("Discord",
                "Use /discord for the invite when the server Discord plugin is installed."))
        : List.of(
            section("Chat",
                "Chat sowie Meldungen beim Beitritt und Verlassen erreichen Spieler im Umkreis "
                    + "von " + localRadius + " Blöcken in derselben Welt.",
                "Nutze /msg <Spieler> <Nachricht> für private Nachrichten, falls "
                    + "das Plugin es anbietet."),
            section("Sprachchat",
                "Simple Voice Chat ist ein eigenes Server Plugin und gehört nicht zu SemiClaim."),
            section("Discord",
                "Nutze /discord für die Einladung, wenn das Discord Plugin installiert ist."));
    show(player, english ? "Communication" : "Kommunikation", sections,
        List.of(button(english ? "Back to Server Guide" : "Zurück zur Serverübersicht",
            "guide", NamedTextColor.WHITE, 300)),
        english ? "Close" : "Schließen");
  }

  @SuppressFBWarnings(value = "DB_DUPLICATE_BRANCHES",
      justification = "Discord is intentionally named the same in both locales.")
  private void openDiscord(Player player) {
    boolean english = isEnglish(player);
    List<Section> sections = english
        ? List.of(
            section("Join the Vigil Discord",
                "Use /discord to get the current invite if a Discord plugin is installed.",
                "Link your Minecraft account there to receive raid alerts if the "
                    + "server supports it."),
            section("Raid Notifications",
                "SemiClaim does not send Discord alerts by itself."))
        : List.of(
            section("Vigil Discord beitreten",
                "Nutze /discord für die aktuelle Einladung, falls ein Discord "
                    + "Plugin installiert ist.",
                "Verknüpfe dein Minecraft Konto, um Raid Warnungen zu erhalten, "
                    + "falls der Server das unterstützt."),
            section("Raid Benachrichtigungen",
                "SemiClaim sendet selbst keine Discord Meldungen."));
    show(player, english ? "Discord" : "Discord", sections,
        List.of(
            button(english ? "Get Discord Invite" : "Discord Einladung holen",
                "command/discord", NamedTextColor.WHITE, BUTTON_WIDTH),
            button(english ? "Back to Server Guide" : "Zurück zur Serverübersicht",
                "guide", NamedTextColor.WHITE, BUTTON_WIDTH)),
        english ? "Close" : "Schließen");
  }

  private void openLatest(Player player) {
    boolean english = isEnglish(player);
    List<Section> sections = english
        ? List.of(
            section("Current Plugin Build", plugin.getDescription().getVersion()),
            section("Server Guide",
                "/serverinfo now opens the native Minecraft dialog.",
                "/rules opens the rules directly."),
            section("Claim Features",
                "Claims support Trusted, Manager, and Co-Owner roles plus private areas.",
                "Unclaiming a whole region or all claims in the current world "
                    + "requires confirmation."),
            section("Portable Stable",
                "The recipe uses one saddle and eight diamonds."))
        : List.of(
            section("Aktueller Plugin Build", plugin.getDescription().getVersion()),
            section("Serverübersicht",
                "/serverinfo öffnet jetzt den Minecraft Dialog.",
                "/rules zeigt direkt die Regeln."),
            section("Claim Funktionen",
                "Claims unterstützen Vertraute, Verwalter und Mitbesitzer sowie private Bereiche.",
                "Eine ganze Region oder alle Claims der aktuellen Welt zu entclaimen "
                    + "braucht eine Bestätigung."),
            section("Portable Stable",
                "Das Rezept nutzt einen Sattel und acht Diamanten."));
    show(player, english ? "Latest Update" : "Letzte Änderungen", sections,
        List.of(button(english ? "Back to Server Guide" : "Zurück zur Serverübersicht",
            "guide", NamedTextColor.WHITE, 300)),
        english ? "Close" : "Schließen");
  }

  private List<GuideButton> pageActions(Player player, String routePrefix,
      String englishBackTitle, String germanBackTitle, int current, int total, String[] titles,
      String backRoute) {
    boolean english = isEnglish(player);
    List<GuideButton> actions = new ArrayList<>();
    actions.add(button(english ? "← Previous" : "← Zurück",
        routePrefix + "/" + Math.max(1, current - 1), NamedTextColor.WHITE, BUTTON_WIDTH));
    actions.add(button(english ? "Next →" : "Weiter →",
        routePrefix + "/" + Math.min(total, current + 1), NamedTextColor.WHITE, BUTTON_WIDTH));
    if (current == 1) {
      for (int index = 0; index < total; index++) {
        actions.add(button((index + 1) + ". " + titles[index],
            routePrefix + "/" + (index + 1),
            NamedTextColor.WHITE, BUTTON_WIDTH));
      }
    }
    actions.add(button(english ? "Back to " + englishBackTitle : "Zurück zu " + germanBackTitle,
        routePrefix + "/1", NamedTextColor.WHITE, BUTTON_WIDTH));
    actions.add(button(english ? "Back to Server Guide" : "Zurück zur Serverübersicht",
        backRoute, NamedTextColor.WHITE, BUTTON_WIDTH));
    return actions;
  }

  private void navigate(Player player, String route) {
    switch (route) {
      case "guide" -> openGuide(player);
      case "welcome" -> openWelcome(player);
      case "claims/1" -> openClaims(player, 1);
      case "claims/2" -> openClaims(player, 2);
      case "claims/3" -> openClaims(player, 3);
      case "claims/4", "raid-protection" -> openClaims(player, 4);
      case "claims/5" -> openClaims(player, 5);
      case "claims/6" -> openClaims(player, 6);
      case "claims/7" -> openClaims(player, 7);
      case "travel/1" -> openTravel(player, 1);
      case "travel/2" -> openTravel(player, 2);
      case "travel/3" -> openTravel(player, 3);
      case "travel/4" -> openTravel(player, 4);
      case "trade/1" -> openTrade(player, 1);
      case "trade/2" -> openTrade(player, 2);
      case "trade/3" -> openTrade(player, 3);
      case "settings/1" -> openSettings(player, 1);
      case "settings/2" -> openSettings(player, 2);
      case "pvp" -> openPvp(player);
      case "communication" -> openCommunication(player);
      case "discord" -> openDiscord(player);
      case "rules" -> openRules(player);
      case "latest" -> openLatest(player);
      case "command/trade" -> player.performCommand("trade");
      case "command/discord" -> player.performCommand("discord");
      default -> openGuide(player);
    }
  }

  private Component pageBody(Player player, String routePrefix, int current, int total,
      List<Section> sections) {
    boolean english = isEnglish(player);
    Component navigation = plainText(Component.empty(), NamedTextColor.WHITE)
        .append(pageLink(english ? "← Previous" : "← Zurück",
            routePrefix + "/" + Math.max(1, current - 1)))
        .append(plainText("  |  ", NamedTextColor.AQUA))
        .append(pageLink(english ? "Next →" : "Weiter →",
            routePrefix + "/" + Math.min(total, current + 1)));
    if (current == total) {
      navigation = navigation.append(plainText(
          english ? "  (last page)" : "  (letzte Seite)", NamedTextColor.GRAY));
    }
    return plainText(Component.empty(), NamedTextColor.WHITE)
        .append(navigation)
        .append(Component.newline())
        .append(Component.newline())
        .append(render(sections));
  }

  private Component pageLink(String label, String route) {
    return plainText(label, NamedTextColor.AQUA)
        .decorate(TextDecoration.UNDERLINED)
        .clickEvent(ClickEvent.callback(audience -> {
          if (audience instanceof Player player) {
            navigate(player, route);
          }
        }, ClickCallback.Options.builder().uses(1).build()));
  }

  private void show(Player player, String title, List<Section> sections,
      List<GuideButton> actions, String closeLabel) {
    show(player, title, sections, actions, closeLabel, render(sections));
  }

  private void show(Player player, String title, List<Section> sections,
      List<GuideButton> actions, String closeLabel, Component body) {
    if (paperRenderer != null && paperOpenMethod != null) {
      try {
        paperOpenMethod.invoke(paperRenderer, player, title, body, actions, closeLabel,
            (Consumer<String>) route -> navigate(player, route));
        return;
      } catch (ReflectiveOperationException exception) {
        plugin.getLogger().warning("Paper guide dialog failed; using the Bukkit menu fallback: "
            + exception.getMessage());
      }
    }
    showFallback(player, title, sections, actions, closeLabel);
  }

  private void showFallback(Player player, String title, List<Section> sections,
      List<GuideButton> actions, String closeLabel) {
    Map<Integer, String> routes = new HashMap<>();
    int actionCount = Math.min(actions.size(), 17);
    for (int index = 0; index < actionCount; index++) {
      routes.put(36 + index, actions.get(index).route());
    }
    ServerInfoHolder holder = new ServerInfoHolder(routes);
    Inventory inventory = Bukkit.createInventory(holder, 54,
        de.semiclaim.PlatformText.legacy(titleComponent(title)));
    holder.setInventory(inventory);

    ItemStack information = new ItemStack(Material.BOOK);
    ItemMeta informationMeta = information.getItemMeta();
    informationMeta.setDisplayName(de.semiclaim.PlatformText.legacy(
        Component.text(title, NamedTextColor.WHITE)));
    List<String> lore = new ArrayList<>();
    for (Section section : sections) {
      lore.add(org.bukkit.ChatColor.GOLD + "" + org.bukkit.ChatColor.BOLD + section.title());
      for (String line : section.lines()) {
        lore.add(org.bukkit.ChatColor.WHITE + "- " + line);
      }
      lore.add(" ");
    }
    informationMeta.setLore(lore);
    if (information.setItemMeta(informationMeta)) {
      inventory.setItem(4, information);
    }

    for (int slot = 36; slot < 53; slot++) {
      inventory.setItem(slot, new ItemStack(Material.GRAY_STAINED_GLASS_PANE));
    }
    for (int index = 0; index < actionCount; index++) {
      GuideButton action = actions.get(index);
      int slot = 36 + index;
      ItemStack item = new ItemStack(Material.PAPER);
      ItemMeta meta = item.getItemMeta();
      meta.setDisplayName(de.semiclaim.PlatformText.legacy(
          Component.text(action.label(), action.color())));
      if (item.setItemMeta(meta)) {
        inventory.setItem(slot, item);
      }
    }
    ItemStack close = new ItemStack(Material.BARRIER);
    ItemMeta closeMeta = close.getItemMeta();
    closeMeta.setDisplayName(de.semiclaim.PlatformText.legacy(
        Component.text(closeLabel, NamedTextColor.RED)));
    if (close.setItemMeta(closeMeta)) {
      inventory.setItem(53, close);
    }
    player.openInventory(inventory);
  }

  /** Handles clicks in the Bukkit inventory fallback. */
  @EventHandler(priority = EventPriority.HIGHEST)
  public void onFallbackClick(InventoryClickEvent event) {
    if (!(event.getWhoClicked() instanceof Player player)
        || !(event.getView().getTopInventory().getHolder() instanceof ServerInfoHolder holder)) {
      return;
    }
    event.setCancelled(true);
    if (event.getClickedInventory() != event.getView().getTopInventory()) {
      return;
    }
    if (event.getRawSlot() == 53) {
      player.closeInventory();
      return;
    }
    String route = holder.routeAt(event.getRawSlot());
    if (route != null) {
      navigate(player, route);
    }
  }

  private GuideButton button(String label, String route, NamedTextColor color, int width) {
    return new GuideButton(label, route, color, width);
  }

  private Component titleComponent(String title) {
    return plainText(title, NamedTextColor.WHITE);
  }

  private Component render(List<Section> sections) {
    Component body = plainText(Component.empty(), NamedTextColor.WHITE);
    for (int sectionIndex = 0; sectionIndex < sections.size(); sectionIndex++) {
      if (sectionIndex > 0) {
        body = body.append(Component.newline()).append(Component.newline());
      }
      Section section = sections.get(sectionIndex);
      body = body.append(plainText(section.title(), NamedTextColor.GOLD)
          .decorate(TextDecoration.BOLD))
          .append(Component.newline());
      boolean memberRoles = section.title().equals("Member Roles")
          || section.title().equals("Mitgliedsrollen");
      for (String text : section.lines()) {
        body = body.append(bullet(text, memberRoles)).append(Component.newline());
      }
    }
    return body;
  }

  private Component bullet(String text, boolean highlightRole) {
    Component line = plainText("• ", NamedTextColor.WHITE);
    int cursor = 0;
    while (cursor < text.length()) {
      int start = text.indexOf('/', cursor);
      if (start < 0) {
        return line.append(styledBodyText(text.substring(cursor), highlightRole));
      }
      line = line.append(styledBodyText(text.substring(cursor, start), highlightRole));
      int end = start + 1;
      while (end < text.length() && isCommandCharacter(text.charAt(end))) {
        end++;
      }
      int commandEnd = end;
      int nextStart = end;
      while (nextStart < text.length() && Character.isWhitespace(text.charAt(nextStart))) {
        nextStart++;
      }
      int nextEnd = nextStart;
      while (nextEnd < text.length() && isCommandCharacter(text.charAt(nextEnd))) {
        nextEnd++;
      }
      String nextWord = text.substring(nextStart, nextEnd).toLowerCase(java.util.Locale.ROOT);
      if (COMMAND_SUBCOMMANDS.contains(nextWord)) {
        commandEnd = nextEnd;
      }
      int argumentStart = commandEnd;
      while (argumentStart < text.length()
          && Character.isWhitespace(text.charAt(argumentStart))) {
        argumentStart++;
      }
      if (argumentStart < text.length() && text.charAt(argumentStart) == '<') {
        int argumentEnd = text.indexOf('>', argumentStart);
        if (argumentEnd >= 0) {
          commandEnd = argumentEnd + 1;
        }
      }
      line = line.append(plainText(text.substring(start, commandEnd), NamedTextColor.AQUA));
      cursor = commandEnd;
    }
    return line;
  }

  private Component styledBodyText(String text, boolean highlightRole) {
    if (!highlightRole) {
      return plainText(text, NamedTextColor.WHITE);
    }
    Matcher matcher = ROLE_LABEL.matcher(text);
    Component styled = plainText(Component.empty(), NamedTextColor.WHITE);
    if (matcher.find()) {
      styled = styled.append(plainText(text.substring(0, matcher.start()),
          NamedTextColor.WHITE));
      styled = styled.append(plainText(matcher.group(), roleColor(matcher.group()))
          .decorate(TextDecoration.BOLD));
      styled = styled.append(plainText(text.substring(matcher.end()), NamedTextColor.WHITE));
      return styled;
    }
    return plainText(text, NamedTextColor.WHITE);
  }

  private NamedTextColor roleColor(String label) {
    String normalized = label.toLowerCase(java.util.Locale.ROOT);
    if (normalized.startsWith("co-owner") || normalized.startsWith("mitbesitzer")) {
      return NamedTextColor.LIGHT_PURPLE;
    }
    if (normalized.startsWith("manager") || normalized.startsWith("moderator")
        || normalized.startsWith("verwalter")) {
      return NamedTextColor.AQUA;
    }
    if (normalized.startsWith("trusted") || normalized.startsWith("vertraut")) {
      return NamedTextColor.BLUE;
    }
    return NamedTextColor.GREEN;
  }

  private boolean isCommandCharacter(char character) {
    return Character.isLetterOrDigit(character) || character == '_' || character == '-';
  }

  private Component plainText(String text, NamedTextColor color) {
    return plainText(Component.text(text), color);
  }

  private Component plainText(Component component, NamedTextColor color) {
    return component.color(color)
        .decoration(TextDecoration.BOLD, false)
        .decoration(TextDecoration.ITALIC, false)
        .decoration(TextDecoration.UNDERLINED, false)
        .decoration(TextDecoration.STRIKETHROUGH, false)
        .decoration(TextDecoration.OBFUSCATED, false);
  }

  private Section section(String title, String... lines) {
    return new Section(title, List.of(lines));
  }

  private int cost() {
    return Math.max(0, plugin.getConfig().getInt("claim.cost-diamonds", 4));
  }

  private boolean isEnglish(Player player) {
    return plugin.getMessages().isEnglish(player);
  }

  /** Button label, route, color, and width shared by Paper dialogs and the Bukkit fallback. */
  public record GuideButton(String label, String route, NamedTextColor color, int width) {}

  private record Section(String title, List<String> lines) {}
}
