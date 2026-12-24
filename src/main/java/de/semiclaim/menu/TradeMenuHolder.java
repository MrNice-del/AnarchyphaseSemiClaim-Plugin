package de.semiclaim.menu;

import de.semiclaim.model.TradeListing;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.List;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/** Identifies a trade-market view and its current filters. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP",
    justification = "Bukkit requires the holder to retain its associated inventory.")
public final class TradeMenuHolder implements InventoryHolder {

  /** The public market or the player's private advertisement profile. */
  public enum View {
    MARKET,
    FILTERS,
    PROFILE,
    MANAGE
  }

  /** Public trade board sort options. */
  public enum SortMode {
    NEWEST,
    PRICE,
    HIGHEST_AMOUNT,
    OLDEST
  }

  private final View view;
  private final TradeListing.Type category;
  private final int page;
  private final String query;
  private final boolean onlineOnly;
  private final SortMode sortMode;
  private final String currency;
  private List<Long> visibleListingIds = List.of();
  private long managedListingId;
  private Inventory inventory;

  /** Creates a paginated market or profile view. */
  public TradeMenuHolder(View view, TradeListing.Type category, int page, String query,
      boolean onlineOnly, boolean newestFirst, String currency) {
    this(view, category, page, query, onlineOnly,
        newestFirst ? SortMode.NEWEST : SortMode.OLDEST, currency);
  }

  /** Creates a market/filter view with its selected sort mode. */
  public TradeMenuHolder(View view, TradeListing.Type category, int page, String query,
      boolean onlineOnly, SortMode sortMode, String currency) {
    this.view = view;
    this.category = category;
    this.page = page;
    this.query = query;
    this.onlineOnly = onlineOnly;
    this.sortMode = sortMode;
    this.currency = currency;
  }

  public View getView() {
    return view;
  }

  public TradeListing.Type getCategory() {
    return category;
  }

  public int getPage() {
    return page;
  }

  public String getQuery() {
    return query;
  }

  public boolean isOnlineOnly() {
    return onlineOnly;
  }

  public boolean isNewestFirst() {
    return sortMode == SortMode.NEWEST;
  }

  public SortMode getSortMode() {
    return sortMode;
  }

  public String getCurrency() {
    return currency;
  }

  public long getManagedListingId() {
    return managedListingId;
  }

  public void setManagedListingId(long managedListingId) {
    this.managedListingId = managedListingId;
  }

  /** Stores the listing IDs shown in the current page, preserving click targets if data changes. */
  public void setVisibleListingIds(List<Long> listingIds) {
    visibleListingIds = List.copyOf(listingIds);
  }

  /** Returns the stable listing ID displayed at a page slot, if any. */
  public Long getVisibleListingId(int slot) {
    return slot >= 0 && slot < visibleListingIds.size() ? visibleListingIds.get(slot) : null;
  }

  public void setInventory(Inventory inventory) {
    this.inventory = inventory;
  }

  @Override
  public Inventory getInventory() {
    return inventory;
  }
}
