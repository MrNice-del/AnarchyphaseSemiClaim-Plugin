package de.vigil.lagfixer;

import de.vigil.lagfixer.nms.v26_3.MobAiReducer;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Flying;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;

public final class MobAiReducerModule implements Listener {
    private final JavaPlugin plugin;
    private final EnumSet<EntityType> excludedTypes = EnumSet.noneOf(EntityType.class);
    private final EnumSet<CreatureSpawnEvent.SpawnReason> spawnReasons =
            EnumSet.noneOf(CreatureSpawnEvent.SpawnReason.class);
    private final HashSet<String> pathfinderList = new HashSet<>();
    private final Set<String> allowedWorlds = new HashSet<>();

    private MobAiReducer reducer;
    private boolean allWorlds;
    private boolean async;
    private boolean animals;
    private boolean monsters;
    private boolean villagers;
    private boolean tameable;
    private boolean birds;
    private boolean others;
    private boolean listMode;
    private boolean forceLoad;
    private boolean collides;
    private boolean silent;
    private boolean keepDedicated;
    private boolean aiListMode;
    private boolean temptEnabled;
    private double temptRange;
    private double temptSpeed;
    private int temptCooldown;
    private boolean temptTriggerBothHands;
    private boolean temptEvent;
    private boolean temptTeleport;
    private boolean breedEnabled;
    private double breedRange;
    private boolean breedEvent;
    private boolean breedTeleport;
    private double breedSpeed;

    public MobAiReducerModule(JavaPlugin plugin) {
        this.plugin = plugin;
        loadConfig();
    }

    private void loadConfig() {
        var config = plugin.getConfig().getConfigurationSection("MobAiReducer");
        var values = config.getConfigurationSection("values");

        for (String world : config.getStringList("worlds")) {
            if (world.equals("*")) {
                allWorlds = true;
                allowedWorlds.clear();
                break;
            }
            allowedWorlds.add(world);
        }

        collides = values.getBoolean("collides");
        silent = values.getBoolean("silent");
        async = values.getBoolean("async");
        forceLoad = values.getBoolean("force_load");
        animals = values.getBoolean("entities.animals");
        monsters = values.getBoolean("entities.monsters");
        villagers = values.getBoolean("entities.villagers");
        tameable = values.getBoolean("entities.tameable");
        birds = values.getBoolean("entities.birds");
        others = values.getBoolean("entities.others");
        listMode = values.getBoolean("list_mode");
        keepDedicated = values.getBoolean("pathfinder.keep_dedicated");
        aiListMode = values.getBoolean("pathfinder.list_mode");
        pathfinderList.addAll(values.getStringList("pathfinder.list"));
for (String reason : values.getStringList("spawn_reasons")) {
            try {
                spawnReasons.add(CreatureSpawnEvent.SpawnReason.valueOf(reason.toUpperCase()));
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("Unknown MobAiReducer spawn reason: " + reason);
            }
        }
        for (String entity : values.getStringList("list")) {
            try {
                excludedTypes.add(EntityType.valueOf(entity.toUpperCase()));
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("Unknown MobAiReducer entity type: " + entity);
            }
        }

        temptEnabled = values.getBoolean("animals.tempt.enabled");
        temptRange = values.getDouble("animals.tempt.range");
        temptSpeed = values.getDouble("animals.tempt.speed");
        temptCooldown = values.getInt("animals.tempt.cooldown");
        temptTriggerBothHands = values.getBoolean("animals.tempt.trigger_both_hands");
        temptEvent = values.getBoolean("animals.tempt.event");
        temptTeleport = values.getBoolean("animals.tempt.teleport");

        breedEnabled = values.getBoolean("animals.breed.enabled");
        breedRange = values.getDouble("animals.breed.range");
        breedSpeed = values.getDouble("animals.breed.speed");
        breedEvent = values.getBoolean("animals.breed.event");
        breedTeleport = values.getBoolean("animals.breed.teleport");
    }

