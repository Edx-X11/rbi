# User Guide and Commands

Every command prints its own help: `rbi help <command>`. Options can go before or after positional arguments.

**Shared options**

| Option | Meaning |
|---|---|
| `--root DIR` | The archive to use (default: the archive this folder is inside, or this folder) |
| `--format text\|csv\|json\|md` | Output format for lists and tables (CSV cells that start with `=`, `+`, `-` or `@` are escaped so spreadsheets don't run them) |
| `--out FILE` | Write to a file instead of the screen |
| `--color` / `--no-color` | Force colours on or off (`NO_COLOR=1` works too) |

**Exit codes**: `0` done, `1` something failed (unreadable file, bad crate), `2` the command line was wrong,
`130` interrupted.

---

## `rbi archive`: the Corporate Archive

| Subcommand | What it does |
|---|---|
| `scan [--dry-run]` | Index the folder. New files are filed by guess; moved files (same SHA-256) keep their filing; you get a list of added / changed / removed / moved. |
| `list [filters]` | Every file, with world, owner, department and size. |
| `show <path>` | One file's full record. |
| `file <path or glob> [--world W] [--owner BAA] [--dept D] [--tag a,b] [--untag a] [--notes TEXT]` | File things by hand. Hand-filing is never overwritten by later scans. |
| `search <words> [--content] [filters]` | Search names, notes, tags and filing; `--content` also searches inside text files (up to 5 MB each) and shows up to 5 matching lines. |
| `dupes` | Identical files, grouped, with the space they waste. |
| `report [--out INDEX.md] [--format md\|json] [--title TEXT]` | A catalogue by language, world, department and owner. |
| `snapshot <name> [--note TEXT]` | Copy every file into `.rbi/objects` (each distinct file stored once). |
| `snapshots` | List snapshots. |
| `diff <snapshot> [<other>]` | What changed since a snapshot, or between two. |
| `restore <snapshot> --to DIR [--overwrite]` | Restore into an empty folder (or overwrite with `--overwrite`). Every file's hash is checked; paths that would leave the folder are refused. |
| `udon [glob] [--problems]` | UdonSharp and editor-tool checks (below). |
| `textures [glob] [--problems]` | Texture-set checks (below). |
| `meshes [glob] [--problems]` | OBJ mesh checks (below). |
| `unity` | Unity `.meta` GUID checks (below). |

**Filters**: `--world W --owner BAA --dept D --lang TYPE --tag T --limit N`.

**Globs**: `*` matches within a folder, `**` across folders: `"Assets/**/*.cs"`. Quote them so your shell
doesn't expand them first.

### Examples

```bash
rbi archive file "datapacks/**" --world marshintine --dept surveying --tag datapack
rbi archive file README.md --notes "Rewrite after the RBI rebrand"
rbi archive search "TODO" --content --world harborlight
rbi archive list --owner redbaa --format csv --out redbaa.csv
rbi archive snapshot before-udon-fixes
# ... edit things ...
rbi archive diff before-udon-fixes
```

## World-building inspection (VRChat / Unity)

These read files only; they never change your project.

### `rbi archive udon`

For each UdonSharp behaviour: its sync mode, the number of `[UdonSynced]` fields, and warnings. For each
editor tool (`[MenuItem]` scripts): its menu paths and warnings.

| Warning | Why it matters | Usual fix |
|---|---|---|
| *any player can call these on everyone with SendCustomNetworkEvent* | Public, parameterless methods without a leading `_` are network events in Udon. A modified client can fire them on every player. | Rename local-only methods to `_Name`, or start them with `if (NetworkCalling.InNetworkCall) return;` |
| *network events (sent with SendCustomNetworkEvent here...)* | Shown for information: these are meant to be network events, so any player can also trigger them. Keep them harmless or rate-limited. | |
| *synced state is written when IsMaster* | The master isn't always the owner; non-owner writes are silently reverted. | Check `Networking.IsOwner(gameObject)`, take ownership first. |
| *List<, try/catch, lambda...* | Udon can't compile these. | Arrays, `DataList`, early returns, named methods. |
| *sets X, but Y has no field by that name* | `SerializedObject.FindProperty`, `GetField` and similar calls with a misspelt or renamed field do nothing, without an error. | Use the field's real name (or `nameof`). |
| *needs X, which isn't among the scanned scripts* | The tool looks up or calls a script that isn't in the project (deleted, renamed, or never added). | Add the script or delete the tool. |
| *adds UdonBehaviour by hand* | The program asset and proxy can end up mismatched. | `UdonSharpEditorUtility.AddUdonSharpComponent<T>()` |
| *an empty catch { } hides errors* | Failures disappear. | Log the exception. |

### `rbi archive textures`

Groups `Name_Albedo.png`, `Name_Normal.png`, `Name_Roughness.png` (and many other suffixes) into sets and checks
for sizes that aren't powers of two, sizes over 4096, mixed sizes within a set, and sets with no colour map.

### `rbi archive meshes`

For every `.obj`: triangle count, bounding box in metres, materials and UVs. Flags meshes that look exported in
centimetres, faces that point at missing vertices, many zero-area triangles, missing UVs, UVs outside 0..1 and
more than four materials.

### `rbi archive unity`

Reads `.meta` GUIDs and the references inside `.prefab`, `.unity`, `.mat`, `.asset`, `.controller` and
other YAML assets. Reports duplicate GUIDs, `.meta` files without their asset, assets without a `.meta`, and
references to GUIDs that aren't in the archive (which may be in a package such as the VRChat SDK).

---

## `rbi seed`: Marshintine Surveying

| Subcommand | What it does |
|---|---|
| `info <seed>` | The seed's numbers (structure seed, sister seed), the nearest attempt of every structure, slime chunks nearby and the best 4x4 slime farm. |
| `world <folder \| level.dat \| world_gen_settings.dat> [--all]` | Reads a world's seed, version, spawn and data packs. |
| `structures <seed> [--type a,b] [--radius R] [--near X,Z] [--limit N] [--tp]` | Structure attempts near a point; `--tp` adds `/tp` commands. |
| `slime <seed> [--radius R] [--near X,Z]` | ASCII slime-chunk map and the best 4x4 spot. |
| `groups <seed> --type T [--size 2\|3\|4] [--radius R] [--afk 128]` | Structures close enough to share an AFK spot (double, triple and quad witch huts...). |
| `search --require FILTER [...] [--count N \| --from A --to B \| --file seeds.txt] [--max N] [--save TAG]` | Seeds matching every filter. Uses every CPU core. |
| `random [--count N]` | Random 64-bit seeds. |
| `map <seed> [--out map.svg] [--radius R] [--type ...] [--no-slime] [--size PX]` | An SVG survey map. |
| `types` | Every structure with its spacing, separation, salt and biomes. |

**Version**: `--version 1.21` (default; also `1.16` to `1.20`, and `26.x`). Village spacing, ancient cities,
trail ruins and trial chambers depend on it.

**Seeds** can be numbers or text: text becomes a number the way Minecraft does it (`String.hashCode`).

**Filters** for `search`:

| Filter | Meaning | Example |
|---|---|---|
| `<structure>:<radius>[:<count>]` | at least *count* (default 1) within *radius* blocks | `village:1000:3` |
| `!<structure>:<radius>` | none within *radius* | `!ruined_portal:300` |
| `slime:<radius>:<count>` | at least *count* slime chunks within *radius* | `slime:64:6` |
| `group:<structure>:<radius>:<size>[:<afk>]` | a group of *size* sharing an AFK spot | `group:swamp_hut:3000:4` |

Structure names: `village`, `outpost`, `desert_pyramid`, `jungle_temple`, `swamp_hut`, `igloo`, `monument`,
`mansion`, `ocean_ruin`, `shipwreck`, `ruined_portal`, `ancient_city`, `trail_ruins`, `trial_chambers`,
`buried_treasure` (aliases like `witch_hut` and `pyramid` work too).

> **Attempts, not guarantees.** The positions are where the game *tries* to place a structure; it appears only
> if the biome there allows it. Data packs that change structure sets (some "better structures" packs do)
> change the answers too.

## `rbi vault`: the Seed Vault

Kept in `~/.rbi/seed-vault.json` (or `$RBI_HOME/seed-vault.json`), shared by every archive.

```bash
rbi vault add Marshintine --name HQ --tag hq,farm --notes "Swamp hut 136 blocks from spawn"
rbi vault list --tag farm
rbi vault find hut
rbi vault export --out seeds.json        # and: rbi vault import seeds.json
```

## `rbi crate`: OW2 Import/Export

```bash
rbi crate pack "Assets/**" --out harborlight --label "for the laptop" --world harborlight
rbi crate open harborlight.rbicrate
rbi crate peek harborlight.rbicrate
rbi crate unpack harborlight.rbicrate --to ../elsewhere
```

| Command | What it does |
|---|---|
| `rbi crate pack [path or glob]` | Packs archived files into a crate. `--out` defaults to the archive folder's name, and `.rbicrate` is added when you leave it off. |
| `rbi crate open NAME.rbicrate` | Checks every file, shows the label, date, size and files with a mark for each, then asks *Unpack it?* Unpacks beside the crate into a new folder (`name`, or `name (2)` if that exists). `--to DIR` picks the folder, `--yes` skips the question, `--pause` waits for Enter before closing. A crate that fails its checks is left sealed unless you add `--force`. |
| `rbi crate peek NAME.rbicrate` | Lists what's inside and whether it checks out, without asking anything. Exit code 1 if it doesn't. |
| `rbi crate unpack NAME.rbicrate --to DIR` | Unpacks straight away; `--overwrite` replaces existing files, `--force` unpacks only the files that check out from a crate that fails. |

### Double-clicking a crate

The installers register `.rbicrate` for your account (no admin needed):

- **Windows:** crates get the crate icon. Double-click runs `rbi crate open "<file>" --pause` in a console window; right-click → **Unpack here** skips the question.
- **Linux (KDE, GNOME and others):** the installer adds the `application/x-rbicrate` MIME type, the icon and a hidden `rbi crate open` app. Desktops recognise a crate by its signature, so it works even if the file is renamed.

On both, rbi only becomes what double-click runs when nothing else is set up for crates: if the [RBI Crate app](https://rbicrate.etworks.xyz/) is installed, it keeps double-clicks and rbi is offered under **Open with**. Set `RBI_NO_FILE_TYPE=1` to skip all of this.

Re-running the installer is safe, and it is how machines that already have rbi pick up the file type.

> Why `.rbicrate` and not `.crate`? Rust's `cargo` already uses `.crate` for its packages, so RBI keeps its own name and never takes over those files.

A crate is a zip plus `rbi-crate.json`: each file's path, size and SHA-256, in the shared
[.rbicrate v1.0 format](https://github.com/Edx-X11/rbicrate/blob/main/spec/SPEC.md); rbi keeps each file's filing
(world, owner, department, tags, notes) in the manifest's `meta.rbi`. A crate whose files don't match the manifest
("counterfeit"), lists files that aren't there, holds files that aren't listed, or has paths that try to leave the
target folder fails its checks, and nothing is unpacked unless you add `--force` (then only what checks out is).
Limits: 16 GB unpacked, 200,000 files.

## `rbi script`: RBIScript

```bash
rbi script setup.rbis one two   # run a script; "one" and "two" are its sys.args
rbi script                      # the RBIScript prompt
rbi script check setup.rbis     # find mistakes without running anything
rbi script test                 # run the tests in this folder
rbi script --where              # which rbis.jar is used
rbi script --install            # download RBIScript for rbi to use
```

Runs [RBIScript](https://script.etworks.xyz/) (`.rbis`), the RBIndustries scripting language for installers,
system tools and automation. Everything after `script` goes to `rbis`, so anything `rbis` takes works here.

**Which RBIScript:** the first of `RBIS_JAR`, `~/.rbis/bin/rbis.jar` (the Linux and macOS installer),
`%LOCALAPPDATA%\RBIScript\bin\rbis.jar` (the Windows installer), `/usr/share/java/rbiscript/rbis.jar` (the Arch
package) and `~/.rbi/rbiscript/rbis.jar` (rbi's own copy). With none of them, rbi asks before downloading `rbis.jar`
from GitHub (`--yes` skips the question), checks it against the release's `SHA256SUMS` and that it really is
RBIScript, and only then saves it. It runs inside rbi's own Java, so there's no second start-up wait.

## `rbi weather`: the weather desk

```bash
rbi weather                 # the place in your time zone
rbi weather Tokyo           # a place by name, the start of a name, or its number from --list
rbi weather new york        # names with spaces work without quotes
rbi weather here            # your area, from the location server
rbi weather --list          # every place, with its weather now
rbi weather Glasgow --fahrenheit
rbi weather Glasgow --json  # the checked data, for scripts
```

Live weather from [EDX Live Weather](https://github.com/Edx-X11/E_DX-s-weather-script), the board in E_DX's VRChat
worlds. It shows the current temperature and conditions, today's high and low, the place's local time, feels-like,
humidity and wind, and a 3-day forecast. The bar down the side takes the board's colour for the weather.

**Where the data comes from:** the same file the VRChat board reads, published to GitHub Pages every 30 minutes for
48 places that cover every time zone. With no place given, rbi picks the one whose time zone matches your computer,
the same rule the board uses, and sends nothing about you.

**`here`** asks the board's location server (a Cloudflare Worker), which works out your rough area from your IP
address and stores nothing. With a VPN on, it's the VPN's location. If the server can't be reached, rbi falls back to
the place in your time zone and says so.

**Checks:** every value is checked before it's shown, as on the board. Text loses control and text-direction
characters and is length-capped, numbers must be real and sane, and replies are capped at 256 KB with a 15-second
timeout and no redirects.

## `rbi baafetch`: the Baa Pen

```bash
rbi baafetch              # your machine beside a RedBaa
rbi baafetch --baa blue   # ...or a BlueBaa
rbi baafetch --plain      # gromfetch's exact output, for pasting or scripts
```

[gromfetch](https://github.com/Edx-X11/Gromfetch), rewritten in Java so it ships inside `rbi.jar`. It shows the same
lines and reads them the same way:

| Line | Linux | Windows | macOS |
|---|---|---|---|
| OS, kernel | `/etc/os-release`, `/proc/sys/kernel/osrelease` | the registry (`CurrentVersion`); build 22000+ is reported as Windows 11 | `sw_vers`, `uname -r` |
| Uptime | `/proc/uptime` | PowerShell `TickCount64` | `sysctl kern.boottime` |
| CPU, cores | `/proc/cpuinfo` | the registry, plus `Win32_Processor` cores | `sysctl` |
| Memory | `/proc/meminfo` | Java's total physical memory | Java's total physical memory |
| GPU (every one) | `lspci` (install `pciutils`) | `Win32_VideoController`; Microsoft's software renderer only when there's no real card | `system_profiler` |

Anything it can't read shows as `Unknown`, and each outside program gets six seconds at most.

## `rbi update`

| Command | What it does |
|---|---|
| `rbi update` | Installs the newest release over the running jar, after checking its SHA-256 and that it really is rbi. The old jar is kept as `rbi.jar.old`. |
| `rbi update --check` | Only says whether there's a newer release. |
| `rbi update --jar PATH` | Updates a different `rbi.jar`. |

## `rbi status` and `rbi serve`

`rbi status` prints the quarterly memo: files, lines and size; holdings in BaaBucks by branch (world),
department and Baa; unclaimed files; duplicates.

`rbi serve [--port 8080] [--host 127.0.0.1]` serves the same data as a dashboard: Status, Files (with search
inside files), Duplicates and Survey (seed maps). It only answers GET and HEAD, sends a strict
Content-Security-Policy, and listens on your computer only unless you pass another `--host`, which shares it
with your whole network.
