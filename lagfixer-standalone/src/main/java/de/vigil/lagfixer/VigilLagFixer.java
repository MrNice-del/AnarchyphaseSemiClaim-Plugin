package de.vigil.lagfixer;

import org.bukkit.plugin.java.JavaPlugin;

public final class VigilLagFixer extends JavaPlugin {
    private MobAiReducerModule mobAiReducer;
    private EntityLimiterModule entityLimiter;
    private RedstoneLimiterModule redstoneLimiter;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getLogger().info("Starting standalone MobAiReducer, EntityLimiter, and RedstoneLimiter.");

        if (getConfig().getBoolean("MobAiReducer.enabled", true)) {
            mobAiReducer = new MobAiReducerModule(this);
            mobAiReducer.load();
        }
        if (getConfig().getBoolean("EntityLimiter.enabled", true)) {
            entityLimiter = new EntityLimiterModule(this);
            entityLimiter.load();
        }
        if (getConfig().getBoolean("RedstoneLimiter.enabled", true)) {
            redstoneLimiter = new RedstoneLimiterModule(this);
            redstoneLimiter.load();
        }
    }

    @Override
    public void onDisable() {
        if (mobAiReducer != null) {
            mobAiReducer.disable();
        }
        if (entityLimiter != null) {
            entityLimiter.disable();
        }
        if (redstoneLimiter != null) {
            redstoneLimiter.disable();
        }
    }
}