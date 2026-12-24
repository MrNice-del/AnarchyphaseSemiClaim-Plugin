package de.semiclaim;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

/** Platform scheduler bridge: Folia schedulers when present, Bukkit scheduler otherwise. */
public final class ServerTasks {

  private static final boolean FOLIA = detectFolia();
  private static final Runnable NOOP = () -> { };
  private static final AtomicLong CURRENT_TICK = new AtomicLong();

  private ServerTasks() {
  }

  /** Schedules a global repeating task without referencing Folia classes at link time. */
  public static TaskHandle runGlobalTimer(Plugin plugin, Runnable action,
      long initialDelay, long period) {
    if (!FOLIA) {
      BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, action, initialDelay, period);
      return task::cancel;
    }
    Object scheduler = invoke(Bukkit.class, null, "getGlobalRegionScheduler");
    Object task = invokeScheduler(scheduler, "runAtFixedRate", plugin,
        (Consumer<Object>) ignored -> action.run(), initialDelay, period);
    return reflectiveTask(task);
  }

  /** Schedules a one-shot task on the global region or Bukkit main thread. */
  public static void runGlobal(Plugin plugin, Runnable action) {
    if (!FOLIA) {
      Bukkit.getScheduler().runTask(plugin, action);
      return;
    }
    Object scheduler = invoke(Bukkit.class, null, "getGlobalRegionScheduler");
    invokeScheduler(scheduler, "run", plugin, (Consumer<Object>) ignored -> action.run());
  }

  /** Runs work on an entity's owning thread on Folia, or on Bukkit's primary thread. */
  public static void runForEntity(Plugin plugin, Entity entity, Runnable action,
      Runnable retired) {
    if (!FOLIA) {
      Bukkit.getScheduler().runTask(plugin, action);
      return;
    }
    Object scheduler = invoke(entity.getClass(), entity, "getScheduler");
    invokeScheduler(scheduler, "run", plugin,
        (Consumer<Object>) ignored -> action.run(), retired == null ? NOOP : retired);
  }

  /** Runs a delayed task on an entity's owning thread on Folia. */
  public static void runForEntityLater(Plugin plugin, Entity entity, Runnable action,
      Runnable retired, long delay) {
    if (!FOLIA) {
      Bukkit.getScheduler().runTaskLater(plugin, action, delay);
      return;
    }
    Object scheduler = invoke(entity.getClass(), entity, "getScheduler");
    invokeScheduler(scheduler, "runDelayed", plugin,
        (Consumer<Object>) ignored -> action.run(), retired == null ? NOOP : retired, delay);
  }

  /** Runs repeating work on an entity's owning thread on Folia. */
  public static TaskHandle runForEntityTimer(Plugin plugin, Entity entity, Runnable action,
      Runnable retired, long initialDelay, long period) {
    if (!FOLIA) {
      BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, action, initialDelay, period);
      return task::cancel;
    }
    Object scheduler = invoke(entity.getClass(), entity, "getScheduler");
    Object task = invokeScheduler(scheduler, "runAtFixedRate", plugin,
        (Consumer<Object>) ignored -> action.run(), retired == null ? NOOP : retired,
        initialDelay, period);
    return reflectiveTask(task);
  }

  /** Runs work on the owning region of a location on Folia, or on Bukkit's main thread. */
  public static void runAtLocation(Plugin plugin, Location location, Runnable action) {
    if (!FOLIA) {
      Bukkit.getScheduler().runTask(plugin, action);
      return;
    }
    Object scheduler = invoke(Bukkit.class, null, "getRegionScheduler");
    invokeScheduler(scheduler, "run", plugin, location,
        (Consumer<Object>) ignored -> action.run());
  }

  /** Uses Paper's asynchronous entity teleport when present, with a Bukkit-thread fallback. */
  @SuppressWarnings("unchecked")
  public static CompletableFuture<Boolean> teleportAsync(Entity entity, Location destination,
      Plugin plugin) {
    try {
      Method method = entity.getClass().getMethod("teleportAsync", Location.class);
      return (CompletableFuture<Boolean>) method.invoke(entity, destination);
    } catch (NoSuchMethodException ignored) {
      CompletableFuture<Boolean> result = new CompletableFuture<>();
      runForEntity(plugin, entity, () -> result.complete(entity.teleport(destination)),
          () -> result.complete(false));
      return result;
    } catch (IllegalAccessException | InvocationTargetException exception) {
      Throwable cause = exception instanceof InvocationTargetException invocation
          ? invocation.getCause() : exception;
      return CompletableFuture.failedFuture(cause);
    }
  }

  /** Starts a shared tick counter using the global scheduler. */
  public static void startGlobalTickCounter(Plugin plugin) {
    runGlobalTimer(plugin, CURRENT_TICK::incrementAndGet, 1L, 1L);
  }

  /** Returns the plugin counter advanced once per server tick. */
  public static long currentTick() {
    return CURRENT_TICK.get();
  }

  /** Returns whether the server exposes the regionized Folia runtime. */
  public static boolean isFolia() {
    return FOLIA;
  }

  private static boolean detectFolia() {
    try {
      Class.forName("io.papermc.paper.threadedregions.RegionizedServer", false,
          Bukkit.class.getClassLoader());
      return true;
    } catch (ClassNotFoundException ignored) {
      String name = Bukkit.getServer().getName().toLowerCase(java.util.Locale.ROOT);
      return name.contains("folia") || name.contains("shreddedpaper");
    }
  }

  private static Object invokeScheduler(Object scheduler, String name, Object... args) {
    for (Method method : scheduler.getClass().getMethods()) {
      if (method.getName().equals(name) && method.getParameterCount() == args.length) {
        try {
          return method.invoke(scheduler, args);
        } catch (IllegalAccessException | InvocationTargetException exception) {
          Throwable cause = exception instanceof InvocationTargetException invocation
              ? invocation.getCause() : exception;
          throw new IllegalStateException("Could not schedule Folia task " + name, cause);
        }
      }
    }
    throw new IllegalStateException("Folia scheduler does not expose " + name);
  }

  private static Object invoke(Class<?> type, Object target, String name) {
    try {
      return type.getMethod(name).invoke(target);
    } catch (NoSuchMethodException | IllegalAccessException | InvocationTargetException exception) {
      Throwable cause = exception instanceof InvocationTargetException invocation
          ? invocation.getCause() : exception;
      throw new IllegalStateException("Could not access platform method " + name, cause);
    }
  }

  private static TaskHandle reflectiveTask(Object task) {
    AtomicBoolean cancelled = new AtomicBoolean();
    return () -> {
      if (cancelled.compareAndSet(false, true)) {
        cancelScheduledTask(task);
      }
    };
  }

  private static void cancelScheduledTask(Object task) {
    try {
      Class<?> scheduledTask = Class.forName(
          "io.papermc.paper.threadedregions.scheduler.ScheduledTask", false,
          ServerTasks.class.getClassLoader());
      Method cancel = scheduledTask.getMethod("cancel");
      cancel.invoke(task);
    } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException
        | InvocationTargetException exception) {
      Throwable cause = exception instanceof InvocationTargetException invocation
          ? invocation.getCause() : exception;
      throw new IllegalStateException("Could not cancel scheduled platform task.", cause);
    }
  }

  /** Cancellable handle shared by BukkitTask and Folia ScheduledTask. */
  @FunctionalInterface
  public interface TaskHandle {
    /** Cancels the scheduled task. */
    void cancel();
  }
}
