# ClashDev

Offline-first Android strategy game (Kotlin 2.x shell + C++17 deterministic integer-only simulation engine).

## Documentation

* [AGENTS.md](AGENTS.md) — coding agent operating rules and repository conventions
* [docs/SPEC.md](docs/SPEC.md) — normative game specification (v1.1)
* [DESIGN.md](DESIGN.md) — UI/UX design tokens, layouts, and visual architecture
* [CHANGELOG.md](CHANGELOG.md) — version history
* [docs/OPEN_QUESTIONS.md](docs/OPEN_QUESTIONS.md) — tracked spec ambiguities and defaults
* [docs/GOLDEN_VECTORS.md](docs/GOLDEN_VECTORS.md) — verified deterministic test vectors

## Building `core/` (CMake / CTest)

From a Visual Studio x64 Native Tools prompt (with `cmake`, `ctest`, and `ninja` on `PATH`):

```bash
cmake -S core -B core/build -G Ninja -DCMAKE_BUILD_TYPE=Debug
cmake --build core/build
ctest --test-dir core/build --output-on-failure
```

To cross-compile `libclashdev_core.so` with the Android NDK (`arm64-v8a`, API 29):

```bash
cmake -S core -B core/build-android -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-29 \
  -DCLASHDEV_BUILD_TESTS=OFF -DCLASHDEV_BUILD_CLI=OFF -DCLASHDEV_BUILD_SHARED=ON
cmake --build core/build-android
```
