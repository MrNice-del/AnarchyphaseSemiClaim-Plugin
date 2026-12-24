package de.semiclaim.service;

import de.semiclaim.SemiClaim;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.bukkit.entity.Minecart;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.event.vehicle.VehicleExitEvent;

/** Raises the speed cap only while a minecart is directly carrying a player. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The plugin reference is an internal service dependency.")
public final class MinecartSpeedService implements Listener {

  private static final double VANILLA_MAX_SPEED = 0.4;
  private final SemiClaim plugin;

  /** Creates the minecart speed listener. */
  public MinecartSpeedService(SemiClaim plugin) {
    this.plugin = plugin;
  }

  /** Raises the speed cap when a player enters a minecart. */
  @EventHandler
  public void onVehicleEnter(VehicleEnterEvent event) {
    if (event.getVehicle() instanceof Minecart minecart) {
      updateSpeed(minecart, false);
    }
  }

  /** Restores the vanilla cap when the player exits. */
  @EventHandler
  public void onVehicleExit(VehicleExitEvent event) {
    if (event.getVehicle() instanceof Minecart minecart) {
      updateSpeed(minecart, event.getExited() instanceof Player
          && minecart.getPassengers().stream().filter(Player.class::isInstance).count() <= 1);
    }
  }

  void updateSpeed(Minecart minecart, boolean forceVanilla) {
    boolean playerRidden = minecart.getPassengers().stream().anyMatch(Player.class::isInstance);
    if (playerRidden && !forceVanilla && plugin.isRaidPhaseActive()) {
      double configured = plugin.getConfig().getDouble("minecart.player-max-speed", 1.2);
      minecart.setMaxSpeed(Math.max(VANILLA_MAX_SPEED, configured));
    } else {
      minecart.setMaxSpeed(VANILLA_MAX_SPEED);
    }
  }

  /** Reapplies the phase-specific cap to a player currently riding this minecart. */
  public void refreshPlayer(Player player) {
    if (player.getVehicle() instanceof Minecart minecart) {
      updateSpeed(minecart, false);
    }
  }
}
