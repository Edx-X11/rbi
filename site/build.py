#!/usr/bin/env python3
"""
Builds the RBI Archive website (GitHub Pages) into _site/.

  python3 site/build.py --map marshintine.svg [--release release.json] [--out _site]

--map      an SVG from `rbi seed map` (the survey plate on the home page)
--status   accepted for older workflows; no longer shown
--release  GitHub's JSON for the latest release (optional; the page says "first release soon" without it)

The guide pages come from wiki/*.md, so the site and the wiki never disagree.
Needs: Python 3.10+ and the `markdown` package.
"""
import argparse
import datetime as dt
import html
import json
import re
import shutil
from pathlib import Path
from urllib.parse import urlparse

import markdown

ROOT = Path(__file__).resolve().parent.parent
REPO = "Edx-X11/rbi"
SITE_URL = "https://rbi.etworks.xyz/"
RELEASES = f"https://github.com/{REPO}/releases"

# what each guide page says in search results
GUIDE_DESC = {
    "getting-started.html": "Install RBI Archive on Windows, macOS or Linux: set up Java 21, run the one-line installer, archive your first project and survey a Minecraft seed.",
    "guide.html": "Every RBI Archive command explained: archive projects, check VRChat and Unity world assets, map Minecraft seed structures, crates and live weather.",
    "architecture.html": "How RBI Archive works inside: the shape of the code, on-disk formats, .rbicrate files, the Minecraft structure maths and the VRChat world checks.",
    "lore.html": "The story behind RB Industries and the RBI Archive: the fictional company, its multiverse, and how the lore ties into the tool.",
    "roadmap.html": "What's planned next for RBI Archive and how to contribute: reporting problems, suggesting features and sending pull requests on GitHub.",
}
GUIDE = [  # (wiki file, page, nav title)
    ("Getting-Started.md", "getting-started.html", "Getting started"),
    ("User-Guide-and-Commands.md", "guide.html", "Commands"),
    ("Architecture-and-Data-Model.md", "architecture.html", "How it works"),
    ("Lore-and-Multiverse-Integration.md", "lore.html", "The lore"),
    ("Future-Roadmap-and-Contributing.md", "roadmap.html", "Roadmap"),
]
WIKI_LINKS = {Path(f).stem.replace("-", " "): page for f, page, _ in GUIDE}
WIKI_LINKS["Home"] = "index.html"

# Map legend: the colours `rbi seed map` uses (render/SvgMap.java).
LEGEND = [("Village", "#E0A458"), ("Pillager outpost", "#C8414B"), ("Desert pyramid", "#D9B98C"),
          ("Jungle temple", "#6FA36B"), ("Swamp hut", "#9A7FB8"), ("Igloo", "#F3E6D3"),
          ("Ocean monument", "#4FA3A8"), ("Woodland mansion", "#8E3B3F"), ("Ocean ruin", "#7FC4C8"),
          ("Shipwreck", "#B08A6A"), ("Ruined portal", "#7A5C9E"), ("Ancient city", "#2F6F73"),
          ("Trail ruins", "#C9825A"), ("Trial chambers", "#E8C27F"), ("Slime chunk", "#8FAE7A")]

FEATURES = [  # (what it is, command, what it does)
    ("Project archive", "rbi archive", "Index any folder of projects. Tag files by project, owner and category, search inside "
     "them, find duplicates, and take snapshots you can restore with every file's hash checked."),
    ("Minecraft seed tools", "rbi seed", "Minecraft's own structure placement for 15 structure types, plus slime chunks, quad "
     "witch huts and multi-filter seed search. Draws maps like the one above."),
    ("Seed library", "rbi vault", "Save seeds with names, notes and tags, and export them as CSV, JSON or Markdown."),
    ("VRChat world checks", "rbi archive udon", "Checks Unity and VRChat world projects: UdonSharp methods any player can trigger, "
     "editor tools that set fields that don't exist, texture sets, OBJ meshes and broken .meta GUIDs."),
    ("Verified file bundles", "rbi crate", "Pack files into a .rbicrate with a SHA-256 for every file. Double-click one to look "
     "inside; unpacking stops if anything has been changed."),
    ("Project summary", "rbi status", "A one-screen report of what's in the archive: files, lines and size by project and category."),
    ("Weather", "rbi weather", "Live weather for 48 places, or where you are: the board from E_DX's VRChat worlds, with a "
     "3-day forecast, in your terminal."),
    ("System info", "rbi baafetch", "Your OS, CPU, memory and every GPU at a glance, on Linux, Windows and macOS."),
    ("Scripts", "rbi script", "Run RBIScript files: installers, system tools and automation in the RBIndustries "
     "scripting language."),
    ("Minecraft data pack", "datapacks/", "Marshintine Seasons for Minecraft 26.3: seasonal forests, rainforests and meadows."),
]

