package de.semiclaim.listener;

import de.semiclaim.SemiClaim;
import de.semiclaim.ServerTasks;
import de.semiclaim.menu.AdminMenu;
import de.semiclaim.menu.ClaimMenu;
import de.semiclaim.menu.ServerInfoMenu;
import de.semiclaim.menu.TradeMenu;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerLocaleChangeEvent;

/** Refreshes open SemiClaim menus when a client changes its locale. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The plugin services and menus are internal dependencies.")
public final class ClientLocaleListener implements Listener {

  private final SemiClaim plugin;
  private final ClaimMenu claims;
  private final TradeMenu trades;
  private final ServerInfoMenu serverInfo;
  private final AdminMenu admin;

  /** Creates the locale listener for all bilingual SemiClaim menus. */
  public ClientLocaleListener(SemiClaim plugin, ClaimMenu claims,
      TradeMenu trades, ServerInfoMenu serverInfo, AdminMenu admin) {
    this.plugin = plugin;
    this.claims = claims;
    this.trades = trades;
    this.serverInfo = serverInfo;
    this.admin = admin;
  }

  /** Redraws any open SemiClaim view after the locale update has been applied. */
  @EventHandler(priority = EventPriority.MONITOR)
  public void onLocaleChange(PlayerLocaleChangeEvent event) {
    Player player = event.getPlayer();
    if (plugin.getStore().hasLanguage(player.getUniqueId())) {
      return;
    }
    ServerTasks.runForEntity(plugin, player, () -> {
      if (!player.isOnline() || plugin.getStore().hasLanguage(player.getUniqueId())) {
        return;
      }
      claims.refreshLocale(player);
      trades.refreshLocale(player);
      serverInfo.refreshLocale(player);
      admin.refreshLocale(player);
    }, null);
  }

}
