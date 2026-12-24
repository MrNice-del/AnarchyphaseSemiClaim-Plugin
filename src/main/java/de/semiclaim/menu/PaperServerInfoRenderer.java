package de.semiclaim.menu;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;

/** Paper-only dialog renderer. Loaded reflectively so Bukkit and Spigot never link Paper APIs. */
public final class PaperServerInfoRenderer {

  private static final int BODY_WIDTH = 420;
  private static final int BUTTON_WIDTH = 150;

  /** Opens the native Paper dialog. */
  public void open(Player player, String title, Component body,
      List<ServerInfoMenu.GuideButton> buttons, String closeLabel,
      Consumer<String> navigate) {
    DialogBase base = DialogBase.builder(Component.text(title, NamedTextColor.WHITE))
        .canCloseWithEscape(true)
        .pause(false)
        .body(List.of(DialogBody.plainMessage(body, BODY_WIDTH)))
        .build();
    List<ActionButton> actions = new ArrayList<>();
    for (ServerInfoMenu.GuideButton button : buttons) {
      actions.add(ActionButton.builder(Component.text(button.label(), button.color()))
          .width(button.width() > 0 ? button.width() : BUTTON_WIDTH)
          .action(DialogAction.customClick((view, audience) -> navigate.accept(button.route()),
              ClickCallback.Options.builder().uses(1).build()))
          .build());
    }
    ActionButton exit = ActionButton.builder(Component.text(closeLabel, NamedTextColor.WHITE))
        .width(BUTTON_WIDTH)
        .build();
    Dialog dialog = Dialog.create(builder -> builder.empty()
        .base(base)
        .type(DialogType.multiAction(actions, exit, 2)));
    player.showDialog(dialog);
  }
}
