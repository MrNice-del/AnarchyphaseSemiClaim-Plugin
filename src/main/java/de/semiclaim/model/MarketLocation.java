package de.semiclaim.model;

import java.util.UUID;

/** A player's advertised in-person meeting point. */
public record MarketLocation(UUID worldId, String worldName, int x, int y, int z) {}
