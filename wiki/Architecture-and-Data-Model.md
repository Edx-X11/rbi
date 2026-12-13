# Architecture and Data Model

## Shape of the code

```text
io.github.edxx11.rbi
├── Rbi                 main(): parses global flags, routes to a Command, maps errors to exit codes
├── cli/                one class per command + Args (parsing), Console (colours), Table (text/CSV/JSON/MD)
├── archive/            ArchiveDb (the index), FileCatalog (walking and describing files), Classifier
│                       (guessing world/department), ArchiveQuery (content search), SnapshotStore,
│                       CatalogReport, and the world checks: UdonScan, TextureSets, MeshCheck, UnityRefs
├── seed/               WorldSeed (parsing, structure seed, sister seeds), WorldInfo (level.dat & friends)
├── structure/          McVersion, StructureType, StructurePlacement, StructureLocator
├── slime/ farm/        SlimeChunks (prefix sums for the best 4x4), GroupFinder + Circle (AFK spots)
├── search/             Filter (sealed interface), FilterParser, SeedSource, SeedSearch (parallel)
├── library/            SeedLibrary: the Seed Vault
├── ow2/                Crate: pack / peek / unpack with manifest checks
├── report/             BaaBucks, StatusReport
├── render/             SvgMap
├── web/                Dashboard (jdk.httpserver, virtual threads)
├── lore/               World, Baa, Department enums
└── util/               Json, Nbt, ImageSize, AtomicFiles, Sizes
```

Commands are thin: they parse arguments and print. Everything they call is plain Java with no console or
file-system assumptions beyond a root `Path`, which is what the tests exercise.

## Design rules

1. **No runtime dependencies.** The jar is the JDK plus this code. JUnit 5 is test-scope only.
2. **Never lose data.** Index and vault writes go to a temporary file first, then replace the old one, which
   is kept as `.bak`. Restores and unpacks refuse to overwrite unless asked.
3. **Treat input as hostile.** Zips, snapshots, NBT and JSON have size and depth limits; extracted paths are
   resolved and checked against the target folder; the dashboard escapes all text and sends a CSP.
4. **Locale-proof.** Numbers are formatted with `Locale.ROOT`, so reports are identical everywhere.
5. **Honest output.** Structure positions are labelled as attempts; the Udon checker says it's a pattern check.

## On-disk formats

### `.rbi/archive.json`

```json
{
  "format": "rbi-archive",
  "formatVersion": 1,
  "company": "RBIndustries: manufacturer of anything and everything",
  "lastScan": "2026-12-11T06:22:00Z",
  "entries": [
    {
      "path": "archive/python/perf.py",
      "sha256": "3f1c...",
      "bytes": 1840,
      "lines": 52,
      "language": "Python",
      "world": "hq",
      "owner": "redbaa",
      "department": "infra",
      "tags": ["basement"],
      "notes": "",
      "handFiled": true,
      "firstSeen": "2026-12-11T06:22:00Z",
      "lastChanged": "2026-12-11T06:22:00Z"
    }
  ],
  "snapshots": [ { "name": "before-cleanup", "createdAt": "...", "note": "...", "files": { "path": "sha256" } } ]
}
```

- `lines` is `-1` for binary files. `world` and `owner` may be `null` (unclaimed).
- `handFiled: true` means a person filed it; scans never overwrite hand filing.
- Paths always use `/`, relative to the archive root.

### `.rbi/objects/`

Snapshot contents, stored by SHA-256 (`objects/3f/1c...`), so each distinct file is stored once however many
snapshots contain it. Restores re-hash every object before writing it.

### `~/.rbi/seed-vault.json`

`"format": "rbi-seed-vault"`; seeds are stored as **strings** so 64-bit values survive JavaScript and
spreadsheets intact. Each seed has a name, notes, tags, a Minecraft version, the date it was added, and the original text if it was
typed as words.

### Crates (`*.rbicrate`)

