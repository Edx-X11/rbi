#!/bin/sh
# RBI Archive installer for macOS and Linux.
#   curl -fsSL https://rbi.etworks.xyz/install.sh | sh
# Installs the latest rbi.jar and the rbi launcher into ~/.rbi/bin, checking every download against the
# release's SHA256SUMS. On Linux it also registers the .rbicrate file type (icon, and double-click opens it
# with rbi). Set RBI_INSTALL to use another folder; RBI_NO_FILE_TYPE=1 skips the file type.
# Re-run any time; `rbi update` updates the jar from inside rbi.
set -eu

REPO="Edx-X11/rbi"
DEST="${RBI_INSTALL:-$HOME/.rbi/bin}"
BASE="${RBI_DOWNLOAD_BASE:-https://github.com/$REPO/releases/latest/download}"

say() { printf '\033[38;2;224;164;88m%s\033[0m\n' "$*"; }
fail() { printf '\033[38;2;200;65;75m%s\033[0m\n' "$*" >&2; exit 1; }

command -v curl >/dev/null 2>&1 || fail "This installer needs curl."
if command -v sha256sum >/dev/null 2>&1; then SHA="sha256sum"
elif command -v shasum >/dev/null 2>&1; then SHA="shasum -a 256"
else fail "This installer needs sha256sum or shasum."; fi

say "RBINDUSTRIES  ·  installing RBI Archive into $DEST"
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT INT TERM

fetch() {  # fetch NAME: download from the release and check it against SHA256SUMS
  curl -fsSL "$BASE/$1" -o "$TMP/$1"
  want=$(grep "  $1\$" "$TMP/SHA256SUMS" | cut -d' ' -f1)
  [ -n "$want" ] || fail "$1 isn't listed in SHA256SUMS. Nothing was installed."
  got=$($SHA "$TMP/$1" | cut -d' ' -f1)
  [ "$want" = "$got" ] || fail "Checksum mismatch for $1: the download was damaged or changed. Nothing was installed."
}

curl -fsSL "$BASE/SHA256SUMS" -o "$TMP/SHA256SUMS"
fetch rbi.jar
fetch rbi

mkdir -p "$DEST"
mv -f "$TMP/rbi.jar" "$DEST/rbi.jar"
mv -f "$TMP/rbi" "$DEST/rbi"
chmod +x "$DEST/rbi"
say "Installed rbi. Checksums OK."

# ---------------------------------------------------------------- .rbicrate file type (Linux desktops)
if [ "$(uname -s)" = "Linux" ] && [ -z "${RBI_NO_FILE_TYPE:-}" ]; then
  DATA="${XDG_DATA_HOME:-$HOME/.local/share}"
  for size in 48 64 128 256; do
    fetch "crate-$size.png"
    mkdir -p "$DATA/icons/hicolor/${size}x${size}/mimetypes" "$DATA/icons/hicolor/${size}x${size}/apps"
    cp "$TMP/crate-$size.png" "$DATA/icons/hicolor/${size}x${size}/mimetypes/application-x-rbicrate.png"
    cp "$TMP/crate-$size.png" "$DATA/icons/hicolor/${size}x${size}/apps/rbi-crate.png"
  done
  mkdir -p "$DATA/mime/packages" "$DATA/applications"
  cat > "$DATA/mime/packages/rbi-crate.xml" <<'XML'
<?xml version="1.0" encoding="UTF-8"?>
<mime-info xmlns="http://www.freedesktop.org/standards/shared-mime-info">
  <mime-type type="application/x-rbicrate">
    <comment>RBI crate</comment>
    <sub-class-of type="application/zip"/>
    <alias type="application/vnd.rbi.crate"/>
    <icon name="application-x-rbicrate"/>
    <magic priority="70">
      <match type="string" offset="30" value="mimetypeapplication/x-rbicrate"/>
      <match type="string" offset="30" value="mimetypeapplication/vnd.rbi.crate"/>
    </magic>
    <glob pattern="*.rbicrate" weight="60"/>
  </mime-type>
</mime-info>
XML
  cat > "$DATA/applications/rbi-crate.desktop" <<DESKTOP
[Desktop Entry]
Type=Application
Name=rbi crate open
Comment=Look inside an RBI crate and unpack it, in a terminal
Exec="$DEST/rbi" crate open %f --pause
Icon=rbi-crate
Terminal=true
NoDisplay=true
MimeType=application/x-rbicrate;
DESKTOP
  command -v update-mime-database >/dev/null 2>&1 && update-mime-database "$DATA/mime" >/dev/null 2>&1 || true
  command -v update-desktop-database >/dev/null 2>&1 && update-desktop-database "$DATA/applications" >/dev/null 2>&1 || true
  # only the default when nothing else is: the RBI Crate app (rbicrate.etworks.xyz) keeps double-clicks if it's installed
  if command -v xdg-mime >/dev/null 2>&1 && [ -z "$(xdg-mime query default application/x-rbicrate 2>/dev/null)" ]; then
    xdg-mime default rbi-crate.desktop application/x-rbicrate >/dev/null 2>&1 || true
  fi
  command -v gtk-update-icon-cache >/dev/null 2>&1 && gtk-update-icon-cache -q -t "$DATA/icons/hicolor" >/dev/null 2>&1 || true
  for k in kbuildsycoca6 kbuildsycoca5; do command -v $k >/dev/null 2>&1 && { $k >/dev/null 2>&1 || true; break; }; done
  say "Registered .rbicrate files: double-click one to look inside and unpack it."
fi

if ! command -v java >/dev/null 2>&1; then
  echo "Next: install Java 21 or newer (https://adoptium.net/), then run: rbi help"
fi
case ":$PATH:" in
  *":$DEST:"*) echo "Run: rbi help" ;;
  *) echo "Add rbi to your PATH (then open a new terminal):"
     echo "  echo 'export PATH=\"$DEST:\$PATH\"' >> ~/.bashrc   # or ~/.zshrc"
     echo "Or run it directly: $DEST/rbi help" ;;
esac
