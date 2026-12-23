---
name: update-airport-data
description: Sync data/airports.json from airport-data-js into airport-data-kotlin, regenerate derived data files, check dependencies, bump the patch version and release. Use when the user says the JS library has new airport data, asks to update/sync airports, or asks for a data release.
---

# Update airport data (airport-data-kotlin)

`airport-data-js` is the source of truth for the dataset. This repo ships a copy of it.
Work from the repo root, with a clone of airport-data-js next to it (`../airport-data-js`).
`scripts/check-data-drift.sh` shows whether the two datasets differ without needing that clone.

## 1. Get the new data

```bash
git checkout main && git pull --ff-only
git -C ../airport-data-js fetch origin
git -C ../airport-data-js show origin/main:data/airports.json > data/airports.json
git diff --stat data/airports.json   # nothing changed? stop, there is nothing to release
```

## 2. Scan field types before touching code

Upstream sometimes changes value types (for example, `""` became `null` for missing
`elevation_ft` / `runway_length` in JS 4.0.0). Compare old against new for every field:

```bash
git show HEAD:data/airports.json > /tmp/old_airports.json
python3 - <<'EOF'
import json
from collections import Counter
o = json.load(open('/tmp/old_airports.json')); n = json.load(open('data/airports.json'))
print('count', len(o), '->', len(n))
for f in n[0]:
    co = Counter(type(a.get(f)).__name__ for a in o); cn = Counter(type(a.get(f)).__name__ for a in n)
    if co.keys() != cn.keys():
        print(f, dict(co), '->', dict(cn))
old = {(a['iata'], a['icao']) for a in o}
print('added', [(a['iata'], a['icao'], a['airport']) for a in n if (a['iata'], a['icao']) not in old])
EOF
```

If a field gains a new type (`NoneType`, `str` in a numeric field, and so on), check that the decoder below handles it
and add a test for it. Also read the top of the upstream changelog for data fixes and breaking type changes:
`git -C ../airport-data-js show origin/main:CHANGELOG.md | head -80`.

Decoder: `IntOrEmptySerializer` / `DoubleOrEmptySerializer` in `src/main/kotlin/dev/airportdata/Airport.kt`.
These handle numbers, `""`, and `null` (`JsonNull` is a `JsonPrimitive`). `latitude` / `longitude` are non-null `Double`.

## 3. Regenerate derived files

Nothing to commit here. The `compressAirportData` Gradle task gzips `data/airports.json` into
`src/main/resources/airports.json.gz` at build time, and that file is untracked.
`compressLiteAirportData` writes the smaller dataset of `airport-data-lite` into `build/`.

## 4. Check for dependency updates

The build uses Kotlin 2.4.x, Gradle 9.x and the foojay toolchain resolver (`settings.gradle.kts`). Check for the latest stable versions,
skipping -Beta/-RC releases:
```bash
v(){ curl -s "https://repo1.maven.org/maven2/$1/maven-metadata.xml" | grep -o '<version>[^<]*' | cut -d'>' -f2 | grep -vE -- '-(Beta|RC|M|dev|alpha|beta)' | tail -1; }
v org/jetbrains/kotlin/kotlin-gradle-plugin; v org/jetbrains/kotlinx/kotlinx-serialization-json; v org/jetbrains/kotlinx/kotlinx-coroutines-test
curl -s https://services.gradle.org/versions/current | python3 -c 'import json,sys;print(json.load(sys.stdin)["version"])'
./gradlew wrapper --gradle-version <ver> && ./gradlew wrapper --gradle-version <ver>   # run twice so the wrapper jar/scripts update too
```
Before a Kotlin upgrade, check that CodeQL supports that version, or `codeql.yml` fails.
Keep `kotlinx-serialization-json` on a release that matches the Kotlin plugin version. Run `./gradlew build --warning-mode all`
and fix any deprecations. Check `.github/workflows/*.yml` action versions too.

## 5. Bump the version (patch for data-only updates)

Add a `CHANGELOG.md` entry for the new version, listing the upstream data fixes.

Bump `version = "X.Y.Z"` in `build.gradle.kts` and in the README's installation section.
The publish workflow refuses a tag that does not match the version or has no changelog entry.

## 6. Verify locally (same checks as CI)

```bash
# Gradle runs on JDK 17+. The JDK 21 compile toolchain is auto-provisioned by the foojay resolver.
# CI builds on JDK 21, 25 and 27. -PtestJdk runs the tests on a specific JDK.
./gradlew build --warning-mode all
./gradlew test -PtestJdk=27 --rerun-tasks
grep -ho 'tests="[0-9]*".*errors="[0-9]*"' build/test-results/test/*.xml
```

If a test fails, confirm the failure comes from a real data change (new airport count, corrected
coordinates, and so on) before you update the expected value.

## 7. Open a pull request into main, then wait for CI

Never push to `main` or `release` directly. Stage explicit paths only, and never use `git add .`, because there are
untracked local files. Also add any decoder or test file you changed (for example `src/main/kotlin/dev/airportdata/Airport.kt`, or files under `src/test/kotlin/`).

```bash
git checkout -b data/sync-X.Y.Z
git add build.gradle.kts CHANGELOG.md README.md data/airports.json
git commit -m "feat: sync airport data with airport-data-js and bump version to X.Y.Z"
git push -u origin HEAD
gh pr create --base main --fill
gh pr checks --watch
```
Merge the pull request once CI is green and the CodeRabbit review is addressed.

## 8. Release (only after CI on main is green; publishing is irreversible)

Open a pull request from `main` into `release`:
```bash
gh pr create --base release --head main --title "Release X.Y.Z" --body "<summary from CHANGELOG.md>"
```
`release` holds merge commits that are not on `main`, so don't fast-forward it; always merge through a pull request.
They need no merging back into `main`.

Merging it publishes nothing: publishing runs on a `v*` tag. After the merge, tag the release commit:
```bash
git fetch origin
git tag -a vX.Y.Z origin/release -m "Release vX.Y.Z: <summary>"
git push origin vX.Y.Z
```
A tag delivers two artifacts to two registries plus a GitHub Release, and a green workflow does not prove that Central
finished publishing. Check them all (Central can take about 30 minutes):
```bash
gh run list --workflow publish.yml --limit 1        # maven-central, github-packages and github-release all green
for a in airport-data airport-data-lite; do
  curl -sfI "https://repo1.maven.org/maven2/dev/airportdata/$a/X.Y.Z/$a-X.Y.Z.jar" >/dev/null && echo "$a ok" || echo "$a MISSING"
done
gh release view vX.Y.Z
```
If a job failed, use "Re-run failed jobs" rather than a new tag. If `maven-central` failed, first check
https://central.sonatype.com/publishing/deployments: a version that is already there cannot be uploaded again.
