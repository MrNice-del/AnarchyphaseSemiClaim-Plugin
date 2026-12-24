package de.semiclaim.menu;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.UUID;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/** Marker for SemiClaim's home and Region Vault inventories. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP",
    justification = "Bukkit requires the holder to retain and return its associated inventory.")
public final class ClaimMenuHolder implements InventoryHolder {

  /** Distinguishes the dashboard from the Region Vault. */
  public enum View {
    HOME,
    CLAIM_LIST,
    AREA_LIST,
    AREA_DETAIL,
    AREA_MEMBERS,
    AREA_CHUNK_DETAIL,
    AREA_DELETE_CONFIRM,
    REGION_SETTINGS,
    CHUNK_DETAIL,
    REGION_MEMBERS,
    CHUNK_MEMBERS,
    VAULT
  }

  private final View view;
  private final UUID claimId;
  private final UUID worldId;
  private final int chunkX;
  private final int chunkZ;
  private final int page;
  private final int returnPage;
  private final String areaName;
  private final View parentView;
  private Inventory inventory;

  /** Identifies the menu kind and, when applicable, its claim record. */
  public ClaimMenuHolder(View view, UUID claimId) {
    this(view, claimId, null, 0, 0, 0);
  }

  /** Identifies a claim-list page or a selected claim chunk. */
  public ClaimMenuHolder(View view, UUID claimId, UUID worldId, int chunkX, int chunkZ,
      int page) {
    this(view, claimId, worldId, chunkX, chunkZ, page, 0);
  }

  /** Identifies a vault page and the claim-list page to return to. */
  public ClaimMenuHolder(View view, UUID claimId, UUID worldId, int chunkX, int chunkZ,
      int page, int returnPage) {
    this(view, claimId, worldId, chunkX, chunkZ, page, returnPage, null, null);
  }

  /** Identifies an area view or a detail view's return destination. */
  public ClaimMenuHolder(View view, UUID claimId, UUID worldId, int chunkX, int chunkZ,
      int page, int returnPage, String areaName, View parentView) {
    this.view = view;
    this.claimId = claimId;
    this.worldId = worldId;
    this.chunkX = chunkX;
    this.chunkZ = chunkZ;
    this.page = page;
    this.returnPage = returnPage;
    this.areaName = areaName;
    this.parentView = parentView;
  }

  public View getView() {
    return view;
  }

  public UUID getClaimId() {
    return claimId;
  }

  public UUID getWorldId() {
    return worldId;
  }

  public int getChunkX() {
    return chunkX;
  }

  public int getChunkZ() {
    return chunkZ;
  }

  public int getPage() {
    return page;
  }

  public int getReturnPage() {
    return returnPage;
  }

  public String getAreaName() {
    return areaName;
  }

  public View getParentView() {
    return parentView;
  }

  public void setInventory(Inventory inventory) {
    this.inventory = inventory;
  }

  @Override
  public Inventory getInventory() {
    return inventory;
  }
}
