package de.semiclaim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.jar.JarFile;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;

class ShadedArtifactTest {

  private static final Path ARTIFACT = Path.of(System.getProperty("artifact.jar"));
  private static final String PACKAGE = System.getProperty("artifact.package");

  @Test
  void containsSemiClaimMetadataAndOnlyBundlesCommandApi() throws Exception {
    try (JarFile jar = new JarFile(ARTIFACT.toFile());
        InputStream yaml = jar.getInputStream(jar.getJarEntry("plugin.yml"))) {
      var descriptor = new PluginDescriptionFile(yaml);
      assertEquals("SemiClaim", descriptor.getName());
      assertEquals(System.getProperty("artifact.version"), descriptor.getVersion());
      assertEquals(System.getProperty("artifact.api"), descriptor.getAPIVersion());
      assertEquals(PACKAGE + "." + descriptor.getName(), descriptor.getMain());
      assertTrue(descriptor.getDepend().contains("WorldGuard"));
      assertTrue(descriptor.getDepend().contains("WorldEdit"));
      assertTrue(descriptor.getSoftDepend().contains("PlaceholderAPI"));
      assertTrue(JavaPlugin.class.isAssignableFrom(classFromArtifact(descriptor.getMain())));
      classFromArtifact(PACKAGE + ".commandapi.CommandAPI");
      assertNotNull(jar.getEntry("config.yml"));
      assertNull(jar.getEntry("dev/jorel/commandapi/CommandAPI.class"));
      assertNull(jar.getEntry("com/sk89q/worldguard/bukkit/WorldGuardPlugin.class"));
      assertNull(jar.getEntry("me/clip/placeholderapi/PlaceholderAPI.class"));
      assertNull(jar.getEntry("org/bukkit/plugin/java/JavaPlugin.class"));
    }
  }

  @Test
  void packagedConfigurationContainsClaimRaidAndVaultSettings() throws Exception {
    try (JarFile jar = new JarFile(ARTIFACT.toFile());
        InputStream input = jar.getInputStream(jar.getJarEntry("config.yml"))) {
      String config = new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
      assertTrue(config.contains("cost-diamonds: 4"));
      assertTrue(config.contains("minimum-gap-chunks: 3"));
      assertTrue(config.contains("logout-resurface-minutes: 120"));
      assertTrue(config.contains("Europe/Berlin"));
      assertTrue(config.contains("chunk-seconds: 45"));
      assertTrue(config.contains("main-chunk-seconds: 120"));
      assertTrue(config.contains("decay-per-second: 0.1"));
      assertTrue(config.contains("activation-cost-per-chunk: 1"));
      assertTrue(config.contains("activation-minimum-cost: 24"));
    }
  }

  private static Class<?> classFromArtifact(String name) throws Exception {
    Class<?> type = Class.forName(name, false, ShadedArtifactTest.class.getClassLoader());
    Path origin = Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
    assertTrue(java.nio.file.Files.isSameFile(ARTIFACT, origin),
        () -> name + " came from " + origin);
    return type;
  }
}
