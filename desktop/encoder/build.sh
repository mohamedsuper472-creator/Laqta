#!/bin/bash
# Builds laqta-screen.exe, FFmpeg's own command line program with laqta.patch, on Linux. It uses the FFmpeg libraries beside it.
#   desktop/encoder/build.sh        Needs mingw-w64, make and nasm. Only needed when FFmpeg's version changes.
set -e
HERE=$(cd "$(dirname "$0")" && pwd); WORK=$(mktemp -d); cd "$WORK"
curl -sfL https://codeload.github.com/FFmpeg/FFmpeg/tar.gz/refs/tags/n8.0.1 | tar xz --strip-components=1
patch -p1 < "$HERE/laqta.patch"
./configure --cross-prefix=x86_64-w64-mingw32- --arch=x86_64 --target-os=mingw32 --enable-cross-compile --enable-gpl --enable-version3 \
  --disable-everything --disable-x86asm --disable-autodetect --enable-shared --disable-static --disable-doc --disable-ffplay --disable-ffprobe --enable-w32threads
make -j"$(nproc)" ffmpeg.exe
cp ffmpeg.exe "$HERE/laqta-screen.exe"; rm -rf "$WORK"
