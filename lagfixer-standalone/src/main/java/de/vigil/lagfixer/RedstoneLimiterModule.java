package de.vigil.lagfixer;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockRedstoneEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

public final class RedstoneLimiterModule implements Listener {
    private final JavaPlugin plugin;
    private final Map<String, Long> cooldowns = new ConcurrentHashMap<>();
    private final Map<ChunkKey, TickCounter> redstoneCounters = new ConcurrentHashMap<>();
    private final Map<ChunkKey, TickCounter> pistonCounters = new ConcurrentHashMap<>();
    private final EnumSet<Material> pushBlacklist = EnumSet.noneOf(Material.class);
    private final Set<String> allowedWorlds = new HashSet<>();

    private boolean allWorlds;
    private int redstoneLimit;
    private int pistonLimit;
    private int clickCooldown;
    private boolean breakRedstone;
    private boolean breakPiston;
    private boolean alerts;
    private ScheduledTask flushTask;

    public RedstoneLimiterModule(JavaPlugin plugin) {
        this.plugin = plugin;
        loadConfig();
    }

    private void loadConfig() {
        var config = plugin.getConfig().getConfigurationSection("RedstoneLimiter");
        var values = config.getConfigurationSection("values");
        for (String world : config.getStringList("worlds")) {
            if (world.equals("*")) {
                allWorlds = true;
                allowedWorlds.clear();
                break;
            }
            allowedWorlds.add(world);
        }
        alerts = values.getBoolean("alerts");
        redstoneLimit = values.getInt("ticks_limit.redstone");
        pistonLimit = values.getInt("ticks_limit.piston");
        clickCooldown = values.getInt("click_cooldown");
        breakRedstone = values.getBoolean("break_block.redstone");
        breakPiston = values.getBoolean("break_block.piston");
        for (String material : values.getStringList("piston.push_blacklist")) {
            try {
                pushBlacklist.add(Material.valueOf(material.toUpperCase()));
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("Unknown RedstoneLimiter material: " + material);
            }
        }
    }

