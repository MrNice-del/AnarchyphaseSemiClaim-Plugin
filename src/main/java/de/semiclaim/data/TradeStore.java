package de.semiclaim.data;

import de.semiclaim.model.MarketLocation;
import de.semiclaim.model.TradeListing;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

/** Persists player trade advertisements and meeting points outside claims.yml. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP",
    justification = "The store is shared only by this plugin's internal trade services.")
public final class TradeStore {

  private final File file;
  private final Logger logger;
  private final long defaultLifetimeMillis;
  private final Map<Long, TradeListing> listings = new LinkedHashMap<>();
  private final Map<UUID, MarketLocation> marketLocations = new LinkedHashMap<>();
  private long nextId = 1;
  private List<TradeListing> newestFirst;

  private static final Comparator<TradeListing> NEWEST = Comparator
      .comparingLong(TradeListing::createdAtMillis).thenComparingLong(TradeListing::id)
      .reversed();

  /** Creates a separate YAML store for trade data. */
  public TradeStore(File dataFolder, Logger logger, int lifetimeDays) {
    file = new File(dataFolder, "trades.yml");
    this.logger = logger;
    defaultLifetimeMillis = Math.max(1, lifetimeDays) * 24L * 60L * 60L * 1000L;
  }

  /** Loads validated listings and advertised meeting points. */
  public synchronized void load() {
    newestFirst = null;
    YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
    ConfigurationSection listingSection = yaml.getConfigurationSection("listings");
    if (listingSection != null) {
      for (String idText : listingSection.getKeys(false)) {
        ConfigurationSection data = listingSection.getConfigurationSection(idText);
        if (data == null) {
          continue;
        }
        try {
          long id = Long.parseLong(idText);
          UUID ownerId = UUID.fromString(requiredString(data, "owner-id"));
          TradeListing.Type type = TradeListing.Type.valueOf(
              requiredString(data, "type").toUpperCase(Locale.ROOT));
          String subject = requiredString(data, "subject");
          if (id < 1 || subject.isBlank()) {
            throw new IllegalArgumentException("Invalid id or empty subject");
          }
          String priceText = data.getString("price");
          BigDecimal price = priceText == null ? null : new BigDecimal(priceText);
          String ownerName = data.getString("owner-name");
          long createdAt = data.getLong("created-at", System.currentTimeMillis());
          TradeListing listing = new TradeListing(id, ownerId,
              ownerName == null || ownerName.isBlank() ? "Unknown" : ownerName, type, subject,
              nullableString(data.getString("material")),
              Math.max(1, data.getInt("amount", 1)), price,
              nullableString(data.getString("currency")), createdAt,
              nullableString(data.getString("custom-name")),
              nullableString(data.getString("item-data")),
              data.getBoolean("active", true),
              data.getLong("expires-at", createdAt + defaultLifetimeMillis));
          listings.put(id, listing);
          nextId = Math.max(nextId, id + 1);
        } catch (IllegalArgumentException exception) {
          logger.warning("Skipping invalid trade listing " + idText + ": "
              + exception.getMessage());
        }
      }
    }
    nextId = Math.max(nextId, yaml.getLong("next-id", 1L));

    ConfigurationSection locationSection = yaml.getConfigurationSection("market-locations");
    if (locationSection != null) {
      for (String playerText : locationSection.getKeys(false)) {
        ConfigurationSection data = locationSection.getConfigurationSection(playerText);
        if (data == null) {
          continue;
        }
        try {
          UUID playerId = UUID.fromString(playerText);
          UUID worldId = UUID.fromString(requiredString(data, "world-id"));
          String worldName = data.getString("world-name");
          marketLocations.put(playerId, new MarketLocation(worldId,
              worldName == null ? "Unknown" : worldName, data.getInt("x"), data.getInt("y"),
              data.getInt("z")));
        } catch (IllegalArgumentException exception) {
          logger.warning("Skipping invalid trade market location " + playerText);
        }
      }
    }
  }

  private String requiredString(ConfigurationSection section, String key) {
    String value = section.getString(key);
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("Missing " + key);
    }
    return value;
  }

  private String nullableString(String value) {
    return value == null ? "" : value;
  }

  /** Adds a listing and returns its persistent numeric ID. */
  public synchronized long add(TradeListing listing) {
    long id = nextId++;
    listings.put(id, new TradeListing(id, listing.ownerId(), listing.ownerName(), listing.type(),
        listing.subject(), listing.material(), listing.amount(), listing.price(),
        listing.currency(), listing.createdAtMillis(), listing.customName(), listing.itemData(),
        listing.active(), listing.expiresAtMillis()));
    newestFirst = null;
    save();
    return id;
  }

  /** Removes a listing after its owner has been verified. */
  public synchronized boolean remove(long id) {
    if (listings.remove(id) == null) {
      return false;
    }
    newestFirst = null;
    save();
    return true;
  }

  /** Renames an advertisement after its owner has been verified. */
  public synchronized boolean rename(long id, String customName) {
    TradeListing old = listings.get(id);
    if (old == null) {
      return false;
    }
    listings.put(id, new TradeListing(old.id(), old.ownerId(), old.ownerName(), old.type(),
        old.subject(), old.material(), old.amount(), old.price(), old.currency(),
        old.createdAtMillis(), customName, old.itemData(), old.active(), old.expiresAtMillis()));
    newestFirst = null;
    save();
    return true;
  }

  /** Updates a listing's market visibility and expiry after owner verification. */
  public synchronized boolean setListingState(long id, boolean active, long expiresAtMillis) {
    TradeListing old = listings.get(id);
    if (old == null) {
      return false;
    }
    listings.put(id, new TradeListing(old.id(), old.ownerId(), old.ownerName(), old.type(),
        old.subject(), old.material(), old.amount(), old.price(), old.currency(),
        old.createdAtMillis(), old.customName(), old.itemData(), active, expiresAtMillis));
    newestFirst = null;
    save();
    return true;
  }

  /** Saves or replaces a player's advertised meeting point. */
  public synchronized void setMarketLocation(UUID playerId, MarketLocation location) {
    marketLocations.put(playerId, location);
    save();
  }

  /** Clears a player's advertised meeting point. */
  public synchronized void clearMarketLocation(UUID playerId) {
    if (marketLocations.remove(playerId) != null) {
      save();
    }
  }

  /** Reuses the immutable chronological order until listings change. */
  public synchronized List<TradeListing> chronologicalListings(boolean newest) {
    if (newestFirst == null) {
      newestFirst = listings.values().stream().sorted(NEWEST).toList();
    }
    return newest ? newestFirst : newestFirst.reversed();
  }

  /** Returns a snapshot of all current advertisements. */
  public synchronized List<TradeListing> getListings() {
    return new ArrayList<>(listings.values());
  }

  /** Returns a listing by ID without allocating a snapshot of the whole market. */
  public synchronized TradeListing getListing(long id) {
    return listings.get(id);
  }

  /** Counts one owner's listings without allocating a market snapshot or stream. */
  public synchronized int countListings(UUID ownerId) {
    int count = 0;
    for (TradeListing listing : listings.values()) {
      if (listing.ownerId().equals(ownerId)) {
        count++;
      }
    }
    return count;
  }

  /** Returns a player's saved market location, if present. */
  public synchronized MarketLocation getMarketLocation(UUID playerId) {
    return marketLocations.get(playerId);
  }

  /** Writes the current advertisements and meeting points. */
  public synchronized void save() {
    YamlConfiguration yaml = new YamlConfiguration();
    yaml.set("next-id", nextId);
    for (TradeListing listing : listings.values()) {
      String path = "listings." + listing.id();
      yaml.set(path + ".owner-id", listing.ownerId().toString());
      yaml.set(path + ".owner-name", listing.ownerName());
      yaml.set(path + ".type", listing.type().name());
      yaml.set(path + ".subject", listing.subject());
      yaml.set(path + ".material", listing.material());
      yaml.set(path + ".amount", listing.amount());
      yaml.set(path + ".price", listing.price() == null ? null : listing.price().toPlainString());
      yaml.set(path + ".currency", listing.currency());
      yaml.set(path + ".created-at", listing.createdAtMillis());
      yaml.set(path + ".custom-name", listing.customName());
      yaml.set(path + ".item-data", listing.itemData());
      yaml.set(path + ".active", listing.active());
      yaml.set(path + ".expires-at", listing.expiresAtMillis());
    }
    for (Map.Entry<UUID, MarketLocation> entry : marketLocations.entrySet()) {
      String path = "market-locations." + entry.getKey();
      MarketLocation location = entry.getValue();
      yaml.set(path + ".world-id", location.worldId().toString());
      yaml.set(path + ".world-name", location.worldName());
      yaml.set(path + ".x", location.x());
      yaml.set(path + ".y", location.y());
      yaml.set(path + ".z", location.z());
    }
    try {
      yaml.save(file);
    } catch (IOException exception) {
      logger.severe("Could not save trades.yml: " + exception.getMessage());
    }
  }
}