Crates follow the shared [.rbicrate v1.0 specification](https://github.com/Edx-X11/rbicrate/blob/main/spec/SPEC.md),
written and checked by the `xyz.etworks.rbicrate` package: the RBI Crate library, copied unchanged into
`src/main/java/xyz/etworks/rbicrate/` so rbi keeps no dependencies. `ow2/Crate.java` is rbi's side of it.

1. **`mimetype`**, first and stored uncompressed, containing `application/x-rbicrate`. Because a zip's first
   local header is 30 bytes and then the name, the bytes `mimetypeapplication/x-rbicrate` always sit at
   offset 30. That is the signature desktops (shared-mime-info magic) and `Crate.hasSignature` look for.
2. **`rbi-crate.json`**: spec version 1.0, kind `project-archive`, a new UUID, the label as `name`, the time, and
   for every file its path under `files/`, size and SHA-256. rbi's filing (world, owner, department, tags, notes)
   goes in `meta.rbi`, keyed by path.
3. **`files/...`**, the packed files; already-compressed formats are stored, the rest deflated.

Writing goes to `NAME.rbicrate.tmp`, which is flushed, verified in full, and then moved over the target. Opening
checks the header, the manifest, every hash and size, files missing or unlisted, and unsafe paths.

Crates from earlier rbi versions still open, read-only: format 2 (`application/vnd.rbi.crate`, rbi 2.2 to 2.x) and
format 1 (`*.crate.zip`, no `mimetype` entry); `rbi crate open` notes that they're the older format.

## BaaBucks

```text
value(file) = 5 BB + (text ? lines / 10 : bytes / 10 KiB)    (integer division)
OW2's cut   = 13% of the total, rounded
```

BaaBucks are fictional and have no exchange rate. OW2 disputes this.

## The surveying maths

Minecraft places most structures with a **random spread**: the world is cut into square *regions* of
`spacing` chunks, and each region gets one attempt:

```text
region     = floorDiv(chunk, spacing)
random     = new java.util.Random(regionX * 341873128712 + regionZ * 132897987541 + worldSeed + salt)
offset     = linear:     nextInt(spacing - separation)
             triangular: (nextInt(spacing - separation) + nextInt(spacing - separation)) / 2
chunk      = region * spacing + offset      (x first, then z)
```

| Structure | Salt | Spacing / separation | Spread |
|---|---|---|---|
| Village | 10387312 | 34 / 8 (32 before 1.18) | linear |
| Pillager outpost | 165745296 | 32 / 8, plus a 1-in-5 roll | linear |
| Desert pyramid, jungle temple, swamp hut, igloo | 14357617-14357620 | 32 / 8 | linear |
| Ocean monument | 10387313 | 32 / 5 | triangular |
| Woodland mansion | 10387319 | 80 / 20 | triangular |
| Ocean ruin | 14357621 | 20 / 8 | linear |
| Shipwreck | 165745295 | 24 / 4 | linear |
| Ruined portal | 34222645 | 40 / 15 | linear |
| Ancient city (1.19+) | 20083232 | 24 / 8 | linear |
| Trail ruins (1.20+) | 83469867 | 34 / 8 | linear |
| Trial chambers (1.21+) | 94251327 | 34 / 12 | linear |
| Buried treasure | 10387320 | every chunk, 1% chance | per chunk |

Slime chunks use the well-known formula
`new Random(seed + x*x*0x4c1906 + x*0x5ac0db + z*z*0x4307a7L + z*0x5f24f ^ 0x3ad8025fL).nextInt(10) == 0`.

Only the lowest 48 bits of the seed reach `java.util.Random`, so seeds that differ only in the top 16 bits
("sister seeds") have identical structures and slime chunks but different biomes.

### How it's checked

`tools/reference_placement.py` is a separate, from-scratch Python implementation of the same algorithm (its own
48-bit LCG, no shared code). It generated `src/test/resources/placement-vectors.csv` (4,309 rows); the tests
compare the Java results with it for every structure type and version. Any difference fails the build.

### World files

`WorldInfo` reads `level.dat` (gzip NBT) for the version, spawn and data packs, and the seed from
`Data.WorldGenSettings.seed` (1.16-1.21) or `RandomSeed` (older). Minecraft 26.1 moved world generation
settings to `data/minecraft/world_gen_settings.dat`; `WorldInfo` looks there when given a world folder.

## The world-asset checks

All four are text or header readers; none load Unity or run code.

- **UdonScan** strips comments, finds the class and its `UdonBehaviourSyncMode`, counts `[UdonSynced]`
  fields, lists public parameterless methods (minus overrides, `_`-prefixed, `[NetworkCallable]`, methods that
  check `NetworkCalling.InNetworkCall`, and ones the script itself sends as network events), and looks for
  C# Udon can't compile. For editor tools it collects the field names they set and the scripts they use, then
  **cross-checks** them against the scanned behaviours.
- **TextureSets** reads PNG/JPEG headers only.
- **MeshCheck** streams OBJ text; 1-based and negative indices are both handled.
- **UnityRefs** reads `guid:` lines from `.meta` files and every `guid:` reference in YAML assets, ignoring
  Unity's built-in resource GUIDs.

## Testing

`mvn verify` runs the JUnit 5 suite: placement vectors, slime chunks, groups, seed search, JSON, NBT (synthetic
`level.dat` files for 1.20, 26.x and pre-1.16), the vault, the archive (scan, move detection, snapshots,
restore safety), the classifier, textures, Udon/mesh/Unity checks, crates (counterfeit and `../` escapes), the
status report, CLI argument handling and the dashboard (status codes, escaping, methods).
