package de.semiclaim.model;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/** A named set of chunks with an additional, private access list inside a claim. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP",
    justification = "The area collections are mutable plugin-owned model state.")
public final class ClaimArea {

  private String name;
  private final Set<String> chunkKeys = new LinkedHashSet<>();
  private final Set<UUID> trusted = new LinkedHashSet<>();

  /** Creates an area with its display name. */
  public ClaimArea(String name) {
    this.name = name;
  }

  public String getName() {
    return name;
  }

  public void setName(String name) {
    this.name = name;
  }

  public Set<String> getChunkKeys() {
    return chunkKeys;
  }

  public Set<UUID> getTrusted() {
    return trusted;
  }
}