SEASONS = [  # name, colour, ink, vanilla biome  (colours from tools/build_rbi_datapack.py)
    ("Autumn Woods", "#d9822b", "#160c12", "forest"),
    ("RedBaa's Rust Woods", "#9c3b2a", "#f1dfe3", "dark forest"),
    ("Seasonal Birchwood", "#b8ac58", "#160c12", "birch forest"),
    ("Harbour Rainforest", "#4fa3a8", "#160c12", "jungle"),
    ("Temperate Rainforest", "#447034", "#f1dfe3", "old-growth taiga"),
    ("Marshintine Pastures", "#e8c27f", "#160c12", "plains and meadow"),
]


def esc(s: str) -> str:
    return html.escape(s, quote=True)


def jsonld(rel: dict | None) -> str:
    """What search engines read as "this is a free app, by this person" (schema.org)."""
    data = {
        "@context": "https://schema.org", "@type": "SoftwareApplication", "@id": SITE_URL + "#app",
        "name": "RBI Archive", "alternateName": ["rbi", "rbi.jar", "RBIndustries Archive"],
        "description": "A free, single-file command-line tool: archive and snapshot project folders, search Minecraft seeds "
                       "and map structures, check Unity and VRChat world projects, pack verified .rbicrate bundles, and show live weather.",
        "url": SITE_URL, "applicationCategory": "DeveloperApplication", "operatingSystem": "Windows, macOS, Linux (Java 21)",
        "isAccessibleForFree": True, "offers": {"@type": "Offer", "price": "0", "priceCurrency": "GBP"},
        "license": "https://opensource.org/licenses/MIT", "downloadUrl": RELEASES, "image": SITE_URL + "rbi-banner.png",
        "author": {"@type": "Person", "@id": "https://maddie.etworks.xyz/#me", "name": "Maddie/Matta",
                   "alternateName": ["E_DX", "Edx-X11", "Maddie", "Matta"], "url": "https://maddie.etworks.xyz/",
                   "sameAs": ["https://github.com/Edx-X11", "https://etworks.xyz/"]},
        "creator": {"@id": "https://maddie.etworks.xyz/#me"}, "publisher": {"@id": "https://maddie.etworks.xyz/#me"},
        "disambiguatingDescription": "RBI Archive (rbi) is a command-line tool for archiving project folders, searching Minecraft "
                                     "seeds and checking VRChat world projects, made by Maddie/Matta (E_DX).",
        "sameAs": [f"https://github.com/{REPO}"],
    }
    if rel and rel.get("tag_name"):
        data["softwareVersion"] = rel["tag_name"].lstrip("v")
    return '\n<script type="application/ld+json">' + json.dumps(data, ensure_ascii=False).replace("</", "<\\/") + "</script>"


