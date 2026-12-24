package de.semiclaim.model;

import java.math.BigDecimal;
import java.util.UUID;

/** A player-created trade advertisement; it never transfers items or currency. */
public record TradeListing(long id, UUID ownerId, String ownerName, Type type, String subject,
                           String material, int amount, BigDecimal price, String currency,
                           long createdAtMillis, String customName, String itemData,
                           boolean active, long expiresAtMillis) {

  /** Returns whether this listing is currently visible in the public market. */
  public boolean isActiveAt(long timestamp) {
    return active && expiresAtMillis > timestamp;
  }

  /** Returns whether this listing has passed its expiration time. */
  public boolean isExpiredAt(long timestamp) {
    return expiresAtMillis <= timestamp;
  }

  /** The three public advertisement categories. */
  public enum Type {
    SELLING,
    ORDER,
    SERVICE
  }
}
