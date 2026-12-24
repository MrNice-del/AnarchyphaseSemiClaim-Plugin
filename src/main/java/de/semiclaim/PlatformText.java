package de.semiclaim;

import java.util.List;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.chat.ComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Converts Adventure text to Bukkit and Spigot's shared legacy/component APIs. */
public final class PlatformText {

  private static final LegacyComponentSerializer LEGACY =
      LegacyComponentSerializer.legacySection();
  private static final GsonComponentSerializer JSON = GsonComponentSerializer.gson();

  private PlatformText() {}

  /** Serializes a component for Bukkit inventory titles and item metadata. */
  public static String legacy(Component component) {
    return LEGACY.serialize(component);
  }

  /** Serializes component lines for Bukkit item metadata. */
  public static List<String> legacy(List<? extends Component> components) {
    return components.stream().map(LEGACY::serialize).collect(Collectors.toList());
  }

  /** Parses Bukkit item lore into Adventure components while retaining legacy formatting. */
  public static List<Component> components(List<String> lines) {
    return lines.stream().map(LEGACY::deserialize).collect(Collectors.toList());
  }

  /** Returns plain text from a legacy-formatted Bukkit display name. */
  public static String plain(String line) {
    return PlainTextComponentSerializer.plainText().serialize(LEGACY.deserialize(line));
  }

  private static BaseComponent[] toBungee(Component component) {
    return ComponentSerializer.parse(JSON.serialize(component));
  }

  /** Sends a rich chat message while preserving click and hover events on Spigot. */
  public static void send(Player player, Component component) {
    player.spigot().sendMessage(toBungee(component));
  }

  /** Sends MiniMessage-formatted text through the API shared by Bukkit-based servers. */
  public static void sendRich(CommandSender sender, String message) {
    sender.spigot().sendMessage(toBungee(MiniMessage.miniMessage().deserialize(message)));
  }

  /** Sends a rich action bar through the API shared by Bukkit-based servers. */
  public static void actionBar(Player player, Component component) {
    BaseComponent[] message = toBungee(component);
    player.spigot().sendMessage(ChatMessageType.ACTION_BAR, message);
  }

  /** Sends a title using the shared legacy title API. */
  public static void title(Player player, Component title, Component subtitle) {
    player.sendTitle(LEGACY.serialize(title), LEGACY.serialize(subtitle));
  }

  /** Sends a title with explicit fade and stay durations, in ticks. */
  public static void title(Player player, Component title, Component subtitle,
      int fadeIn, int stay, int fadeOut) {
    player.sendTitle(LEGACY.serialize(title), LEGACY.serialize(subtitle),
        fadeIn, stay, fadeOut);
  }
}
