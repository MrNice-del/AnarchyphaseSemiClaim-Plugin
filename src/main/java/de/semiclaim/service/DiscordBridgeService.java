package de.semiclaim.service;

import de.semiclaim.SemiClaim;
import de.semiclaim.model.Claim;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.logging.Level;

/** Optional HTTP bridge to the Rust Discord notifier. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The bridge intentionally retains its owning plugin instance.")
public final class DiscordBridgeService {
  private final SemiClaim plugin;
  private final HttpClient client;
  private final String baseUrl;
  private final String secret;
  private final boolean enabled;
  private final ConcurrentMap<UUID, LocalDate> alertedClaims = new ConcurrentHashMap<>();

  /** Reads bridge settings and creates a reusable asynchronous HTTP client. */
  public DiscordBridgeService(SemiClaim plugin) {
    this.plugin = plugin;
    enabled = plugin.getConfig().getBoolean("discord.enabled", true);
    String configuredUrl = System.getenv().getOrDefault("SEMICLAIM_DISCORD_API_URL",
        plugin.getConfig().getString("discord.api-url", ""));
    baseUrl = configuredUrl == null ? "" : configuredUrl.replaceAll("/+$", "");
    String configuredSecret = System.getenv().getOrDefault("SEMICLAIM_DISCORD_API_SECRET",
        plugin.getConfig().getString("discord.api-secret", ""));
    secret = configuredSecret == null ? "" : configuredSecret.trim();
    client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    if (enabled && !isConfigured()) {
      plugin.getLogger().warning("Discord alerts need api-url and api-secret in the config.");
    }
  }

  /** Returns whether the bridge has valid connection settings. */
  public boolean isConfigured() {
    return enabled && !baseUrl.isBlank() && !secret.isBlank();
  }

  /** Submits the Minecraft player's one-time Discord link code for validation. */
  public CompletableFuture<Boolean> consumeLink(UUID playerId, String code) {
    String body = "{\"minecraft_uuid\":" + quote(playerId.toString())
        + ",\"code\":" + quote(code.trim().toUpperCase(java.util.Locale.ROOT)) + "}";
    return post("/api/v1/link/consume", body)
        .thenApply(response -> response.statusCode() == 200
            && response.body().contains("\"ok\":true"));
  }

  /** Returns whether the notifier has accepted an alert for this claim today. */
  public boolean hasAlertedClaim(UUID claimId) {
    return currentRaidDay().equals(alertedClaims.get(claimId));
  }

  /** Sends one private raid alert per claim and local raid day after a successful block break. */
  public void notifyRaidBreak(Claim claim) {
    if (!isConfigured()) {
      return;
    }
    LocalDate alertDay = currentRaidDay();
    LocalDate previousAlertDay = alertedClaims.put(claim.getId(), alertDay);
    if (alertDay.equals(previousAlertDay)) {
      return;
    }
    Set<UUID> recipients = new LinkedHashSet<>(claim.getTrusted());
    recipients.add(claim.getOwnerId());
    StringBuilder uuidArray = new StringBuilder("[");
    for (UUID id : recipients) {
      if (uuidArray.length() > 1) {
        uuidArray.append(',');
      }
      uuidArray.append(quote(id.toString()));
    }
    uuidArray.append(']');
    String alertId = claim.getId() + ":" + alertDay;
    String body = "{\"alert_id\":" + quote(alertId)
        + ",\"region_name\":" + quote(claim.getName())
        + ",\"recipient_uuids\":" + uuidArray + "}";
    post("/api/v1/raid-alert", body).whenComplete((response, error) -> {
      if (error != null || response.statusCode() < 200 || response.statusCode() >= 300) {
        alertedClaims.remove(claim.getId(), alertDay);
        plugin.getLogger().log(Level.WARNING,
            "Discord raid alert could not be delivered to the notifier service.", error);
      }
    });
  }

  private LocalDate currentRaidDay() {
    try {
      ZoneId zone = ZoneId.of(plugin.getConfig().getString("raid.time-zone", "Europe/Berlin"));
      return LocalDate.now(zone);
    } catch (RuntimeException exception) {
      return LocalDate.now(ZoneId.of("Europe/Berlin"));
    }
  }

  private CompletableFuture<HttpResponse<String>> post(String path, String body) {
    try {
      HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path))
          .timeout(Duration.ofSeconds(12))
          .header("Content-Type", "application/json")
          .header("X-SemiClaim-Secret", secret)
          .POST(HttpRequest.BodyPublishers.ofString(body))
          .build();
      return client.sendAsync(request, HttpResponse.BodyHandlers.ofString());
    } catch (RuntimeException exception) {
      return CompletableFuture.failedFuture(exception);
    }
  }

  private static String quote(String value) {
    StringBuilder result = new StringBuilder("\"");
    for (int index = 0; index < value.length(); index++) {
      char character = value.charAt(index);
      switch (character) {
        case '\\' -> result.append("\\\\");
        case '"' -> result.append("\\\"");
        case '\n' -> result.append("\\n");
        case '\r' -> result.append("\\r");
        case '\t' -> result.append("\\t");
        default -> {
          if (character < 0x20) {
            result.append(String.format("\\u%04x", (int) character));
          } else {
            result.append(character);
          }
        }
      }
    }
    return result.append('"').toString();
  }
}
