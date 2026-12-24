package de.semiclaim.menu;

import de.semiclaim.ServerTasks;
import de.semiclaim.model.MarketLocation;
import de.semiclaim.model.TradeListing;
import de.semiclaim.service.TradeService;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

/** Read-only public market menu and private listing manager. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The plugin and trade service are internal plugin dependencies.")
public final class TradeMenu implements Listener {

  private static final int PAGE_SIZE = 45;

  private final org.bukkit.plugin.java.JavaPlugin plugin;
  private final TradeService trades;
  private final Map<UUID, PendingInput> pendingInputs = new ConcurrentHashMap<>();

  /** Creates the public trade menu and registers no global chat behavior until prompted. */
  public TradeMenu(org.bukkit.plugin.java.JavaPlugin plugin, TradeService trades) {
    this.plugin = plugin;
    this.trades = trades;
  }

  /** Opens the default selling view. */
  public void open(Player player) {
    openMarket(player, TradeListing.Type.SELLING, 0, "", false, true, "Any");
  }

  /** Searches every listing category from /trade search and clears any active menu prompt. */
  public void search(Player player, String query) {
    pendingInputs.remove(player.getUniqueId());
    openMarket(player, null, 0, query == null ? "" : query, false, true, "Any");
  }

  /** Rebuilds an open trade view after the player's client language changes. */
  public void refreshLocale(Player player) {
    if (player.getOpenInventory().getTopInventory().getHolder(false)
        instanceof TradeMenuHolder holder) {
      restore(player, holder);
    }
  }

  /** Opens a requested market category and retains its filters. */
  public void openMarket(Player player, TradeListing.Type category, int page, String query,
      boolean onlineOnly, boolean newestFirst, String currency) {
    openMarket(player, category, page, query, onlineOnly,
        newestFirst ? TradeMenuHolder.SortMode.NEWEST : TradeMenuHolder.SortMode.OLDEST, currency);
  }

  private void openMarket(Player player, TradeListing.Type category, int page, String query,
      boolean onlineOnly, TradeMenuHolder.SortMode sortMode, String currency) {
    List<TradeListing> listings = trades.find(category, query, onlineOnly, currency,
        sortMode.name());
    int pageCount = Math.max(1, (listings.size() + PAGE_SIZE - 1) / PAGE_SIZE);
    int selectedPage = Math.clamp(page, 0, pageCount - 1);
    TradeMenuHolder holder = new TradeMenuHolder(TradeMenuHolder.View.MARKET, category,
        selectedPage, query, onlineOnly, sortMode, currency);
    Inventory inventory = createInventory(holder,
        "Trade • " + categoryName(player, category));
    fillFooterPlaceholders(inventory);
    int start = selectedPage * PAGE_SIZE;
    int end = Math.min(start + PAGE_SIZE, listings.size());
    holder.setVisibleListingIds(listings.subList(start, end).stream()
        .map(TradeListing::id).toList());
    for (int index = start; index < end; index++) {
      inventory.setItem(index - start, listingItem(player, listings.get(index), false));
    }
    if (listings.isEmpty()) {
      inventory.setItem(22, namedItem(Material.BARRIER,
          trades.text(player, "Keine Anzeigen gefunden", "No listings found"), List.of(
              Component.text(trades.text(player, "Nutze /sell, /order oder /service.",
                  "Use /sell, /order, or /service."), NamedTextColor.GRAY))));
    }
    setMarketControls(player, inventory, holder, listings.size(), pageCount);
    player.openInventory(inventory);
  }

  /** Opens the player's private listings and market-location controls. */
  public void openProfile(Player player, int page) {
    List<TradeListing> listings = trades.ownListings(player.getUniqueId());
    int pageCount = Math.max(1, (listings.size() + PAGE_SIZE - 1) / PAGE_SIZE);
    int selectedPage = Math.clamp(page, 0, pageCount - 1);
    TradeMenuHolder holder = new TradeMenuHolder(TradeMenuHolder.View.PROFILE,
        TradeListing.Type.SELLING, selectedPage, "", false, true, "Any");
    Inventory inventory = createInventory(holder,
        trades.text(player, "Dein Trade-Profil", "Your Trade Profile"));
    fillFooterPlaceholders(inventory);
    int start = selectedPage * PAGE_SIZE;
    int end = Math.min(start + PAGE_SIZE, listings.size());
    holder.setVisibleListingIds(listings.subList(start, end).stream()
        .map(TradeListing::id).toList());
    for (int index = start; index < end; index++) {
      inventory.setItem(index - start, listingItem(player, listings.get(index), true));
    }
    MarketLocation location = trades.getMarketLocation(player.getUniqueId());
    inventory.setItem(46, marketLocationButton(player, location));
    inventory.setItem(48, button(Material.ARROW,
        trades.text(player, "Zurück zum Trade", "Back to Trade"),
        trades.text(player, "Zurück zum Marktplatz.", "Return to the marketplace.")));
    setProfileNavigation(player, inventory, holder, listings.size(), pageCount);
    player.openInventory(inventory);
  }

  /** Opens the management view for one of the player's own listings. */
  public void openManage(Player player, long listingId, int profilePage) {
    TradeListing listing = trades.getListing(listingId);
    if (listing == null || !listing.ownerId().equals(player.getUniqueId())) {
      trades.send(player, "Diese Anzeige gehört dir nicht oder existiert nicht mehr.",
          "That listing is not yours or no longer exists.");
      openProfile(player, profilePage);
      return;
    }
    TradeMenuHolder holder = new TradeMenuHolder(TradeMenuHolder.View.MANAGE,
        listing.type(), profilePage, "", false, true, "Any");
    holder.setManagedListingId(listingId);
    Inventory inventory = createInventory(holder,
        trades.text(player, "Anzeige verwalten", "Manage Listing"), 27);
    fillPlaceholders(inventory);
    inventory.setItem(11, namedItem(Material.CLOCK,
        trades.text(player, "Anzeige verlängern", "Renew Listing"), List.of(
            Component.text(trades.text(player,
                "Setzt den Ablauf auf " + trades.listingLifetimeDays() + " Tage ab jetzt zurück.",
                "Reset this listing's expiry to " + trades.listingLifetimeDays()
                    + " days from now."),
                NamedTextColor.GRAY))));
    inventory.setItem(13, listingItem(player, listing, true, true));
    boolean listed = listing.isActiveAt(System.currentTimeMillis());
    if (listed) {
      inventory.setItem(15, namedItem(Material.RED_DYE,
          trades.text(player, "Vom Markt nehmen", "Remove from Market"), List.of(
              Component.text(trades.text(player,
                  "Macht die Anzeige inaktiv. Du kannst sie später erneuern.",
                  "Makes this listing inactive. You can renew it later."),
                  NamedTextColor.GRAY))));
    } else {
      inventory.setItem(15, namedItem(Material.REDSTONE_BLOCK,
          trades.text(player, "Endgültig löschen", "Delete Permanently"), List.of(
              Component.text(trades.text(player,
                  "Löscht diese Anzeige dauerhaft.", "Permanently deletes this listing."),
                  NamedTextColor.GRAY)
                  .decorate(net.kyori.adventure.text.format.TextDecoration.ITALIC),
              Component.text(trades.text(player,
                  "Das kann nicht rückgängig gemacht werden.", "This cannot be undone."),
                  NamedTextColor.RED)
                  .decorate(net.kyori.adventure.text.format.TextDecoration.ITALIC))));
    }
    inventory.setItem(22, button(Material.ARROW,
        trades.text(player, "Zurück", "Back"), ""));
    player.openInventory(inventory);
  }

  private void setMarketControls(Player player, Inventory inventory, TradeMenuHolder holder,
      int listingCount, int pageCount) {
    String germanCurrency = switch (holder.getCurrency().toLowerCase(Locale.ROOT)) {
      case "diamond" -> "Diamanten";
      case "netherite" -> "Netherit";
      default -> "Beliebig";
    };
    String englishCurrency = switch (holder.getCurrency().toLowerCase(Locale.ROOT)) {
      case "diamond" -> "Diamonds";
      case "netherite" -> "Netherite";
      default -> "Any";
    };
    String germanSort = switch (holder.getSortMode()) {
      case PRICE -> "Preis";
      case HIGHEST_AMOUNT -> "Höchste Anzahl";
      case OLDEST -> "Älteste";
      default -> "Neueste";
    };
    String englishSort = switch (holder.getSortMode()) {
      case PRICE -> "Price";
      case HIGHEST_AMOUNT -> "Highest amount";
      case OLDEST -> "Oldest";
      default -> "Newest";
    };
    List<Component> filterLore = List.of(
        filterLine(player, "Spieler: ", "Players: ",
            holder.isOnlineOnly() ? "Online" : "Alle", holder.isOnlineOnly() ? "Online" : "All"),
        filterLine(player, "Sortierung: ", "Sort: ", germanSort, englishSort),
        filterLine(player, "Währung: ", "Currency: ", germanCurrency, englishCurrency),
        Component.text(trades.text(player, "Klicken zum Konfigurieren",
            "Click to configure"), NamedTextColor.YELLOW));
    inventory.setItem(46, namedItem(Material.HOPPER,
        trades.text(player, "Filter", "Filters"), NamedTextColor.AQUA, filterLore));
    inventory.setItem(47, namedItem(Material.SPYGLASS,
        trades.text(player, "Trade-Suche", "Trade Search"), NamedTextColor.GOLD, List.of(
            Component.text(trades.text(player,
                "Klicke zum Suchen oder tippe /t search <text>",
                "Click here to enter a search or type /t search <text>"), NamedTextColor.YELLOW),
            Component.text(trades.text(player,
                "Suche Items, Dienstleistungen, Gesuche oder Spielernamen.",
                "You can search items, services, orders or player names."), NamedTextColor.GRAY))));
    inventory.setItem(48, categoryButton(player, holder.getCategory()));
    inventory.setItem(50, tradeOverviewButton(player));
    List<Component> pageLore = new ArrayList<>();
    pageLore.add(Component.text(trades.text(player,
        listingCount + " Anzeigen", listingCount + " listings"), NamedTextColor.GRAY));
    pageLore.add(Component.text(categoryName(player, holder.getCategory()), NamedTextColor.GRAY));
    if (!holder.getQuery().isBlank()) {
      pageLore.add(Component.text(trades.text(player, "Suche: ", "Search: ")
          + holder.getQuery(), NamedTextColor.AQUA));
    }
    inventory.setItem(49, namedItem(Material.PAPER,
        trades.text(player, "Seite " + (holder.getPage() + 1) + "/" + pageCount,
            "Page " + (holder.getPage() + 1) + "/" + pageCount), NamedTextColor.GOLD, pageLore));
    inventory.setItem(51, playerProfileButton(player));
    if (holder.getPage() > 0) {
      inventory.setItem(45, button(Material.ARROW,
          trades.text(player, "Vorherige Seite", "Previous page"), ""));
    }
    if (holder.getPage() + 1 < pageCount) {
      inventory.setItem(53, button(Material.ARROW,
          trades.text(player, "Nächste Seite", "Next page"), ""));
    }
  }

  private void setProfileNavigation(Player player, Inventory inventory, TradeMenuHolder holder,
      int listingCount, int pageCount) {
    inventory.setItem(49, namedItem(Material.PAPER,
        trades.text(player, "Seite " + (holder.getPage() + 1) + "/" + pageCount,
            "Page " + (holder.getPage() + 1) + "/" + pageCount), NamedTextColor.GOLD, List.of(
                Component.text(listingCount + " " + trades.text(player, "Anzeigen",
                    "listings"), NamedTextColor.GRAY),
                Component.text(trades.text(player,
                    "Aktive, inaktive und abgelaufene Anzeigen",
                    "Active, inactive and expired listings"), NamedTextColor.DARK_GRAY))));
    if (holder.getPage() > 0) {
      inventory.setItem(51, button(Material.ARROW,
          trades.text(player, "Vorherige Seite", "Previous page"), ""));
    }
    if (holder.getPage() + 1 < pageCount) {
      inventory.setItem(53, button(Material.ARROW,
          trades.text(player, "Nächste Seite", "Next page"), ""));
    }
  }

  private ItemStack categoryButton(Player player, TradeListing.Type selected) {
    List<Component> lore = new ArrayList<>();
    if (selected == null) {
      lore.add(Component.text("• " + trades.text(player, "Alle Kategorien", "All categories"),
          NamedTextColor.GREEN));
    }
    for (TradeListing.Type type : TradeListing.Type.values()) {
      lore.add(Component.text((type == selected ? "• " : "  ") + categoryName(player, type),
          type == selected ? NamedTextColor.GREEN : NamedTextColor.WHITE));
    }
    lore.add(Component.text(trades.text(player, "Klicken zum Wechseln", "Click to switch"),
        NamedTextColor.YELLOW));
    return namedItem(Material.EMERALD, categoryName(player, selected), NamedTextColor.AQUA, lore);
  }

  private ItemStack tradeOverviewButton(Player player) {
    List<Component> lore = List.of(
        Component.text(trades.text(player,
            "Die Trade-Übersicht ist nur zum Anschauen.",
            "The Trade overview is view-only."), NamedTextColor.GRAY),
        Component.text(trades.text(player,
            "Items und Währung werden hier nie übertragen.",
            "Items and currency are never transferred here."), NamedTextColor.GRAY),
        Component.empty(),
        Component.text("/sell <item> <amount> [price] [currency]", NamedTextColor.YELLOW),
        Component.text("/order <item> <amount> [price] [currency]", NamedTextColor.YELLOW),
        Component.text("/service <service[,service...]> [price|team] [currency]",
            NamedTextColor.YELLOW),
        Component.text("/t search <text>", NamedTextColor.YELLOW),
        Component.empty(),
        Component.text(trades.text(player, "Kontaktiere den Spieler und handelt persönlich.",
            "Contact the player and trade in person."), NamedTextColor.AQUA));
    ItemStack item = namedItem(Material.KNOWLEDGE_BOOK,
        trades.text(player, "Trade-Übersicht", "Trade Overview"), NamedTextColor.GOLD, lore);
    item.setAmount(1);
    return item;
  }

  private ItemStack playerProfileButton(Player player) {
    ItemStack item = namedItem(Material.PLAYER_HEAD,
        trades.text(player, "Dein Trade-Profil", "Your Trade Profile"),
        NamedTextColor.AQUA, List.of(
            Component.text(trades.text(player,
                "Anzeigen verwalten, verlängern oder vom Markt nehmen und Treffpunkt festlegen.",
                "Manage, renew or remove advertisements and configure your market location."),
                NamedTextColor.GRAY),
            Component.text(trades.text(player, "Klicken zum Öffnen", "Click to open"),
                NamedTextColor.YELLOW)));
    ItemMeta meta = item.getItemMeta();
    if (meta instanceof SkullMeta skullMeta) {
      skullMeta.setOwningPlayer(player);
      if (!item.setItemMeta(skullMeta)) {
        plugin.getLogger().warning("Could not apply the viewer profile head.");
      }
    }
    return item;
  }

  private ItemStack marketLocationButton(Player player, MarketLocation location) {
    List<Component> lore = new ArrayList<>();
    if (location == null) {
      lore.add(Component.text(trades.text(player, "Nicht festgelegt", "Not set"),
          NamedTextColor.GRAY));
    } else {
      lore.add(Component.text("World: " + location.worldName(), NamedTextColor.GRAY));
      lore.add(Component.text("X: " + location.x() + " Y: " + location.y()
          + " Z: " + location.z(), NamedTextColor.GRAY));
    }
    lore.add(Component.text(trades.text(player, "Linksklick: aktuellen Standort setzen",
        "Left click: Set to current location"), NamedTextColor.GREEN));
    lore.add(Component.text(trades.text(player, "Rechtsklick: Standort entfernen",
        "Right click: Remove location"), NamedTextColor.RED));
    return namedItem(Material.COMPASS,
        trades.text(player, "Marktstandort", "Market Location"), NamedTextColor.AQUA, lore);
  }

  private void fillPlaceholders(Inventory inventory) {
    ItemStack filler = namedItem(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
    for (int slot = 0; slot < inventory.getSize(); slot++) {
      inventory.setItem(slot, filler);
    }
  }

  private void fillFooterPlaceholders(Inventory inventory) {
    ItemStack filler = namedItem(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
    for (int slot = PAGE_SIZE; slot < inventory.getSize(); slot++) {
      inventory.setItem(slot, filler);
    }
  }

  private Component filterLine(Player player, String germanLabel, String englishLabel,
      String germanValue, String englishValue) {
    Component label = Component.text(trades.text(player, germanLabel, englishLabel),
        NamedTextColor.GRAY).decorate(net.kyori.adventure.text.format.TextDecoration.ITALIC);
    Component value = Component.text(trades.text(player, germanValue, englishValue),
        NamedTextColor.WHITE).decorate(net.kyori.adventure.text.format.TextDecoration.ITALIC);
    return label.append(value);
  }

  private String categoryName(Player player, TradeListing.Type type) {
    if (type == null) {
      return trades.text(player, "Suche", "Search");
    }
    return switch (type) {
      case SELLING -> trades.text(player, "Verkauf", "Selling");
      case SERVICE -> trades.text(player, "Service", "Services");
      case ORDER -> trades.text(player, "Order", "Orders");
    };
  }

  private ItemStack listingItem(Player player, TradeListing listing, boolean profile) {
    return listingItem(player, listing, profile, false);
  }

  private ItemStack listingItem(Player player, TradeListing listing, boolean profile,
      boolean managed) {
    ItemStack item = trades.itemFor(listing);
    if (item == null) {
      Material material = listing.type() == TradeListing.Type.SERVICE
          ? Material.WRITABLE_BOOK : Material.matchMaterial(listing.material());
      if (material == null || material.isAir()) {
        material = Material.BARRIER;
      }
      int stackAmount = listing.type() == TradeListing.Type.SERVICE
          ? 1 : Math.min(listing.amount(), material.getMaxStackSize());
      item = new ItemStack(material, Math.max(1, stackAmount));
    } else {
      item = item.clone();
      item.setAmount(Math.max(1, Math.min(listing.amount(), item.getMaxStackSize())));
    }
    ItemMeta meta = item.getItemMeta();
    if (!listing.customName().isBlank()) {
      meta.setDisplayName(de.semiclaim.PlatformText.legacy(
          Component.text(listing.customName(), NamedTextColor.WHITE)));
    } else if (listing.itemData().isBlank()) {
      meta.setDisplayName(de.semiclaim.PlatformText.legacy(
          Component.text(listingTitle(listing), NamedTextColor.WHITE)));
    }
    List<String> rawLore = meta.getLore();
    List<Component> existingLore = rawLore == null
        ? List.of() : de.semiclaim.PlatformText.components(rawLore);
    List<Component> lore = existingLore == null
        ? new ArrayList<>() : new ArrayList<>(existingLore);
    if (profile) {
      lore.add(Component.text(trades.text(player, "Typ: ", "Type: ")
          + categoryName(player, listing.type()), NamedTextColor.GRAY));
      if (listing.type() != TradeListing.Type.SERVICE) {
        lore.add(Component.text(trades.text(player, "Anzahl: ", "Amount: ")
            + listingAmount(player, listing, item), NamedTextColor.GRAY));
      }
      lore.add(Component.text(trades.text(player, "Preis: ", "Price: ")
          + trades.priceText(player, listing), NamedTextColor.GRAY));
      String status = trades.statusText(player, listing);
      NamedTextColor statusColor = listing.isExpiredAt(System.currentTimeMillis())
          ? NamedTextColor.RED : listing.active() ? NamedTextColor.GREEN : NamedTextColor.GRAY;
      lore.add(Component.text(status, statusColor));
      if (!listing.isExpiredAt(System.currentTimeMillis())) {
        lore.add(Component.text(trades.text(player, "Läuft ab in: ", "Expires in: ")
            + trades.remainingText(player, listing), NamedTextColor.GRAY));
      }
      lore.add(Component.text("Listing #" + listing.id(), NamedTextColor.DARK_GRAY));
      if (!managed) {
        lore.add(Component.text(trades.text(player, "Klicken zum Verwalten", "Click to manage"),
            NamedTextColor.YELLOW));
      }
    } else {
      if (listing.type() != TradeListing.Type.SERVICE) {
        lore.add(Component.text(trades.text(player, "Anzahl: ", "Amount: ")
            + listingAmount(player, listing, item), NamedTextColor.GRAY));
      }
      lore.add(Component.text(trades.text(player, "Preis: ", "Price: ")
          + trades.priceText(player, listing), NamedTextColor.YELLOW));
      Player owner = Bukkit.getPlayer(listing.ownerId());
      String role = listing.type() == TradeListing.Type.ORDER
          ? trades.text(player, "Käufer: ", "Buyer: ")
          : trades.text(player, "Anbieter: ", "Seller: ");
      lore.add(Component.text(role + listing.ownerName(), NamedTextColor.GRAY));
      lore.add(Component.text(owner == null
          ? trades.text(player, "Offline", "Offline")
          : trades.text(player, "Online", "Online"),
          owner == null ? NamedTextColor.RED : NamedTextColor.GREEN));
      lore.add(Component.text(trades.text(player, "Eingestellt: ", "Listed: ")
          + ageText(player, listing.createdAtMillis()), NamedTextColor.DARK_GRAY));
      lore.add(Component.text("Listing #" + listing.id(), NamedTextColor.DARK_GRAY));
    }
    meta.setLore(de.semiclaim.PlatformText.legacy(lore));
    if (!item.setItemMeta(meta)) {
      plugin.getLogger().warning("Could not apply trade listing item metadata.");
    }
    return item;
  }

  private String listingAmount(Player player, TradeListing listing, ItemStack item) {
    int stackSize = item == null ? 1 : Math.max(1, item.getMaxStackSize());
    return listing.amount() == stackSize * 27
        ? trades.text(player, "1 Shulker", "1 shulker")
        : Integer.toString(listing.amount());
  }

  private String listingTitle(TradeListing listing) {
    if (!listing.customName().isBlank()) {
      return listing.customName();
    }
    if (listing.type() == TradeListing.Type.SERVICE) {
      return listing.subject();
    }
    String material = listing.subject().toLowerCase(Locale.ROOT).replace('_', ' ');
    StringBuilder title = new StringBuilder();
    for (String word : material.split(" ")) {
      if (!word.isBlank()) {
        if (!title.isEmpty()) {
          title.append(' ');
        }
        title.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
      }
    }
    return title.toString();
  }

  private String ageText(Player player, long timestamp) {
    long seconds = Math.max(0, (System.currentTimeMillis() - timestamp) / 1000L);
    if (seconds < 60) {
      return trades.text(player, "gerade eben", "just now");
    }
    if (seconds < 3600) {
      long minutes = seconds / 60;
      return minutes + trades.text(player, " Min. zuvor", "m ago");
    }
    if (seconds < 86_400) {
      long hours = seconds / 3600;
      return hours + trades.text(player, " Std. zuvor", "h ago");
    }
    long days = seconds / 86_400;
    return days + trades.text(player, " Tage zuvor", "d ago");
  }

  private Inventory createInventory(TradeMenuHolder holder, String title) {
    return createInventory(holder, title, 54);
  }

  private Inventory createInventory(TradeMenuHolder holder, String title, int size) {
    Inventory inventory = Bukkit.createInventory(holder, size,
        de.semiclaim.PlatformText.legacy(Component.text(title)));
    holder.setInventory(inventory);
    return inventory;
  }

  private ItemStack button(Material material, String name, String lore) {
    return namedItem(material, name, lore.isBlank() ? List.of() : List.of(
        Component.text(lore, NamedTextColor.GRAY)));
  }

  private ItemStack namedItem(Material material, String name, List<Component> lore) {
    return namedItem(material, name, NamedTextColor.WHITE, lore);
  }

  private ItemStack namedItem(Material material, String name, NamedTextColor color,
      List<Component> lore) {
    ItemStack item = new ItemStack(material);
    ItemMeta meta = item.getItemMeta();
    meta.setDisplayName(de.semiclaim.PlatformText.legacy(Component.text(name, color)));
    if (!lore.isEmpty()) {
      meta.setLore(de.semiclaim.PlatformText.legacy(lore));
    }
    if (!item.setItemMeta(meta)) {
      plugin.getLogger().warning("Could not apply trade menu item metadata.");
    }
    return item;
  }

  /** Cancels clicks in the market and routes them to menu actions. */
  @EventHandler(priority = EventPriority.HIGHEST)
  public void onInventoryClick(InventoryClickEvent event) {
    if (!(event.getView().getTopInventory().getHolder(false) instanceof TradeMenuHolder holder)) {
      return;
    }
    event.setCancelled(true);
    if (!(event.getWhoClicked() instanceof Player player)
        || event.getRawSlot() < 0
        || event.getRawSlot() >= event.getView().getTopInventory().getSize()) {
      return;
    }
    switch (holder.getView()) {
      case PROFILE -> handleProfileClick(player, holder, event.getRawSlot(), event.getClick());
      case FILTERS -> handleFilterClick(player, holder, event.getRawSlot(), event.getClick());
      case MANAGE -> handleManageClick(player, holder, event.getRawSlot());
      case MARKET -> handleMarketClick(player, holder, event.getRawSlot(), event.getClick());
      default -> {}
    }
  }

  /** Prevents item stacks from being dragged into or out of the view-only market. */
  @EventHandler
  public void onInventoryDrag(InventoryDragEvent event) {
    if (event.getView().getTopInventory().getHolder(false) instanceof TradeMenuHolder) {
      event.setCancelled(true);
    }
  }

  private void handleMarketClick(Player player, TradeMenuHolder holder, int slot, ClickType click) {
    if (slot < PAGE_SIZE) {
      Long listingId = holder.getVisibleListingId(slot);
      if (listingId != null) {
        TradeListing listing = trades.getListing(listingId);
        if (listing == null) {
          trades.send(player, "Diese Anzeige ist nicht mehr verfügbar.",
              "This listing is no longer available.");
        } else {
          showContact(player, listing);
        }
      }
      return;
    }
    switch (slot) {
      case 45 -> openMarket(player, holder.getCategory(), holder.getPage() - 1,
          holder.getQuery(), holder.isOnlineOnly(), holder.getSortMode(), holder.getCurrency());
      case 46 -> openFilters(player, holder);
      case 47 -> beginSearch(player, holder);
      case 48 -> cycleCategory(player, holder);
      case 51 -> openProfile(player, 0);
      case 53 -> openMarket(player, holder.getCategory(), holder.getPage() + 1,
          holder.getQuery(), holder.isOnlineOnly(), holder.getSortMode(), holder.getCurrency());
      default -> {}
    }
  }

  private void cycleCategory(Player player, TradeMenuHolder holder) {
    TradeListing.Type current = holder.getCategory() == null
        ? TradeListing.Type.SELLING : holder.getCategory();
    TradeListing.Type next = switch (current) {
      case SELLING -> TradeListing.Type.ORDER;
      case ORDER -> TradeListing.Type.SERVICE;
      case SERVICE -> TradeListing.Type.SELLING;
    };
    openMarket(player, next, 0, holder.getQuery(), holder.isOnlineOnly(),
        holder.getSortMode(), holder.getCurrency());
  }

  private void openFilters(Player player, TradeMenuHolder market) {
    TradeMenuHolder holder = new TradeMenuHolder(TradeMenuHolder.View.FILTERS,
        market.getCategory(), market.getPage(), market.getQuery(), market.isOnlineOnly(),
        market.getSortMode(), market.getCurrency());
    Inventory inventory = createInventory(holder,
        trades.text(player, "Trade • Filter", "Trade • Filters"), 27);
    fillPlaceholders(inventory);
    inventory.setItem(10, playerFilterButton(player, holder.isOnlineOnly()));
    inventory.setItem(12, sortFilterButton(player, holder.getSortMode()));
    inventory.setItem(14, currencyFilterButton(player, holder.getCurrency()));
    inventory.setItem(18, namedItem(Material.BARRIER,
        trades.text(player, "Filter zurücksetzen", "Reset Filters"), NamedTextColor.RED, List.of(
            Component.text(trades.text(player, "Keine Filter sind aktiv.",
                "No custom filters are active."), NamedTextColor.GRAY)
                .decorate(net.kyori.adventure.text.format.TextDecoration.ITALIC))));
    inventory.setItem(22, namedItem(Material.ARROW,
        trades.text(player, "Anwenden & zurück", "Apply & Return"), NamedTextColor.GREEN, List.of(
            Component.text(trades.text(player, "Zurück zu ", "Return to ")
                + categoryName(player, holder.getCategory()) + ".", NamedTextColor.GRAY)
                .decorate(net.kyori.adventure.text.format.TextDecoration.ITALIC),
            Component.text(trades.text(player, "Klicken zum Anwenden.", "Click to apply."),
                NamedTextColor.YELLOW))));
    player.openInventory(inventory);
  }

  private ItemStack playerFilterButton(Player player, boolean onlineOnly) {
    return namedItem(Material.PLAYER_HEAD, trades.text(player, "Spieler", "Players"),
        NamedTextColor.AQUA, List.of(
            filterOption(player, "Alle Spieler", "All players", !onlineOnly),
            filterOption(player, "Nur Online", "Online only", onlineOnly),
            Component.text(trades.text(player, "Klicken zum Wechseln.", "Click to switch."),
                NamedTextColor.YELLOW)));
  }

  private ItemStack sortFilterButton(Player player, TradeMenuHolder.SortMode sortMode) {
    return namedItem(Material.COMPARATOR, trades.text(player, "Sortierung", "Sort"),
        NamedTextColor.AQUA, List.of(
            filterOption(player, "Neueste", "Newest",
                sortMode == TradeMenuHolder.SortMode.NEWEST),
            filterOption(player, "Preis", "Price", sortMode == TradeMenuHolder.SortMode.PRICE),
            filterOption(player, "Höchste Anzahl", "Highest amount",
                sortMode == TradeMenuHolder.SortMode.HIGHEST_AMOUNT),
            Component.text(trades.text(player, "Klicken zum Wechseln.", "Click to switch."),
                NamedTextColor.YELLOW)));
  }

  private ItemStack currencyFilterButton(Player player, String currency) {
    return namedItem(Material.DIAMOND, trades.text(player, "Währung", "Currency"),
        NamedTextColor.AQUA,
        List.of(
            filterOption(player, "Beliebig", "Any", currency.equalsIgnoreCase("any")),
            filterOption(player, "Diamanten", "Diamonds", currency.equalsIgnoreCase("diamond")),
            filterOption(player, "Netherit", "Netherite",
                currency.equalsIgnoreCase("netherite")),
            Component.text(trades.text(player, "Linksklick: Weiter", "Left click: next"),
                NamedTextColor.YELLOW),
            Component.text(trades.text(player, "Rechtsklick: Zurück", "Right click: previous"),
                NamedTextColor.YELLOW)));
  }

  private Component filterOption(Player player, String german, String english, boolean selected) {
    String marker = selected ? "• " : "  ";
    return Component.text(marker + trades.text(player, german, english),
        selected ? NamedTextColor.GREEN : NamedTextColor.WHITE);
  }

  private void handleFilterClick(Player player, TradeMenuHolder holder, int slot,
      ClickType click) {
    boolean onlineOnly = holder.isOnlineOnly();
    TradeMenuHolder.SortMode sortMode = holder.getSortMode();
    String currency = holder.getCurrency();
    if (slot == 10) {
      onlineOnly = !onlineOnly;
    } else if (slot == 12) {
      List<TradeMenuHolder.SortMode> choices = List.of(TradeMenuHolder.SortMode.NEWEST,
          TradeMenuHolder.SortMode.PRICE, TradeMenuHolder.SortMode.HIGHEST_AMOUNT);
      int current = choices.indexOf(sortMode);
      if (current < 0) {
        current = 0;
      }
      int direction = click.isRightClick() ? -1 : 1;
      sortMode = choices.get(Math.floorMod(current + direction, choices.size()));
    } else if (slot == 14) {
      List<String> choices = trades.currencyChoices();
      int current = choices.indexOf(currency);
      if (current < 0) {
        current = 0;
      }
      int direction = click.isRightClick() ? -1 : 1;
      currency = choices.get(Math.floorMod(current + direction, choices.size()));
    } else if (slot == 18) {
      onlineOnly = false;
      sortMode = TradeMenuHolder.SortMode.NEWEST;
      currency = "Any";
    } else if (slot == 22) {
      openMarket(player, holder.getCategory(), holder.getPage(), holder.getQuery(), onlineOnly,
          sortMode, currency);
      return;
    } else {
      return;
    }
    refreshFilters(player, holder.getCategory(), holder.getPage(), holder.getQuery(),
        onlineOnly, sortMode, currency);
  }

  private void refreshFilters(Player player, TradeListing.Type category, int page, String query,
      boolean onlineOnly, TradeMenuHolder.SortMode sortMode, String currency) {
    TradeMenuHolder market = new TradeMenuHolder(TradeMenuHolder.View.MARKET, category, page,
        query, onlineOnly, sortMode, currency);
    openFilters(player, market);
  }

  private void handleProfileClick(Player player, TradeMenuHolder holder, int slot,
      ClickType click) {
    if (slot < PAGE_SIZE) {
      Long listingId = holder.getVisibleListingId(slot);
      if (listingId != null) {
        TradeListing listing = trades.getListing(listingId);
        if (listing == null || !listing.ownerId().equals(player.getUniqueId())) {
          trades.send(player, "Diese Anzeige ist nicht mehr verfügbar.",
              "This listing is no longer available.");
          openProfile(player, holder.getPage());
          return;
        }
        openManage(player, listing.id(), holder.getPage());
      }
      return;
    }
    switch (slot) {
      case 46 -> {
        if (click.isRightClick()) {
          if (trades.getMarketLocation(player.getUniqueId()) == null) {
            trades.send(player, "Es ist kein Treffpunkt festgelegt.",
                "There is no market location to remove.");
          } else {
            trades.clearMarketLocation(player.getUniqueId());
            trades.send(player, "Dein Trade-Treffpunkt wurde gelöscht.",
                "Your trade meeting point has been removed.");
          }
        } else {
          trades.setMarketLocation(player);
          trades.send(player, "Dein aktueller Standort ist jetzt dein Trade-Treffpunkt.",
              "Your current location is now your trade meeting point.");
        }
        openProfile(player, holder.getPage());
      }
      case 48 -> open(player);
      case 51 -> openProfile(player, holder.getPage() - 1);
      case 53 -> openProfile(player, holder.getPage() + 1);
      default -> {}
    }
  }

  private void handleManageClick(Player player, TradeMenuHolder holder, int slot) {
    TradeListing listing = trades.getListing(holder.getManagedListingId());
    if (listing == null || !listing.ownerId().equals(player.getUniqueId())) {
      trades.send(player, "Diese Anzeige gehört dir nicht oder existiert nicht mehr.",
          "That listing is not yours or no longer exists.");
      openProfile(player, holder.getPage());
      return;
    }
    switch (slot) {
      case 11 -> {
        if (trades.renewListing(player, listing.id())) {
          trades.send(player, "Anzeige veröffentlicht. Sie läuft in "
              + trades.listingLifetimeDays() + " Tagen ab.", "Listing republished. It expires in "
                  + trades.listingLifetimeDays() + " days.");
        }
        openManage(player, listing.id(), holder.getPage());
      }
      case 15 -> {
        if (listing.isActiveAt(System.currentTimeMillis())) {
          if (trades.deactivateListing(player, listing.id())) {
            openProfile(player, holder.getPage());
          } else {
            openManage(player, listing.id(), holder.getPage());
          }
        } else if (trades.removeListing(player, listing.id())) {
          openProfile(player, holder.getPage());
        } else {
          openManage(player, listing.id(), holder.getPage());
        }
      }
      case 22 -> openProfile(player, holder.getPage());
      default -> {}
    }
  }

  private void showContact(Player viewer, TradeListing listing) {
    if (listing.ownerId().equals(viewer.getUniqueId())) {
      trades.send(viewer, "Das ist deine Anzeige. Verwalte sie über dein Trade-Profil.",
          "That is your listing. Manage it from your trade profile.");
      return;
    }
    String label = listing.type() == TradeListing.Type.ORDER
        ? trades.text(viewer, "Käufer", "Buyer") : trades.text(viewer, "Anbieter", "Seller");
    boolean online = Bukkit.getPlayer(listing.ownerId()) != null;
    de.semiclaim.PlatformText.send(viewer,
        Component.text("Trade • " + listingTitle(listing), NamedTextColor.AQUA));
    de.semiclaim.PlatformText.send(viewer, Component.text(label + ": " + listing.ownerName() + " • "
        + (online ? trades.text(viewer, "Online", "Online")
            : trades.text(viewer, "Offline", "Offline")),
        online ? NamedTextColor.GREEN : NamedTextColor.RED));
    de.semiclaim.PlatformText.send(viewer, Component.text(trades.text(viewer, "Preis: ", "Price: ")
        + trades.priceText(viewer, listing) + " • #" + listing.id(), NamedTextColor.YELLOW));
    de.semiclaim.PlatformText.send(viewer, Component.text(trades.text(viewer,
        "Schreib dem Spieler und vereinbart den Handel persönlich.",
        "Message the player and arrange the trade in person."), NamedTextColor.GRAY));
    Component contact = Component.text(trades.text(viewer,
        "Klicke hier, um /msg vorzubereiten", "Click here to prepare /msg"), NamedTextColor.AQUA)
        .clickEvent(ClickEvent.suggestCommand("/msg " + listing.ownerName() + " "));
    de.semiclaim.PlatformText.send(viewer, contact);
    MarketLocation location = trades.getMarketLocation(listing.ownerId());
    if (location != null) {
      de.semiclaim.PlatformText.send(viewer, Component.text(
          trades.text(viewer, "Treffpunkt: ", "Meeting point: ") + location.worldName() + " "
              + location.x() + ", " + location.y() + ", " + location.z(), NamedTextColor.GRAY));
    }
    de.semiclaim.PlatformText.send(viewer, Component.text(trades.text(viewer,
        "Das Menü überträgt weder Items noch Währung.",
        "The menu does not transfer items or currency."), NamedTextColor.DARK_GRAY));
  }

  private void beginSearch(Player player, TradeMenuHolder holder) {
    pendingInputs.put(player.getUniqueId(), new PendingInput(holder));
    player.closeInventory();
    de.semiclaim.PlatformText.send(player,
        Component.text(trades.text(player, "Trade-Suche", "Trade Search"), NamedTextColor.GOLD));
    de.semiclaim.PlatformText.send(player, Component.text(trades.text(player,
        "Klicke zum Suchen oder tippe /t search <text>",
        "Click here to enter a search or type /t search <text>"), NamedTextColor.YELLOW));
    de.semiclaim.PlatformText.send(player, Component.text(trades.text(player,
        "Suche Items, Dienstleistungen, Gesuche oder Spielernamen.",
        "You can search items, services, orders or player names."), NamedTextColor.GRAY));
    trades.send(player,
        "Gib jetzt deinen Suchtext ein. 'cancel' bricht ab; die Eingabe bleibt privat.",
        "Enter your search now. 'cancel' stops; your input will not be broadcast.");
  }

  /** Consumes prompted search text without broadcasting it. */
  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  @SuppressWarnings("deprecation")
  public void onChat(AsyncPlayerChatEvent event) {
    UUID playerId = event.getPlayer().getUniqueId();
    PendingInput input = pendingInputs.get(playerId);
    if (input == null) {
      return;
    }
    event.setCancelled(true);
    event.getRecipients().clear();
    String value = event.getMessage().trim();
    Player player = event.getPlayer();
    ServerTasks.runForEntity(plugin, player, () -> finishInput(player, input, value), null);
  }

  private void finishInput(Player player, PendingInput input, String value) {
    if (pendingInputs.remove(player.getUniqueId()) != input || !player.isOnline()) {
      return;
    }
    if (value.equalsIgnoreCase("cancel")) {
      trades.send(player, "Eingabe abgebrochen.", "Input cancelled.");
      restore(player, input.holder());
      return;
    }
    TradeMenuHolder state = input.holder();
    openMarket(player, null, 0, value, state.isOnlineOnly(),
        state.getSortMode(), state.getCurrency());
  }

  private void restore(Player player, TradeMenuHolder holder) {
    switch (holder.getView()) {
      case PROFILE -> openProfile(player, holder.getPage());
      case MANAGE -> openManage(player, holder.getManagedListingId(), holder.getPage());
      case MARKET -> openMarket(player, holder.getCategory(), holder.getPage(), holder.getQuery(),
          holder.isOnlineOnly(), holder.getSortMode(), holder.getCurrency());
      case FILTERS -> openFilters(player, holder);
      default -> {}
    }
  }

  /** Clears pending private input when a player disconnects. */
  @EventHandler
  public void onQuit(PlayerQuitEvent event) {
    pendingInputs.remove(event.getPlayer().getUniqueId());
  }

  private record PendingInput(TradeMenuHolder holder) {}
}
