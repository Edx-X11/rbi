<div align="center">

<img src="docs/brand/rbi-banner.png" alt="RBIndustries: manufacturer of anything and everything. Est. Edinburgh, founded by RedBaa and BlueBaa" width="760">

# RBI Archive

**The RBIndustries Multiverse & Project File Database**

*Manufacturer of anything and everything.*

A free, open-source command-line tool for Windows, macOS and Linux: archive and search your project folders, find Minecraft seed structures and slime chunks, check VRChat and Unity world projects, and show live weather. **[Website](https://rbi.etworks.xyz/)**

[![Java 21](https://img.shields.io/badge/Java-21-E0A458?style=for-the-badge&labelColor=241A17)](https://adoptium.net/)
[![Build](https://img.shields.io/github/actions/workflow/status/Edx-X11/rbi/ci.yml?branch=main&style=for-the-badge&label=build&labelColor=241A17&color=4FA3A8)](https://github.com/Edx-X11/rbi/actions/workflows/ci.yml)
[![Dependencies](https://img.shields.io/badge/runtime%20dependencies-0-4FA3A8?style=for-the-badge&labelColor=241A17)](pom.xml)
[![Licence](https://img.shields.io/badge/licence-MIT-C8414B?style=for-the-badge&labelColor=241A17)](LICENSE.md)
[![Latest release](https://img.shields.io/github/v/release/Edx-X11/rbi?style=for-the-badge&labelColor=241A17&color=E0A458&label=latest)](https://github.com/Edx-X11/rbi/releases/latest)
[![Website](https://img.shields.io/badge/website-rbi.etworks.xyz-F3E6D3?style=for-the-badge&labelColor=241A17)](https://rbi.etworks.xyz/)

<sub>Est. Edinburgh · Headquartered in Marshintine · Founded by RedBaa &amp; BlueBaa</sub>

</div>

---

> **MEMO** from the RBI board (two sheep) to all employees, shareholders and anyone who wandered in
>
> This repository used to be a drawer of loose project files. It is now a corporate archive with a
> filing system, a valuation department, a Minecraft surveying office, a world-building inspector and a
> black-market shipping desk. Nothing has been thrown away. Everything has been *filed*.
>
> Please drink BaaBoost responsibly. Please drink water too.

**What it actually is**: a single, dependency-free Java 21 command-line tool (plus an optional local web
dashboard) for people who keep many small projects across many games:

- 🗂️ **Archive** any folder of projects: index every file, tag it by **world**, **owner** and
  **department**, search names and contents, find duplicates, take snapshots and restore them.
- 🧭 **Survey Minecraft seeds** with Minecraft's real structure placement maths: nearest structures,
  slime chunks, double/quad witch-hut groups, multi-condition seed search and SVG maps.
- 🛠️ **Inspect VRChat / Unity world files**: UdonSharp network-exposure and sync checks, editor tools that
  set fields that don't exist, texture sets, OBJ meshes and broken `.meta` GUID references.
- 📦 **Ship files between machines** as OW2 crates: zips with a signed-off manifest of SHA-256 hashes,
  checked on arrival.
- 💰 **Value everything in BaaBucks**, because a status report without a currency is just a list.

---

## Contents

- [Quick start](#quick-start)
- [A tour of the departments](#a-tour-of-the-departments)
- [The worlds and the cast](#the-worlds-and-the-cast)
- [Project layout](#project-layout)
- [Building, testing and Replit](#building-testing-and-replit)
- [How it's built](#how-its-built)
- [Roadmap](#roadmap)
- [Contributing](#contributing)
- [Licence and credits](#licence-and-credits)

## Quick start

You need **Java 21** or newer ([Temurin](https://adoptium.net/) is a good choice).

```bash
# macOS and Linux
curl -fsSL https://rbi.etworks.xyz/install.sh | sh
```

```powershell
# Windows (PowerShell)
irm https://rbi.etworks.xyz/install.ps1 | iex
```

The installers download the latest `rbi.jar`, check its SHA-256 and put an `rbi` command on your PATH. Then:

```bash
rbi archive scan        # index this folder
rbi status              # the quarterly status report
rbi baafetch            # this machine's details, beside a Baa
rbi weather Glasgow     # live weather, from the EDX Live Weather board
rbi script setup.rbis   # run an RBIScript file
rbi update              # install a newer release when there is one
```

Prefer to do it by hand? Download [`rbi.jar`](https://github.com/Edx-X11/rbi/releases/latest/download/rbi.jar)
and run `java -jar rbi.jar help`. To build from source: `mvn -B package` makes `target/rbi.jar`.

### Updates

Every change to the tool on `main` is built, tested and published as a release automatically, with the jar,
its checksum, the launchers and the data pack attached. `rbi` checks once a day (in the background, never
in CI) and mentions a newer version after a command; `rbi update` downloads it, verifies the SHA-256 and swaps
it in. Nothing installs itself. Set `RBI_NO_UPDATE_CHECK=1` to turn the daily check off.

This repository used to be called **Project-Files**. GitHub forwards the old repository links, and `rbi update`
follows them, but the old website address (`edx-x11.github.io/Project-Files`) no longer works: use the
install lines above.

## A tour of the departments

### 🗂️ The Corporate Archive (`rbi archive`)

```bash
rbi archive scan                                   # index (again): reports added, changed, removed, moved
rbi archive file "archive/python/**" --dept infra --owner redbaa --tag scripts
rbi archive search beacon --content                # names, notes, tags, and inside text files
rbi archive list --world marshintine --lang java
rbi archive dupes                                  # identical files by SHA-256
rbi archive snapshot before-cleanup --note "just in case"
rbi archive diff before-cleanup                    # what changed since then
rbi archive restore before-cleanup --to ../rescued
rbi archive report --out archive/INDEX.md          # Markdown (or --format json) catalogue
```

The index lives in `.rbi/` next to your files. Moves are detected by content, so your hand-filing follows a
file when you rename it. Snapshots store each distinct file once and verify every hash on restore.

### 🧭 Marshintine Surveying (`rbi seed`) and the Seed Vault (`rbi vault`)

```text
$ rbi seed info Marshintine
Marshintine Survey: seed 1077383012
  Seed            1077383012 (from the text "Marshintine")
  Structure seed  1077383012  (lowest 48 bits: decides structures and slime chunks)
  Sister seed     281476054093668  (same structures, different biomes)

Nearest to 0, 0
Structure            X     Z  Blocks  Appears if the biome is
Village           -256  -256     351  plains, meadow, desert, savanna, taiga, snowy plains
Swamp hut            0   128     136  swamp
Ancient city       160    16     170  deep dark (around Y -51)
...
  Best 4x4 slime farm within 512: 6 slime chunks around -416, -64
```

```bash
rbi seed structures 12345 --type village,trial_chambers --radius 3000 --tp
rbi seed slime 12345 --radius 160                  # ASCII slime map + best 4x4 farm spot
rbi seed groups 12345 --type swamp_hut --size 2    # double witch huts, with the AFK spot
rbi seed search --require village:400 --require slime:64:6 --require '!ruined_portal:300' --max 5
rbi seed map 12345 --out marshintine.svg           # an SVG survey map in RBI colours
rbi seed world path/to/world                       # read a world's seed, version and data packs
rbi vault add Marshintine --name "HQ" --tag farm,hq
```

Structure positions are *attempts*: the game still checks the biome there. The placement code is
verified against an independent reference implementation for every structure type (see
[Architecture](https://github.com/Edx-X11/rbi/wiki/Architecture-and-Data-Model)).
Minecraft 26.1+ keeps the seed in `data/minecraft/world_gen_settings.dat`, not `level.dat`; `rbi seed world`
reads both.

### 🛠️ Harborlight Building Inspection (VRChat / Unity)

```bash
rbi archive udon --problems      # UdonSharp scripts and editor tools
rbi archive textures --problems  # Tex_Book_Albedo.png + Tex_Book_Normal.png sets
rbi archive meshes               # OBJ meshes: triangles, size in metres, materials, UVs
rbi archive unity                # .meta GUIDs and prefab / scene / material references
```

What `udon` catches, from real world-building sessions:

- public methods without a leading `_` that **any player can call on everyone** with
  `SendCustomNetworkEvent` (unless they check `NetworkCalling.InNetworkCall`);
- synced state written under `Networking.IsMaster` (the master isn't always the owner);
- `List<T>`, LINQ, lambdas, `try`/`catch` and other C# that Udon can't compile;
- editor tools that set a field the target script doesn't have (`destinationPoint` on a script whose field is
  `destination`): Unity skips those **silently**, so the button "works" and nothing is wired;
- editor tools that call classes that aren't in the project, add `UdonBehaviour` by hand, or swallow errors.

It is a pattern check, not a compiler: Build & Test in the VRChat SDK is still the real proof.

### 🍂 RBI Marshintine Seasons (data pack for Minecraft 26.3)

[`datapacks/rbi-marshintine-seasons`](datapacks/rbi-marshintine-seasons) restyles vanilla biomes into the seasons
of Marshintine: amber **Autumn Woods** with leaf litter, fallen oaks and pumpkin harvests, **RedBaa's Rust Woods**
with fallen dark oaks, misty **Harbour Rainforests**, mossy **Temperate Rainforests**, and **Marshintine
Pastures** dotted with hay bales (and the odd bale of RedBaa red and BlueBaa teal wool). Terrain, biome placement
and structures stay vanilla, so it works on existing worlds: colours change everywhere, new features appear in
new chunks. Drop the folder into `world/datapacks/` and `/reload`.

It's built from vanilla data by `tools/build_rbi_datapack.py` and checked by `tools/check_rbi_datapack.py`
(every reference resolves, no feature-order cycles), which CI runs on every push.

### 📦 OW2 Import/Export (`rbi crate`)

```bash
rbi crate pack "Assets/**" --out harborlight --label "for the laptop"   # makes harborlight.rbicrate
rbi crate open harborlight.rbicrate                 # shows what's inside, asks before unpacking
rbi crate unpack harborlight.rbicrate --to ../elsewhere   # refuses a crate that fails its checks (--force: only what checks out)
```

Crates use the shared [`.rbicrate` format](https://rbicrate.etworks.xyz/): a zip with a SHA-256 for every file, which
the [RBI Crate app](https://rbicrate.etworks.xyz/#download), EDX Quill and the in-browser verifier open too. Crates from
earlier rbi versions still open. The installers register the file type, so double-clicking a crate on Windows or Linux
(KDE and other desktops) opens a window that lists the contents and asks before unpacking, unless the RBI Crate app
already handles crates. Windows also gets an **Unpack here** item on the right-click menu.

OW2 deals between worlds. OW2 does not ask questions. OW2 *does* check every SHA-256.

### 🐑 The Baa Pen (`rbi baafetch`)

```text
    .-~~~-.-~~~-.       edx@marshintine
   (  ~   ~   ~  )_     ────────────────
  (  ~   RB    ~ (o o)  OS      Arch Linux x86_64
   (  ~   ~   ~  )\_/   Kernel  6.18.4-arch1-1
    `-~~~-'-~~~-'       Uptime  2 days 7 hours 33 minutes
      ||      ||        CPU     AMD Ryzen 7 7800X3D 8-Core Processor
                        Cores   8 (16 threads)
                        Memory  31944 MB
                        GPU     NVIDIA Corporation AD107 [GeForce RTX 4060]
                        rbi     2.1 on Java 21
```

[gromfetch](https://github.com/Edx-X11/Gromfetch), RBI edition: the same lines read the same way (OS, kernel,
uptime, CPU, cores, memory and every GPU), beside a Baa in company colours. `--baa blue` swaps RedBaa for BlueBaa;
`--plain` prints gromfetch's exact output with no Baa and no colour. Works on Linux, Windows and macOS. Want it in
every new terminal? `echo 'rbi baafetch' >> ~/.bashrc`.

### 🌦️ The weather desk (`rbi weather`)

```text
 ▌ Glasgow, GB   Local time 07:37
 ▌ 6°  Light rain
 ▌ H 8°   L 3°   Feels 3°   Humidity 89%   Wind 22 km/h
 ▌
 ▌ ■ Sat  7° / 2°     Overcast
 ▌ ■ Sun  9° / 5°     Thunderstorm
 ▌ ■ Mon  3° / -1°    Light snow
```

The [EDX Live Weather](https://github.com/Edx-X11/E_DX-s-weather-script) board from E_DX's VRChat worlds, in your
terminal: the same 48 places, data and colours. `rbi weather` shows the place in your time zone,
`rbi weather Tokyo` (or a place's number) shows that place, `rbi weather here` asks the board's location server
for your area, and `--list` shows every place at once. Add `--fahrenheit` for °F and mph, or `--json` for scripts.
Weather data by [Open-Meteo.com](https://open-meteo.com/) (CC BY 4.0).

### 📜 Scripts (`rbi script`)

`rbi script setup.rbis` runs [RBIScript](https://script.etworks.xyz/), the RBIndustries scripting language for
installers, system tools and automation. Everything after `script` goes to `rbis`, so `rbi script` opens its
prompt, `rbi script check x.rbis` finds mistakes and `rbi script test` runs tests. rbi uses the RBIScript you've
installed; if there isn't one, it offers to download `rbis.jar` from GitHub (checked against the release's SHA-256
sums) into `~/.rbi/rbiscript`. It runs inside rbi's own Java, so it starts straight away. `rbi script --where` shows
which one it uses.

### 💰 Finance: the status report (`rbi status`) and the dashboard (`rbi serve`)

`rbi status` values the archive in **BaaBucks** (5 BB a file, plus 1 BB per 10 lines or 10 KB; OW2 takes
13% for "logistics") and reports by branch, department and Baa.

`rbi serve` opens the same views as a local web page at <http://127.0.0.1:8080> in the dusk palette:
files, duplicates and a survey page that draws seed maps. It listens on your machine only and is read-only.

## The worlds and the cast

Every file can belong to a **world** (a branch office), an **owner** (a Baa) and a **department**.

| World (`--world`) | Game | | Baa (`--owner`) | Role |
|---|---|---|---|---|
| `marshintine` | Minecraft (HQ) | | `redbaa` | Co-founder and CEO |
| `dnd` | Marshintine campaign (D&D 5e) | | `bluebaa` | Co-founder |
| `harborlight` | VRChat (Harborlight Loft) | | `graybaa` | RedBaa's evil doppelganger |
| `rbifarms` | Stardew Valley | | `purplebaa` | BlueBaa's evil doppelganger |
| `tamriel` | Skyrim / ESO | | `greenbaa` | The eco-friendly Baa |
| `bg3`, `corekeeper`, `fallout76`, `lotro` | their games | | `pinkbaa` | Is just PinkBaa |
| `blackdesert`, `aion2` | House Marshintine and friends | | `ow2` | Black-market dealer between worlds |
| `hq` | everything else | | | |

Departments: `rnd`, `surveying`, `baaboost`, `web`, `infra`, `qa`, `import-export`, `archive`.
The [lore page](https://github.com/Edx-X11/rbi/wiki/Lore-and-Multiverse-Integration) explains
who everyone is and how the in-universe names map to real features.

<div align="center"><img src="docs/brand/rbi-cast.jpg" alt="The Complete Baa Multiverse cast lineup" width="640"></div>

## Project layout

```text
rbi/
├── src/main/java/io/github/edxx11/rbi/
│   ├── Rbi.java              entry point and command router
│   ├── cli/                  commands, argument parsing, tables, colours
│   ├── archive/              index, filing, search, snapshots, reports, world-asset checks
│   ├── seed/ structure/      seeds, world files, Minecraft structure placement
│   ├── slime/ farm/ search/  slime chunks, multi-structure farms, seed search
│   ├── library/              the Seed Vault
│   ├── ow2/                  crates
│   ├── report/ render/ web/  BaaBucks, status memo, SVG maps, dashboard
│   ├── lore/                 worlds, Baas, departments
│   └── util/                 JSON, NBT, image sizes, atomic writes
├── src/test/                 JUnit 5 tests and reference placement vectors
├── tools/                    placement reference for the tests; data pack build and check scripts
├── datapacks/                RBI Marshintine Seasons (Minecraft 26.3 data pack)
├── archive/                  "The Basement": older projects, with salvage notes and INDEX.md
├── docs/brand/               RBI art
├── wiki/                     source of the GitHub wiki and the website's guide pages
├── site/                     the website: build script, styles, fonts
├── dist/                     launchers (rbi, rbi.cmd) and installers
└── .github/workflows/        CI, releases and wiki publishing
```

## Building, testing and Replit

```bash
mvn -B verify            # compile with -Xlint:all, run every test, build target/rbi.jar
mvn -B -q exec:java -Dexec.args="seed info Marshintine"   # run without building the jar
```

CI builds on every push and pull request, smoke-tests the jar, checks the data pack and builds the website.
Merging to `main` then does the rest: **Release** publishes `v<series>.<build>` (the series, like `2.1`, is
`<revision>` in `pom.xml`) and **Pages** rebuilds [the website](https://rbi.etworks.xyz/).

**Replit**: import the repository and press **Run**. It builds the jar and prints the status report; then
use the Shell tab (`java -jar target/rbi.jar help`). The dashboard only listens on 127.0.0.1, so it isn't
exposed on Replit's public URL.

## How it's built

- **No runtime dependencies.** JSON, NBT (gzip / zlib / raw), PNG/JPEG headers, zips and the web server
  (`jdk.httpserver`) all come from the JDK or small readers in `util/`.
- **Safe by default.** Writes are atomic with `.bak` copies; snapshot and crate extraction refuse paths that
  leave the target folder; the dashboard sends a strict Content-Security-Policy and escapes everything.
- **Correct maths, checked twice.** Structure placement follows Minecraft's `random_spread` algorithm and is
  compared against a separate Python implementation on thousands of values.
- **Locale-proof output.** Numbers and reports are formatted the same on every machine.

More in the wiki: [Getting Started](https://github.com/Edx-X11/rbi/wiki/Getting-Started) ·
[User Guide](https://github.com/Edx-X11/rbi/wiki/User-Guide-and-Commands) ·
[Architecture](https://github.com/Edx-X11/rbi/wiki/Architecture-and-Data-Model) ·
[Roadmap](https://github.com/Edx-X11/rbi/wiki/Future-Roadmap-and-Contributing).

## Roadmap

- [x] Archive, filing, search, snapshots, reports, crates, status, dashboard
- [x] Seed survey: 15 structure types, slime chunks, farm groups, multi-filter search, SVG maps
- [x] World inspection: UdonSharp, textures, OBJ meshes, Unity GUIDs
- [x] RBI Marshintine Seasons data pack (26.3)
- [ ] True RBI biomes with their own placement (needs the 26.3 server's `--reports` biome parameter list)
- [ ] Biome checks for structure attempts (a biome source port, so "attempt" becomes "confirmed")
- [ ] Watch mode: `rbi archive scan --watch`
- [ ] Fix-it mode for the UdonSharp checker (suggest the `_` rename or the `InNetworkCall` guard as a patch)
- [ ] An E_DX Rose theme for the dashboard alongside the dusk palette

## Contributing

Issues and pull requests are welcome. Please run `mvn -B verify` before opening a PR, keep the tool free of
runtime dependencies, and add a test for any bug you fix. New lore is welcome too, as long as the CEO approves.
See [Future Roadmap and Contributing](https://github.com/Edx-X11/rbi/wiki/Future-Roadmap-and-Contributing).

## Licence and credits

MIT, see [LICENSE.md](LICENSE.md). RBIndustries, the Baas, Marshintine, Harborlight Loft and all associated
art are by EDX (RedBaa). Minecraft is a trademark of Mojang; VRChat, Unity and the other games named here
belong to their owners. This project isn't affiliated with any of them.

<div align="center">
<img src="docs/brand/rbi-logo.png" alt="The RB Industries seal" width="96"><br>
<sub>Filed by the RBI Records Department. The coffee machine is still broken.</sub>
</div>
