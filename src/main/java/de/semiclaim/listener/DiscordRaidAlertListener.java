package de.semiclaim.listener;

import de.semiclaim.model.Claim;
import de.semiclaim.model.ClaimChunk;
import de.semiclaim.service.ClaimService;
import de.semiclaim.service.DiscordBridgeService;
import de.semiclaim.service.RaidService;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;

/** Observes completed, authorized raid block breaks for the optional Discord bridge. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The listener intentionally retains injected service collaborators.")
public final class DiscordRaidAlertListener implements Listener {
  private final ClaimService claims;
  private final RaidService raids;
  private final DiscordBridgeService discord;

  /** Creates the raid alert listener. */
  public DiscordRaidAlertListener(ClaimService claims, RaidService raids,
      DiscordBridgeService discord) {
    this.claims = claims;
    this.raids = raids;
    this.discord = discord;
  }

  /** Sends the alert after every protection and break-chance listener has finished. */
  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void onSuccessfulRaidBlockBreak(BlockBreakEvent event) {
    Player raider = event.getPlayer();
    if (raider.isOp() || raider.hasPermission("semiclaim.admin")) {
      return;
    }
    if (!raids.isRaidActive() || !raids.isInRaidMode(raider)) {
      return;
    }
    Claim claim = claims.getAt(event.getBlock().getLocation());
    if (claim == null) {
      return;
    }
    ClaimChunk chunk = claims.getChunkAt(event.getBlock().getWorld(),
        event.getBlock().getX() >> 4, event.getBlock().getZ() >> 4);
    if (chunk == null || claims.hasAccess(claim, chunk, raider.getUniqueId())
        || chunk.getWorkstationTrusted().contains(raider.getUniqueId())) {
      return;
    }
    discord.notifyRaidBreak(claim);
    if (discord.hasAlertedClaim(claim.getId())) {
      raids.clearRaidAlertActionBars(claim);
    }
  }
}
