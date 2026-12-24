package de.vigil.lagfixer;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.entity.SpawnerSpawnEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.vehicle.VehicleCreateEvent;
import org.bukkit.plugin.java.JavaPlugin;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;

public final class EntityLimiterModule implements Listener {
    private final JavaPlugin plugin;
    private final EnumSet<CreatureSpawnEvent.SpawnReason> reasons =
            EnumSet.noneOf(CreatureSpawnEvent.SpawnReason.class);
    private final EnumSet<EntityType> whitelist = EnumSet.noneOf(EntityType.class);
    private final Set<String> allowedWorlds = new HashSet<>();

    private boolean allWorlds;
    private int creatures;
    private int items;
    private int vehicles;
    private int projectiles;
    private boolean overflowEnabled;
    private int overflowInterval;
    private double overflowMultiplier;
    private boolean overflowCreatures;
    private boolean overflowItems;
    private boolean overflowVehicles;
    private boolean overflowProjectiles;
    private boolean overflowNamed;
    private ScheduledTask overflowTask;

    public EntityLimiterModule(JavaPlugin plugin) {
        this.plugin = plugin;
        loadConfig();
    }

    private void loadConfig() {
        var config = plugin.getConfig().getConfigurationSection("EntityLimiter");
        var values = config.getConfigurationSection("values");
        for (String world : config.getStringList("worlds")) {
            if (world.equals("*")) {
                allWorlds = true;
                allowedWorlds.clear();
                break;
            }
            allowedWorlds.add(world);
        }
        creatures = values.getInt("creatures");
        items = values.getInt("items");
        vehicles = values.getInt("vehicles");
        projectiles = values.getInt("projectiles");
        for (String reason : values.getStringList("reasons")) {
            try {
                reasons.add(CreatureSpawnEvent.SpawnReason.valueOf(reason.toUpperCase()));
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("Unknown EntityLimiter spawn reason: " + reason);
            }
        }
        for (String entity : values.getStringList("whitelist")) {
            try {
                whitelist.add(EntityType.valueOf(entity.toUpperCase()));
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("Unknown EntityLimiter entity type: " + entity);
            }
        }
        overflowEnabled = values.getBoolean("overflow_purge.enabled");
        overflowInterval = Math.max(1, values.getInt("overflow_purge.interval"));
        overflowMultiplier = values.getDouble("overflow_purge.limit_multiplier");
        overflowCreatures = creatures > 0 && values.getBoolean("overflow_purge.types.creatures");
        overflowItems = items > 0 && values.getBoolean("overflow_purge.types.items");
        overflowVehicles = vehicles > 0 && values.getBoolean("overflow_purge.types.vehicles");
        overflowProjectiles = projectiles > 0 && values.getBoolean("overflow_purge.types.projectiles");
        overflowNamed = values.getBoolean("overflow_purge.types.named");
    }

    public void load() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        if (overflowEnabled) {
            long intervalTicks = overflowInterval * 20L;
            overflowTask = Bukkit.getGlobalRegionScheduler().runAtFixedRate(
                    plugin, task -> purgeLoadedChunks(), intervalTicks, intervalTicks);
        }
        plugin.getLogger().info("EntityLimiter enabled.");
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCreatureSpawn(CreatureSpawnEvent event) {
        event.setCancelled(handleEvent(
                event.getLocation(), event.getSpawnReason(), event.getEntityType(), creatures, entity -> entity instanceof Mob));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSpawnerSpawn(SpawnerSpawnEvent event) {
        event.setCancelled(handleEvent(
                event.getLocation(), CreatureSpawnEvent.SpawnReason.SPAWNER,
                event.getEntityType(), creatures, entity -> entity instanceof Mob));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        event.setCancelled(handleEvent(
                event.getItemDrop().getLocation(), null, event.getItemDrop().getType(),
                items, entity -> entity instanceof Item));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onVehicle(VehicleCreateEvent event) {
        event.setCancelled(handleEvent(
                event.getVehicle().getLocation(), null, event.getVehicle().getType(),
                vehicles, entity -> entity instanceof Vehicle));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onProjectile(ProjectileLaunchEvent event) {
        event.setCancelled(handleEvent(
                event.getEntity().getLocation(), null, event.getEntity().getType(),
                projectiles, entity -> entity instanceof Projectile));
    }

    private boolean handleEvent(org.bukkit.Location location, CreatureSpawnEvent.SpawnReason reason,
                                EntityType type, int limit, Predicate<Entity> filter) {
        if (limit < 1 || !canContinue(location.getWorld())
                || (reason != null && !reasons.contains(reason))
                || whitelist.contains(type) || !location.getChunk().isLoaded()) {
            return false;
        }
        int count = 0;
        for (Entity entity : location.getChunk().getEntities()) {
            if (filter.test(entity) && !whitelist.contains(entity.getType()) && ++count >= limit) {
                return true;
            }
        }
        return false;
    }

    private void purgeLoadedChunks() {
        for (World world : Bukkit.getWorlds()) {
            if (!canContinue(world)) {
                continue;
            }
            for (Chunk chunk : world.getLoadedChunks()) {
                int chunkX = chunk.getX();
                int chunkZ = chunk.getZ();
                Bukkit.getRegionScheduler().run(plugin, world, chunkX, chunkZ, task -> {
                    if (world.isChunkLoaded(chunkX, chunkZ)) {
                        purgeChunk(world.getChunkAt(chunkX, chunkZ));
                    }
                });
            }
        }
    }

    private void purgeChunk(Chunk chunk) {
        int creatureLimit = (int) (creatures * overflowMultiplier);
        int itemLimit = (int) (items * overflowMultiplier);
        int vehicleLimit = (int) (vehicles * overflowMultiplier);
        int projectileLimit = (int) (projectiles * overflowMultiplier);

        int creatureCount = 0;
        int itemCount = 0;
        int vehicleCount = 0;
        int projectileCount = 0;
        for (Entity entity : chunk.getEntities()) {
            if (whitelist.contains(entity.getType())
                    || (!overflowNamed && entity.getCustomName() != null)) {
                continue;
            }
            boolean remove = false;
            if (entity instanceof Mob) {
                if (creatureCount < creatureLimit) {
                    creatureCount++;
                } else if (overflowCreatures) {
                    remove = true;
                }
            } else if (entity instanceof Item) {
                if (itemCount < itemLimit) {
                    itemCount++;
                } else if (overflowItems) {
                    remove = true;
                }
            } else if (entity instanceof Vehicle) {
                if (vehicleCount < vehicleLimit) {
                    vehicleCount++;
                } else if (overflowVehicles) {
                    remove = true;
                }
            } else if (entity instanceof Projectile) {
                if (projectileCount < projectileLimit) {
                    projectileCount++;
                } else if (overflowProjectiles) {
                    remove = true;
                }
            }
            if (remove) {
                entity.remove();
            }
        }
    }

    private boolean canContinue(World world) {
        return allWorlds || allowedWorlds.contains(world.getName());
    }

    public void disable() {
        HandlerList.unregisterAll(this);
        if (overflowTask != null) {
            overflowTask.cancel();
        }
    }
}