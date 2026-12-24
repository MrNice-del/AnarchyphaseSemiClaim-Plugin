package de.semiclaim.menu;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.Map;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/** Marks the Bukkit fallback guide inventory and maps its button slots to guide routes. */
public final class ServerInfoHolder implements InventoryHolder {

  private final Map<Integer, String> routes;
  private Inventory inventory;

  /** Creates a guide inventory holder with its clickable routes. */
  public ServerInfoHolder(Map<Integer, String> routes) {
    this.routes = Map.copyOf(routes);
  }

  /** Returns the route assigned to an inventory slot, or null for a decorative slot. */
  public String routeAt(int slot) {
    return routes.get(slot);
  }

  /** Assigns the inventory after Bukkit creates it with this holder. */
  @SuppressFBWarnings(value = "EI_EXPOSE_REP2",
      justification = "The inventory is constructed and consumed only by ServerInfoMenu.")
  public void setInventory(Inventory inventory) {
    this.inventory = inventory;
  }

  @Override
  @SuppressFBWarnings(value = "EI_EXPOSE_REP",
      justification = "Bukkit requires the holder to return its associated inventory.")
  public Inventory getInventory() {
    return inventory;
  }
}