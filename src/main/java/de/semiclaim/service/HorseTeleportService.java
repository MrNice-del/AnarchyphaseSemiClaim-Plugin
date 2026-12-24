package de.semiclaim.service;

import de.semiclaim.ServerTasks;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Location;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/** Teleports a mounted horse together with its player on region-threaded servers. */
public final class HorseTeleportService {

  private HorseTeleportService() {
  }

  /** Moves a player's horse and rider together, or teleports the player normally if unmounted. */
  public static CompletableFuture<Boolean> teleport(Player player, Location destination,
      Plugin plugin) {
    if (!(player.getVehicle() instanceof AbstractHorse horse) || !horse.isValid()) {
      return ServerTasks.teleportAsync(player, destination.clone(), plugin);
    }

    Location target = destination.clone();
    player.leaveVehicle();
    CompletableFuture<Boolean> result = new CompletableFuture<>();
    ServerTasks.teleportAsync(horse, target.clone(), plugin)
        .whenComplete((horseMoved, horseError) -> {
          if (horseError != null || !Boolean.TRUE.equals(horseMoved)) {
            result.complete(false);
            return;
          }
          ServerTasks.teleportAsync(player, target.clone(), plugin)
              .whenComplete((playerMoved, playerError) -> {
                if (playerError != null || !Boolean.TRUE.equals(playerMoved)) {
                  result.complete(false);
                  return;
                }
                ServerTasks.runForEntity(plugin, horse, () -> {
                  if (horse.isValid() && player.isOnline()) {
                    result.complete(horse.addPassenger(player));
                  } else {
                    result.complete(false);
                  }
                }, () -> result.complete(false));
              });
        });
    return result;
  }
}
