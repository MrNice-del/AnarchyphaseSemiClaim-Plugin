package de.semiclaim.protection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class RegionRemovalTest {

  @Test
  void savesOnceFor350ChunksAndSkipsMissingRegions() {
    List<String> ids = IntStream.range(0, 350).mapToObj(Integer::toString).toList();
    Set<String> live = new HashSet<>(ids);
    AtomicInteger writes = new AtomicInteger();
    assertTrue(RegionRemoval.commit(ids, id -> live.remove(id) ? Set.of(id) : null,
        live::add, () -> writes.incrementAndGet() == 1));
    assertTrue(live.isEmpty());
    assertTrue(RegionRemoval.commit(ids, id -> null, live::add, () -> {
      writes.incrementAndGet();
      return false;
    }));
    assertEquals(1, writes.get());
  }

  @Test
  void restoresChildrenAndParentsBeforeSavingRollback() {
    List<Set<String>> writes = new ArrayList<>();
    Set<String> live = new HashSet<>();
    assertFalse(RegionRemoval.commit(List.of("a", "b"), id -> Set.of(id, id + "Child"),
        live::add, () -> {
          writes.add(Set.copyOf(live));
          return writes.size() == 2;
        }));
    assertEquals(List.of(Set.of(), Set.of("a", "aChild", "b", "bChild")), writes);
  }

  @Test
  void restoresEarlierRegionsWhenLaterRemovalThrows() {
    Set<String> restored = new HashSet<>();
    assertThrows(IllegalArgumentException.class, () -> RegionRemoval.commit(
        List.of("a", "b"), id -> {
          if (id.equals("b")) {
            throw new IllegalArgumentException("simulated failure");
          }
          return Set.of(id);
        }, restored::add, () -> true));
    assertEquals(Set.of("a"), restored);
  }

  @Test
  void reportsRollbackFailureInsteadOfCommitting() {
    Set<String> restored = new HashSet<>();
    assertThrows(IllegalStateException.class, () -> RegionRemoval.commit(
        List.of("a"), id -> Set.of(id), restored::add, () -> false));
    assertEquals(Set.of("a"), restored);
  }
}
