package de.semiclaim.listener;

import de.semiclaim.SemiClaim;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDispenseArmorEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

/** Disables wearing Elytras and gliding when the server feature switch is off. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The plugin reference is an internal service dependency.")
public final class ElytraListener implements Listener {

  private final SemiClaim plugin;

  /** Creates the Elytra rules listener. */
  public ElytraListener(SemiClaim plugin) {
    this.plugin = plugin;
  }

  /** Blocks attempts to start gliding when Elytras are disabled. */
  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void onToggleGlide(EntityToggleGlideEvent event) {
    if (!isEnabled() && event.getEntity() instanceof Player && event.isGliding()) {
      event.setCancelled(true);
    }
  }

  /** Prevents Elytras from being placed into armor slots. */
  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void onInventoryClick(InventoryClickEvent event) {
    if (isEnabled() || !(event.getWhoClicked() instanceof Player player)) {
      return;
    }
    if (event.getSlotType() == InventoryType.SlotType.ARMOR
        && (isElytra(event.getCursor()) || hotbarSwapWouldEquipElytra(event, player))) {
      event.setCancelled(true);
      return;
    }
    if (event.getView().getType() == InventoryType.CRAFTING
        && event.getAction() == InventoryAction.MOVE_TO_OTHER_INVENTORY
        && isElytra(event.getCurrentItem())) {
      event.setCancelled(true);
    }
  }

  /** Prevents inventory drags from placing Elytras into armor slots. */
  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void onInventoryDrag(InventoryDragEvent event) {
    if (isEnabled() || !isElytra(event.getOldCursor())) {
      return;
    }
    InventoryView view = event.getView();
    if (event.getRawSlots().stream()
        .anyMatch(rawSlot -> view.getSlotType(rawSlot) == InventoryType.SlotType.ARMOR)) {
      event.setCancelled(true);
    }
  }

  /** Prevents right-click equipping an Elytra from a hand. */
  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void onInteract(PlayerInteractEvent event) {
    Action action = event.getAction();
    if (!isEnabled() && isElytra(event.getItem())
        && (action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK)) {
      event.setCancelled(true);
    }
  }

  /** Prevents dispensers from equipping Elytras on players. */
  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void onArmorDispense(BlockDispenseArmorEvent event) {
    if (!isEnabled() && isElytra(event.getItem())) {
      event.setCancelled(true);
    }
  }

  private boolean hotbarSwapWouldEquipElytra(InventoryClickEvent event, Player player) {
    if (event.getClick() == ClickType.NUMBER_KEY) {
      int button = event.getHotbarButton();
      PlayerInventory inventory = player.getInventory();
      return button >= 0 && isElytra(inventory.getItem(button));
    }
    return event.getClick() == ClickType.SWAP_OFFHAND
        && isElytra(player.getInventory().getItemInOffHand());
  }

  private boolean isEnabled() {
    return plugin.getConfig().getBoolean("elytra.enabled", false);
  }

  private boolean isElytra(ItemStack item) {
    return item != null && item.getType() == Material.ELYTRA;
  }
}