    public void load() {
        reducer = new MobAiReducer(this);
        reducer.load();
        Bukkit.getPluginManager().registerEvents(this, plugin);
        if (forceLoad) {
            scanLoadedChunks();
        }
        plugin.getLogger().info("MobAiReducer enabled (villagers: " + villagers + ").");
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCreatureSpawn(CreatureSpawnEvent event) {
        if (!spawnReasons.contains(event.getSpawnReason())
                || !isEnabled(event.getEntity())
                || !canContinue(event.getEntity().getWorld())) {
            return;
        }
        optimizeSafely(event.getEntity(), false);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        if (!canContinue(event.getWorld())) {
            return;
        }
        for (Entity entity : event.getEntities()) {
            if (isEnabled(entity)) {
                optimizeSafely(entity, false);
            }
        }
    }

    private void scanLoadedChunks() {
        Bukkit.getGlobalRegionScheduler().run(plugin, task -> {
            for (World world : Bukkit.getWorlds()) {
                if (!canContinue(world)) {
                    continue;
                }
                for (Chunk chunk : world.getLoadedChunks()) {
                    int chunkX = chunk.getX();
                    int chunkZ = chunk.getZ();
                    Bukkit.getRegionScheduler().run(plugin, world, chunkX, chunkZ, regionTask -> {
                        if (!world.isChunkLoaded(chunkX, chunkZ)) {
                            return;
                        }
                        for (Entity entity : world.getChunkAt(chunkX, chunkZ).getEntities()) {
                            if (isEnabled(entity)) {
                                optimizeSafely(entity, true);
                            }
                        }
                    });
                }
            }
        });
    }

    private void optimizeSafely(Entity entity, boolean init) {
        if (!entity.isValid()) {
            return;
        }
        if (async) {
            entity.getScheduler().run(plugin, task -> {
                if (entity.isValid()) {
                    reducer.optimize(entity, init);
                }
            }, () -> { });
        } else {
            reducer.optimize(entity, init);
        }
    }

    @SuppressWarnings("removal")
    private boolean isEnabled(Entity entity) {
        if (excludedTypes.contains(entity.getType()) != listMode) {
            return false;
        }
        if (entity instanceof Villager) {
            return villagers;
        }
        if (entity instanceof Tameable) {
            return tameable;
        }
        if (entity instanceof Flying) {
            return birds;
        }
        if (entity instanceof Animals) {
            return animals;
        }
        if (entity instanceof Monster) {
            return monsters;
        }
        return others;
    }

    private boolean canContinue(World world) {
        return allWorlds || allowedWorlds.contains(world.getName());
    }

    public void disable() {
        HandlerList.unregisterAll(this);
    }

    public boolean isCollides() { return collides; }
    public boolean isSilent() { return silent; }
    public boolean isKeep_dedicated() { return keepDedicated; }
    public boolean isAi_list_mode() { return aiListMode; }
    public HashSet<String> getAi_list() { return pathfinderList; }
    public boolean isTemptEnabled() { return temptEnabled; }
    public double getTemptRange() { return temptRange; }
    public double getTemptSpeed() { return temptSpeed; }
    public int getTemptCooldown() { return temptCooldown; }
    public boolean isTemptTriggerBothHands() { return temptTriggerBothHands; }
    public boolean isTemptEvent() { return temptEvent; }
    public boolean isTemptTeleport() { return temptTeleport; }
    public boolean isBreedEnabled() { return breedEnabled; }
    public double getBreedRange() { return breedRange; }
    public double getBreedSpeed() { return breedSpeed; }
    public boolean isBreedEvent() { return breedEvent; }
    public boolean isBreedTeleport() { return breedTeleport; }

    public abstract static class NMS {
        private final MobAiReducerModule module;

        protected NMS(MobAiReducerModule module) {
            this.module = module;
        }

        public MobAiReducerModule getModule() {
            return module;
        }

        public abstract void load();
        public abstract void optimize(Entity entity, boolean init);
        public abstract void purge();
    }
}