package de.semiclaim.service;

import de.semiclaim.ClaimMessages;
import de.semiclaim.SemiClaim;
import de.semiclaim.model.Claim;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntitySnapshot;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Horse;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SpawnEggMeta;
import org.bukkit.persistence.PersistentDataType;

/** Stores a player-owned horse inside a reusable, craftable saddle item. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "Plugin services are internal dependencies.")
public final class PortableStableService implements Listener {

  private final SemiClaim plugin;
  private final ClaimService claims;
  private final ClaimMessages messages;
  private final HorseArmorService horseArmor;
  private final CombatTagService combatTags;
  private final NamespacedKey itemKey;
  private final NamespacedKey filledKey;
  private final NamespacedKey snapshotKey;
  private final NamespacedKey recipeKey;

  /** Creates the portable stable item and registers its crafting recipe. */
  public PortableStableService(SemiClaim plugin, ClaimService claims, ClaimMessages messages,
      HorseArmorService horseArmor, CombatTagService combatTags) {
    this.plugin = plugin;
    this.claims = claims;
    this.messages = messages;
    this.horseArmor = horseArmor;
    this.combatTags = combatTags;
    this.itemKey = new NamespacedKey(plugin, "portable_stable");
    this.filledKey = new NamespacedKey(plugin, "portable_stable_filled");
    this.snapshotKey = new NamespacedKey(plugin, "portable_stable_snapshot");
    this.recipeKey = new NamespacedKey(plugin, "portable_stable_recipe");
    registerRecipe();
  }

  /** Stores a horse when its owner uses a portable stable on it. */
  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void onHorseInteract(PlayerInteractEntityEvent event) {
    if (!(event.getRightClicked() instanceof Horse horse)) {
      return;
    }
    Player player = event.getPlayer();
    ItemStack held = getHeld(player, event.getHand());
    if (!isStable(held)) {
      return;
    }
    event.setCancelled(true);
    if (combatTags.isTagged(player)) {
      messages.send(player, "combat-tagged");
      messages.failure(player);
      return;
    }
    if (hasSnapshot(held)) {
      messages.send(player, "stable-already-filled");
      return;
    }
    if (!canAccess(player, horse.getLocation())) {
      messages.send(player, "stable-claim-denied");
      messages.failure(player);
      return;
    }
    if (!horse.isTamed() || !player.getUniqueId().equals(horse.getOwnerUniqueId())) {
      messages.send(player, "stable-own-horse-only");
      messages.failure(player);
      return;
    }
    EntitySnapshot snapshot = horse.createSnapshot();
    if (snapshot == null || snapshot.getEntityType() != EntityType.HORSE) {
      messages.send(player, "stable-store-failed");
      messages.failure(player);
      return;
    }
    ItemStack filled = createFilledStable(snapshot);
    setHeld(player, event.getHand(), filled);
    horse.remove();
    messages.send(player, "stable-stored");
    messages.success(player);
  }

  /** Deploys a stored horse on a suitable block while respecting claim ownership. */
  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void onBlockInteract(PlayerInteractEvent event) {
    if (event.getAction() != Action.RIGHT_CLICK_BLOCK) {
      return;
    }
    Player player = event.getPlayer();
    EquipmentSlot hand = event.getHand();
    ItemStack held = getHeld(player, hand);
    if (!isStable(held)) {
      return;
    }
    event.setCancelled(true);
    if (combatTags.isTagged(player)) {
      messages.send(player, "combat-tagged");
      messages.failure(player);
      return;
    }
    EntitySnapshot snapshot = getSnapshot(held);
    if (snapshot == null || snapshot.getEntityType() != EntityType.HORSE) {
      messages.send(player, "stable-empty");
      return;
    }
    Block clicked = event.getClickedBlock();
    if (clicked == null || event.getBlockFace() == null) {
      return;
    }
    Block targetBlock = clicked.getRelative(event.getBlockFace());
    if (!hasSpawnSpace(targetBlock)) {
      messages.send(player, "stable-no-space");
      messages.failure(player);
      return;
    }
    org.bukkit.Location target = targetBlock.getLocation().add(0.5, 0.0, 0.5);
    target.setYaw(player.getLocation().getYaw());
    if (!canAccess(player, target)) {
      messages.send(player, "stable-claim-denied");
      messages.failure(player);
      return;
    }
    Entity spawned;
    try {
      spawned = snapshot.createEntity(target);
    } catch (RuntimeException exception) {
      plugin.getLogger().warning("Could not deploy a stored horse: " + exception.getMessage());
      messages.send(player, "stable-store-failed");
      messages.failure(player);
      return;
    }
    if (!(spawned instanceof Horse horse)) {
      if (spawned != null) {
        spawned.remove();
      }
      messages.send(player, "stable-store-failed");
      messages.failure(player);
      return;
    }
    horseArmor.refreshHorse(horse);
    setHeld(player, hand, createStable());
    messages.send(player, "stable-deployed");
    messages.success(player);
  }

  private void registerRecipe() {
    Bukkit.removeRecipe(recipeKey);
    ShapedRecipe recipe = new ShapedRecipe(recipeKey, createStable());
    recipe.shape("DDD", "DSD", "DDD");
    recipe.setIngredient('D', Material.DIAMOND);
    recipe.setIngredient('S', Material.SADDLE);
    Bukkit.addRecipe(recipe);
  }

  private ItemStack createStable() {
    ItemStack stable = new ItemStack(Material.SADDLE);
    ItemMeta meta = Objects.requireNonNull(stable.getItemMeta());
    meta.setMaxStackSize(1);
    meta.setEnchantmentGlintOverride(true);
    meta.setDisplayName(de.semiclaim.PlatformText.legacy(
        Component.text("Portable Stable", NamedTextColor.AQUA)));
    meta.setLore(de.semiclaim.PlatformText.legacy(java.util.List.of(
        Component.text("Empty", NamedTextColor.GRAY),
        Component.text("Right-click a horse to store it", NamedTextColor.DARK_GRAY))));
    meta.getPersistentDataContainer().set(itemKey, PersistentDataType.BYTE, (byte) 1);
    if (!stable.setItemMeta(meta)) {
      throw new IllegalStateException("Portable Stable item metadata was rejected");
    }
    return stable;
  }

  private ItemStack createFilledStable(EntitySnapshot snapshot) {
    ItemStack stable = new ItemStack(Material.SADDLE);
    ItemMeta meta = Objects.requireNonNull(stable.getItemMeta());
    meta.setMaxStackSize(1);
    meta.setEnchantmentGlintOverride(true);
    meta.setDisplayName(de.semiclaim.PlatformText.legacy(
        Component.text("Portable Stable", NamedTextColor.AQUA)));
    meta.setLore(de.semiclaim.PlatformText.legacy(java.util.List.of(
        Component.text("Contains a stored horse", NamedTextColor.GREEN),
        Component.text("Right-click the ground to release it.", NamedTextColor.GRAY))));
    meta.getPersistentDataContainer().set(itemKey, PersistentDataType.BYTE, (byte) 1);
    meta.getPersistentDataContainer().set(filledKey, PersistentDataType.BYTE, (byte) 1);
    meta.getPersistentDataContainer().set(snapshotKey, PersistentDataType.STRING,
        snapshot.getAsString());
    if (!stable.setItemMeta(meta)) {
      throw new IllegalStateException("Portable Stable item metadata was rejected");
    }
    return stable;
  }

  private ItemStack getHeld(Player player, EquipmentSlot hand) {
    return hand == EquipmentSlot.OFF_HAND ? player.getInventory().getItemInOffHand()
        : player.getInventory().getItemInMainHand();
  }

  private void setHeld(Player player, EquipmentSlot hand, ItemStack item) {
    if (hand == EquipmentSlot.OFF_HAND) {
      player.getInventory().setItemInOffHand(item);
    } else {
      player.getInventory().setItemInMainHand(item);
    }
  }

  private boolean isStable(ItemStack item) {
    if (item == null || (item.getType() != Material.SADDLE
        && item.getType() != Material.HORSE_SPAWN_EGG) || !item.hasItemMeta()) {
      return false;
    }
    return item.getItemMeta().getPersistentDataContainer().has(itemKey, PersistentDataType.BYTE);
  }

  private boolean hasSnapshot(ItemStack item) {
    return item != null && item.hasItemMeta()
        && item.getItemMeta().getPersistentDataContainer().has(filledKey, PersistentDataType.BYTE);
  }

  private EntitySnapshot getSnapshot(ItemStack item) {
    if (!hasSnapshot(item)) {
      return null;
    }
    ItemMeta meta = item.getItemMeta();
    if (meta instanceof SpawnEggMeta legacyMeta) {
      return legacyMeta.getSpawnedEntity();
    }
    String serializedSnapshot = meta.getPersistentDataContainer().get(snapshotKey,
        PersistentDataType.STRING);
    if (serializedSnapshot == null || serializedSnapshot.isBlank()) {
      return null;
    }
    try {
      return Bukkit.getEntityFactory().createEntitySnapshot(serializedSnapshot);
    } catch (IllegalArgumentException exception) {
      plugin.getLogger().warning("Could not read a stored horse snapshot: "
          + exception.getMessage());
      return null;
    }
  }

  private boolean canAccess(Player player, org.bukkit.Location location) {
    Claim claim = claims.getAt(location);
    return claim == null || player.hasPermission("semiclaim.admin")
        || claims.isOwnerOrTrusted(claim, player.getUniqueId());
  }

  private boolean hasSpawnSpace(Block feet) {
    Block head = feet.getRelative(0, 1, 0);
    Block support = feet.getRelative(0, -1, 0);
    return feet.isPassable() && head.isPassable() && !feet.isLiquid() && !head.isLiquid()
        && support.getType().isSolid() && !support.isLiquid();
  }
}
