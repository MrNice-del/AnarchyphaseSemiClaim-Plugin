package de.semiclaim.service;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

/** Keeps player Nether portal coordinates at a one-to-one Overworld scale. */
public final class NetherOneToOneService implements Listener {

  private static final int PORTAL_SEARCH_RADIUS = 4;
  private static final int PORTAL_CREATION_RADIUS = 0;

  /** Replaces vanilla's 8:1 coordinate conversion for Overworld-Nether portals. */
  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void onPortal(PlayerPortalEvent event) {
    if (event.getCause() != PlayerTeleportEvent.TeleportCause.NETHER_PORTAL) {
      return;
    }
    Location from = event.getFrom();
    Location destination = event.getTo();
    if (destination == null || from.getWorld() == null || destination.getWorld() == null) {
      return;
    }

    World.Environment source = from.getWorld().getEnvironment();
    World.Environment target = destination.getWorld().getEnvironment();
    boolean overworldToNether = source == World.Environment.NORMAL
        && target == World.Environment.NETHER;
    boolean netherToOverworld = source == World.Environment.NETHER
        && target == World.Environment.NORMAL;
    if (!overworldToNether && !netherToOverworld) {
      return;
    }

    Location oneToOne = destination.clone();
    oneToOne.setX(from.getX());
    oneToOne.setZ(from.getZ());
    event.setTo(oneToOne);
    // Keep portal lookup local so a distant, unrelated portal cannot break the 1:1 mapping.
    // Exact creation coordinates and a small lookup radius keep the pair stable on return trips.
    event.setSearchRadius(PORTAL_SEARCH_RADIUS);
    event.setCreationRadius(PORTAL_CREATION_RADIUS);
  }
}
