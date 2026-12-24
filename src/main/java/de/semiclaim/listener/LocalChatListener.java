package de.semiclaim.listener;

import de.semiclaim.SemiClaim;
import de.semiclaim.ServerTasks;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

/** Limits public chat and join or leave announcements to players in the same local area. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The listener intentionally retains its owning plugin instance.")
public final class LocalChatListener implements Listener {

  private static final int MAX_RADIUS = 100_000;

  private final SemiClaim plugin;
  private final boolean flectoneEnabled;
  private final Map<UUID, PlayerState> players = new ConcurrentHashMap<>();
  private final Map<UUID, String> kickMessages = new ConcurrentHashMap<>();
  private final long radiusSquared;

  /** Creates the local chat listener using the configured block radius. */
  public LocalChatListener(SemiClaim plugin) {
    this.plugin = plugin;
    flectoneEnabled = plugin.getServer().getPluginManager().isPluginEnabled("FlectonePulse");
    int radius = Math.max(0, Math.min(MAX_RADIUS,
        plugin.getConfig().getInt("chat.local-radius-blocks", 128)));
    radiusSquared = (long) radius * radius;
  }

  /** Keeps chat recipients local and labels each message as local chat. */
  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void onChat(AsyncPlayerChatEvent event) {
    UUID senderId = event.getPlayer().getUniqueId();
    PlayerState sender = players.get(senderId);
    if (!flectoneEnabled) {
      event.setFormat(ChatColor.GRAY + "[Local] " + ChatColor.RESET + "%1$s"
          + ChatColor.GRAY + ": " + ChatColor.RESET + "%2$s");
    }
    Iterator<Player> viewers = event.getRecipients().iterator();
    while (viewers.hasNext()) {
      Player recipient = viewers.next();
      UUID recipientId = recipient.getUniqueId();
      PlayerState recipientState = players.get(recipientId);
      if (sender == null || recipientState == null
          || !isNearby(sender.position(), recipientState.position())) {
        if (!senderId.equals(recipientId)) {
          viewers.remove();
        }
      }
    }
  }

  /** Stores the joining player's position and locally relays the normal join message. */
  @EventHandler(priority = EventPriority.HIGHEST)
  public void onJoin(PlayerJoinEvent event) {
    Player player = event.getPlayer();
    PlayerState state = stateAt(player, player.getLocation());
    players.put(player.getUniqueId(), state);
    String message = event.getJoinMessage();
    event.setJoinMessage(null);
    if (message != null) {
      broadcastNearby(state.position(), null, message);
    }
  }

  /** Updates the cached position only when the player changes block or world. */
  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void onMove(PlayerMoveEvent event) {
    Location to = event.getTo();
    if (to == null || to.getWorld() == null) {
      return;
    }
    Player player = event.getPlayer();
    UUID playerId = player.getUniqueId();
    PlayerState current = players.get(playerId);
    World world = to.getWorld();
    Position currentPosition = current == null ? null : current.position();
    if (currentPosition == null || !currentPosition.worldId().equals(world.getUID())
        || currentPosition.x() != to.getBlockX()
        || currentPosition.y() != to.getBlockY()
        || currentPosition.z() != to.getBlockZ()) {
      players.put(playerId, stateAt(player, to));
    }
  }

  /** Refreshes the cached position at the destination selected for a respawn. */
  @EventHandler(priority = EventPriority.MONITOR)
  public void onRespawn(PlayerRespawnEvent event) {
    Player player = event.getPlayer();
    players.put(player.getUniqueId(), stateAt(player, event.getRespawnLocation()));
  }

  /** Captures kick announcements for local delivery when the resulting quit event fires. */
  @EventHandler(priority = EventPriority.HIGHEST)
  public void onKick(PlayerKickEvent event) {
    String message = event.getLeaveMessage();
    if (message == null) {
      return;
    }
    event.setLeaveMessage(null);
    kickMessages.put(event.getPlayer().getUniqueId(), message);
  }

  /** Removes a cancelled kick's pending local announcement. */
  @EventHandler(priority = EventPriority.MONITOR)
  public void onKickMonitor(PlayerKickEvent event) {
    if (event.isCancelled()) {
      kickMessages.remove(event.getPlayer().getUniqueId());
    }
  }

  /** Relays the normal leave message locally and removes the player's cached position. */
  @EventHandler(priority = EventPriority.HIGHEST)
  public void onQuit(PlayerQuitEvent event) {
    Player player = event.getPlayer();
    UUID playerId = player.getUniqueId();
    String message = kickMessages.remove(playerId);
    if (message == null) {
      message = event.getQuitMessage();
    }
    event.setQuitMessage(null);
    PlayerState state = players.remove(playerId);
    if (message != null && state != null) {
      broadcastNearby(state.position(), playerId, message);
    }
  }

  /** Sends death announcements only to players within the configured local-chat radius. */
  @EventHandler(priority = EventPriority.HIGHEST)
  public void onDeath(PlayerDeathEvent event) {
    String message = event.getDeathMessage();
    if (message == null) {
      return;
    }
    event.setDeathMessage(null);
    Player player = event.getEntity();
    PlayerState state = players.getOrDefault(player.getUniqueId(),
        stateAt(player, player.getLocation()));
    broadcastNearby(state.position(), null, message);
  }

  private PlayerState stateAt(Player player, Location location) {
    World world = location.getWorld();
    return new PlayerState(player, new Position(world.getUID(),
        location.getBlockX(), location.getBlockY(), location.getBlockZ()));
  }

  private void broadcastNearby(Position origin, UUID excludedPlayer, String message) {
    for (Map.Entry<UUID, PlayerState> entry : players.entrySet()) {
      if ((excludedPlayer != null && entry.getKey().equals(excludedPlayer))
          || !isNearby(origin, entry.getValue().position())) {
        continue;
      }
      Player recipient = entry.getValue().player();
      ServerTasks.runForEntity(plugin, recipient, () -> {
        if (recipient.isOnline()) {
          recipient.sendMessage(message);
        }
      }, () -> { });
    }
  }

  private boolean isNearby(Position first, Position second) {
    if (!first.worldId().equals(second.worldId())) {
      return false;
    }
    long dx = (long) first.x() - second.x();
    long dy = (long) first.y() - second.y();
    long dz = (long) first.z() - second.z();
    return dx * dx + dy * dy + dz * dz <= radiusSquared;
  }

  private record Position(UUID worldId, int x, int y, int z) {}

  private record PlayerState(Player player, Position position) {}
}
