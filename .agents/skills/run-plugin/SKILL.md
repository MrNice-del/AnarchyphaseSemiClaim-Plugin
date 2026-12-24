---
name: run-plugin
description: Build, test, and release this PaperMC plugin from source. Use when asked to build the plugin, run its tests, run a single test class, or produce a release JAR.
---

SemiClaim targets Paper 26.3 / Java 25 and requires WorldEdit and WorldGuard. PlaceholderAPI is
optional. Build the shaded JAR for the server's `plugins/` folder and verify it with the test
suites described below.

## Commands

### Windows agent terminal: prevent recurring Gradle hangs

Direct Gradle calls through the agent terminal have repeatedly hung, including after Gradle
reports completion. Apply this procedure to **every Gradle invocation**, including diagnostic
commands. Run a separate process with `--no-daemon --console=plain`, close stdin, redirect both
output streams to a temporary log, and enforce a process deadline shorter than the tool timeout.
Do not use an unbounded `-Wait` or `WaitForExit()`.

PowerShell example (set the terminal tool timeout to at least 120 seconds):

```powershell
$workDir = (Get-Location).Path
$logDir = Join-Path $env:TEMP "opencode"
if (-not (Test-Path -LiteralPath $logDir)) { throw "Missing temporary log directory: $logDir" }
$log = Join-Path $logDir ("gradle-" + [guid]::NewGuid().ToString("N") + ".log")
# Replace "clean build artifactTest" with the requested tasks and options.
$arguments = '/d /s /c ""{0}\gradlew.bat" clean build artifactTest --no-daemon --console=plain --max-workers=2 <NUL >"{1}" 2>&1"' -f $workDir, $log
$process = Start-Process -FilePath $env:ComSpec -ArgumentList $arguments -WorkingDirectory $workDir -WindowStyle Hidden -PassThru
if (-not $process.WaitForExit(90000)) {
    taskkill.exe /PID $process.Id /T /F
    throw "Gradle exceeded 90 seconds; inspect $log before retrying."
}
$process.Refresh()
[pscustomobject]@{ ExitCode = $process.ExitCode; Log = $log }
if ($process.ExitCode -ne 0) { throw "Gradle failed; inspect $log" }
```

Read the log with the file-reading tool and check the exit code before reporting success.
Choose a longer bounded deadline in advance for cold builds/downloads, with a correspondingly
longer tool timeout. After a timeout, inspect the log and any remaining child processes before
retrying. The task commands below are task-selection examples; wrap them using this procedure
when working through a Windows agent terminal.

**OneDrive locking**: If the project resides in OneDrive, the build fails with `Unable to delete directory '...\build\test-results\test\binary'`, delete that directory manually before retrying — OneDrive holds a sync lock on it.

```bash
# Build (runs Checkstyle, SpotBugs, and tests)
./gradlew build
```

### Testing

```bash
# Run tests only
./gradlew test

# Verify the actual shaded plugin (service-free, separate from a live Paper smoke test)
./gradlew artifactTest

# Run one current test class
./gradlew test --tests "de.semiclaim.RaidScheduleTest"
```

Checkstyle enforces Google Java style with `maxWarnings = 0` — the build fails on any warning. SpotBugs runs FindSecBugs. Both run as part of `build`; fix all findings before committing.

The unit suite covers raid schedule and time-zone behavior. `artifactTest` inspects the actual
shaded JAR. Neither suite replaces a live Paper server smoke test with WorldEdit and WorldGuard
installed.

## Release JAR

```bash
./gradlew -Pver="v1.0.0" release
# → build/libs/<project-name>.jar (version stripped from filename for stable tags)
```

Versioning logic (`build.gradle.kts`):
- No `-Pver` → `yyMMdd-HHmm-SNAPSHOT`
- `-Pver=vX.Y.Z-RC-N` -> `X.Y.Z-RC-N-SNAPSHOT`
- `-Pver=vX.Y.Z` -> `X.Y.Z` (stable; `shadowJar` produces `${rootProject.name}.jar` directly)

`release` runs the build and shaded-JAR suite. To test an existing tagged
candidate, use `artifactTest` with its `-Pver` and `-PartifactUnderTest=<path-to-jar>`.

Quote the `-Pver` value to stop the shell/PowerShell from mangling the `=`.

## Maintenance

After adding a dependency, check whether `shadowJar` in `build.gradle.kts` needs a new
`relocate(...)` entry (to avoid classloader clashes with other plugins on the same server) and
a `minimize { exclude(...) }` entry — see the first Gotcha below for why this matters.

Keep these in sync with the current state of the project:

- **`gradle/libs.versions.toml`** — dependency/tooling versions, shared JUnit
  version, full stable Paper API pin, and `minecraft` baseline. The latter supplies
  `supportedMinecraftVersion` for `runServer` and `${MINECRAFT_VERSION}` in `plugin.yml`.
- **`AGENTS.md`** — architecture, versioning logic
- **`.agents/skills/fill-template-plugin/SKILL.md`** — SemiClaim customization workflow
- **`README.md`**, **`docs/usage.md`**, **`docs/customization.md`**, **`docs/releases.md`** —
  feature list, configuration, and PaperMC version mapping
- **`.agents/skills/run-plugin/SKILL.md`** (this file) — build commands, release
  process, shaded package list

## Gotchas

- **`minimize()` and CommandAPI** — CommandAPI discovers classes reflectively, so its dependency
  is explicitly excluded from Shadow's minimizer. Keep this exclusion if packaging changes.
- **OneDrive build lock** — if this repo lives under OneDrive, `./gradlew build` can fail with
  `Unable to delete directory '...\build\classes\java\main'` (or `...\test\binary`, or other
  `build/` subdirectories) because OneDrive holds a sync lock on it. Delete the offending
  directory manually (e.g. `rm -rf build/classes/java/main`) and retry.
- **Commands declared in both `plugin.yml` and `onEnable()`** — CommandAPI registers commands
  programmatically; don't add a matching `commands:` entry to `plugin.yml` or Bukkit
  double-registers it, which CommandAPI flags at startup with a warning.