def page(title: str, body: str, current: str, description: str, path: str = "", extra_head: str = "", robots: str = "index, follow") -> str:
    nav = [("index.html", "Home"), ("getting-started.html", "Get started"), ("guide.html", "Commands"),
           (RELEASES, "Releases"), (f"https://github.com/{REPO}", "GitHub")]
    links = "".join(
        f'<a href="{href}"{" aria-current=\"page\"" if href == current else ""}>{label}</a>' for href, label in nav)
    full_title = ("RBI Archive: archive tool, Minecraft seed finder, VRChat checks" if current == "index.html"
                  else f"{title} · RBI Archive")
    canonical = SITE_URL + ("" if path in ("", "index.html") else path)
    return f"""<!doctype html>
<html lang="en-GB">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>{esc(full_title)}</title>
<meta name="description" content="{esc(description)}">
<meta name="robots" content="{robots}">
<meta name="google-site-verification" content="t77h4sggH3XgYMzs8NRdiyl2HV5ctr5A-AEgLKgyeEc">
<meta name="theme-color" content="#160c12" media="(prefers-color-scheme: dark)">
<meta name="theme-color" content="#fbf4f5" media="(prefers-color-scheme: light)">
<script>try{{var t=localStorage.getItem('edx-theme');if(t==='light'||t==='dark')document.documentElement.dataset.theme=t}}catch(e){{}}</script>
<meta property="og:title" content="{esc(full_title)}">
<meta property="og:description" content="{esc(description)}">
<meta property="og:image" content="{SITE_URL}rbi-banner.png">
<link rel="canonical" href="{canonical}">
<meta property="og:url" content="{canonical}">
<meta property="og:type" content="website">
<meta property="og:site_name" content="RBI Archive">
<meta name="author" content="Maddie/Matta (E_DX)">{extra_head}
<meta name="twitter:card" content="summary_large_image">
<link rel="icon" href="rbi-seal.png">
<link rel="preload" href="fonts/SourceSans3.woff" as="font" type="font/woff" crossorigin>
<link rel="preload" href="fonts/Gelasio.woff" as="font" type="font/woff" crossorigin>
<link rel="stylesheet" href="rbi.css">
<script src="rbi.js" defer></script>
<link rel="stylesheet" href="edx-load.css">
<script src="edx-load.js"></script>
</head>
<body>
<div class="edx-load follow-scheme" aria-hidden="true"><img src="edx-logo.png" width="112" height="112" alt=""><p>RBI Archive<span>rbi.etworks.xyz</span></p><b><i></i></b></div>
<a class="skip" href="#main">Skip to content</a>
<header class="masthead">
  <a class="brand" href="index.html"><img src="rbi-seal.png" alt="" width="40" height="40"><span><span class="r">R</span><span class="b">B</span>INDUSTRIES</span></a>
  <nav aria-label="Site">{links}</nav>
  <button class="theme-toggle" type="button" aria-label="Switch to the light theme"><svg class="moon" aria-hidden="true" width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M20 14.5A8 8 0 1 1 9.5 4a6.5 6.5 0 0 0 10.5 10.5z"/></svg><svg class="sun" aria-hidden="true" width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"/></svg></button>
</header>
<main id="main">
{body}
</main>
<footer class="foot">
  <img src="rbi-seal.png" alt="The RB Industries seal" width="56" height="56" loading="lazy">
  <p>RBI Archive by RB Industries.<br>Open source under the MIT licence.</p>
  <div class="links"><a href="{RELEASES}">Releases</a><a href="https://github.com/{REPO}/wiki">Wiki</a><a href="https://github.com/{REPO}/issues">Report a problem</a></div>
  <nav class="more" aria-label="More by E_DX">Made by <a href="https://maddie.etworks.xyz/">Maddie/Matta (E_DX)</a>. More by E_DX:
    <a href="https://quill.etworks.xyz/">EDX Quill</a>,
    <a href="https://weather.etworks.xyz/">EDX Live Weather</a>,
    <a href="https://mc.etworks.xyz/">EDX Screen Terminal Plus</a> and
    <a href="https://rose.etworks.xyz/">E_DX Rose</a>.</nav>
</footer>
</body>
</html>
"""


def survey_plate(svg_text: str) -> tuple[str, int]:
    """Crops the map to the survey area, drops its own title and legend, and tags dots for the landing animation."""
    m = re.search(r'viewBox="0 0 (\d+) (\d+)"', svg_text)
    if not m:
        raise SystemExit("The map isn't an `rbi seed map` SVG.")
    width = int(m.group(1))
    lines = svg_text.splitlines()
    out, sites = [], 0
    cx0 = cy0 = width / 2
    for ln in lines:
        if ln.startswith("<svg") or ln.startswith("</svg"):
            continue
        y = re.search(r'\by="([\d.]+)"', ln) or re.search(r'\bcy="([\d.]+)"', ln)
        if y and float(y.group(1)) > width - 30 and "<line" not in ln:
            continue  # the legend and footnote below the map
        if ln.startswith("<text") and 'y="24"' in ln:
            continue  # the map's own title
        if ln.startswith("<rect") and 'opacity="0.35"' in ln:
            ln = ln.replace("<rect", '<rect class="slime"', 1)
        if ln.startswith("<circle") and "<title>" in ln:
            c = re.search(r'cx="([\d.]+)" cy="([\d.]+)"', ln)
            d = ((float(c.group(1)) - cx0) ** 2 + (float(c.group(2)) - cy0) ** 2) ** 0.5 / (width / 2)
            ln = ln.replace("<circle", f'<circle class="site" style="--d:{min(d, 1):.3f}"', 1)
            sites += 1
        out.append(ln)
    # One amber sweep from spawn: the survey going out.
    ring = f'<circle class="ring" cx="{cx0}" cy="{cy0}" r="{width / 2 - 20}"/>'
    svg = (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="30 30 {width - 60} {width - 60}" role="img" '
           f'aria-labelledby="plate-title"><title id="plate-title">Structure map around spawn for the seed Marshintine</title>'
           + "\n".join(out) + ring + "</svg>")
    return svg, sites


