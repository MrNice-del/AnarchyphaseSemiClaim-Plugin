package de.semiclaim;

import de.semiclaim.command.AdminCommand;
import de.semiclaim.command.ClaimCommands;
import de.semiclaim.command.ClaimDiagnostics;
import de.semiclaim.command.DiscordLinkCommand;
import de.semiclaim.command.RaidPhaseCommand;
import de.semiclaim.command.TradeCommands;
import de.semiclaim.data.ClaimStore;
import de.semiclaim.data.FirstJoinStore;
import de.semiclaim.listener.ClaimListener;
import de.semiclaim.listener.ClientLocaleListener;
import de.semiclaim.listener.CombatRulesListener;
import de.semiclaim.listener.DiscordRaidAlertListener;
import de.semiclaim.listener.ElytraListener;
import de.semiclaim.listener.FirstJoinListener;
import de.semiclaim.listener.JoinPhaseListener;
import de.semiclaim.listener.LocalChatListener;
import de.semiclaim.listener.TransferCommandRedirectListener;
import de.semiclaim.menu.AdminMenu;
import de.semiclaim.menu.ClaimMenu;
import de.semiclaim.menu.ServerInfoMenu;
import de.semiclaim.menu.TradeMenu;
import de.semiclaim.placeholder.SemiClaimExpansion;
import de.semiclaim.protection.WorldGuardService;
import de.semiclaim.service.ClaimBorderService;
import de.semiclaim.service.ClaimService;
import de.semiclaim.service.CombatTagService;
import de.semiclaim.service.DiscordBridgeService;
import de.semiclaim.service.HomeService;
import de.semiclaim.service.HorseArmorService;
import de.semiclaim.service.LoadedVehicleListener;
import de.semiclaim.service.MinecartSpeedService;
import de.semiclaim.service.NetherOneToOneService;
import de.semiclaim.service.PortableStableService;
import de.semiclaim.service.RaidService;
import de.semiclaim.service.TradeService;
import dev.jorel.commandapi.CommandAPI;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.lang.reflect.Constructor;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

