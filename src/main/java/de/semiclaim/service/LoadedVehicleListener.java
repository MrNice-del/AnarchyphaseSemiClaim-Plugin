package de.semiclaim.service;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Horse;
import org.bukkit.entity.Minecart;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;

/** Restores vehicle attributes using a single snapshot of each loaded chunk. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The plugin owns both vehicle services.")
public final class LoadedVehicleListener implements Listener {

  private final HorseArmorService horses;
  private final MinecartSpeedService minecarts;

  /** Shares the existing services that update loaded horses and minecarts. */
  public LoadedVehicleListener(HorseArmorService horses, MinecartSpeedService minecarts) {
    this.horses = horses;
    this.minecarts = minecarts;
  }

  /** Reapplies modifiers immediately, on the same event as the individual listeners. */
  @EventHandler
  public void onChunkLoad(ChunkLoadEvent event) {
    for (Entity entity : event.getChunk().getEntities()) {
      if (entity instanceof Minecart minecart) {
        minecarts.updateSpeed(minecart, false);
      } else if (entity instanceof Horse horse) {
        horses.refresh(horse);
      }
    }
  }
}
