package de.semiclaim.menu;

import de.semiclaim.SemiClaim;
import de.semiclaim.model.Claim;
import de.semiclaim.model.ClaimChunk;
import de.semiclaim.service.ClaimService;
import de.semiclaim.service.HorseArmorService;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/** OP-only menu for feature switches and claim inspection. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The plugin and services are shared only inside SemiClaim.")
public final class AdminMenu implements Listener {

  private static final int PAGE_SIZE = 45;
  private static final int[] FEATURE_SLOTS = {11, 13, 15, 29, 31, 33, 35};
  private static final DateTimeFormatter LAST_ACTIVE_FORMAT =
      DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.of("Europe/Berlin"));

  private final SemiClaim plugin;
  private final ClaimService claims;
  private final HorseArmorService horseArmor;

  /** Creates the admin menu. */
  public AdminMenu(SemiClaim plugin, ClaimService claims, HorseArmorService horseArmor) {
    this.plugin = plugin;
    this.claims = claims;
    this.horseArmor = horseArmor;
  }

  /** Opens the dashboard for operators only. */
  public void open(Player player) {
    if (!requireOperator(player)) {
      return;
    }
    openDashboard(player);
  }

  /** Rebuilds an open operator page after the player's client language changes. */
  public void refreshLocale(Player player) {
    if (!(player.getOpenInventory().getTopInventory().getHolder(false)
        instanceof AdminMenuHolder holder)) {
      return;
    }
    if (!player.isOp()) {
      player.closeInventory();
      return;
    }
    switch (holder.getView()) {
      case DASHBOARD -> openDashboard(player);
      case FEATURES -> openFeatures(player);
      case CLAIMS -> openClaims(player, holder.getPage());
      case CLAIM_DETAIL -> openClaimDetail(player, holder.getClaimId(), holder.getPage(),
          holder.getClaimsPage());
      default -> {}
    }
  }

  /** Prevents menu clicks from moving items and handles operator actions. */
  @EventHandler(priority = EventPriority.HIGHEST)
  public void onInventoryClick(InventoryClickEvent event) {
    Inventory top = event.getView().getTopInventory();
    if (!(top.getHolder() instanceof AdminMenuHolder holder)) {
      return;
    }
    event.setCancelled(true);
    if (!(event.getWhoClicked() instanceof Player player)) {
      return;
    }
    if (!requireOperator(player)) {
      player.closeInventory();
      return;
    }
    if (event.getClickedInventory() != top) {
      return;
    }
    int slot = event.getSlot();
    switch (holder.getView()) {
      case DASHBOARD -> handleDashboardClick(player, slot);
      case FEATURES -> handleFeatureClick(player, slot);
      case CLAIMS -> handleClaimsClick(player, holder, slot);
      case CLAIM_DETAIL -> handleClaimDetailClick(player, holder, slot);
      default -> player.closeInventory();
    }
  }

  /** Prevents dragging items through an admin inventory. */
  @EventHandler(priority = EventPriority.HIGHEST)
  public void onInventoryDrag(InventoryDragEvent event) {
    if (event.getView().getTopInventory().getHolder() instanceof AdminMenuHolder) {
      event.setCancelled(true);
    }
  }

  private void openDashboard(Player player) {
    boolean english = isEnglish(player);
    Inventory inventory = createInventory(new AdminMenuHolder(
        AdminMenuHolder.View.DASHBOARD, 0, null), 27, "SemiClaim Admin");
    decorate(inventory);
    inventory.setItem(11, item(Material.FILLED_MAP,
        english ? "Claims overview" : "Claim-Übersicht",
        List.of(english ? "Browse owners, worlds and chunk coordinates."
            : "Besitzer, Welten und Chunk-Koordinaten ansehen."), NamedTextColor.AQUA));
    inventory.setItem(15, item(Material.COMPARATOR,
        english ? "Feature switches" : "Funktionen schalten",
        List.of(english ? "Enable or disable SemiClaim systems."
            : "SemiClaim-Funktionen ein- oder ausschalten."), NamedTextColor.GOLD));
    inventory.setItem(22, item(Material.BARRIER,
        english ? "Close" : "Schließen", List.of(), NamedTextColor.RED));
    player.openInventory(inventory);
  }

  private void openFeatures(Player player) {
    boolean english = isEnglish(player);
    Inventory inventory = createInventory(new AdminMenuHolder(
        AdminMenuHolder.View.FEATURES, 0, null), 54,
        english ? "SemiClaim Admin | Features" : "SemiClaim Admin | Funktionen");
    decorate(inventory);
    Feature[] features = Feature.values();
    for (int index = 0; index < features.length; index++) {
      Feature feature = features[index];
      boolean enabled = plugin.getConfig().getBoolean(feature.configPath,
          feature.defaultEnabled);
      String state = enabled ? (english ? "ON" : "AN") : (english ? "OFF" : "AUS");
      Material material = enabled ? Material.LIME_DYE : Material.RED_DYE;
      NamedTextColor color = enabled ? NamedTextColor.GREEN : NamedTextColor.RED;
      inventory.setItem(FEATURE_SLOTS[index], item(material,
          featureTitle(feature, english) + ": " + state,
          List.of(featureDescription(feature, english),
              english ? "Click to switch" : "Klicken zum Umschalten"), color));
    }
    inventory.setItem(45, item(Material.ARROW,
        english ? "Back" : "Zurück", List.of(), NamedTextColor.YELLOW));
    inventory.setItem(49, item(Material.BARRIER,
        english ? "Close" : "Schließen", List.of(), NamedTextColor.RED));
    player.openInventory(inventory);
  }

  private void openClaims(Player player, int requestedPage) {
    boolean english = isEnglish(player);
    List<Claim> allClaims = sortedClaims();
    int pageCount = Math.max(1, (allClaims.size() + PAGE_SIZE - 1) / PAGE_SIZE);
    int page = Math.max(0, Math.min(requestedPage, pageCount - 1));
    Inventory inventory = createInventory(new AdminMenuHolder(
        AdminMenuHolder.View.CLAIMS, page, null), 54,
        "SemiClaim Admin | Claims");
    decorate(inventory);
    int start = page * PAGE_SIZE;
    int end = Math.min(start + PAGE_SIZE, allClaims.size());
    for (int index = start; index < end; index++) {
      Claim claim = allClaims.get(index);
      inventory.setItem(index - start, claimItem(claim, english));
    }
    if (allClaims.isEmpty()) {
      inventory.setItem(22, item(Material.BARRIER,
          english ? "No claims" : "Keine Claims", List.of(), NamedTextColor.GRAY));
    }
    addPageControls(inventory, page, pageCount, english, false);
    player.openInventory(inventory);
  }

  private void openClaimDetail(Player player, UUID claimId, int requestedPage, int listPage) {
    Claim claim = claims.getById(claimId);
    if (claim == null) {
      openClaims(player, listPage);
      return;
    }
    boolean english = isEnglish(player);
    List<ClaimChunk> chunks = claim.getChunks().stream()
        .sorted(Comparator.comparing(ClaimChunk::getWorldName, String.CASE_INSENSITIVE_ORDER)
            .thenComparingInt(ClaimChunk::getX).thenComparingInt(ClaimChunk::getZ))
        .toList();
    int pageCount = Math.max(1, (chunks.size() + PAGE_SIZE - 1) / PAGE_SIZE);
    int page = Math.max(0, Math.min(requestedPage, pageCount - 1));
    Inventory inventory = createInventory(new AdminMenuHolder(
        AdminMenuHolder.View.CLAIM_DETAIL, page, claimId, listPage), 54,
        "SemiClaim Admin | Claim");
    decorate(inventory);
    int start = page * PAGE_SIZE;
    int end = Math.min(start + PAGE_SIZE, chunks.size());
    for (int index = start; index < end; index++) {
      ClaimChunk chunk = chunks.get(index);
      inventory.setItem(index - start, chunkItem(claim, chunk, english));
    }
    inventory.setItem(50, claimSummaryItem(claim, english));
    addPageControls(inventory, page, pageCount, english, true);
    player.openInventory(inventory);
  }

  private void handleDashboardClick(Player player, int slot) {
    if (slot == 11) {
      openClaims(player, 0);
    } else if (slot == 15) {
      openFeatures(player);
    } else if (slot == 22) {
      player.closeInventory();
    }
  }

  private void handleFeatureClick(Player player, int slot) {
    if (slot == 45) {
      openDashboard(player);
      return;
    }
    if (slot == 49) {
      player.closeInventory();
      return;
    }
    for (int index = 0; index < FEATURE_SLOTS.length; index++) {
      if (FEATURE_SLOTS[index] == slot) {
        toggle(player, Feature.values()[index]);
        return;
      }
    }
  }

  private void handleClaimsClick(Player player, AdminMenuHolder holder, int slot) {
    if (slot == 45 && holder.getPage() > 0) {
      openClaims(player, holder.getPage() - 1);
    } else if (slot == 48) {
      openDashboard(player);
    } else if (slot == 49) {
      openClaims(player, holder.getPage());
    } else if (slot == 50) {
      openFeatures(player);
    } else if (slot == 53) {
      openClaims(player, holder.getPage() + 1);
    } else if (slot >= 0 && slot < PAGE_SIZE) {
      List<Claim> allClaims = sortedClaims();
      int index = holder.getPage() * PAGE_SIZE + slot;
      if (index < allClaims.size()) {
        openClaimDetail(player, allClaims.get(index).getId(), 0, holder.getPage());
      }
    }
  }

  private void handleClaimDetailClick(Player player, AdminMenuHolder holder, int slot) {
    if (slot == 45 && holder.getPage() > 0) {
      openClaimDetail(player, holder.getClaimId(), holder.getPage() - 1,
          holder.getClaimsPage());
    } else if (slot == 48) {
      openClaims(player, holder.getClaimsPage());
    } else if (slot == 49) {
      openClaimDetail(player, holder.getClaimId(), holder.getPage(), holder.getClaimsPage());
    } else if (slot == 53) {
      openClaimDetail(player, holder.getClaimId(), holder.getPage() + 1,
          holder.getClaimsPage());
    }
  }

  private void toggle(Player player, Feature feature) {
    boolean enabled = !plugin.getConfig().getBoolean(feature.configPath,
        feature.defaultEnabled);
    plugin.getConfig().set(feature.configPath, enabled);
    plugin.saveConfig();
    if (feature == Feature.HORSE_ARMOR) {
      horseArmor.refreshLoadedHorses();
    }
    if (feature == Feature.ELYTRA && !enabled) {
      for (Player online : Bukkit.getOnlinePlayers()) {
        if (online.isGliding()) {
          online.setGliding(false);
        }
      }
    }
    player.playSound(player.getLocation(), enabled ? Sound.UI_BUTTON_CLICK
        : Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, enabled ? 1.2f : 0.8f);
    openFeatures(player);
  }

  private ItemStack claimItem(Claim claim, boolean english) {
    List<ClaimChunk> chunks = claim.getChunks();
    int minX = Integer.MAX_VALUE;
    int maxX = Integer.MIN_VALUE;
    int minZ = Integer.MAX_VALUE;
    int maxZ = Integer.MIN_VALUE;
    Set<String> worlds = new LinkedHashSet<>();
    for (ClaimChunk chunk : chunks) {
      minX = Math.min(minX, chunk.getX());
      maxX = Math.max(maxX, chunk.getX());
      minZ = Math.min(minZ, chunk.getZ());
      maxZ = Math.max(maxZ, chunk.getZ());
      worlds.add(chunk.getWorldName());
    }
    if (chunks.isEmpty()) {
      minX = 0;
      maxX = 0;
      minZ = 0;
      maxZ = 0;
    }
    return item(Material.MAP, claim.getName(), List.of(
        (english ? "Owner: " : "Besitzer: ") + claim.getOwnerName(),
        (english ? "World: " : "Welt: ") + String.join(", ", worlds),
        "Chunks: " + chunks.size(),
        (english ? "Chunk X range: " : "Chunk-X-Bereich: ") + minX + " .. " + maxX,
        (english ? "Chunk Z range: " : "Chunk-Z-Bereich: ") + minZ + " .. " + maxZ,
        english ? "Click to inspect exact chunks" : "Klicken für genaue Chunk-Koordinaten"),
        NamedTextColor.AQUA);
  }

  private ItemStack chunkItem(Claim claim, ClaimChunk chunk, boolean english) {
    int minX = chunk.getX() << 4;
    int minZ = chunk.getZ() << 4;
    String name = claim.getChunkDisplayName(chunk);
    return item(Material.GRASS_BLOCK, name, List.of(
        (english ? "World: " : "Welt: ") + chunk.getWorldName(),
        "Chunk: " + chunk.getX() + ", " + chunk.getZ(),
        (english ? "Blocks X: " : "Blöcke X: ") + minX + " .. " + (minX + 15),
        (english ? "Blocks Z: " : "Blöcke Z: ") + minZ + " .. " + (minZ + 15),
        (english ? "Anvil-only trusted: " : "Nur-Amboss-Freigaben: ")
            + chunk.getWorkstationTrusted().size()), NamedTextColor.GREEN);
  }

  private ItemStack claimSummaryItem(Claim claim, boolean english) {
    String lastActive = claim.getLastOwnerOnline() <= 0
        ? (english ? "Unknown" : "Unbekannt")
        : LAST_ACTIVE_FORMAT.format(Instant.ofEpochMilli(claim.getLastOwnerOnline()));
    return item(Material.BOOK, claim.getName(), List.of(
        (english ? "Owner: " : "Besitzer: ") + claim.getOwnerName(),
        (english ? "Fully trusted: " : "Voll getrustet: ") + claim.getTrusted().size(),
        (english ? "Last group activity: " : "Letzte Gruppenaktivität: ") + lastActive),
        NamedTextColor.GOLD);
  }

  private void addPageControls(Inventory inventory, int page, int pageCount, boolean english,
      boolean detail) {
    if (page > 0) {
      inventory.setItem(45, item(Material.ARROW,
          english ? "Previous page" : "Vorherige Seite", List.of(), NamedTextColor.YELLOW));
    }
    inventory.setItem(48, item(Material.BARRIER,
        detail ? (english ? "Back to claims" : "Zur Claim-Liste")
            : (english ? "Back" : "Zurück"), List.of(), NamedTextColor.RED));
    inventory.setItem(49, item(Material.PAPER,
        (english ? "Page " : "Seite ") + (page + 1) + "/" + pageCount,
        List.of(), NamedTextColor.WHITE));
    if (!detail) {
      inventory.setItem(50, item(Material.COMPARATOR,
          english ? "Feature switches" : "Funktionen schalten", List.of(), NamedTextColor.GOLD));
    }
    if (page + 1 < pageCount) {
      inventory.setItem(53, item(Material.ARROW,
          english ? "Next page" : "Nächste Seite", List.of(), NamedTextColor.YELLOW));
    }
  }

  private List<Claim> sortedClaims() {
    List<Claim> sortedClaims = claims.getClaims();
    sortedClaims.sort(Comparator.comparing(Claim::getOwnerName, String.CASE_INSENSITIVE_ORDER)
        .thenComparing(Claim::getName, String.CASE_INSENSITIVE_ORDER));
    return sortedClaims;
  }

  private Inventory createInventory(AdminMenuHolder holder, int size, String title) {
    Inventory inventory = Bukkit.createInventory(holder, size,
        de.semiclaim.PlatformText.legacy(Component.text(title, NamedTextColor.DARK_AQUA)));
    holder.setInventory(inventory);
    ItemStack filler = item(Material.BLACK_STAINED_GLASS_PANE, " ", List.of(),
        NamedTextColor.DARK_GRAY);
    for (int slot = 0; slot < size; slot++) {
      inventory.setItem(slot, filler);
    }
    return inventory;
  }

  private void decorate(Inventory inventory) {
    ItemStack accent = item(Material.CYAN_STAINED_GLASS_PANE, " ", List.of(),
        NamedTextColor.AQUA);
    int bottomRow = inventory.getSize() - 9;
    for (int slot : new int[] {0, 8, bottomRow, bottomRow + 1, bottomRow + 7,
        bottomRow + 8}) {
      inventory.setItem(slot, accent);
    }
  }

  private ItemStack item(Material material, String name, List<String> lore, NamedTextColor color) {
    ItemStack stack = new ItemStack(material);
    ItemMeta meta = stack.getItemMeta();
    meta.setDisplayName(de.semiclaim.PlatformText.legacy(Component.text(name, color)));
    meta.setLore(de.semiclaim.PlatformText.legacy(
        lore.stream().map(line -> Component.text(line, NamedTextColor.GRAY)).toList()));
    if (!stack.setItemMeta(meta)) {
      throw new IllegalStateException("Could not apply admin menu item metadata");
    }
    return stack;
  }

  private boolean requireOperator(Player player) {
    if (player.isOp()) {
      return true;
    }
    de.semiclaim.PlatformText.sendRich(player, isEnglish(player)
        ? "<red>Only server operators can use this menu."
        : "<red>Nur Operatoren können dieses Menü benutzen.");
    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.8f);
    return false;
  }

  private boolean isEnglish(Player player) {
    return plugin.getMessages().isEnglish(player);
  }

  private String featureTitle(Feature feature, boolean english) {
    return switch (feature) {
      case CLAIM_CREATION -> english ? "New claims" : "Neue Claims";
      case CLAIM_DECAY -> english ? "22-day inactivity cleanup" : "22-Tage-Inaktivitätslöschung";
      case RAID_PHASES -> english ? "Raid phases" : "Raidphasen";
      case HOMES -> english ? "Home system" : "Home-System";
      case HORSE_ARMOR -> english ? "Horse armor bonuses" : "Pferderüstungs-Boni";
      case COMBAT_RULES -> english ? "Combat rules" : "Kampfregeln";
      case ELYTRA -> english ? "Elytras" : "Elytren";
    };
  }

  private String featureDescription(Feature feature, boolean english) {
    return switch (feature) {
      case CLAIM_CREATION -> english
          ? "Controls new claims and expansions; existing protection stays on."
          : "Steuert neue Claims und Erweiterungen; bestehender Schutz bleibt aktiv.";
      case CLAIM_DECAY -> english
          ? "Owner or any fully trusted player online resets the timer."
          : "Owner oder voll getrusteter Spieler online setzt den Timer zurück.";
      case RAID_PHASES -> english
          ? "Controls raid windows, 45-second chunk and 2-minute main-chunk progress."
          : "Steuert Raidphasen, 45 Sekunden Chunk- und 2 Minuten Hauptchunk-Fortschritt.";
      case HOMES -> english
          ? "Controls saving bed homes and /home teleports."
          : "Steuert Bett-Homes und /home-Teleports.";
      case HORSE_ARMOR -> english
          ? "Controls horse armor protection and its speed bonus."
          : "Steuert Schutz und Tempobonus durch Pferderüstung.";
      case COMBAT_RULES -> english
          ? "Controls totem, mace, spear, blast and Riptide limits."
          : "Steuert Totem-, Streitkolben-, Speer-, Explosions- und Riptide-Regeln.";
      case ELYTRA -> english
          ? "Controls whether players can equip Elytras and glide."
          : "Steuert, ob Spieler Elytren anlegen und gleiten können.";
    };
  }

  private enum Feature {
    CLAIM_CREATION("claim.creation-enabled"),
    CLAIM_DECAY("claim.decay-enabled"),
    RAID_PHASES("raid.enabled"),
    HOMES("home.enabled"),
    HORSE_ARMOR("horse-armor.enabled"),
    COMBAT_RULES("combat.enabled"),
    ELYTRA("elytra.enabled", false);

    private final String configPath;
    private final boolean defaultEnabled;

    Feature(String configPath) {
      this(configPath, true);
    }

    Feature(String configPath, boolean defaultEnabled) {
      this.configPath = configPath;
      this.defaultEnabled = defaultEnabled;
    }
  }
}
