# Third-party notices

Yutup is licensed under the GNU General Public License v3.0 (see `LICENSE`).
It includes and links to the following components:

## ByeDPI

- Source: https://github.com/hufrea/byedpi
- License: MIT
- Used as a git submodule under `app/src/main/cpp/byedpi/`. The native binary
  (`libbyedpi.so`) implements DPI bypass via SOCKS5.

## ByeDPIAndroid

- Source: https://github.com/dovecoteescapee/ByeDPIAndroid
- License: GNU General Public License v3.0
- The JNI bridge in `app/src/main/cpp/native-lib.c`, the build glue in
  `app/src/main/cpp/CMakeLists.txt`, and the Kotlin wrapper under
  `app/src/main/java/io/github/dovecoteescapee/byedpi/core/` are derived from
  ByeDPIAndroid. Original package paths and method names are preserved as
  required by the project's JNI conventions.

## youtubedl-android

- Source: https://github.com/yausername/youtubedl-android
- License: GNU General Public License v3.0
- Used as a Maven dependency (`io.github.junkfood02.youtubedl-android:library`,
  `:ffmpeg`). Bundles `yt-dlp` and `ffmpeg` binaries inside its AAR for
  on-device video extraction.
