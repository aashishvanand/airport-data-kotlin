# Contributing to airport-data

## Development Setup

**Requirements:** any JDK from 17 to 27 to run Gradle (9.9). The library is compiled for JDK 21, and that toolchain
is downloaded automatically if it isn't installed. CI builds and tests on JDK 21, 25 (LTS) and 27.

1. Clone the repository:
   ```bash
   git clone https://github.com/aashishvanand/airport-data-kotlin.git
   cd airport-data-kotlin
   ```

2. Build the project:
   ```bash
   ./gradlew build
   ```

3. Run tests:
   ```bash
   ./gradlew test
   ./gradlew test -PtestJdk=27   # run the suite on a specific JDK
   ```

`./gradlew build` runs everything CI does:

- **Tests**, including `DatasetValidationTest`, which checks every record in `data/airports.json`.
- **Lint** with ktlint. `./gradlew ktlintFormat` fixes most findings.
- **API check**: the public API must match `api/airport-data.api`. After an intended change, run
  `./gradlew updateKotlinAbi`, review the diff and commit it. A removed or changed line breaks callers compiled
  against the previous version.
- **Coverage** of at least 85% of lines. `./gradlew koverHtmlReport` shows what is missing.

## Branch Strategy

| Branch | Purpose |
|---|---|
| `main` | Active development. All feature work and bug fixes go here. |
| `release` | Release branch. Merges from `main` when ready to publish a new version. |

- Pushes and PRs to `main` trigger CI and CodeQL only.
- Pushing a version tag (`v*`) on `release` publishes to Maven Central and GitHub Packages and creates a GitHub
  Release. The workflow stops before publishing if the tag is not on `release`, does not match `version` in
  `build.gradle.kts`, or has no `CHANGELOG.md` entry.

## Making Changes

1. Create a feature branch from `main`:
   ```bash
   git checkout main
   git pull origin main
   git checkout -b feature/your-feature-name
   ```

2. Make your changes and ensure tests pass:
   ```bash
   ./gradlew build
   ```

3. Open a pull request against `main`.

## Releasing a New Version

### 1. Update the version number

In `build.gradle.kts`, update the `version` field:

```kotlin
version = "2.0.0"  // update this
```

Rename the `[Unreleased]` section of `CHANGELOG.md` to `[2.0.0] - YYYY-MM-DD` (it becomes the release notes) and
update the version in the README's installation section. Get the change into `main` with a pull request.

### 2. Merge into the release branch

Open a pull request from `main` into `release` and merge it. This publishes nothing yet.

```bash
gh pr create --base release --head main --title "Release 2.0.0"
```

### 3. Tag the release commit

Publishing starts when the tag is pushed, and cannot be undone:

```bash
git fetch origin
git tag -a v2.0.0 origin/release -m "Release v2.0.0: <brief description>"
git push origin v2.0.0
```

### 4. Monitor the release

The publish workflow will automatically:
- Check the tag, the version and the changelog entry
- Run all checks
- Upload signed artifacts of `airport-data` and `airport-data-lite` to Maven Central (via OSSRH Staging API)
- Finalize the deployment with automatic publishing
- Publish to GitHub Packages
- Create a GitHub Release from the changelog entry

Monitor progress at: https://github.com/aashishvanand/airport-data-kotlin/actions

Once the workflow completes, verify the deployment at: https://central.sonatype.com/publishing/deployments

Check that both `airport-data` and `airport-data-lite` have the new version. They typically become resolvable via
`mavenCentral()` within 30 minutes. If a later job failed, use "Re-run failed jobs": it does not upload to Central again.

## Version Guidelines

This project follows [Semantic Versioning](https://semver.org/):

- **PATCH** (1.0.x): Bug fixes, data updates
- **MINOR** (1.x.0): New features, backward-compatible API additions
- **MAJOR** (x.0.0): Breaking API changes

## Project Structure

```
src/main/kotlin/dev/airportdata/
  Airport.kt              - Airport data class and serializers
  AirportData.kt          - Main library API
  AirportDataset.kt       - Shared dataset, indexes and distance search
  AirportFilters.kt       - Typed filters
  AirportSearch.kt        - Ranked search and text normalization
  AirportTools.kt         - LLM tool definitions and dispatcher
  AirportDataException.kt - Custom exception class
  AirportLinks.kt         - External links data class
  AirportStats.kt         - Statistics and distance matrix data classes

src/test/kotlin/dev/airportdata/
  AirportDataTest.kt      - Main test suite
  AirportDatasetTest.kt   - Indexes checked against full scans, lite dataset
  DatasetValidationTest.kt - Checks every record in data/airports.json
  JsParityTest.kt, ParityValidationTest.kt - Behavior shared with airport-data-js

data/
  airports.json           - Raw airport dataset (~11 MB)
```

The `airports.json` file is gzip-compressed at build time into `src/main/resources/airports.json.gz` and embedded in the JAR.
