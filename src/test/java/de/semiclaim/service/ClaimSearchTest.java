package de.semiclaim.service;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import de.semiclaim.data.ClaimStore;
import de.semiclaim.model.Claim;
import de.semiclaim.model.ClaimChunk;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ClaimSearchTest {

  private record Position(int x, int z) {}

  @Test
  void visitsExactlyTheOriginalRingsInOrder() {
    List<Position> expected = new ArrayList<>();
    for (int r = 0; r <= 64; r++) {
      for (int x = -r; x <= r; x++) {
        for (int z = -r; z <= r; z++) {
          if (Math.max(Math.abs(x), Math.abs(z)) == r) {
            expected.add(new Position(x - 9, z + 4));
          }
        }
      }
    }
    List<Position> actual = new ArrayList<>();
    int[] result = ClaimSearch.nearest(-9, 4, (x, z) -> {
      actual.add(new Position(x, z));
      return false;
    });
    assertEquals(16641, actual.size());
    assertEquals(expected, actual);
    assertArrayEquals(new int[] {-136, 72}, result);
  }

  @Test
  void firstFreeChunkWinsTiesAcrossZero() {
    assertArrayEquals(new int[] {-8, -8}, ClaimSearch.nearest(0, 0,
        (x, z) -> x != 0 || z != 0));
    assertArrayEquals(new int[] {8, 8}, ClaimSearch.nearest(0, 0, (x, z) -> true));
  }

  @Test
  void indexesByWorldAndRegionEvenAtIdenticalCoordinates(@TempDir Path temp) {
    ClaimStore store = new ClaimStore(temp.toFile(), Logger.getLogger("SemiClaimTest"));
    Claim a = new Claim(UUID.randomUUID(), UUID.randomUUID(), "a", "A", 0);
    Claim b = new Claim(UUID.randomUUID(), UUID.randomUUID(), "b", "B", 0);
    UUID overworld = UUID.randomUUID();
    UUID nether = UUID.randomUUID();
    for (int i = 0; i < 350; i++) {
      a.getChunks().add(new ClaimChunk(overworld, "world", -i, 42));
    }
    ClaimChunk other = new ClaimChunk(nether, "nether", -349, 42);
    b.getChunks().add(other);
    store.getClaims().put(a.getId(), a);
    store.getClaims().put(b.getId(), b);
    ClaimService claims = new ClaimService(null, store, null, null);
    for (ClaimChunk chunk : a.getChunks()) {
      assertSame(chunk, claims.getChunkInClaim(a, overworld, chunk.getX(), 42));
    }
    assertSame(other, claims.getChunkInClaim(b, nether, -349, 42));
    assertNull(claims.getChunkInClaim(a, nether, -349, 42));
    assertNull(claims.getChunkInClaim(b, overworld, -349, 42));
    assertNull(claims.getChunkInClaim(a, overworld, -350, 42));
  }
}