    public void load() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        flushTask = Bukkit.getGlobalRegionScheduler().runAtFixedRate(
                plugin, task -> flushCounters(), 20L, 40L);
        plugin.getLogger().info("RedstoneLimiter enabled.");
    }

    @EventHandler
    public void onRedstone(BlockRedstoneEvent event) {
        if (event.getOldCurrent() != 0 || !canContinue(event.getBlock().getWorld())) {
            return;
        }
        ChunkKey key = key(event.getBlock().getChunk());
        redstoneCounters.computeIfAbsent(key, TickCounter::new).addTick(event.getBlock(), 1);
        TickCounter counter = redstoneCounters.get(key);
        if (counter.ticks > redstoneLimit) {
            event.setNewCurrent(event.getOldCurrent());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPiston(BlockPistonExtendEvent event) {
        if (!canContinue(event.getBlock().getWorld())) {
            return;
        }
        if (event.getBlocks().stream().anyMatch(block -> pushBlacklist.contains(block.getType()))) {
            event.setCancelled(true);
            return;
        }
        ChunkKey key = key(event.getBlock().getChunk());
        pistonCounters.computeIfAbsent(key, TickCounter::new)
                .addTick(event.getBlock(), event.getBlocks().size());
        if (pistonCounters.get(key).ticks > pistonLimit) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (!canContinue(event.getPlayer().getWorld())) {
            return;
        }
        Block block = event.getBlockPlaced();
        if (block.getType() == Material.REDSTONE_TORCH
                || block.getType() == Material.REDSTONE_WALL_TORCH) {
            event.setCancelled(hasCooldown(event.getPlayer(), block));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (!canContinue(event.getPlayer().getWorld())) {
            return;
        }
        Block block = event.getClickedBlock();
        if (block != null && event.getAction() == Action.RIGHT_CLICK_BLOCK
                && (block.getType() == Material.LEVER || Tag.BUTTONS.isTagged(block.getType()))) {
            event.setCancelled(hasCooldown(event.getPlayer(), block));
        }
    }

    private boolean hasCooldown(Player player, Block block) {
        String material = block.getType().name();
        String id = player.getUniqueId() + ":" + material;
        long now = System.currentTimeMillis();
        long nextUse = cooldowns.getOrDefault(id, -1L);
        if (nextUse < now) {
            cooldowns.put(id, now + clickCooldown);
            return false;
        }
        long remaining = Math.max(0, nextUse - now);
        player.sendActionBar(Component.text(
                "Wait " + remaining + " ms before using " + material + " again."));
        return true;
    }

    private void flushCounters() {
        flushMap(redstoneCounters, redstoneLimit, breakRedstone);
        flushMap(pistonCounters, pistonLimit, breakPiston);
    }

    private void flushMap(Map<ChunkKey, TickCounter> counters, int limit, boolean breakBlocks) {
        for (Map.Entry<ChunkKey, TickCounter> entry : new ArrayList<>(counters.entrySet())) {
            ChunkKey key = entry.getKey();
            TickCounter counter = entry.getValue();
            Bukkit.getRegionScheduler().run(plugin, key.world, key.x, key.z, task -> {
                if (!key.world.isChunkLoaded(key.x, key.z)) {
                    counter.reset();
                    return;
                }
                counter.complete(limit, breakBlocks);
            });
        }
    }

    private ChunkKey key(Chunk chunk) {
        return new ChunkKey(chunk.getWorld(), chunk.getX(), chunk.getZ());
    }

    private boolean canContinue(World world) {
        return allWorlds || allowedWorlds.contains(world.getName());
    }

    private void notifyAdmins(int ticks, org.bukkit.Location location) {
        if (!alerts) {
            return;
        }
        String template = plugin.getConfig().getString("messages.redstone-alert",
                "&cLimiter threshold {ticks} exceeded at {location}.");
        String text = ChatColor.translateAlternateColorCodes('&', template
                .replace("{ticks}", Integer.toString(ticks))
                .replace("{location}", "x: " + location.getBlockX() + ", y: "
                        + location.getBlockY() + ", z: " + location.getBlockZ()));
        Bukkit.getGlobalRegionScheduler().run(plugin, task -> {
            for (Player player : Bukkit.getOnlinePlayers()) {
                player.getScheduler().run(plugin, playerTask -> {
                    if (player.isOp()) {
                        player.sendMessage(text);
                    }
                }, () -> { });
            }
        });
    }

    public void disable() {
        HandlerList.unregisterAll(this);
        if (flushTask != null) {
            flushTask.cancel();
        }
        cooldowns.clear();
        redstoneCounters.clear();
        pistonCounters.clear();
    }

    private record ChunkKey(World world, int x, int z) {
    }

    private final class TickCounter {
        private final ChunkKey key;
        private final Set<Block> blocks = new HashSet<>();
        private int ticks;

        private TickCounter(ChunkKey key) {
            this.key = key;
        }

        private void addTick(Block block, int amount) {
            blocks.add(block);
            ticks += amount;
        }

        private void complete(int limit, boolean shouldBreakBlocks) {
            if (ticks > limit) {
                Set<Block> affected = blocks.stream().filter(block -> block != null)
                        .collect(Collectors.toSet());
                int totalTicks = ticks;
                blocks.clear();
                org.bukkit.Location location = averageLocation(affected);
                ticks = 0;
                notifyAdmins(totalTicks, location);
                if (shouldBreakBlocks) {
                    for (Block block : affected) {
                        int blockX = block.getX();
                        int blockY = block.getY();
                        int blockZ = block.getZ();
                        int chunkX = blockX >> 4;
                        int chunkZ = blockZ >> 4;
                        if (chunkX == key.x && chunkZ == key.z) {
                            block.setType(Material.AIR);
                        } else {
                            Bukkit.getRegionScheduler().run(plugin, key.world, chunkX, chunkZ, task -> {
                                if (key.world.isChunkLoaded(chunkX, chunkZ)) {
                                    key.world.getBlockAt(blockX, blockY, blockZ).setType(Material.AIR);
                                }
                            });
                        }
                    }
                }
                return;
            }
            reset();
        }

        private org.bukkit.Location averageLocation(Set<Block> affected) {
            double x = 0;
            double y = 0;
            double z = 0;
            for (Block block : affected) {
                x += block.getX();
                y += block.getY();
                z += block.getZ();
            }
            double count = affected.size();
            return new org.bukkit.Location(key.world, x / count, y / count, z / count);
        }

        private void reset() {
            ticks = 0;
            blocks.clear();
        }
    }
}