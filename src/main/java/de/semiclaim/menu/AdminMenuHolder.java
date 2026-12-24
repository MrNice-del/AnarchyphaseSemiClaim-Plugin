package de.semiclaim.menu;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.UUID;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/** Identifies the current page in SemiClaim's operator menu. */
public final class AdminMenuHolder implements InventoryHolder {

  /** Available pages in the operator menu. */
  public enum View {
    DASHBOARD,
    FEATURES,
    CLAIMS,
    CLAIM_DETAIL
  }

  private final View view;
  private final int page;
  private final UUID claimId;
  private final int claimsPage;
  private Inventory inventory;

  /** Creates an operator-menu page. */
  public AdminMenuHolder(View view, int page, UUID claimId) {
    this(view, page, claimId, 0);
  }

  /** Creates a detail page while retaining its parent claim-list page. */
  public AdminMenuHolder(View view, int page, UUID claimId, int claimsPage) {
    this.view = view;
    this.page = page;
    this.claimId = claimId;
    this.claimsPage = claimsPage;
  }

  public View getView() {
    return view;
  }

  public int getPage() {
    return page;
  }

  public UUID getClaimId() {
    return claimId;
  }

  public int getClaimsPage() {
    return claimsPage;
  }

  /** Associates the Bukkit inventory with this page holder. */
  @SuppressFBWarnings(value = "EI_EXPOSE_REP2",
      justification = "The inventory is created and consumed only by AdminMenu.")
  public void setInventory(Inventory inventory) {
    this.inventory = inventory;
  }

  @Override
  @SuppressFBWarnings(value = "EI_EXPOSE_REP",
      justification = "Bukkit requires the holder to return its associated inventory.")
  public Inventory getInventory() {
    return inventory;
  }
}
