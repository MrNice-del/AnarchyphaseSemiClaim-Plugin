package de.semiclaim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import de.semiclaim.data.TradeStore;
import de.semiclaim.model.TradeListing;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TradeStoreTest {

  private TradeListing listing(long created) {
    return new TradeListing(0, UUID.randomUUID(), "Ada", TradeListing.Type.SELLING,
        "Cobblestone", "COBBLESTONE", 64, null, "diamond", created, "", "", true, 1000);
  }

  @Test
  void reusesOrderingAndInvalidatesItOnEveryMarketChange(@TempDir Path temp) {
    TradeStore store = new TradeStore(temp.toFile(), Logger.getLogger("SemiClaimTest"), 14);
    long first = store.add(listing(200));
    long second = store.add(listing(100));
    long third = store.add(listing(200));
    List<TradeListing> market = store.chronologicalListings(true);
    assertSame(market, store.chronologicalListings(true));
    assertEquals(List.of(third, first, second), market.stream().map(TradeListing::id).toList());
    assertEquals(market.reversed(), store.chronologicalListings(false));
    assertThrows(UnsupportedOperationException.class, market::clear);
    assertFalse(market.getFirst().isActiveAt(1000));
    store.rename(third, "New name");
    assertEquals("New name", store.chronologicalListings(true).getFirst().customName());
    store.setListingState(third, false, 1000);
    assertFalse(store.chronologicalListings(true).getFirst().isActiveAt(500));
    store.remove(third);
    assertEquals(first, store.chronologicalListings(true).getFirst().id());
    long fourth = store.add(listing(300));
    assertEquals(fourth, store.chronologicalListings(true).getFirst().id());
    assertEquals(third, market.getFirst().id());
  }
}
