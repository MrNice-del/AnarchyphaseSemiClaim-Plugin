package de.semiclaim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import de.semiclaim.data.FirstJoinStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FirstJoinStoreTest {

  @Test
  void preservesOrdinalAndSuppressesDuplicatesAfterReload(@TempDir Path temp) throws Exception {
    Logger logger = Logger.getLogger("SemiClaimTest");
    FirstJoinStore initial = new FirstJoinStore(temp.toFile(), logger);
    UUID player = UUID.randomUUID();
    assertEquals(1, initial.recordFirstJoin(player, false));
    assertFalse(Files.exists(temp.resolve("first-joins.yml.tmp")));
    FirstJoinStore loaded = new FirstJoinStore(temp.toFile(), logger);
    loaded.load();
    assertEquals(0, loaded.recordFirstJoin(player, false));
    assertEquals(0, loaded.recordFirstJoin(UUID.randomUUID(), true));
    assertEquals(2, loaded.recordFirstJoin(UUID.randomUUID(), false));
  }
}
