package de.semiclaim.service;

import de.semiclaim.SemiClaim;
import de.semiclaim.ServerTasks;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Horse;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/** Adds configurable protection and a small movement bonus while horses wear armor. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The plugin reference is an internal service dependency.")
public final class HorseArmorService implements Listener {

  private final SemiClaim plugin;
  private final NamespacedKey speedKey;

  /** Creates the horse armor listener and its stable attribute key. */
  public HorseArmorService(SemiClaim plugin) {
    this.plugin = plugin;
    this.speedKey = new NamespacedKey(plugin, "horse_armor_speed");
  }

  /** Reduces incoming horse damage when armor is equipped. */
  @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST, ignoreCancelled = true)
  public void onDamage(EntityDamageEvent event) {
    if (event.getEntity() instanceof Horse horse
        && plugin.getConfig().getBoolean("horse-armor.enabled", true)) {
      ItemStack armor = horse.getInventory().getArmor();
      if (armor != null && !armor.getType().isAir()) {
        event.setDamage(event.getDamage() * (1.0 - armorReduction(armor)));
      }
    }
  }

  /** Refreshes the speed bonus after a player changes horse equipment. */
  @EventHandler
  public void onHorseInteract(PlayerInteractEntityEvent event) {
    if (event.getRightClicked() instanceof Horse horse) {
      scheduleRefresh(horse);
    }
  }

  /** Refreshes the speed bonus after horse inventory clicks. */
  @EventHandler
  public void onInventoryClick(InventoryClickEvent event) {
    refreshInventoryHorse(event.getView().getTopInventory().getHolder());
  }

  /** Refreshes the speed bonus after horse inventory drags. */
  @EventHandler
  public void onInventoryDrag(InventoryDragEvent event) {
    refreshInventoryHorse(event.getView().getTopInventory().getHolder());
  }

  /** Applies the speed modifier to newly spawned horses. */
  @EventHandler
  public void onHorseSpawn(CreatureSpawnEvent event) {
    if (event.getEntity() instanceof Horse horse) {
      scheduleRefresh(horse);
    }
  }

  /** Removes temporary speed modifiers when the plugin disables. */
  public void clearModifiers() {
    for (org.bukkit.World world : Bukkit.getWorlds()) {
      for (Entity entity : world.getEntities()) {
        if (entity instanceof Horse horse) {
          AttributeInstance speed = horse.getAttribute(Attribute.MOVEMENT_SPEED);
          if (speed != null) {
            speed.removeModifier(speedKey);
          }
        }
      }
    }
  }

  /** Refreshes already-loaded horses after SemiClaim starts. */
  public void refreshLoadedHorses() {
    for (org.bukkit.World world : Bukkit.getWorlds()) {
      for (Entity entity : world.getEntities()) {
        if (entity instanceof Horse horse) {
          refresh(horse);
        }
      }
    }
  }

  /** Refreshes one horse after a state restore or equipment change. */
  public void refreshHorse(Horse horse) {
    scheduleRefresh(horse);
  }

  private void refreshInventoryHorse(InventoryHolder holder) {
    if (holder instanceof Horse horse) {
      scheduleRefresh(horse);
    }
  }

  private void scheduleRefresh(Horse horse) {
    ServerTasks.runForEntity(plugin, horse, () -> {
      if (horse.isValid()) {
        refresh(horse);
      }
    }, null);
  }

  void refresh(Horse horse) {
    AttributeInstance speed = horse.getAttribute(Attribute.MOVEMENT_SPEED);
    if (speed == null) {
      return;
    }
    speed.removeModifier(speedKey);
    double bonus = Math.max(0.0, plugin.getConfig().getDouble("horse-armor.speed-bonus", 0.10));
    if (plugin.getConfig().getBoolean("horse-armor.enabled", true)
        && hasArmor(horse) && bonus > 0.0) {
      speed.addTransientModifier(new AttributeModifier(speedKey, bonus,
          AttributeModifier.Operation.ADD_SCALAR));
    }
  }

  private boolean hasArmor(Horse horse) {
    ItemStack armor = horse.getInventory().getArmor();
    return armor != null && !armor.getType().isAir();
  }

  private double armorReduction(ItemStack armor) {
    if (armor == null) {
      return 0.0;
    }
    String type = armor.getType().getKey().getKey().toLowerCase(java.util.Locale.ROOT);
    String tier;
    if (type.contains("leather")) {
      tier = "leather";
    } else if (type.contains("copper")) {
      tier = "copper";
    } else if (type.contains("iron")) {
      tier = "iron";
    } else if (type.contains("gold")) {
      tier = "gold";
    } else if (type.contains("diamond")) {
      tier = "diamond";
    } else if (type.contains("netherite")) {
      tier = "netherite";
    } else {
      return 0.0;
    }
    return Math.max(0.0, Math.min(0.95,
        plugin.getConfig().getDouble("horse-armor.damage-reduction." + tier, 0.0)));
  }
}
