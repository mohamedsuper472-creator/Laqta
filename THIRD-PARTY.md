# FFmpeg

Laqta ships an unmodified Windows build of FFmpeg 8.0.1 with x264 and x265, which it runs as a
separate program. FFmpeg in this configuration is licensed under the GNU GPL version 3 or later.

- Build and build scripts: https://github.com/bytedeco/javacpp-presets/tree/1.5.13/ffmpeg
- Binaries: https://repo1.maven.org/maven2/org/bytedeco/ffmpeg/8.0.1-1.5.13/
- Source code: https://ffmpeg.org/releases/ffmpeg-8.0.1.tar.bz2

`laqta-screen.exe` in the Windows app is FFmpeg 8.0.1's command line program with a small change for even recording, built by
Laqta. The change is in `desktop/encoder/laqta.patch` and the build steps in `desktop/encoder/build.sh`, both in Laqta's source.

# Voice cleaning network

`laqta-voice/speech.rnnn` is the "somnolent-hogwash" model for RNNoise from
https://github.com/GregorR/rnnoise-models, whose author claims no copyright in it.

# Fonts

Under the SIL Open Font License 1.1, copied in `OFL.txt`:

- Tajawal: (c) 2017 by Boutros International. All rights reserved.
- Lalezar: Copyright 2015 The Lalezar Project Authors (https://github.com/BornaIz/Lalezar)
- Rakkas: Copyright 2017 The Rakkas Project Authors (https://github.com/zeynepakay/Rakkas)
- Aref Ruqaa: Copyright 2015-2021 The Aref Ruqaa Project Authors (https://github.com/alif-type/aref-ruqaa), with Reserved Font Name EURM10.
- Bangers: Copyright 2010 The Bangers Project Authors (https://github.com/googlefonts/bangers)
- Bebas Neue: Copyright 2019 The Bebas Neue Project Authors (https://github.com/dharmatype/Bebas-Neue)
- Pacifico: Copyright 2018 The Pacifico Project Authors (https://github.com/googlefonts/Pacifico)
- Press Start 2P: Copyright 2012 The Press Start 2P Project Authors (cody@zone38.net), with Reserved Font Name "Press Start 2P"

# Lucide icons

Copyright (c) for portions of Lucide are held by Cole Bemis 2013-2022 as part of Feather (MIT). All other copyright (c) for Lucide are held by Lucide Contributors 2022.

Permission to use, copy, modify, and/or distribute this software for any
purpose with or without fee is hereby granted, provided that the above
copyright notice and this permission notice appear in all copies.

THE SOFTWARE IS PROVIDED "AS IS" AND THE AUTHOR DISCLAIMS ALL WARRANTIES
WITH REGARD TO THIS SOFTWARE INCLUDING ALL IMPLIED WARRANTIES OF
MERCHANTABILITY AND FITNESS. IN NO EVENT SHALL THE AUTHOR BE LIABLE FOR
ANY SPECIAL, DIRECT, INDIRECT, OR CONSEQUENTIAL DAMAGES OR ANY DAMAGES
WHATSOEVER RESULTING FROM LOSS OF USE, DATA OR PROFITS, WHETHER IN AN
ACTION OF CONTRACT, NEGLIGENCE OR OTHER TORTIOUS ACTION, ARISING OUT OF
OR IN CONNECTION WITH THE USE OR PERFORMANCE OF THIS SOFTWARE.

# Only in the computer app

- Java: a part of Eclipse Temurin 21 (https://adoptium.net), GPL version 2 with the Classpath Exception. Its notices are in
  `licenses/java`; its source is at https://github.com/adoptium/jdk21u/tree/jdk-21.0.5%2B11
- JNA 5.17.0 (https://github.com/java-native-access/jna), Apache License 2.0
- Gson 2.13.2 (https://github.com/google/gson), Apache License 2.0

Laqta's own sounds, songs, stickers, templates, effects and pictures were made for it and share its license.
