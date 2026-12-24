package de.semiclaim;

import static org.junit.jupiter.api.Assertions.assertEquals;

import de.semiclaim.data.ClaimStore;
import de.semiclaim.data.ClaimStore.PendingLogout;
import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ClaimStoreTest {

  @TempDir
  private Path tempDirectory;

  @Test
  void persistsPendingLogoutLocationsAcrossReloads() {
    UUID playerId = UUID.randomUUID();
    PendingLogout expected = new PendingLogout(UUID.randomUUID(), UUID.randomUUID(),
        -123, 456, 1_800_000L);
    ClaimStore store = new ClaimStore(tempDirectory.toFile(), Logger.getLogger("SemiClaimTest"));
    store.setPendingLogout(playerId, expected);
    store.save();

    ClaimStore restored = new ClaimStore(tempDirectory.toFile(), Logger.getLogger("SemiClaimTest"));
    restored.load();

    assertEquals(expected, restored.getPendingLogout(playerId));
  }
}
