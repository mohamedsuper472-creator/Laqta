#!/bin/bash
# Builds the Windows program on Linux.
#   desktop/build.sh <Windows JDK 21 folder> <output folder>
# Needs Java 21, mingw-w64, NSIS, zip and ImageMagick. Run "./gradlew build" first: FFmpeg and the libraries come from there.
set -e
cd "$(dirname "$0")/.."
JDK=$(realpath "$1"); mkdir -p "$2"; OUT=$(realpath "$2")
VERSION=$(sed -n 's/^mod_version=//p' gradle.properties)
WORK=$PWD/build/desktop; rm -rf "$WORK"; mkdir -p "$WORK"/{classes,Laqta/{app,licenses}}
library() { find "${GRADLE_USER_HOME:-$HOME/.gradle}" -name "$1" | head -1; }
GSON=$(library gson-2.13.2.jar) JNA=$(library jna-5.17.0.jar) PLATFORM=$(library jna-platform-5.17.0.jar)
APP=$WORK/Laqta

# The shared parts plus the program's own; its log replaces the game's.
javac --release 21 -encoding UTF-8 -g:source,lines -nowarn -cp "$GSON:$JNA:$PLATFORM" -d "$WORK/classes" \
  $(find src/main/java/dev/laqta/{core,audio,edit,share,capture,studio} -name '*.java' ! -path '*/core/Log.java') $(find desktop/src/main/java -name '*.java')
cp -r src/main/resources/laqta-* "$WORK/classes"; mkdir -p "$WORK/classes/assets/laqta" "$WORK/classes/laqta-icon"
cp -r src/main/resources/assets/laqta/{lang,icon.png} "$WORK/classes/assets/laqta"
cp desktop/icon/{16,24,32,48,64,256}.png "$WORK/classes/laqta-icon"
BASE=$(sed -n 's/^app_base=//p' gradle.properties) FROM=$(sed -n 's/^app_updates=//p' gradle.properties)
printf 'version=%s\nbase=%s\nupdates=%s\n' "$VERSION" "$BASE" "$FROM/update.json" > "$WORK/classes/laqta-app.properties"
jar --create --file "$APP/app/laqta.jar" --main-class dev.laqta.desktop.Main -C "$WORK/classes" .
cp "$GSON" "$APP/app/gson.jar"; cp "$JNA" "$APP/app/jna.jar"; cp "$PLATFORM" "$APP/app/jna-platform.jar"
unzip -qjo "$JNA" com/sun/jna/win32-x86-64/jnidispatch.dll -d "$APP/app"
mkdir "$APP/ffmpeg"; cp build/ffmpeg/laqta-ffmpeg/windows-x64/*.{exe,dll} src/main/resources/laqta-voice/speech.rnnn desktop/encoder/laqta-screen.exe "$APP/ffmpeg"

# Only the parts of Java that are used.
jlink --module-path "$JDK/jmods" --add-modules java.desktop,java.net.http,java.logging,jdk.crypto.ec,jdk.unsupported \
  --strip-java-debug-attributes --no-header-files --no-man-pages --compress=zip-0 --output "$APP/java"
rm -f "$APP"/java/bin/{javaw,keytool,jrunscript,rmiregistry}.exe

magick desktop/icon/{16,24,32,48,64,256}.png "$WORK/laqta.ico" 2>/dev/null || convert desktop/icon/{16,24,32,48,64,256}.png "$WORK/laqta.ico"
cp desktop/windows/laqta.manifest "$WORK"
cat > "$WORK/laqta.rc" <<RC
#include <windows.h>
1 ICON "laqta.ico"
1 24 "laqta.manifest"
1 VERSIONINFO
FILEVERSION ${VERSION//./,},0
PRODUCTVERSION ${VERSION//./,},0
BEGIN
  BLOCK "StringFileInfo" BEGIN BLOCK "040904b0" BEGIN
    VALUE "ProductName", "Laqta"
    VALUE "FileDescription", "Laqta"
    VALUE "FileVersion", "$VERSION"
    VALUE "ProductVersion", "$VERSION"
    VALUE "LegalCopyright", "GPL-3.0-or-later"
  END END
  BLOCK "VarFileInfo" BEGIN VALUE "Translation", 0x409, 1200 END
END
RC
(cd "$WORK" && x86_64-w64-mingw32-windres laqta.rc -O coff -o laqta.o)
x86_64-w64-mingw32-gcc -O2 -municode -mwindows -static -I"$JDK/include" -I"$JDK/include/win32" desktop/windows/launcher.c "$WORK/laqta.o" -lshell32 -o "$APP/Laqta.exe"
x86_64-w64-mingw32-strip "$APP/Laqta.exe"

cp LICENSE THIRD-PARTY.md OFL.txt "$APP/licenses"; cp -r "$APP/java/legal" "$APP/licenses/java"; rm -r "$APP/java/legal"
makensis -V2 -DWORK="$WORK" -DVERSION="$VERSION" -DOUT="$OUT/LaqtaSetup-$VERSION.exe" desktop/windows/installer.nsi &
makensis -V2 -DSMALL -DWORK="$WORK" -DVERSION="$VERSION" -DOUT="$OUT/LaqtaUpdate-$VERSION.exe" desktop/windows/installer.nsi
wait $!

# What the app reads to learn about this version. The news come from desktop/news.txt: a line in Arabic, then one in English.
part() { printf '{"url": "%s/%s", "sha256": "%s", "size": %s}' "$FROM" "$1" "$(sha256sum "$OUT/$1" | cut -d' ' -f1)" "$(stat -c %s "$OUT/$1")"; }
cat > "$OUT/update.json" <<JSON
{
  "version": "$VERSION",
  "base": "$BASE",
  "ar": "$(sed -n 1p desktop/news.txt)",
  "en": "$(sed -n 2p desktop/news.txt)",
  "full": $(part "LaqtaSetup-$VERSION.exe"),
  "small": $(part "LaqtaUpdate-$VERSION.exe")
}
JSON
