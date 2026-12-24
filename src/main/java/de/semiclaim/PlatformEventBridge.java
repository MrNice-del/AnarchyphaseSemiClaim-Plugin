package de.semiclaim;

import de.semiclaim.listener.ClaimListener;
import de.semiclaim.service.HomeService;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.Plugin;

/** Registers optional Paper event hooks without linking Bukkit builds against Paper classes. */
public final class PlatformEventBridge {

  private static final String BEACON_EVENT =
      "com.destroystokyo.paper.event.block.BeaconEffectEvent";
  private static final String MACE_EVENT =
      "io.papermc.paper.event.entity.EntityAttemptSmashAttackEvent";
  private static final String SPAWN_EVENT =
      "com.destroystokyo.paper.event.player.PlayerSetSpawnEvent";

  private PlatformEventBridge() {
  }

  /** Registers Paper's beacon event so claim checks use the beacon's actual chunk. */
  public static boolean registerPaperBeaconEvent(Plugin plugin, ClaimListener claimListener) {
    try {
      Class<?> eventType = loadPaperEvent(plugin, BEACON_EVENT);
      Method getBlock = eventType.getMethod("getBlock");
      Method getPlayer = eventType.getMethod("getPlayer");
      Method setCancelled = eventType.getMethod("setCancelled", boolean.class);
      AtomicBoolean warned = new AtomicBoolean();
      EventExecutor executor = (ignored, event) -> {
        try {
          Block beacon = (Block) getBlock.invoke(event);
          Player player = (Player) getPlayer.invoke(event);
          if (claimListener.shouldCancelBeaconEffect(beacon, player)) {
            setCancelled.invoke(event, true);
          }
        } catch (ReflectiveOperationException | ClassCastException exception) {
          warnOnce(plugin, warned, "Could not inspect Paper's beacon effect event.", exception);
        }
      };
      return register(plugin, claimListener, eventType, EventPriority.HIGHEST, false, executor);
    } catch (ClassNotFoundException | NoSuchMethodException | LinkageError exception) {
      return false;
    }
  }

  /** Registers Paper's early mace event to preserve the pre-damage smash cancellation. */
  public static boolean registerPaperMaceEvent(Plugin plugin, Listener listener) {
    try {
      Class<?> eventType = loadPaperEvent(plugin, MACE_EVENT);
      Method getWeapon = eventType.getMethod("getWeapon");
      Method setResult = eventType.getMethod("setResult", Event.Result.class);
      AtomicBoolean warned = new AtomicBoolean();
      EventExecutor executor = (ignored, event) -> {
        if (!plugin.getConfig().getBoolean("combat.enabled", true)) {
          return;
        }
        try {
          Object weapon = getWeapon.invoke(event);
          if (weapon instanceof ItemStack item && item.getType() == Material.MACE) {
            setResult.invoke(event, Event.Result.DENY);
          }
        } catch (ReflectiveOperationException exception) {
          warnOnce(plugin, warned, "Could not inspect Paper's mace smash event.", exception);
        }
      };
      return register(plugin, listener, eventType, EventPriority.HIGHEST, true, executor);
    } catch (ClassNotFoundException | NoSuchMethodException | LinkageError exception) {
      return false;
    }
  }

  /** Registers Paper's bed-spawn event while Bukkit retains its API fallback. */
  public static boolean registerPaperSpawnEvent(Plugin plugin, HomeService homeService) {
    try {
      Class<?> eventType = loadPaperEvent(plugin, SPAWN_EVENT);
      Method getPlayer = eventType.getMethod("getPlayer");
      Method getCause = eventType.getMethod("getCause");
      Method getLocation = eventType.getMethod("getLocation");
      Method setCancelled = eventType.getMethod("setCancelled", boolean.class);
      AtomicBoolean warned = new AtomicBoolean();
      EventExecutor validate = (ignored, event) -> {
        try {
          if (!isBedSpawn(getCause.invoke(event))) {
            return;
          }
          Player player = (Player) getPlayer.invoke(event);
          org.bukkit.Location spawn = (org.bukkit.Location) getLocation.invoke(event);
          if (homeService.rejectBedSpawn(player, spawn)) {
            setCancelled.invoke(event, true);
          }
        } catch (ReflectiveOperationException | ClassCastException exception) {
          warnOnce(plugin, warned, "Could not inspect Paper's bed spawn event.", exception);
        }
      };
      EventExecutor save = (ignored, event) -> {
        try {
          if (!isBedSpawn(getCause.invoke(event))) {
            return;
          }
          homeService.saveBedSpawn((Player) getPlayer.invoke(event),
              (org.bukkit.Location) getLocation.invoke(event));
        } catch (ReflectiveOperationException | ClassCastException exception) {
          warnOnce(plugin, warned, "Could not inspect Paper's bed spawn event.", exception);
        }
      };
      boolean validationRegistered = register(plugin, homeService, eventType,
          EventPriority.HIGHEST, false, validate);
      boolean saveRegistered = register(plugin, homeService, eventType,
          EventPriority.MONITOR, true, save);
      return validationRegistered && saveRegistered;
    } catch (ClassNotFoundException | NoSuchMethodException | LinkageError exception) {
      return false;
    }
  }

  private static boolean isBedSpawn(Object cause) {
    return cause != null && cause.toString().equals("BED");
  }

  private static Class<?> loadPaperEvent(Plugin plugin, String className)
      throws ClassNotFoundException {
    return Class.forName(className, false, plugin.getClass().getClassLoader());
  }

  @SuppressWarnings("unchecked")
  private static boolean register(Plugin plugin, Listener listener, Class<?> eventType,
      EventPriority priority, boolean ignoreCancelled, EventExecutor executor) {
    if (!Event.class.isAssignableFrom(eventType)) {
      return false;
    }
    try {
      Bukkit.getPluginManager().registerEvent((Class<? extends Event>) eventType, listener,
          priority, executor, plugin, ignoreCancelled);
      return true;
    } catch (RuntimeException exception) {
      plugin.getLogger().warning("Could not register optional Paper event "
          + eventType.getName() + ": " + exception.getMessage());
      return false;
    }
  }

  private static void warnOnce(Plugin plugin, AtomicBoolean warned, String message,
      Exception exception) {
    if (warned.compareAndSet(false, true)) {
      plugin.getLogger().warning(message + " " + exception.getMessage());
    }
  }
}
