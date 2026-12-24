# Releases and compatibility

SemiClaim targets Paper 26.3 and Java 25. Spigot and Folia compatibility is not claimed. The build pins the full Paper API version in `gradle/libs.versions.toml` and compiles against the same WorldGuard, WorldEdit, and optional PlaceholderAPI API versions listed in the catalog.

## Versioning

- No `-Pver` value produces a UTC timestamp snapshot: `yyMMdd-HHmm-SNAPSHOT`.
- `-Pver=vX.Y.Z-RC-N` produces `X.Y.Z-RC-N-SNAPSHOT`.
- `-Pver=vX.Y.Z` produces the stable version `X.Y.Z`.

For a local build, use Java 25 and run:

```text
./gradlew clean build artifactTest
```

To create the release artifact for a tag:

```text
./gradlew "-Pver=v1.0.0" release
```

The release task runs the normal build and `artifactTest`. The shaded JAR is the only packaged plugin artifact. A clean stable build produces `build/libs/SemiClaim.jar`; a snapshot includes its version in the file name.

## What the checks cover

`build` runs Checkstyle, SpotBugs, and the unit suite. `artifactTest` runs against the actual shaded JAR and checks plugin metadata, bundled configuration, CommandAPI relocation, and that server-provided APIs are not bundled. This does not replace loading the plugin on a live Paper server.

GitHub Actions run builds on Ubuntu and Windows. The tag workflow verifies a release JAR on both platforms before attaching that same JAR to a draft release.
