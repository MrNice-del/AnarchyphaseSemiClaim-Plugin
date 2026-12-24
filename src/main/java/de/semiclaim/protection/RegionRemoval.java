package de.semiclaim.protection;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

/** One save per world, including a compensating save if removal fails. */
final class RegionRemoval {

  private RegionRemoval() {}

  static <T> boolean commit(List<String> ids, Function<String, Set<T>> remove,
      Consumer<T> restore, BooleanSupplier save) {
    List<T> removed = new ArrayList<>(ids.size());
    boolean committed = false;
    try {
      for (String id : ids) {
        // WorldGuard returns all removed regions, including children, or null if absent.
        Set<T> affected = remove.apply(id);
        if (affected != null) {
          removed.addAll(affected);
        }
      }
      committed = removed.isEmpty() || save.getAsBoolean();
      return committed;
    } finally {
      if (!committed && !removed.isEmpty()) {
        removed.forEach(restore);
        if (!save.getAsBoolean()) {
          throw new IllegalStateException("Could not persist WorldGuard rollback");
        }
      }
    }
  }
}