def release_line(rel: dict | None) -> str:
    if not rel or not rel.get("tag_name") or not any(a.get("name") == "rbi.jar" for a in rel.get("assets", [])):
        return f'The first automatic release is on its way. Until then, build it with Maven or see <a href="{RELEASES}">Releases</a>.'
    tag = esc(rel["tag_name"])
    when = ""
    try:
        d = dt.datetime.fromisoformat(rel["published_at"].replace("Z", "+00:00"))
        when = f", released {d.day} {d:%B %Y}"
    except (KeyError, ValueError):
        pass
    return (f'Latest: <a href="{esc(rel.get("html_url", RELEASES))}">{tag}</a>{when}. '
            f'Or <a href="{RELEASES}/latest/download/rbi.jar">download rbi.jar</a> and run it with Java 21.')


def home(svg: str, sites: int, rel: dict | None) -> str:
    legend = "".join(f'<li><i style="background:{c}"></i>{esc(n)}</li>' for n, c in LEGEND)
    features = "".join(
        f'<li><div class="dept">{esc(name)}<code>{esc(cmd)}</code></div><p>{esc(text)}</p></li>'
        for name, cmd, text in FEATURES)
    swatches = "".join(
        f'<div class="swatch" style="background:{bg};color:{ink}">{esc(n)}<small>was: {esc(b)}</small></div>'
        for n, bg, ink, b in SEASONS)
    commands = {
        "unix": ("Mac and Linux", "curl -fsSL https://rbi.etworks.xyz/install.sh | sh"),
        "windows": ("Windows", "irm https://rbi.etworks.xyz/install.ps1 | iex"),
        "update": ("Update", "rbi update"),
    }
    tabs = "".join(
        f'<button role="tab" id="tab-{k}" data-os="{k}" aria-controls="cmd-{k}" aria-selected="{str(i == 0).lower()}" tabindex="{0 if i == 0 else -1}">{label}</button>'
        for i, (k, (label, _)) in enumerate(commands.items()))
    panels = "".join(
        f'<div class="command" role="tabpanel" id="cmd-{k}" aria-labelledby="tab-{k}"{"" if i == 0 else " hidden"}>'
        f'<code id="code-{k}">{esc(cmd)}</code><button class="copy" type="button" data-copy="code-{k}">Copy</button></div>'
        for i, (k, (_, cmd)) in enumerate(commands.items()))
    return f"""
<section class="hero">
  <div>
    <h1 class="wordmark"><span class="r">R</span><span class="b">B</span>INDUSTRIES</h1>
    <p class="tagline">One command-line tool for project archives, Minecraft seeds and VRChat worlds.</p>
    <p class="lede">RBI Archive indexes and snapshots your project folders, maps structures in Minecraft seeds and checks
      Unity and VRChat world projects for common problems. A single program for Windows, macOS and Linux that needs only Java 21.</p>
    <div class="get">
      <div class="tabs" role="tablist" aria-label="How to install">{tabs}</div>
      {panels}
      <p class="release">{release_line(rel)}</p>
    </div>
  </div>
  <figure class="plate">
    {svg}
    <figcaption><span><strong>Marshintine</strong>, surveyed by <code>rbi seed map</code></span><span>{sites} structure sites within 700 blocks of spawn</span></figcaption>
    <ul class="legend" aria-label="Map key">{legend}</ul>
  </figure>
</section>

<section class="band" aria-labelledby="features">
  <h2 id="features">What it does</h2>
  <p class="intro">Each feature is a command, and each prints its own help, for example <code>rbi help archive</code>.</p>
  <ul class="directory">{features}</ul>
</section>

<section class="band" aria-labelledby="seasons">
  <div class="seasons">
    <div>
      <h2 id="seasons">Seasons data pack</h2>
      <p class="intro">A data pack for Minecraft 26.3 that turns vanilla forests, jungles and plains into the seasons of
        Marshintine, with leaf litter, fallen trees and hay bales. Colours change straight away, even in chunks you've
        explored; new features grow in new chunks.</p>
      <div class="actions">
        <a class="button" href="{RELEASES}/latest/download/rbi-marshintine-seasons.zip">Download the data pack</a>
        <a class="button quiet" href="https://github.com/{REPO}/tree/main/datapacks/rbi-marshintine-seasons">Read about it</a>
      </div>
    </div>
    <div class="swatches" role="list">{swatches.replace('<div class="swatch"', '<div role="listitem" class="swatch"')}</div>
  </div>
</section>
"""


