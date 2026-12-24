package de.semiclaim.service;

/** Finds a chunk center by visiting each square ring in X, then Z order. */
final class ClaimSearch {

  private ClaimSearch() {}

  @FunctionalInterface
  interface Availability {
    boolean test(int x, int z);
  }

  static int[] nearest(int startX, int startZ, Availability available) {
    for (int radius = 0; radius <= 64; radius++) {
      for (int x = -radius; x <= radius; x++) {
        // Interior columns contain just the two endpoints. Radius zero uses a unit step.
        int step = Math.abs(x) == radius ? 1 : radius * 2;
        for (int z = -radius; z <= radius; z += step) {
          int candidateX = startX + x;
          int candidateZ = startZ + z;
          if (available.test(candidateX, candidateZ)) {
            return new int[] {candidateX * 16 + 8, candidateZ * 16 + 8};
          }
        }
      }
    }
    return new int[] {startX * 16 + 8, startZ * 16 + 8};
  }
}
