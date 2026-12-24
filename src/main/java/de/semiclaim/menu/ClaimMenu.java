package de.semiclaim.menu;

import de.semiclaim.ClaimMessages;
import de.semiclaim.SemiClaim;
import de.semiclaim.ServerTasks;
import de.semiclaim.model.Claim;
import de.semiclaim.model.ClaimArea;
import de.semiclaim.model.ClaimChunk;
import de.semiclaim.model.MemberRole;
import de.semiclaim.service.ClaimBorderService;
import de.semiclaim.service.ClaimService;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

/** Claim dashboard, paginated chunk overview, detail editor, and private Region Vault. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The plugin and claim-service references are internal dependencies.")
public final class ClaimMenu implements Listener {

  private static final int PAGE_SIZE = 45;
  private static final int VAULT_PAGE_SIZE = 45;

  private final SemiClaim plugin;
  private final ClaimService claims;
  private final ClaimBorderService borders;
  private final ClaimMessages messages;
  private final Map<UUID, PendingAction> pendingActions = new ConcurrentHashMap<>();

  /** Creates the inventory controller. */
  public ClaimMenu(SemiClaim plugin, ClaimService claims, ClaimBorderService borders,
      ClaimMessages messages) {
    this.plugin = plugin;
    this.claims = claims;
    this.borders = borders;
    this.messages = messages;
  }

  /** Opens the player's region overview. */
  public void openHome(Player player) {
    openHome(player, 0);
  }

  private void openHome(Player player, int requestedPage) {
    List<Claim> regions = ownedRegions(player);
    int pageCount = Math.max(1, (regions.size() + PAGE_SIZE - 1) / PAGE_SIZE);
    int page = Math.max(0, Math.min(requestedPage, pageCount - 1));
    ClaimMenuHolder holder = new ClaimMenuHolder(ClaimMenuHolder.View.HOME, null,
        null, 0, 0, page);
    Inventory inventory = createInventory(holder, 54,
        Component.text(text(player, "Claims • Regionen", "Claims • Regions"),
            NamedTextColor.DARK_GRAY));
    fillNavigationRow(inventory, player, page, pageCount, regions.size(), "Regionen", "regions");
    int start = page * PAGE_SIZE;
    int end = Math.min(start + PAGE_SIZE, regions.size());
    for (int index = start; index < end; index++) {
      inventory.setItem(index - start, regionItem(player, regions.get(index)));
    }
    if (regions.isEmpty()) {
      inventory.setItem(22, item(Material.MAP,
          text(player, "<gray>Noch keine Regionen", "<gray>No regions yet"), List.of(
              Component.text(text(player, "Nutze den Diamanten unten zum Claimen",
                  "Use the diamond below to claim your current chunk"), NamedTextColor.GRAY))));
    }

    boolean english = isEnglish(player);
    inventory.setItem(45, item(Material.DIAMOND,
        text(player, "<aqua>Chunk claimen / erweitern", "<aqua>Claim / expand here"), List.of(
            Component.text(text(player, "Kosten: ", "Cost: ")
                + plugin.getConfig().getInt("claim.cost-diamonds", 4)
                + text(player, " Diamanten pro Chunk",
                    " diamonds per chunk"), NamedTextColor.GRAY))));
    boolean borderActive = plugin.getStore().isClaimBorderEnabled(player.getUniqueId());
    inventory.setItem(46, item(Material.GLOWSTONE_DUST,
        english
            ? (borderActive ? "<green>Hide border particles" : "<aqua>Show border particles")
            : (borderActive ? "<green>Grenzpartikel ausblenden" : "<aqua>Grenzpartikel anzeigen"),
        List.of(Component.text(text(player, "Nur für dich sichtbar",
            "Visible only to you"), NamedTextColor.GRAY))));
    boolean automaticLanguage = !plugin.getStore().hasLanguage(player.getUniqueId());
    String languageLabel = automaticLanguage
        ? (english ? "<blue>Language: Auto" : "<blue>Sprache: Automatisch")
        : (english ? "<blue>Language: English" : "<blue>Sprache: Deutsch");
    inventory.setItem(47, item(Material.WRITABLE_BOOK, languageLabel, List.of(
        Component.text(text(player, "Linksklick: wechseln • Rechtsklick: automatisch",
            "Left-click: switch • Right-click: automatic"), NamedTextColor.GRAY))));
    if (page > 0) {
      inventory.setItem(48, item(Material.ARROW,
          text(player, "<aqua>Vorherige Seite", "<aqua>Previous page"), List.of()));
    }
    if (page + 1 < pageCount) {
      inventory.setItem(50, item(Material.ARROW,
          text(player, "<aqua>Nächste Seite", "<aqua>Next page"), List.of()));
    }
    inventory.setItem(53, item(Material.BARRIER,
        text(player, "<red>Schließen", "<red>Close"), List.of()));
    player.openInventory(inventory);
  }

  /** Opens the region overview; retained as the menu's page navigation entry point. */
  public void openClaimList(Player player, int page) {
    openHome(player, page);
  }

  /** Opens area management for the region at the player's current location. */
  public void openAreas(Player player) {
    Claim claim = claims.getAt(player.getLocation());
    if (claim == null) {
      messages.send(player, "no-claim");
      messages.failure(player);
      return;
    }
    if (!claims.canManageMembers(player, claim)) {
      de.semiclaim.PlatformText.sendRich(player, isEnglish(player)
          ? "<red>Only the owner, managers, and co-owners can manage areas."
          : "<red>Nur Owner, Manager und Co-Owner können Bereiche verwalten.");
      messages.failure(player);
      return;
    }
    openAreaList(player, claim, 0);
  }

  private void openAreaList(Player player, Claim claim, int requestedPage) {
    if (!claims.canManageMembers(player, claim)) {
      player.closeInventory();
      messages.failure(player);
      return;
    }
    List<AreaBrowserEntry> entries = areaBrowserEntries(claim);

    int pageCount = Math.max(1, (entries.size() + PAGE_SIZE - 1) / PAGE_SIZE);
    int page = Math.max(0, Math.min(requestedPage, pageCount - 1));
    ClaimMenuHolder holder = new ClaimMenuHolder(ClaimMenuHolder.View.AREA_LIST,
        claim.getId(), null, 0, 0, page);
    Inventory inventory = createInventory(holder, 54,
        Component.text(claim.getName() + text(player, " • Chunks", " • Chunks"),
            NamedTextColor.DARK_GRAY));
    fillNavigationRow(inventory, player, page, pageCount, entries.size(), "Einträge", "entries");
    int start = page * PAGE_SIZE;
    int end = Math.min(start + PAGE_SIZE, entries.size());
    for (int index = start; index < end; index++) {
      AreaBrowserEntry entry = entries.get(index);
      inventory.setItem(index - start, entry.area() == null
          ? areaBrowserChunkItem(player, claim, entry.chunk(), true)
          : areaItem(player, entry.area()));
    }
    if (entries.isEmpty()) {
      inventory.setItem(22, item(Material.MAP,
          text(player, "<gray>Keine Areas oder Chunks", "<gray>No areas or chunks"), List.of(
              Component.text(text(player, "Erstelle Areas mit /area create <Name>",
                  "Create areas with /area create <name>"), NamedTextColor.GRAY))));
    }
    inventory.setItem(45, item(Material.ARROW,
        text(player, "<yellow>Zurück zum Claim-Menü", "<yellow>Back to claim menu"), List.of()));
    inventory.setItem(46, item(Material.COMPARATOR,
        text(player, "<aqua>Region Settings", "<aqua>Region Settings"), List.of(
            Component.text(text(player, "Region verwalten", "Manage this region"),
                NamedTextColor.GRAY))));
    inventory.setItem(47, item(Material.BARREL,
        "<aqua>Region Vault", List.of(
            Component.text(text(player, "Lager für Ressourcen der Region",
                "Storage for region resources"), NamedTextColor.GRAY))));
    if (page > 0) {
      inventory.setItem(48, item(Material.ARROW,
          text(player, "<aqua>Vorherige Seite", "<aqua>Previous page"), List.of()));
    }
    if (page + 1 < pageCount) {
      inventory.setItem(50, item(Material.ARROW,
          text(player, "<aqua>Nächste Seite", "<aqua>Next page"), List.of()));
    }
    inventory.setItem(53, item(Material.BARRIER,
        text(player, "<red>Schließen", "<red>Close"), List.of()));
    player.openInventory(inventory);
  }

  private void openAreaDetail(Player player, Claim claim, String areaName) {
    ClaimArea area = claim == null ? null : claim.getArea(areaName);
    if (!claims.canManageMembers(player, claim) || area == null) {
      messages.send(player, claim == null ? "no-claim" : "not-owner");
      messages.failure(player);
      openAreas(player);
      return;
    }
    ClaimMenuHolder holder = new ClaimMenuHolder(ClaimMenuHolder.View.AREA_DETAIL,
        claim.getId(), null, 0, 0, 0, 0, area.getName(), null);
    Inventory inventory = createInventory(holder, 27,
        Component.text(text(player, "Area • ", "Area • ") + area.getName(),
            NamedTextColor.DARK_GRAY));
    inventory.setItem(0, item(Material.ARROW,
        text(player, "<yellow>Zurück zu Areas", "<yellow>Back to areas"), List.of()));
    inventory.setItem(4, areaItem(player, area));
    inventory.setItem(10, item(Material.TNT,
        text(player, "<red>Area löschen", "<red>Delete area"), List.of(
            Component.text(text(player, "Entfernt die Area-Zuordnung aller enthaltenen Chunks",
                "Removes this area's assignment from its chunks"), NamedTextColor.GRAY),
            Component.text(text(player, "Bestätigung erforderlich", "Confirmation required"),
                NamedTextColor.YELLOW))));
    inventory.setItem(12, item(Material.PLAYER_HEAD,
        text(player, "<aqua>Area Access", "<aqua>Area Access"), List.of(
            Component.text(text(player, "Spieler mit Zugriff auf diese Area anzeigen",
                "View players trusted in this area"), NamedTextColor.GRAY))));
    inventory.setItem(14, item(Material.PLAYER_HEAD,
        text(player, "<green>Spieler für diese Area trusten",
            "<green>Trust a player in this area"), List.of(
                Component.text(text(player, "Gilt für alle Chunks in dieser Area",
                    "Applies to every chunk in this area"), NamedTextColor.GRAY))));
    inventory.setItem(16, item(Material.RED_DYE,
        text(player, "<red>Area-Zugriff entfernen", "<red>Remove area access"), List.of(
            Component.text(text(player, "Gib den Spielernamen ein", "Enter the player's name"),
                NamedTextColor.GRAY))));
    inventory.setItem(26, item(Material.BARRIER,
        text(player, "<red>Schließen", "<red>Close"), List.of()));
    player.openInventory(inventory);
  }

  private void openAreaDeleteConfirm(Player player, Claim claim, String areaName) {
    ClaimArea area = claim == null ? null : claim.getArea(areaName);
    if (!claims.canManageMembers(player, claim) || area == null) {
      openAreaList(player, claim, 0);
      return;
    }
    ClaimMenuHolder holder = new ClaimMenuHolder(ClaimMenuHolder.View.AREA_DELETE_CONFIRM,
        claim.getId(), null, 0, 0, 0, 0, area.getName(), null);
    Inventory inventory = createInventory(holder, 27,
        Component.text(text(player, "Area löschen?", "Delete area?"), NamedTextColor.DARK_GRAY));
    inventory.setItem(4, areaItem(player, area));
    inventory.setItem(11, item(Material.RED_DYE,
        text(player, "<red>Ja, Area löschen", "<red>Yes, delete area"), List.of()));
    inventory.setItem(15, item(Material.ARROW,
        text(player, "<yellow>Abbrechen", "<yellow>Cancel"), List.of()));
    player.openInventory(inventory);
  }

  private void openAreaChunkDetail(Player player, Claim claim, ClaimChunk chunk, int page) {
    if (!claims.canManageMembers(player, claim) || chunk == null
        || !claim.getChunks().contains(chunk)) {
      messages.failure(player);
      openAreaList(player, claim, page);
      return;
    }
    ClaimMenuHolder holder = new ClaimMenuHolder(ClaimMenuHolder.View.AREA_CHUNK_DETAIL,
        claim.getId(), chunk.getWorldId(), chunk.getX(), chunk.getZ(), page);
    Inventory inventory = createInventory(holder, 27,
        Component.text(chunkDisplayName(claim, chunk) + text(player, " • Zugriff",
            " • Access"), NamedTextColor.DARK_GRAY));
    inventory.setItem(0, item(Material.ARROW,
        text(player, "<yellow>Zurück zur Area-Übersicht",
            "<yellow>Back to area overview"), List.of()));
    inventory.setItem(4, areaBrowserChunkItem(player, claim, chunk, false));
    inventory.setItem(13, item(Material.PLAYER_HEAD,
        text(player, "<green>Spieler für diesen Chunk trusten",
            "<green>Trust a player in this chunk"), List.of(
                Component.text(text(player, "Nur dieser Chunk, nicht die ganze Area",
                    "This chunk only, not the whole area"), NamedTextColor.GRAY))));
    inventory.setItem(16, item(Material.RED_DYE,
        text(player, "<red>Chunk-Zugriff entfernen", "<red>Remove chunk access"), List.of()));
    inventory.setItem(19, playerHeadButton(player,
        text(player, "<aqua>Chunk Access", "<aqua>Chunk Access"), List.of(
            Component.text(text(player, "Spieler mit Zugriff auf diesen Chunk anzeigen",
                "View players with access to this chunk"), NamedTextColor.GRAY))));
    inventory.setItem(26, item(Material.BARRIER,
        text(player, "<red>Schließen", "<red>Close"), List.of()));
    player.openInventory(inventory);
  }

  /** Opens the selected region's paginated chunk grid. */
  private void openClaimChunks(Player player, Claim claim, int requestedPage) {
    openAreaList(player, claim, requestedPage);
  }

  /** Opens compact controls for one selected chunk. */
  public void openChunkDetail(Player player, Claim claim, ClaimChunk chunk, int page) {
    openChunkDetail(player, claim, chunk, page, ClaimMenuHolder.View.CLAIM_LIST);
  }

  private void openChunkDetail(Player player, Claim claim, ClaimChunk chunk, int page,
      ClaimMenuHolder.View parentView) {
    if (!claims.isOwner(player, claim) || !claim.getChunks().contains(chunk)) {
      messages.send(player, claim == null ? "no-claim" : "not-owner");
      messages.failure(player);
      openHome(player);
      return;
    }
    ClaimMenuHolder holder = new ClaimMenuHolder(ClaimMenuHolder.View.CHUNK_DETAIL,
        claim.getId(), chunk.getWorldId(), chunk.getX(), chunk.getZ(), page, 0, null,
        parentView);
    String chunkName = claim.getChunkDisplayName(chunk);
    Inventory inventory = createInventory(holder, 27,
        Component.text(chunkName + text(player, " • Chunk", " • Chunk"),
            NamedTextColor.DARK_GRAY));
    inventory.setItem(0, item(Material.ARROW,
        text(player, "<yellow>Zurück zu Chunks", "<yellow>Back to chunks"), List.of()));
    inventory.setItem(4, chunkItem(player, claim, chunk));
    inventory.setItem(10, item(Material.BEACON,
        text(player, "<light_purple>Als Hauptchunk setzen", "<light_purple>Set as main chunk"),
        List.of(Component.text(text(player, "Letzter Verteidigungspunkt",
            "Final defense point"), NamedTextColor.GRAY))));
    inventory.setItem(13, item(Material.PLAYER_HEAD,
        text(player, "<green>Spieler für diesen Chunk vertrauen",
            "<green>Trust a player in this chunk"),
        List.of(Component.text(text(player, "Gilt nur für diesen Chunk",
            "Applies only to this chunk"), NamedTextColor.GRAY))));
    inventory.setItem(16, item(Material.RED_DYE,
        text(player, "<red>Chunk-Vertrauen entfernen", "<red>Remove chunk trust"),
        List.of(Component.text(text(player, "Gilt nur für diesen Chunk",
            "Applies only to this chunk"), NamedTextColor.GRAY))));
    inventory.setItem(19, playerHeadButton(player,
        text(player, "<aqua>Chunk-Zugriff", "<aqua>Chunk Access"), List.of(
            Component.text(text(player, "Zugriff für diesen Chunk anzeigen",
                "View access to this chunk"), NamedTextColor.GRAY))));
    inventory.setItem(22, item(Material.TNT,
        text(player, "<red>Chunk entclaimen", "<red>Unclaim chunk"),
        List.of(Component.text(text(player, "Erstattet die Chunkkosten",
            "Refunds the chunk cost"), NamedTextColor.GRAY))));
    inventory.setItem(26, item(Material.BARRIER,
        text(player, "<red>Schließen", "<red>Close"), List.of()));
    player.openInventory(inventory);
  }

  /** Opens settings for the selected region. */
  private void openRegionSettings(Player player, Claim claim, int page) {
    if (!claims.isOwner(player, claim)) {
      messages.send(player, claim == null ? "no-claim" : "not-owner");
      messages.failure(player);
      openHome(player);
      return;
    }
    ClaimMenuHolder holder = new ClaimMenuHolder(ClaimMenuHolder.View.REGION_SETTINGS,
        claim.getId(), null, 0, 0, page);
    Inventory inventory = createInventory(holder, 27,
        Component.text(text(player, "Region • ", "Region • ") + claim.getName(),
            NamedTextColor.DARK_GRAY));
    inventory.setItem(0, item(Material.ARROW,
        text(player, "<yellow>Zurück zu Chunks", "<yellow>Back to chunks"), List.of()));
    inventory.setItem(4, regionItem(player, claim));
    inventory.setItem(8, item(Material.BARRIER,
        text(player, "<red>Schließen", "<red>Close"), List.of()));
    inventory.setItem(10, item(Material.NAME_TAG,
        text(player, "<yellow>Region umbenennen", "<yellow>Rename region"),
        List.of(Component.text(text(player, "Name direkt im privaten Chat eingeben",
            "Enter the name in your private chat"), NamedTextColor.GRAY))));
    inventory.setItem(12, item(Material.EMERALD,
        text(player, "<green>Besitz übertragen", "<green>Transfer ownership"),
        List.of(Component.text(text(player, "Der neue Besitzer muss online annehmen",
            "The new owner must be online and accept"), NamedTextColor.GRAY))));
    inventory.setItem(14, item(Material.PLAYER_HEAD,
        text(player, "<green>Spieler vertrauen", "<green>Trust a player"),
        List.of(Component.text(text(player, "Voller Zugriff auf diese Region",
            "Full access to this region"), NamedTextColor.GRAY))));
    inventory.setItem(16, item(Material.RED_DYE,
        text(player, "<red>Vertrauen entfernen", "<red>Remove trust"),
        List.of(Component.text(text(player, "Vollzugriff auf diese Region entziehen",
            "Remove full access to this region"), NamedTextColor.GRAY))));
    inventory.setItem(20, playerHeadButton(player,
        text(player, "<aqua>Mitglieder anzeigen", "<aqua>View members"), List.of(
            Component.text(text(player, "Regionweite Rollen und Freigaben",
                "Region-wide roles and access"), NamedTextColor.GRAY))));
    inventory.setItem(22, item(Material.SHIELD,
        text(player, claim.hasRaidProtection() ? "<green>Raid-Schutz: An"
            : "<red>Raid-Schutz: Aus",
            claim.hasRaidProtection() ? "<green>Raid protection: On"
                : "<red>Raid protection: Off"),
        List.of(Component.text(text(player, "Klicken zum Umschalten - Kosten aus dem Vault",
            "Click to toggle - activation costs come from the vault"), NamedTextColor.GRAY))));
    player.openInventory(inventory);
  }

  /** Opens a claim owner's persistent Region Vault. */
  public void openVault(Player player, Claim claim) {
    openVault(player, claim, 0);
  }

  private void openVault(Player player, Claim claim, int returnPage) {
    if (!claims.isOwner(player, claim)) {
      messages.send(player, claim == null ? "no-claim" : "not-owner");
      messages.failure(player);
      return;
    }
    showVaultPage(player, claim, 0, returnPage);
    messages.send(player, "vault");
    messages.success(player);
  }

  private void showVaultPage(Player player, Claim claim, int page, int returnPage) {
    if (!claims.isOwner(player, claim)) {
      messages.send(player, claim == null ? "no-claim" : "not-owner");
      messages.failure(player);
      return;
    }
    int pageCount = (claim.getVault().length + VAULT_PAGE_SIZE - 1) / VAULT_PAGE_SIZE;
    int currentPage = Math.max(0, Math.min(page, pageCount - 1));
    ClaimMenuHolder holder = new ClaimMenuHolder(ClaimMenuHolder.View.VAULT, claim.getId(),
        null, 0, 0, currentPage, returnPage);
    Inventory inventory = Bukkit.createInventory(holder, 54,
        Component.text("Region Vault • " + claim.getName(), NamedTextColor.DARK_GRAY));
    holder.setInventory(inventory);

    int start = currentPage * VAULT_PAGE_SIZE;
    int visibleSlots = Math.min(VAULT_PAGE_SIZE, claim.getVault().length - start);
    for (int slot = 0; slot < visibleSlots; slot++) {
      inventory.setItem(slot, claim.getVault()[start + slot]);
    }
    for (int slot = 45; slot < 54; slot++) {
      inventory.setItem(slot, item(Material.GRAY_STAINED_GLASS_PANE, " ", List.of()));
    }
    inventory.setItem(45, item(Material.ARROW,
        text(player, "<yellow>Zurück zu Chunks", "<yellow>Back to chunks"), List.of()));

    boolean hasSecondPage = hasVaultItemsFrom(claim, VAULT_PAGE_SIZE);
    if (hasSecondPage || currentPage > 0) {
      inventory.setItem(49, item(Material.PAPER,
          text(player, "<gold>Seite " + (currentPage + 1) + "/" + pageCount,
              "<gold>Page " + (currentPage + 1) + "/" + pageCount), List.of()));
    }
    if (currentPage == 0 && hasSecondPage) {
      inventory.setItem(53, item(Material.ARROW,
          text(player, "<aqua>Nächste Vault-Seite", "<aqua>Next vault page"), List.of()));
    } else if (currentPage > 0) {
      inventory.setItem(53, item(Material.ARROW,
          text(player, "<aqua>Vorherige Vault-Seite", "<aqua>Previous vault page"),
          List.of()));
    }
    player.openInventory(inventory);
  }

  private boolean hasVaultItemsFrom(Claim claim, int start) {
    ItemStack[] vault = claim.getVault();
    for (int slot = Math.max(0, start); slot < vault.length; slot++) {
      if (vault[slot] != null && !vault[slot].getType().isAir()) {
        return true;
      }
    }
    return false;
  }

  /** Rebuilds an open claim menu after the player's client language changes. */
  public void refreshLocale(Player player) {
    if (!(player.getOpenInventory().getTopInventory().getHolder(false)
        instanceof ClaimMenuHolder holder)) {
      return;
    }
    switch (holder.getView()) {
      case HOME -> openHome(player, holder.getPage());
      case CLAIM_LIST -> openClaimChunks(player, claims.getById(holder.getClaimId()),
          holder.getPage());
      case AREA_LIST -> openAreaList(player, claims.getById(holder.getClaimId()),
          holder.getPage());
      case AREA_DETAIL -> openAreaDetail(player, claims.getById(holder.getClaimId()),
          holder.getAreaName());
      case AREA_MEMBERS -> showAreaMemberPage(player, claims.getById(holder.getClaimId()),
          holder.getAreaName(), holder.getPage());
      case AREA_DELETE_CONFIRM -> openAreaDeleteConfirm(player,
          claims.getById(holder.getClaimId()), holder.getAreaName());
      case AREA_CHUNK_DETAIL -> {
        Claim claim = claims.getById(holder.getClaimId());
        openAreaChunkDetail(player, claim, findChunk(claim, holder.getWorldId(),
            holder.getChunkX(), holder.getChunkZ()), holder.getPage());
      }
      case REGION_SETTINGS -> openRegionSettings(player,
          claims.getById(holder.getClaimId()), holder.getPage());
      case CHUNK_DETAIL -> {
        Claim claim = claims.getById(holder.getClaimId());
        ClaimChunk chunk = findChunk(claim, holder.getWorldId(), holder.getChunkX(),
            holder.getChunkZ());
        if (claim == null || chunk == null) {
          openHome(player);
        } else {
          openChunkDetail(player, claim, chunk, holder.getPage(), holder.getParentView());
        }
      }
      case REGION_MEMBERS -> showMemberPage(player, claims.getById(holder.getClaimId()),
          null, holder.getPage(), holder.getReturnPage());
      case CHUNK_MEMBERS -> {
        Claim claim = claims.getById(holder.getClaimId());
        ClaimChunk chunk = findChunk(claim, holder.getWorldId(), holder.getChunkX(),
            holder.getChunkZ());
        if (claim == null || chunk == null) {
          openClaimChunks(player, claim, holder.getReturnPage());
        } else {
          showMemberPage(player, claim, chunk, holder.getPage(), holder.getReturnPage(),
              holder.getParentView());
        }
      }
      case VAULT -> showVaultPage(player, claims.getById(holder.getClaimId()),
          holder.getPage(), holder.getReturnPage());
      default -> {}
    }
  }

  /** Handles all owner-menu inventory actions. */
  @EventHandler
  public void onClick(InventoryClickEvent event) {
    if (!(event.getInventory().getHolder(false) instanceof ClaimMenuHolder holder)) {
      return;
    }
    if (holder.getView() == ClaimMenuHolder.View.VAULT) {
      Player player = (Player) event.getWhoClicked();
      Claim claim = claims.getById(holder.getClaimId());
      if (!claims.isOwner(player, claim)) {
        event.setCancelled(true);
        return;
      }
      handleVaultClick(event, player, holder, claim);
      return;
    }
    event.setCancelled(true);
    if (!(event.getWhoClicked() instanceof Player player)
        || event.getRawSlot() < 0 || event.getRawSlot() >= event.getInventory().getSize()) {
      return;
    }
    switch (holder.getView()) {
      case HOME -> handleHomeClick(player, holder, event.getRawSlot(), event.getClick());
      case CLAIM_LIST -> handleListClick(player, holder, event.getRawSlot(), event.getClick());
      case AREA_LIST -> handleAreaListClick(player, holder, event.getRawSlot(), event.getClick());
      case AREA_DETAIL -> handleAreaDetailClick(player, holder, event.getRawSlot());
      case AREA_MEMBERS -> handleAreaMemberClick(player, holder, event.getRawSlot());
      case AREA_DELETE_CONFIRM -> handleAreaDeleteConfirmClick(player, holder,
          event.getRawSlot());
      case AREA_CHUNK_DETAIL -> handleAreaChunkDetailClick(player, holder, event.getRawSlot());
      case REGION_SETTINGS -> handleRegionSettingsClick(player, holder, event.getRawSlot());
      case CHUNK_DETAIL -> handleDetailClick(player, holder, event.getRawSlot());
      case REGION_MEMBERS, CHUNK_MEMBERS -> handleMemberListClick(player, holder,
          event.getRawSlot());
      case VAULT -> {
        // The vault is handled before menu click processing.
      }
      default -> {
        // Ignore clicks for future views that do not have a dedicated handler.
      }
    }
  }

  /** Submits a pending menu prompt value. */
  public void submitInput(Player player, String value) {
    PendingAction action = pendingActions.remove(player.getUniqueId());
    if (action == null) {
      messages.send(player, "input-not-pending");
      return;
    }
    finishPendingAction(player, action, value.trim());
  }

  /** Captures a pending menu value and prevents it from being broadcast as chat. */
  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onChat(AsyncPlayerChatEvent event) {
    UUID playerId = event.getPlayer().getUniqueId();
    PendingAction action = pendingActions.remove(playerId);
    if (action == null) {
      return;
    }
    event.setCancelled(true);
    event.getRecipients().clear();
    Player player = event.getPlayer();
    String value = event.getMessage().trim();
    ServerTasks.runForEntity(plugin, player,
        () -> finishPendingAction(player, action, value), null);
  }

  /** Drops any unfinished inventory prompt when its player disconnects. */
  @EventHandler
  public void onQuit(PlayerQuitEvent event) {
    pendingActions.remove(event.getPlayer().getUniqueId());
  }

  /** Saves vault contents when its inventory closes. */
  @EventHandler
  public void onClose(InventoryCloseEvent event) {
    if (!(event.getInventory().getHolder(false) instanceof ClaimMenuHolder holder)
        || holder.getView() != ClaimMenuHolder.View.VAULT) {
      return;
    }
    Claim claim = claims.getById(holder.getClaimId());
    if (claim == null || !(event.getPlayer() instanceof Player player)
        || !claims.isOwner(player, claim)) {
      return;
    }
    ItemStack[] contents = Objects.requireNonNull(event.getInventory().getStorageContents());
    int start = holder.getPage() * VAULT_PAGE_SIZE;
    int count = Math.min(VAULT_PAGE_SIZE, claim.getVault().length - start);
    for (int slot = 0; slot < count; slot++) {
      claim.getVault()[start + slot] = contents[slot];
    }
    claims.save();
  }

  private void handleVaultClick(InventoryClickEvent event, Player player,
      ClaimMenuHolder holder, Claim claim) {
    int slot = event.getRawSlot();
    if (slot < 0 || slot >= event.getInventory().getSize()) {
      return;
    }
    if (slot >= 45) {
      event.setCancelled(true);
      if (slot == 45) {
        openClaimChunks(player, claim, holder.getReturnPage());
      } else if (slot == 53) {
        if (holder.getPage() == 0 && hasVaultItemsFrom(claim, VAULT_PAGE_SIZE)) {
          showVaultPage(player, claim, 1, holder.getReturnPage());
        } else if (holder.getPage() > 0) {
          showVaultPage(player, claim, 0, holder.getReturnPage());
        }
      }
      return;
    }
    if (holder.getPage() > 0 && slot >= claim.getVault().length - VAULT_PAGE_SIZE) {
      event.setCancelled(true);
    }
  }

  private void handleAreaListClick(Player player, ClaimMenuHolder holder, int slot,
      ClickType click) {
    Claim claim = claims.getById(holder.getClaimId());
    if (!claims.canManageMembers(player, claim)) {
      messages.failure(player);
      openAreas(player);
      return;
    }
    List<AreaBrowserEntry> entries = areaBrowserEntries(claim);
    int index = holder.getPage() * PAGE_SIZE + slot;
    if (slot < PAGE_SIZE && index < entries.size()) {
      AreaBrowserEntry entry = entries.get(index);
      if (entry.area() != null) {
        openAreaDetail(player, claim, entry.area().getName());
      } else {
        ClaimChunk chunk = entry.chunk();
        if (click.isRightClick()) {
          beginPendingAction(player, claim, chunk, holder.getPage(), PendingType.RENAME_CHUNK,
              ClaimMenuHolder.View.AREA_LIST);
        } else {
          openChunkDetail(player, claim, chunk, holder.getPage(),
              ClaimMenuHolder.View.AREA_LIST);
        }
      }
      return;
    }
    switch (slot) {
      case 45 -> openHome(player);
      case 46 -> openRegionSettings(player, claim, holder.getPage());
      case 47 -> openVault(player, claim, holder.getPage());
      case 48 -> {
        if (holder.getPage() > 0) {
          openAreaList(player, claim, holder.getPage() - 1);
        }
      }
      case 50 -> {
        if ((holder.getPage() + 1) * PAGE_SIZE < entries.size()) {
          openAreaList(player, claim, holder.getPage() + 1);
        }
      }
      case 53 -> player.closeInventory();
      default -> {
        // Empty listing slots are not interactive.
      }
    }
  }

  private List<AreaBrowserEntry> areaBrowserEntries(Claim claim) {
    List<AreaBrowserEntry> entries = new ArrayList<>();
    claim.getAreas().values().stream()
        .sorted(Comparator.comparing(ClaimArea::getName, String.CASE_INSENSITIVE_ORDER))
        .forEach(area -> entries.add(new AreaBrowserEntry(area, null)));
    sortedChunks(claim).forEach(chunk -> entries.add(new AreaBrowserEntry(null, chunk)));
    return entries;
  }

  private void handleAreaDetailClick(Player player, ClaimMenuHolder holder, int slot) {
    Claim claim = claims.getById(holder.getClaimId());
    ClaimArea area = claim == null ? null : claim.getArea(holder.getAreaName());
    if (!claims.canManageMembers(player, claim) || area == null) {
      messages.failure(player);
      openAreas(player);
      return;
    }
    switch (slot) {
      case 0 -> openAreaList(player, claim, 0);
      case 10 -> openAreaDeleteConfirm(player, claim, area.getName());
      case 12 -> showAreaMemberPage(player, claim, area.getName(), 0);
      case 14 -> beginAreaPendingAction(player, claim, area, PendingType.TRUST_AREA);
      case 16 -> beginAreaPendingAction(player, claim, area, PendingType.UNTRUST_AREA);
      case 26 -> player.closeInventory();
      default -> {
        // Empty inventory slots are not interactive.
      }
    }
  }

  private void handleAreaDeleteConfirmClick(Player player, ClaimMenuHolder holder, int slot) {
    Claim claim = claims.getById(holder.getClaimId());
    ClaimArea area = claim == null ? null : claim.getArea(holder.getAreaName());
    if (!claims.canManageMembers(player, claim) || area == null) {
      messages.failure(player);
      openAreas(player);
      return;
    }
    if (slot == 11) {
      claims.deleteArea(player, claim, area.getName());
      openAreaList(player, claim, 0);
    } else if (slot == 15) {
      openAreaDetail(player, claim, area.getName());
    }
  }

  private void handleAreaChunkDetailClick(Player player, ClaimMenuHolder holder, int slot) {
    Claim claim = claims.getById(holder.getClaimId());
    ClaimChunk chunk = findChunk(claim, holder.getWorldId(), holder.getChunkX(),
        holder.getChunkZ());
    if (!claims.canManageMembers(player, claim) || chunk == null) {
      messages.failure(player);
      openAreaList(player, claim, holder.getPage());
      return;
    }
    switch (slot) {
      case 0 -> openAreaList(player, claim, holder.getPage());
      case 13 -> beginPendingAction(player, claim, chunk, holder.getPage(),
          PendingType.TRUST_CHUNK, ClaimMenuHolder.View.AREA_CHUNK_DETAIL);
      case 16 -> beginPendingAction(player, claim, chunk, holder.getPage(),
          PendingType.UNTRUST_CHUNK, ClaimMenuHolder.View.AREA_CHUNK_DETAIL);
      case 19 -> showMemberPage(player, claim, chunk, 0, holder.getPage(),
          ClaimMenuHolder.View.AREA_CHUNK_DETAIL);
      case 26 -> player.closeInventory();
      default -> {
        // Empty inventory slots are not interactive.
      }
    }
  }

  private void showAreaMemberPage(Player player, Claim claim, String areaName, int requestedPage) {
    ClaimArea area = claim == null ? null : claim.getArea(areaName);
    if (!claims.canManageMembers(player, claim) || area == null) {
      messages.failure(player);
      openAreas(player);
      return;
    }
    List<MemberInfo> members = new ArrayList<>();
    for (UUID memberId : area.getTrusted()) {
      MemberInfo member = addMember(new LinkedHashMap<>(), claim, memberId, 0,
          NamedTextColor.BLUE);
      member.access.add(Component.text(
          text(player, "Zugriff auf Area: ", "Area access: ") + area.getName(),
          NamedTextColor.BLUE));
      members.add(member);
    }
    members.sort(Comparator.comparing(member -> member.name, String.CASE_INSENSITIVE_ORDER));
    int pageCount = Math.max(1, (members.size() + PAGE_SIZE - 1) / PAGE_SIZE);
    int page = Math.max(0, Math.min(requestedPage, pageCount - 1));
    ClaimMenuHolder holder = new ClaimMenuHolder(ClaimMenuHolder.View.AREA_MEMBERS,
        claim.getId(), null, 0, 0, page, 0, area.getName(), null);
    Inventory inventory = createInventory(holder, 54,
        Component.text(text(player, "Area Access • ", "Area Access • ") + area.getName(),
            NamedTextColor.DARK_GRAY));
    fillNavigationRow(inventory, player, page, pageCount, members.size(), "Spieler", "players");
    int start = page * PAGE_SIZE;
    int end = Math.min(start + PAGE_SIZE, members.size());
    for (int index = start; index < end; index++) {
      inventory.setItem(index - start, memberHead(members.get(index)));
    }
    if (members.isEmpty()) {
      inventory.setItem(22, item(Material.MAP,
          text(player, "<gray>Niemand hat Area-Zugriff", "<gray>No players have area access"),
          List.of()));
    }
    inventory.setItem(45, item(Material.ARROW,
        text(player, "<yellow>Zurück zur Area", "<yellow>Back to area"), List.of()));
    if (page > 0) {
      inventory.setItem(48, item(Material.ARROW,
          text(player, "<aqua>Vorherige Seite", "<aqua>Previous page"), List.of()));
    }
    if (page + 1 < pageCount) {
      inventory.setItem(50, item(Material.ARROW,
          text(player, "<aqua>Nächste Seite", "<aqua>Next page"), List.of()));
    }
    inventory.setItem(53, item(Material.BARRIER,
        text(player, "<red>Schließen", "<red>Close"), List.of()));
    player.openInventory(inventory);
  }

  private void handleAreaMemberClick(Player player, ClaimMenuHolder holder, int slot) {
    Claim claim = claims.getById(holder.getClaimId());
    ClaimArea area = claim == null ? null : claim.getArea(holder.getAreaName());
    if (!claims.canManageMembers(player, claim) || area == null) {
      messages.failure(player);
      openAreas(player);
      return;
    }
    switch (slot) {
      case 45 -> openAreaDetail(player, claim, area.getName());
      case 48 -> {
        if (holder.getPage() > 0) {
          showAreaMemberPage(player, claim, area.getName(), holder.getPage() - 1);
        }
      }
      case 50 -> showAreaMemberPage(player, claim, area.getName(), holder.getPage() + 1);
      case 53 -> player.closeInventory();
      default -> {
        // Member heads are display-only; use Remove area access to revoke access.
      }
    }
  }

  private void handleHomeClick(Player player, ClaimMenuHolder holder, int slot,
      ClickType click) {
    List<Claim> regions = ownedRegions(player);
    int index = holder.getPage() * PAGE_SIZE + slot;
    if (slot < PAGE_SIZE && index < regions.size()) {
      Claim claim = regions.get(index);
      if (click.isRightClick()) {
        openRegionSettings(player, claim, 0);
      } else {
        openClaimChunks(player, claim, 0);
      }
      return;
    }
    Claim currentClaim = claims.getAt(player.getLocation());
    switch (slot) {
      case 45 -> {
        boolean updated = currentClaim == null
            ? claims.createOrExpand(player, null) : claims.expand(player);
        if (updated) {
          borders.showCurrentClaim(player);
        }
        openHome(player, holder.getPage());
      }
      case 46 -> {
        borders.toggle(player);
        openHome(player, holder.getPage());
      }
      case 47 -> {
        if (click.isRightClick()) {
          claims.useClientLanguage(player.getUniqueId());
          messages.send(player, "language-auto");
        } else {
          boolean english = !isEnglish(player);
          plugin.getStore().setLanguage(player.getUniqueId(), english ? "en" : "de");
          claims.save();
          messages.send(player, english ? "language-en" : "language");
        }
        messages.success(player);
        openHome(player, holder.getPage());
      }
      case 48 -> {
        if (holder.getPage() > 0) {
          openHome(player, holder.getPage() - 1);
        }
      }
      case 50 -> {
        if ((holder.getPage() + 1) * PAGE_SIZE < regions.size()) {
          openHome(player, holder.getPage() + 1);
        }
      }
      case 53 -> player.closeInventory();
      default -> {
        // Empty listing slots do not trigger actions.
      }
    }
  }

  private void handleListClick(Player player, ClaimMenuHolder holder, int slot,
      ClickType click) {
    Claim claim = claims.getById(holder.getClaimId());
    if (!claims.isOwner(player, claim)) {
      messages.send(player, claim == null ? "no-claim" : "not-owner");
      messages.failure(player);
      openHome(player);
      return;
    }
    List<ClaimChunk> chunks = sortedChunks(claim);
    int index = holder.getPage() * PAGE_SIZE + slot;
    if (slot < PAGE_SIZE && index < chunks.size()) {
      ClaimChunk chunk = chunks.get(index);
      if (click.isRightClick()) {
        beginPendingAction(player, claim, chunk, holder.getPage(), PendingType.RENAME_CHUNK,
            ClaimMenuHolder.View.CLAIM_LIST);
      } else {
        openChunkDetail(player, claim, chunk, holder.getPage());
      }
      return;
    }
    switch (slot) {
      case 45 -> openHome(player);
      case 46 -> openRegionSettings(player, claim, holder.getPage());
      case 47 -> openVault(player, claim, holder.getPage());
      case 48 -> {
        if (holder.getPage() > 0) {
          openClaimChunks(player, claim, holder.getPage() - 1);
        }
      }
      case 50 -> {
        if ((holder.getPage() + 1) * PAGE_SIZE < chunks.size()) {
          openClaimChunks(player, claim, holder.getPage() + 1);
        }
      }
      case 53 -> player.closeInventory();
      default -> {
        // Empty listing slots do not trigger actions.
      }
    }
  }

  private void handleDetailClick(Player player, ClaimMenuHolder holder, int slot) {
    Claim claim = claims.getById(holder.getClaimId());
    ClaimChunk chunk = findChunk(claim, holder.getWorldId(), holder.getChunkX(),
        holder.getChunkZ());
    if (claim == null || !claims.isOwner(player, claim) || chunk == null) {
      messages.send(player, claim == null ? "no-claim" : "not-owner");
      messages.failure(player);
      openHome(player);
      return;
    }
    switch (slot) {
      case 0 -> openClaimChunks(player, claim, holder.getPage());
      case 10 -> {
        claims.setMainChunk(player, claim, chunk);
        openChunkDetail(player, claim, chunk, holder.getPage());
      }
      case 13 -> beginPendingAction(player, claim, chunk, holder.getPage(),
          PendingType.TRUST_CHUNK, ClaimMenuHolder.View.CHUNK_DETAIL);
      case 16 -> beginPendingAction(player, claim, chunk, holder.getPage(),
          PendingType.UNTRUST_CHUNK, ClaimMenuHolder.View.CHUNK_DETAIL);
      case 19 -> showMemberPage(player, claim, chunk, 0, holder.getPage());
      case 22 -> beginPendingAction(player, claim, chunk, holder.getPage(),
          PendingType.DELETE_CHUNK, ClaimMenuHolder.View.CHUNK_DETAIL);
      case 26 -> player.closeInventory();
      default -> {
        // Empty inventory slots do not trigger actions.
      }
    }
  }

  private void handleRegionSettingsClick(Player player, ClaimMenuHolder holder, int slot) {
    Claim claim = claims.getById(holder.getClaimId());
    if (claim == null || !claims.isOwner(player, claim)) {
      messages.send(player, claim == null ? "no-claim" : "not-owner");
      messages.failure(player);
      openHome(player);
      return;
    }
    switch (slot) {
      case 0 -> openClaimChunks(player, claim, holder.getPage());
      case 8 -> player.closeInventory();
      case 10 -> beginRegionAction(player, claim, PendingType.RENAME_CLAIM);
      case 12 -> beginRegionAction(player, claim, PendingType.TRANSFER);
      case 14 -> beginRegionAction(player, claim, PendingType.TRUST);
      case 16 -> beginRegionAction(player, claim, PendingType.UNTRUST);
      case 20 -> showMemberPage(player, claim, null, 0, holder.getPage());
      case 22 -> {
        claims.toggleRaidProtection(player, claim);
        openRegionSettings(player, claims.getById(claim.getId()), holder.getPage());
      }
      default -> {
        // Empty inventory slots do not trigger actions.
      }
    }
  }

  private void beginPendingAction(Player player, Claim claim, ClaimChunk chunk, int page,
      PendingType type, ClaimMenuHolder.View returnView) {
    beginPendingAction(player, claim, chunk, page, type, returnView,
        ClaimMenuHolder.View.CLAIM_LIST);
  }

  private void beginPendingAction(Player player, Claim claim, ClaimChunk chunk, int page,
      PendingType type, ClaimMenuHolder.View returnView, ClaimMenuHolder.View parentView) {
    PendingAction action = new PendingAction(type, claim.getId(), chunk.getWorldId(),
        chunk.getX(), chunk.getZ(), page, returnView, null, parentView);
    pendingActions.put(player.getUniqueId(), action);
    String prompt = switch (type) {
      case RENAME_CLAIM -> text(player, "Gib den neuen Claim-Namen im Chat ein",
          "Enter the new claim name in chat");
      case RENAME_CHUNK -> text(player, "Gib den neuen Chunk-Namen ein (clear entfernt ihn)",
          "Enter the chunk name in chat (clear to remove)");
      case TRANSFER -> text(player, "Gib den Namen des neuen Besitzers ein",
          "Enter the new owner's player name");
      case TRUST -> text(player, "Gib den Spielernamen im Chat ein",
          "Enter the player name in chat");
      case UNTRUST -> text(player, "Gib den Spielernamen im Chat ein",
          "Enter the player name in chat");
      case TRUST_CHUNK -> text(player, "Gib den Spielernamen für diesen Chunk im Chat ein",
          "Enter the player name to trust in this chunk");
      case UNTRUST_CHUNK -> text(player,
          "Gib den Spielernamen ein, dessen Chunk-Zugriff entfernt werden soll",
          "Enter the player name whose access to this chunk should be removed");
      case TRUST_AREA -> text(player, "Gib den Spielernamen für diese Area ein",
          "Enter the player name to trust in this area");
      case UNTRUST_AREA -> text(player,
          "Gib den Spielernamen ein, dessen Area-Zugriff entfernt werden soll",
          "Enter the player name whose area access should be removed");
      case DELETE_CHUNK -> text(player,
          "Gib DELETE im Chat ein, um nur diesen Chunk zu entclaimen und die Kosten zu erstatten",
          "Type DELETE in chat to unclaim only this chunk and refund its cost");
    };
    player.closeInventory();
    de.semiclaim.PlatformText.send(player, Component.text(prompt + " • "
        + text(player, "Die Eingabe wird nicht öffentlich gesendet.",
            "Your input will not be sent publicly.") + " • "
        + text(player, "'cancel' bricht ab", "type 'cancel' to cancel"), NamedTextColor.GRAY));
    messages.success(player);
  }

  private void beginAreaPendingAction(Player player, Claim claim, ClaimArea area,
      PendingType type) {
    PendingAction action = new PendingAction(type, claim.getId(), null, 0, 0, 0,
        ClaimMenuHolder.View.AREA_DETAIL, area.getName(), null);
    pendingActions.put(player.getUniqueId(), action);
    String prompt = type == PendingType.TRUST_AREA
        ? text(player, "Gib den Spielernamen für diese Area ein",
            "Enter the player name to trust in this area")
        : text(player, "Gib den Spielernamen ein, dessen Area-Zugriff entfernt werden soll",
            "Enter the player name whose area access should be removed");
    player.closeInventory();
    de.semiclaim.PlatformText.send(player, Component.text(prompt + " • "
        + text(player, "Die Eingabe wird nicht öffentlich gesendet.",
            "Your input will not be sent publicly.") + " • "
        + text(player, "'cancel' bricht ab", "type 'cancel' to cancel"), NamedTextColor.GRAY));
    messages.success(player);
  }

  private void beginRegionAction(Player player, Claim claim, PendingType type) {
    if (!claims.isOwner(player, claim)) {
      messages.send(player, "not-owner");
      messages.failure(player);
      openHome(player);
      return;
    }
    ClaimChunk chunk = claim.getChunks().stream()
        .filter(candidate -> candidate.getWorldId().equals(player.getWorld().getUID())
            && candidate.getX() == (player.getLocation().getBlockX() >> 4)
            && candidate.getZ() == (player.getLocation().getBlockZ() >> 4))
        .findFirst().orElseGet(() -> claim.getChunks().stream().findFirst().orElse(null));
    if (chunk == null) {
      messages.send(player, "no-claim");
      messages.failure(player);
      openHome(player);
      return;
    }
    beginPendingAction(player, claim, chunk, 0, type, ClaimMenuHolder.View.REGION_SETTINGS);
  }

  private void finishPendingAction(Player player, PendingAction action, String value) {
    if (value.equalsIgnoreCase("cancel")) {
      messages.send(player, "action-cancelled");
      messages.success(player);
      reopenAfterAction(player, action);
      return;
    }
    if (action.type() == PendingType.DELETE_CHUNK && !value.equalsIgnoreCase("delete")) {
      messages.send(player, "action-cancelled");
      messages.failure(player);
      reopenAfterAction(player, action);
      return;
    }
    if (value.isBlank()) {
      messages.send(player, "empty-input");
      messages.failure(player);
      reopenAfterAction(player, action);
      return;
    }
    Claim claim = claims.getById(action.claimId());
    if (action.type() == PendingType.TRUST_AREA || action.type() == PendingType.UNTRUST_AREA) {
      ClaimArea area = claim == null ? null : claim.getArea(action.areaName());
      if (!claims.canManageMembers(player, claim) || area == null) {
        messages.send(player, claim == null ? "no-claim" : "not-owner");
        messages.failure(player);
      } else {
        claims.trustArea(player, claim, value, area.getName(),
            action.type() == PendingType.TRUST_AREA);
      }
      reopenAfterAction(player, action);
      return;
    }
    ClaimChunk chunk = findChunk(claim, action.worldId(), action.chunkX(), action.chunkZ());
    boolean areaChunkAccess = action.returnView() == ClaimMenuHolder.View.AREA_CHUNK_DETAIL
        && (action.type() == PendingType.TRUST_CHUNK
            || action.type() == PendingType.UNTRUST_CHUNK);
    if (!(areaChunkAccess ? claims.canManageMembers(player, claim)
        : claims.isOwner(player, claim)) || chunk == null) {
      messages.send(player, claim == null ? "no-claim" : "not-owner");
      messages.failure(player);
      reopenAfterAction(player, action);
      return;
    }
    if (action.type() == PendingType.TRANSFER) {
      if (claims.transferOwnership(player, claim, value)) {
        player.closeInventory();
      } else {
        reopenAfterAction(player, action);
      }
      return;
    }
    switch (action.type()) {
      case RENAME_CLAIM -> claims.rename(player, claim, value);
      case RENAME_CHUNK -> claims.renameChunk(player, claim, chunk, value);
      case TRUST -> claims.trustMember(player, claim, chunk, value, false);
      case UNTRUST -> claims.untrust(player, claim, chunk, value, false);
      case TRUST_CHUNK -> claims.trustChunkMember(player, claim, chunk, value);
      case UNTRUST_CHUNK -> claims.untrustChunkMember(player, claim, chunk, value);
      case DELETE_CHUNK -> claims.unclaimChunk(player, claim, chunk);
      case TRANSFER -> throw new IllegalStateException("Transfer should be handled above");
      default -> throw new IllegalStateException("Unknown pending claim-menu action");
    }
    reopenAfterAction(player, action);
  }

  private void reopenAfterAction(Player player, PendingAction action) {
    Claim claim = claims.getById(action.claimId());
    if (claim == null) {
      openHome(player);
      return;
    }
    ClaimChunk chunk = findChunk(claim, action.worldId(), action.chunkX(), action.chunkZ());
    switch (action.returnView()) {
      case HOME -> openHome(player);
      case CLAIM_LIST -> openClaimChunks(player, claim, action.page());
      case REGION_SETTINGS -> openRegionSettings(player, claim, action.page());
      case CHUNK_DETAIL -> {
        if (chunk == null) {
          openClaimChunks(player, claim, action.page());
        } else {
          openChunkDetail(player, claim, chunk, action.page(), action.parentView());
        }
      }
      case AREA_LIST -> openAreaList(player, claim, action.page());
      case AREA_DETAIL -> openAreaDetail(player, claim, action.areaName());
      case AREA_CHUNK_DETAIL -> openAreaChunkDetail(player, claim, chunk, action.page());
      case AREA_MEMBERS -> showAreaMemberPage(player, claim, action.areaName(), action.page());
      case AREA_DELETE_CONFIRM -> openAreaDeleteConfirm(player, claim, action.areaName());
      case VAULT -> openRegionSettings(player, claim, action.page());
      case REGION_MEMBERS -> openRegionSettings(player, claim, action.page());
      case CHUNK_MEMBERS -> openClaimChunks(player, claim, action.page());
      default -> openHome(player);
    }
  }

  private List<Claim> ownedRegions(Player player) {
    List<Claim> regions = new ArrayList<>();
    for (Claim claim : claims.getClaims()) {
      if (claims.isOwner(player, claim)) {
        regions.add(claim);
      }
    }
    regions.sort(Comparator.comparing(Claim::getName, String.CASE_INSENSITIVE_ORDER)
        .thenComparing(claim -> claim.getId().toString()));
    return regions;
  }

  private List<ClaimChunk> sortedChunks(Claim claim) {
    List<ClaimChunk> chunks = new ArrayList<>(claim.getChunks());
    chunks.sort(Comparator.comparing(ClaimChunk::getWorldName, String.CASE_INSENSITIVE_ORDER)
        .thenComparingInt(ClaimChunk::getX)
        .thenComparingInt(ClaimChunk::getZ));
    return chunks;
  }

  private void showMemberPage(Player player, Claim claim, ClaimChunk chunk, int page,
      int returnPage) {
    showMemberPage(player, claim, chunk, page, returnPage, chunk == null
        ? ClaimMenuHolder.View.REGION_SETTINGS : ClaimMenuHolder.View.CHUNK_DETAIL);
  }

  private void showMemberPage(Player player, Claim claim, ClaimChunk chunk, int page,
      int returnPage, ClaimMenuHolder.View parentView) {
    if (!claims.canManageMembers(player, claim)
        || (chunk != null && !claim.getChunks().contains(chunk))) {
      messages.send(player, claim == null ? "no-claim" : "not-owner");
      messages.failure(player);
      openHome(player);
      return;
    }

    List<MemberInfo> members = chunk == null
        ? regionMemberInfo(player, claim) : chunkMemberInfo(player, claim, chunk);
    int pageCount = Math.max(1, (members.size() + PAGE_SIZE - 1) / PAGE_SIZE);
    int currentPage = Math.max(0, Math.min(page, pageCount - 1));
    ClaimMenuHolder.View view = chunk == null
        ? ClaimMenuHolder.View.REGION_MEMBERS : ClaimMenuHolder.View.CHUNK_MEMBERS;
    UUID worldId = chunk == null ? null : chunk.getWorldId();
    int chunkX = chunk == null ? 0 : chunk.getX();
    int chunkZ = chunk == null ? 0 : chunk.getZ();
    ClaimMenuHolder holder = new ClaimMenuHolder(view, claim.getId(), worldId, chunkX, chunkZ,
        currentPage, returnPage, null, parentView);

    String title = chunk == null
        ? text(player, "Regionsmitglieder • ", "Region Members • ") + claim.getName()
        : text(player, "Chunk Zugriff • ", "Chunk Access • ") + chunkDisplayName(claim, chunk);
    Inventory inventory = createInventory(holder, 54,
        Component.text(title, NamedTextColor.DARK_GRAY));
    fillNavigationRow(inventory, player, currentPage, pageCount, members.size(),
        "Mitglieder", "members");

    int start = currentPage * PAGE_SIZE;
    int end = Math.min(start + PAGE_SIZE, members.size());
    for (int index = start; index < end; index++) {
      inventory.setItem(index - start, memberHead(members.get(index)));
    }

    inventory.setItem(45, item(Material.ARROW,
        chunk == null
            ? text(player, "<yellow>Zurück zu Einstellungen", "<yellow>Back to settings")
            : text(player, "<yellow>Zurück zum Chunk", "<yellow>Back to chunk"),
        List.of()));
    if (currentPage > 0) {
      inventory.setItem(48, item(Material.ARROW,
          text(player, "<aqua>Vorherige Seite", "<aqua>Previous page"), List.of()));
    }
    if (currentPage + 1 < pageCount) {
      inventory.setItem(50, item(Material.ARROW,
          text(player, "<aqua>Nächste Seite", "<aqua>Next page"), List.of()));
    }
    inventory.setItem(53, item(Material.BARRIER,
        text(player, "<red>Schließen", "<red>Close"), List.of()));
    player.openInventory(inventory);
  }

  private void handleMemberListClick(Player player, ClaimMenuHolder holder, int slot) {
    Claim claim = claims.getById(holder.getClaimId());
    if (!claims.canManageMembers(player, claim)) {
      messages.send(player, claim == null ? "no-claim" : "not-owner");
      messages.failure(player);
      openHome(player);
      return;
    }
    ClaimChunk chunk = holder.getView() == ClaimMenuHolder.View.CHUNK_MEMBERS
        ? findChunk(claim, holder.getWorldId(), holder.getChunkX(), holder.getChunkZ()) : null;
    if (holder.getView() == ClaimMenuHolder.View.CHUNK_MEMBERS && chunk == null) {
      if (holder.getParentView() == ClaimMenuHolder.View.AREA_CHUNK_DETAIL) {
        openAreaList(player, claim, holder.getReturnPage());
      } else {
        openClaimChunks(player, claim, holder.getReturnPage());
      }
      return;
    }
    switch (slot) {
      case 45 -> {
        if (chunk == null) {
          openRegionSettings(player, claim, holder.getReturnPage());
        } else if (holder.getParentView() == ClaimMenuHolder.View.AREA_CHUNK_DETAIL) {
          openAreaChunkDetail(player, claim, chunk, holder.getReturnPage());
        } else {
          openChunkDetail(player, claim, chunk, holder.getReturnPage(), holder.getParentView());
        }
      }
      case 48 -> {
        if (holder.getPage() > 0) {
          showMemberPage(player, claim, chunk, holder.getPage() - 1, holder.getReturnPage(),
              holder.getParentView());
        }
      }
      case 50 -> showMemberPage(player, claim, chunk, holder.getPage() + 1,
          holder.getReturnPage(), holder.getParentView());
      case 53 -> player.closeInventory();
      default -> {
        // Member heads are display-only.
      }
    }
  }

  private List<MemberInfo> regionMemberInfo(Player player, Claim claim) {
    Map<UUID, MemberInfo> members = new LinkedHashMap<>();
    MemberInfo owner = addMember(members, claim, claim.getOwnerId(), 0, NamedTextColor.GREEN);
    owner.access.add(Component.text(text(player, "Besitzer", "Owner"), NamedTextColor.GREEN));

    for (UUID memberId : claim.getTrusted()) {
      if (memberId.equals(claim.getOwnerId())) {
        continue;
      }
      MemberRole role = claim.getMemberRole(memberId);
      if (role == null) {
        role = MemberRole.TRUSTED;
      }
      MemberInfo member = addMember(members, claim, memberId, roleOrder(role), roleColor(role));
      member.access.add(Component.text(
          text(player, "Regionsweit: ", "Region-wide: ") + roleName(player, role),
          roleColor(role)));
    }
    return sortedMembers(members);
  }

  private List<MemberInfo> chunkMemberInfo(Player player, Claim claim, ClaimChunk chunk) {
    Map<UUID, MemberInfo> members = new LinkedHashMap<>();
    MemberInfo owner = addMember(members, claim, claim.getOwnerId(), 0, NamedTextColor.GREEN);
    owner.access.add(Component.text(text(player, "Regionsweit: Besitzer", "Region-wide: Owner"),
        NamedTextColor.GREEN));

    for (UUID memberId : claim.getTrusted()) {
      if (memberId.equals(claim.getOwnerId())) {
        continue;
      }
      MemberRole role = claim.getMemberRole(memberId);
      if (role == null) {
        role = MemberRole.TRUSTED;
      }
      MemberInfo member = addMember(members, claim, memberId, roleOrder(role), roleColor(role));
      member.access.add(Component.text(
          text(player, "Regionsweit: ", "Region-wide: ") + roleName(player, role),
          roleColor(role)));
    }

    ClaimArea area = claim.getAreaForChunk(chunk.getKey());
    for (UUID memberId : chunk.getTrusted()) {
      MemberInfo member = addMember(members, claim, memberId, 4, NamedTextColor.BLUE);
      member.access.add(Component.text(
          text(player, "Nur dieser Chunk", "This chunk only"), NamedTextColor.BLUE));
    }

    if (area != null) {
      for (UUID memberId : area.getTrusted()) {
        MemberInfo member = addMember(members, claim, memberId, 4, NamedTextColor.BLUE);
        member.access.add(Component.text(
            text(player, "Privater Bereich: ", "Private area: ") + area.getName(),
            NamedTextColor.BLUE));
      }
    }

    for (UUID memberId : chunk.getWorkstationTrusted()) {
      MemberInfo member = addMember(members, claim, memberId, 5, NamedTextColor.YELLOW);
      member.access.add(Component.text(
          text(player, "Nur Arbeitsstationen", "Workstations only"), NamedTextColor.YELLOW));
    }
    return sortedMembers(members);
  }

  private MemberInfo addMember(Map<UUID, MemberInfo> members, Claim claim, UUID memberId,
      int order, NamedTextColor color) {
    return members.computeIfAbsent(memberId, id -> {
      OfflinePlayer offlinePlayer = Bukkit.getOfflinePlayer(id);
      String name = offlinePlayer.getName();
      if (name == null || name.isBlank()) {
        name = id.equals(claim.getOwnerId()) ? claim.getOwnerName()
            : id.toString().substring(0, 8);
      }
      return new MemberInfo(id, name, order, color);
    });
  }

  private List<MemberInfo> sortedMembers(Map<UUID, MemberInfo> members) {
    return members.values().stream()
        .sorted(Comparator.comparingInt((MemberInfo member) -> member.order)
            .thenComparing(member -> member.name, String.CASE_INSENSITIVE_ORDER))
        .toList();
  }

  private ItemStack memberHead(MemberInfo member) {
    ItemStack head = new ItemStack(Material.PLAYER_HEAD);
    SkullMeta meta = (SkullMeta) head.getItemMeta();
    meta.setOwningPlayer(Bukkit.getOfflinePlayer(member.id));
    meta.setDisplayName(de.semiclaim.PlatformText.legacy(
        Component.text(member.name, member.nameColor)));
    meta.setLore(de.semiclaim.PlatformText.legacy(member.access));
    if (!head.setItemMeta(meta)) {
      throw new IllegalStateException("Could not apply member head metadata");
    }
    return head;
  }

  private ItemStack playerHeadButton(Player player, String name, List<Component> lore) {
    ItemStack head = item(Material.PLAYER_HEAD, name, lore);
    SkullMeta meta = (SkullMeta) head.getItemMeta();
    meta.setOwningPlayer(player);
    if (!head.setItemMeta(meta)) {
      throw new IllegalStateException("Could not apply player head metadata");
    }
    return head;
  }

  private String chunkDisplayName(Claim claim, ClaimChunk chunk) {
    return claim.getChunkDisplayName(chunk);
  }

  private int roleOrder(MemberRole role) {
    return switch (role) {
      case CO_OWNER -> 1;
      case MANAGER -> 2;
      case TRUSTED -> 3;
    };
  }

  private NamedTextColor roleColor(MemberRole role) {
    return switch (role) {
      case CO_OWNER -> NamedTextColor.LIGHT_PURPLE;
      case MANAGER -> NamedTextColor.AQUA;
      case TRUSTED -> NamedTextColor.BLUE;
    };
  }

  private String roleName(Player player, MemberRole role) {
    return switch (role) {
      case CO_OWNER -> text(player, "Co-Owner", "Co-Owner");
      case MANAGER -> text(player, "Manager", "Manager");
      case TRUSTED -> text(player, "Trusted", "Trusted");
    };
  }

  private ItemStack areaItem(Player player, ClaimArea area) {
    List<Component> lore = new ArrayList<>();
    lore.add(Component.text(text(player, "Chunks: ", "Chunks: ")
        + area.getChunkKeys().size(), NamedTextColor.WHITE));
    lore.add(Component.text(text(player, "Zugriff: ", "Access: ")
        + area.getTrusted().size(), NamedTextColor.GRAY));
    lore.add(Component.text(text(player, "Linksklick: verwalten", "Left-click: manage"),
        NamedTextColor.YELLOW));
    return item(Material.ENDER_CHEST,
        Component.text(area.getName(), NamedTextColor.AQUA), lore);
  }

  private ItemStack areaBrowserChunkItem(Player player, Claim claim, ClaimChunk chunk,
      boolean showClickActions) {
    ClaimArea area = claim.getAreaForChunk(chunk.getKey());
    final boolean main = chunk.getKey().equals(claim.getMainChunkKey());
    List<Component> lore = new ArrayList<>();
    lore.add(Component.text(text(player, "Welt: ", "World: ") + chunk.getWorldName(),
        NamedTextColor.GRAY));
    lore.add(Component.text("Chunk: " + chunk.getX() + ", " + chunk.getZ(),
        NamedTextColor.GRAY));
    if (area != null) {
      lore.add(Component.text(text(player, "Area: ", "Area: ") + area.getName(),
          NamedTextColor.AQUA));
    }
    if (main) {
      lore.add(Component.text(text(player, "Hauptchunk", "Main chunk"),
          NamedTextColor.LIGHT_PURPLE));
    }
    if (showClickActions) {
      lore.add(Component.text(text(player, "Linksklick: verwalten", "Left-click: manage"),
          NamedTextColor.YELLOW));
      lore.add(Component.text(text(player, "Rechtsklick: Namen ändern",
          "Right-click: rename"), NamedTextColor.AQUA));
    }
    return item(Material.GRASS_BLOCK,
        Component.text(chunkDisplayName(claim, chunk),
            main ? NamedTextColor.LIGHT_PURPLE : NamedTextColor.WHITE), lore);
  }

  private ItemStack regionItem(Player player, Claim claim) {
    String worlds = claim.getChunks().stream()
        .map(ClaimChunk::getWorldName)
        .distinct()
        .sorted(String.CASE_INSENSITIVE_ORDER)
        .reduce((first, next) -> first + ", " + next)
        .orElse("-");
    return item(Material.GRASS_BLOCK, Component.text(claim.getName(), NamedTextColor.AQUA),
        List.of(
            Component.text("Chunks: " + claim.getChunks().size(), NamedTextColor.WHITE),
            Component.text(text(player, "Welt: ", "World: ") + worlds, NamedTextColor.GRAY),
            Component.text(text(player, "Linksklick: Chunks anzeigen",
                "Left-click: view chunks"), NamedTextColor.YELLOW),
            Component.text(text(player, "Rechtsklick: Einstellungen",
                "Right-click: settings"), NamedTextColor.GRAY)));
  }

  private ItemStack chunkItem(Player player, Claim claim, ClaimChunk chunk) {
    int minX = chunk.getX() * 16;
    int minZ = chunk.getZ() * 16;
    String customName = claim.getChunkDisplayName(chunk);
    boolean main = chunk.getKey().equals(claim.getMainChunkKey());
    List<Component> lore = new ArrayList<>(List.of(
        Component.text(text(player, "Welt: ", "World: ") + chunk.getWorldName(),
            NamedTextColor.GRAY),
        Component.text("Chunk: " + chunk.getX() + ", " + chunk.getZ(), NamedTextColor.GRAY),
        Component.text("X: " + minX + " - " + (minX + 15), NamedTextColor.DARK_GRAY),
        Component.text("Z: " + minZ + " - " + (minZ + 15), NamedTextColor.DARK_GRAY)));
    if (main) {
      lore.add(Component.text(text(player, "Hauptchunk", "Main chunk"),
          NamedTextColor.LIGHT_PURPLE));
    }
    return item(Material.GRASS_BLOCK, Component.text(customName, NamedTextColor.AQUA), lore);
  }

  private ClaimChunk findChunk(Claim claim, UUID worldId, int x, int z) {
    if (claim == null || worldId == null) {
      return null;
    }
    return claim.getChunks().stream().filter(chunk -> chunk.getWorldId().equals(worldId)
        && chunk.getX() == x && chunk.getZ() == z).findFirst().orElse(null);
  }

  private void fillNavigationRow(Inventory inventory, Player player, int page, int pageCount,
      int itemCount, String germanUnit, String englishUnit) {
    ItemStack placeholder = item(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
    for (int slot = 45; slot <= 53; slot++) {
      inventory.setItem(slot, placeholder.clone());
    }
    inventory.setItem(49, item(Material.PAPER,
        text(player, "<gold>Seite " + (page + 1) + "/" + pageCount,
            "<gold>Page " + (page + 1) + "/" + pageCount), List.of(
                Component.text(itemCount + " " + text(player, germanUnit, englishUnit),
                    NamedTextColor.GRAY))));
  }

  private Inventory createInventory(ClaimMenuHolder holder, int size, Component title) {
    Inventory inventory = Bukkit.createInventory(holder, size,
        de.semiclaim.PlatformText.legacy(title));
    holder.setInventory(inventory);
    return inventory;
  }

  private ItemStack item(Material material, String name, List<Component> lore) {
    Component displayName = net.kyori.adventure.text.minimessage.MiniMessage.miniMessage()
        .deserialize(name);
    return item(material, displayName, lore);
  }

  private ItemStack item(Material material, Component name, List<Component> lore) {
    ItemStack stack = new ItemStack(material);
    ItemMeta meta = stack.getItemMeta();
    meta.setDisplayName(de.semiclaim.PlatformText.legacy(name));
    meta.setLore(de.semiclaim.PlatformText.legacy(lore));
    if (!stack.setItemMeta(meta)) {
      throw new IllegalStateException("Could not apply claim menu item metadata");
    }
    return stack;
  }

  private boolean isEnglish(Player player) {
    return messages.isEnglish(player);
  }

  private String text(Player player, String german, String english) {
    return isEnglish(player) ? english : german;
  }

  private void prompt(Player player, String command) {
    messages.send(player, "command-prompt", command);
    player.closeInventory();
    messages.success(player);
  }

  private static final class MemberInfo {
    private final UUID id;
    private final String name;
    private final int order;
    private final NamedTextColor nameColor;
    private final List<Component> access = new ArrayList<>();

    private MemberInfo(UUID id, String name, int order, NamedTextColor nameColor) {
      this.id = id;
      this.name = name;
      this.order = order;
      this.nameColor = nameColor;
    }
  }

  private enum PendingType {
    RENAME_CLAIM,
    RENAME_CHUNK,
    TRANSFER,
    TRUST,
    UNTRUST,
    TRUST_CHUNK,
    UNTRUST_CHUNK,
    TRUST_AREA,
    UNTRUST_AREA,
    DELETE_CHUNK
  }

  private record PendingAction(PendingType type, UUID claimId, UUID worldId, int chunkX,
      int chunkZ, int page, ClaimMenuHolder.View returnView, String areaName,
      ClaimMenuHolder.View parentView) {}

  private record AreaBrowserEntry(ClaimArea area, ClaimChunk chunk) {}
}