def guide_page(i: int, md_text: str) -> tuple[str, str]:
    md_text = re.sub(r'<p align="center"><img[^>]*></p>\s*', "", md_text)
    md_text = re.sub(r"\[\[([^\]]+)\]\]", lambda m: f"[{m.group(1)}]({WIKI_LINKS.get(m.group(1), '#')})", md_text)
    body = markdown.markdown(md_text, extensions=["tables", "fenced_code", "toc", "sane_lists"], output_format="html5")
    body = body.replace("\\|", "|")  # GitHub-style escaped pipes inside table cells
    # Links between wiki pages ("Getting-Started") become site pages.
    for f, pg, _ in GUIDE:
        body = body.replace(f'href="https://github.com/{REPO}/wiki/{Path(f).stem}"', f'href="{pg}"')
    title = re.search(r"<h1[^>]*>(.*?)</h1>", body)
    title_text = re.sub("<[^>]+>", "", title.group(1)) if title else GUIDE[i][2]
    side = "".join(
        f'<li><a href="{pg}"{" aria-current=\"page\"" if j == i else ""}>{esc(t)}</a></li>' for j, (_, pg, t) in enumerate(GUIDE))
    prev = f'<a class="prev" href="{GUIDE[i - 1][1]}"><span>Previous</span>{esc(GUIDE[i - 1][2])}</a>' if i > 0 else ""
    nxt = f'<a class="next" href="{GUIDE[i + 1][1]}"><span>Next</span>{esc(GUIDE[i + 1][2])}</a>' if i + 1 < len(GUIDE) else ""
    return title_text, f"""
<div class="doc">
  <aside><h2>Guide</h2><ol>{side}</ol>
    <p><a href="https://github.com/{REPO}/wiki/{Path(GUIDE[i][0]).stem}">This page on the wiki</a></p></aside>
  <article class="prose">{body}<nav class="pager" aria-label="Guide pages">{prev}{nxt}</nav></article>
</div>
"""


def build(args) -> None:
    out = Path(args.out)
    if out.exists():
        shutil.rmtree(out)
    shutil.copytree(ROOT / "site/static", out)
    shutil.copy(ROOT / "docs/brand/rbi-logo.png", out / "rbi-seal.png")
    shutil.copy(ROOT / "docs/brand/rbi-banner.png", out / "rbi-banner.png")
    for f in ("install.sh", "install.ps1"):
        shutil.copy(ROOT / "dist" / f, out / f)

    rel = json.loads(Path(args.release).read_text()) if args.release and Path(args.release).exists() else None
    svg, sites = survey_plate(Path(args.map).read_text(encoding="utf-8"))
    (out / "index.html").write_text(page("Home", home(svg, sites, rel), "index.html",
                                         "RBI Archive (rbi): a free command-line tool for Windows, macOS and Linux to archive projects, "
                                         "find Minecraft seed structures and check VRChat worlds.", "index.html", jsonld(rel)),
                                    encoding="utf-8")
    for i, (f, pg, t) in enumerate(GUIDE):
        title, body = guide_page(i, (ROOT / "wiki" / f).read_text(encoding="utf-8"))
        (out / pg).write_text(page(title, body, pg if pg in ("getting-started.html", "guide.html", "lore.html") else "",
                                   GUIDE_DESC[pg], pg), encoding="utf-8")
    (out / "404.html").write_text(page("Not found", """
<section class="band"><h2>Page not found</h2>
<p class="intro">This page doesn't exist or has moved.</p>
<div class="actions"><a class="button" href="index.html">Go to the home page</a></div></section>""", "",
                                       "This page isn't on the RBI Archive website. Go back to the home page for downloads, guides and commands.",
                                       "", robots="noindex")
                              .replace("<head>", f'<head>\n<base href="{urlparse(SITE_URL).path}">', 1), encoding="utf-8")
    (out / ".nojekyll").write_text("")
    # every page, for search engines (submit SITE_URL + "sitemap.xml" in Google Search Console)
    urls = [SITE_URL] + [SITE_URL + pg for _, pg, _ in GUIDE]
    (out / "sitemap.xml").write_text('<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n'
                                     + "".join(f"  <url><loc>{u}</loc><lastmod>{dt.date.today().isoformat()}</lastmod></url>\n" for u in urls) + "</urlset>\n", encoding="utf-8")
    print(f"Built {out}: home + {len(GUIDE)} guide pages, {sites} map sites")


if __name__ == "__main__":
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--map", required=True)
    ap.add_argument("--status")
    ap.add_argument("--release")
    ap.add_argument("--out", default=str(ROOT / "_site"))
    build(ap.parse_args())