/** SemiClaim protects player-owned chunks and coordinates scheduled raid phases. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP",
    justification = "The store accessor is used by this plugin's internal services.")
public final class SemiClaim extends JavaPlugin {

  private ClaimStore store;
  private ClaimService claimService;
  private RaidService raidService;
  private ClaimMessages messages;
  private HorseArmorService horseArmor;
  private MinecartSpeedService minecartSpeed;
  private TradeService tradeService;

  @Override
  public void onLoad() {
    CommandAPI.onLoad(createCommandApiConfig());
  }

  private dev.jorel.commandapi.CommandAPIConfig<?> createCommandApiConfig() {
    String[] configClasses = {
        "de.semiclaim.commandapi.CommandAPIPaperConfig",
        "de.semiclaim.commandapi.CommandAPISpigotConfig"
    };
    ClassNotFoundException missingConfig = null;
    for (String configClassName : configClasses) {
      try {
        Class<?> configClass = Class.forName(configClassName, true, getClass().getClassLoader());
        for (Constructor<?> constructor : configClass.getConstructors()) {
          if (constructor.getParameterCount() == 1
              && constructor.getParameterTypes()[0].isInstance(this)) {
            return (dev.jorel.commandapi.CommandAPIConfig<?>) constructor.newInstance(this);
          }
        }
        throw new IllegalStateException("No compatible constructor for " + configClassName);
      } catch (ClassNotFoundException exception) {
        missingConfig = exception;
      } catch (ReflectiveOperationException | ClassCastException exception) {
        throw new IllegalStateException("Could not initialize CommandAPI for this platform.",
            exception);
      }
    }
    throw new IllegalStateException("No Paper or Spigot CommandAPI configuration is bundled.",
        missingConfig);
  }

  @Override
  public void onEnable() {
    CommandAPI.onEnable();
    saveDefaultConfig();
    migrateConfig();
    store = new ClaimStore(getDataFolder(), getLogger());
    store.load();
    FirstJoinStore firstJoinStore = new FirstJoinStore(getDataFolder(), getLogger());
    firstJoinStore.load();
    messages = new ClaimMessages(this);
    tradeService = new TradeService(this, messages);
    WorldGuardService worldGuard = new WorldGuardService(getLogger());
    claimService = new ClaimService(this, store, messages, worldGuard);
    worldGuard.updateClaims(claimService.getClaims());
    final ClaimBorderService borders = new ClaimBorderService(claimService, messages);
    final CombatTagService combatTags = new CombatTagService(this);
    final HomeService homes = new HomeService(this, claimService, messages, combatTags);

    minecartSpeed = new MinecartSpeedService(this);
    horseArmor = new HorseArmorService(this);
    final PortableStableService stables =
        new PortableStableService(this, claimService, messages, horseArmor, combatTags);
    RaidSchedule schedule;
    try {
      schedule = new RaidSchedule(getConfig().getString("raid.time-zone", "Europe/Berlin"),
          getConfig().getString("raid.windows.weekday.start", "20:00"),
          getConfig().getString("raid.windows.weekday.end", "20:30"),
          getConfig().getString("raid.windows.weekend.start", "19:00"),
          getConfig().getString("raid.windows.weekend.end", "21:00"));
    } catch (RuntimeException exception) {
      getLogger().severe("Invalid raid schedule in config.yml: " + exception.getMessage());
      Bukkit.getPluginManager().disablePlugin(this);
      return;
    }
    final RaidService raids = new RaidService(this, claimService, messages, schedule);
    final DiscordBridgeService discord = new DiscordBridgeService(this);
    raidService = raids;
    claimService.setClaimRaidPredicate(raids::isClaimBeingRaided);
    ClaimListener claimListener =
        new ClaimListener(this, claimService, borders, raids, discord, messages);
    CombatRulesListener combatRules = new CombatRulesListener(this, combatTags);
    claimListener.setPaperBeaconEventRegistered(
        PlatformEventBridge.registerPaperBeaconEvent(this, claimListener));
    PlatformEventBridge.registerPaperMaceEvent(this, combatRules);
    homes.setPaperSpawnEventRegistered(PlatformEventBridge.registerPaperSpawnEvent(this, homes));
    ClaimMenu menu = new ClaimMenu(this, claimService, borders, messages);
    ServerInfoMenu serverInfo = new ServerInfoMenu(this);
    TradeMenu tradeMenu = new TradeMenu(this, tradeService);
    AdminMenu adminMenu = new AdminMenu(this, claimService, horseArmor);
    Bukkit.getPluginManager().registerEvents(menu, this);
    Bukkit.getPluginManager().registerEvents(serverInfo, this);
    Bukkit.getPluginManager().registerEvents(tradeMenu, this);
    Bukkit.getPluginManager().registerEvents(adminMenu, this);
    Bukkit.getPluginManager().registerEvents(new ClientLocaleListener(this, menu,
        tradeMenu, serverInfo, adminMenu), this);
    Bukkit.getPluginManager().registerEvents(new JoinPhaseListener(this, raids, messages), this);
    Bukkit.getPluginManager().registerEvents(
        new FirstJoinListener(this, firstJoinStore, messages), this);
    Bukkit.getPluginManager().registerEvents(new LocalChatListener(this), this);
    Bukkit.getPluginManager().registerEvents(new TransferCommandRedirectListener(), this);
    Bukkit.getPluginManager().registerEvents(homes, this);
    Bukkit.getPluginManager().registerEvents(combatTags, this);

    Bukkit.getPluginManager().registerEvents(minecartSpeed, this);
    Bukkit.getPluginManager().registerEvents(
        new LoadedVehicleListener(horseArmor, minecartSpeed), this);
    Bukkit.getPluginManager().registerEvents(new NetherOneToOneService(), this);
    Bukkit.getPluginManager().registerEvents(horseArmor, this);
    horseArmor.refreshLoadedHorses();
    Bukkit.getPluginManager().registerEvents(claimListener, this);
    Bukkit.getPluginManager().registerEvents(
        new DiscordRaidAlertListener(claimService, raids, discord), this);
    Bukkit.getPluginManager().registerEvents(stables, this);
    Bukkit.getPluginManager().registerEvents(combatRules, this);
    Bukkit.getPluginManager().registerEvents(new ElytraListener(this), this);
    ClaimDiagnostics diagnostics = new ClaimDiagnostics(this, claimService, worldGuard, messages);
    new ClaimCommands(claimService, borders, raids, menu, messages, homes, serverInfo,
        diagnostics).register();
    new RaidPhaseCommand(raids, messages).register();
    new DiscordLinkCommand(this, discord, messages).register();
    new AdminCommand(adminMenu).register();
    new TradeCommands(tradeService, tradeMenu).register();
    if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")
        && !new SemiClaimExpansion(this, raids).register()) {
      getLogger().warning("Could not register SemiClaim's PlaceholderAPI expansion.");
    }
    ServerTasks.startGlobalTickCounter(this);
    ServerTasks.runGlobalTimer(this, raids::tick, 20L, 20L);
    ServerTasks.runGlobalTimer(this, borders::tick, 10L, 10L);
    long hourlyTicks = 20L * 60L * 60L;
    ServerTasks.runGlobalTimer(this, () -> {
      combatTags.purgeExpiredTags();
      homes.purgeExpiredCooldowns();
      claimListener.purgeExpiredAlerts();
      claimService.purgeDecayedClaims();
    }, hourlyTicks, hourlyTicks);
    getLogger().info("SemiClaim enabled with WorldGuard regions and "
        + claimService.getClaims().size() + " claims.");
  }

  @Override
  public void onDisable() {
    if (raidService != null) {
      raidService.clearTemporaryWorldGuardAccess();
      raidService.shutdown();
    } else if (claimService != null) {
      claimService.clearRaidModeAccess();
    }
    if (horseArmor != null) {
      horseArmor.clearModifiers();
    }
    if (store != null) {
      store.save();
    }
    if (tradeService != null) {
      tradeService.save();
    }
    CommandAPI.onDisable();
  }

  public ClaimStore getStore() {
    return store;
  }

  public ClaimMessages getMessages() {
    return messages;
  }

  /** Refreshes occupied player minecarts when the raid schedule changes phase. */
  public void refreshMinecartSpeeds() {
    if (minecartSpeed == null) {
      return;
    }
    ServerTasks.runGlobal(this, () -> {
      for (org.bukkit.entity.Player player : Bukkit.getOnlinePlayers()) {
        ServerTasks.runForEntity(this, player,
            () -> minecartSpeed.refreshPlayer(player), null);
      }
    });
  }

  /** Returns whether the scheduled raid phase is active. */
  public boolean isRaidPhaseActive() {
    return raidService != null && raidService.isRaidActive();
  }

  private void migrateConfig() {
    int configVersion = getConfig().getInt("config-version", 0);
    boolean changed = false;
    if (configVersion < 1) {
      if (getConfig().getLong("claim.decay-days", 21L) == 21L) {
        getConfig().set("claim.decay-days", 14);
      }
      getConfig().set("config-version", 1);
      configVersion = 1;
      changed = true;
    }
    if (configVersion < 2) {
      getConfig().set("combat.spear-max-damage", null);
      getConfig().set("config-version", 2);
      configVersion = 2;
      changed = true;
    }
    if (configVersion < 3) {
      if (!getConfig().contains("combat.spear-max-damage")) {
        getConfig().set("combat.spear-max-damage", 8.0);
      }
      getConfig().set("config-version", 3);
      configVersion = 3;
      changed = true;
    }
    if (configVersion < 4) {
      getConfig().set("config-version", 4);
      changed = true;
    }
    if (configVersion < 5) {
      if (!getConfig().contains("raid.occupation.chunk-seconds")) {
        getConfig().set("raid.occupation.chunk-seconds", 45);
      }
      if (!getConfig().contains("raid.occupation.main-chunk-seconds")) {
        getConfig().set("raid.occupation.main-chunk-seconds", 120);
      }
      if (!getConfig().contains("raid.occupation.decay-per-second")) {
        getConfig().set("raid.occupation.decay-per-second", 0.5);
      }
      getConfig().set("raid.occupation-seconds", null);
      getConfig().set("config-version", 5);
      changed = true;
    }
    if (configVersion < 6) {
      double decayRate = getConfig().getDouble("raid.occupation.decay-per-second", 0.5);
      if (Math.abs(decayRate - 0.5) < 0.000001) {
        getConfig().set("raid.occupation.decay-per-second", 0.1);
      }
      getConfig().set("config-version", 6);
      changed = true;
    }
    if (configVersion < 7) {
      if (!getConfig().contains("claim.region-title-color")) {
        getConfig().set("claim.region-title-color", "GREEN");
      }
      if (!getConfig().contains("trade.listing-lifetime-days")) {
        getConfig().set("trade.listing-lifetime-days", 14);
      }
      getConfig().set("config-version", 7);
      changed = true;
    }
    if (configVersion < 8) {
      if (getConfig().getInt("home.warmup-seconds", 20) == 20) {
        getConfig().set("home.warmup-seconds", 30);
      }
      if (!getConfig().contains("chat.local-radius-blocks")) {
        getConfig().set("chat.local-radius-blocks", 128);
      }
      getConfig().set("config-version", 8);
      changed = true;
    }
    if (configVersion < 9) {
      String previousColor = getConfig().getString("claim.region-title-color", "GREEN");
      getConfig().set("claim.region-title-colors.owner", previousColor);
      getConfig().set("claim.region-title-colors.trusted", "AQUA");
      getConfig().set("config-version", 9);
      changed = true;
    }
    if (configVersion < 10) {
      if (getConfig().getLong("claim.decay-days", 14L) == 14L) {
        getConfig().set("claim.decay-days", 22);
      }
      if (getConfig().getInt("claim.logout-resurface-minutes", 30) == 30) {
        getConfig().set("claim.logout-resurface-minutes", 120);
      }
      if (!getConfig().contains("claim.max-chunks-per-world")) {
        getConfig().set("claim.max-chunks-per-world", 350);
      }
      if (!getConfig().contains("claim.max-regions-per-world")) {
        getConfig().set("claim.max-regions-per-world", 4);
      }
      if (getConfig().getInt("raid.occupation.chunk-seconds", 45) == 45) {
        getConfig().set("raid.occupation.chunk-seconds", 120);
      }
      if (getConfig().getInt("raid.protection.minimum-chunks", 4) == 4) {
        getConfig().set("raid.protection.minimum-chunks", 24);
      }
      if (!getConfig().contains("raid.protection.activation-cost-per-chunk")) {
        getConfig().set("raid.protection.activation-cost-per-chunk", 1);
      }
      if (!getConfig().contains("raid.protection.activation-minimum-cost")) {
        getConfig().set("raid.protection.activation-minimum-cost", 24);
      }
      String[] horseArmorTiers = {"leather", "copper", "iron", "gold", "diamond", "netherite"};
      double[] horseArmorReduction = {0.70, 0.73, 0.75, 0.80, 0.85, 0.90};
      for (int index = 0; index < horseArmorTiers.length; index++) {
        String path = "horse-armor.damage-reduction." + horseArmorTiers[index];
        if (!getConfig().contains(path)) {
          getConfig().set(path, horseArmorReduction[index]);
        }
      }
      if (getConfig().getInt("raid.break.claim-fatigue-amplifier", 1) == 1) {
        getConfig().set("raid.break.claim-fatigue-amplifier", 0);
      }
      if (getConfig().getInt("combat.riptide-cooldown-seconds", 4) == 4) {
        getConfig().set("combat.riptide-cooldown-seconds", 5);
      }
      getConfig().set("combat.mace-disabled", true);
      getConfig().set("config-version", 10);
      changed = true;
    }
    if (configVersion < 11) {
      if (getConfig().getInt("chat.local-radius-blocks", 120) == 120) {
        getConfig().set("chat.local-radius-blocks", 128);
      }
      if (getConfig().getInt("claim.minimum-gap-chunks", 7) == 7) {
        getConfig().set("claim.minimum-gap-chunks", 3);
      }
      getConfig().set("config-version", 11);
      changed = true;
    }
    if (configVersion < 12) {
      if (!getConfig().contains("claim.region-title-colors.owner")) {
        getConfig().set("claim.region-title-colors.owner", "GREEN");
      }
      if (!getConfig().contains("claim.region-title-colors.co-owner")) {
        getConfig().set("claim.region-title-colors.co-owner", "LIGHT_PURPLE");
      }
      if (!getConfig().contains("claim.region-title-colors.manager")) {
        getConfig().set("claim.region-title-colors.manager", "AQUA");
      }
      String trustedTitleColor = getConfig().getString("claim.region-title-colors.trusted");
      if (trustedTitleColor == null || trustedTitleColor.equalsIgnoreCase("AQUA")) {
        getConfig().set("claim.region-title-colors.trusted", "BLUE");
      }
      getConfig().set("config-version", 12);
      changed = true;
    }
    if (configVersion < 13) {
      if (!getConfig().contains("discord.enabled")) {
        getConfig().set("discord.enabled", true);
      }
      if (!getConfig().contains("discord.api-url")) {
        getConfig().set("discord.api-url", "");
      }
      if (!getConfig().contains("discord.api-secret")) {
        getConfig().set("discord.api-secret", "");
      }
      getConfig().set("config-version", 13);
      changed = true;
    }
    if (configVersion < 14) {
      // Enable Discord integration by default; it still needs a bot URL and secret.
      getConfig().set("discord.enabled", true);
      getConfig().set("config-version", 14);
      changed = true;
    }
    if (configVersion < 15) {
      getConfig().set("stasis", null);
      getConfig().set("config-version", 15);
      changed = true;
    }
    if (configVersion < 16) {
      if (getConfig().getInt("combat.tag-seconds", 15) == 15) {
        getConfig().set("combat.tag-seconds", 10);
      }
      getConfig().set("config-version", 16);
      changed = true;
    }
    if (configVersion < 17) {
      if (getConfig().getInt("raid.occupation.chunk-seconds", 120) == 120) {
        getConfig().set("raid.occupation.chunk-seconds", 45);
      }
      getConfig().set("config-version", 17);
      changed = true;
    }
    if (configVersion < 18) {
      double configuredSpearMaximum = getConfig().getDouble("combat.spear-max-damage", 5.0);
      if (configuredSpearMaximum > 5.0) {
        getConfig().set("combat.spear-max-damage", 5.0);
      }
      getConfig().set("config-version", 18);
      changed = true;
    }
    if (changed) {
      saveConfig();
    }
  }
}
