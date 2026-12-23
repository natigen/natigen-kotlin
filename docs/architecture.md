# Architecture

natigen turns C and Objective-C headers into bindings in four steps. Each step lives in its own module, and only
the first two touch the machine.

```text
settings ──► discovery ──► libclang parse ──► ApiModel ──► backend ──► files
(:cli)        (:core)        (:clang)          (:core)     (:backend-*)  (:cli)
```

| Module | Holds | Touches the machine |
| --- | --- | --- |
| `:core` | `ApiModel`, header discovery, include layout, compiler flags, the backend interface | No |
| `:clang` | libclang loading (`dlopen`), the parser, libclang/sysroot/pkg-config detection | Yes |
| `:backend-def` | `ApiModel` → cinterop `.def` | No |
| `:backend-jvm` | `ApiModel` → Java FFM source | No |
| `:cli` | Clikt command line, `natigen.toml`, `--doctor`, writing and `--check` | Yes |
| `:e2e` | natigen → cinterop → Kotlin/Native program calling zlib, sqlite3, libcurl | Yes |

Backends are pure functions of the model and their options: no file I/O, no libclang. That is
what keeps the output deterministic and lets golden tests cover them without a C toolchain.

## 1. Settings

`Settings` merges the command line, `natigen.toml` and defaults, per key, in that order (see
[`config.md`](config.md)). The result is an `Invocation`; nothing later reads the config file or
the environment for settings.

## 2. Discovery

`HeaderDiscovery` expands input directories into headers (`--include`/`--exclude` globs,
sorted). `IncludeLayout` decides how each header is spelled in `#include <...>` and whether it
is part of the project:

- an input, or a header under an input directory, is the project;
- a header next to an input is the project, unless that directory is a system include root,
  any `.../usr/include`, or a shared package-manager prefix (`/opt/homebrew/include`,
  `/usr/local/include`, `/opt/local/include`).

Only project headers go into `headerFilter`. So `curl/curl.h` brings `curl/easy.h`, while
`zlib.h` from an SDK brings neither `unistd.h` nor `png.h` from the same prefix.

Headers inside `Foo.framework` are spelled `Foo/Bar.h` when parsing Objective-C, and a framework
outside the SDK adds its directory as `-F`. See [`objective-c.md`](objective-c.md).

## 3. Parsing

`ClangParser` writes an umbrella file that includes every input, parses it once with libclang
and walks the cursors into the `ApiModel`. Before parsing, `:clang` picks three things, each by
a fixed order that `--doctor` prints:

**libclang** (`LibclangLocator`): `--libclang`, `LIBCLANG_PATH`, `llvm-config --libdir`, then
per host:

| Host | Candidates, in order |
| --- | --- |
| macOS | Homebrew `llvm`, Homebrew `llvm@N` (newest first), `xcode-select -p`, Command Line Tools, Xcode |
| Linux | `/usr/lib/llvm-N/lib`, `/usr/lib64/llvmN/lib64`, `/usr/lib/llvmN/lib` (newest first), then `/usr/lib64`, `/usr/lib`, multiarch dirs; versioned names such as `libclang-18.so` and `libclang.so.18.1` |
| Windows | `%ProgramFiles%\LLVM\bin`, MSYS2 `clang64`, `ucrt64`, `mingw64` |

An explicit path that fails is an error (exit 5). An automatic candidate that exists but does not
load is skipped with its reason, and the next one is tried. When none loads, the message lists
every place that was looked at and how to install libclang.

**Sysroot** (`SysrootResolver`): `--sysroot`, then `-isysroot`/`--sysroot` among compiler
flags, then for Apple targets `SDKROOT` or `xcrun` (`--show-sdk-path` for macOS, `--sdk
iphoneos` and the like for the others), then for a Linux target that is not the host the
sysroot Kotlin/Native itself uses from `~/.konan/dependencies`, else the host's headers. The
sysroot is used for parsing only and never written to the output: cinterop brings its own.

**pkg-config** (`PkgConfig`): only for packages that were named. Their flags are used for
parsing and written as host-platform flags, not as the portable `compilerOpts`.

The parser reports clang errors with `file:line:column` (exit 4). When a header is missing, a
note says which of `-I`, `--pkg-config` or `--sysroot` would fix it.

## 4. Backends

`def` writes the cinterop definition file; `jvm` writes one Java class (see
[`jvm-backend.md`](jvm-backend.md)). A backend returns files and diagnostics; `:cli` writes the
files or, with `--check`, compares them and names the first line that differs.

## ABI

cinterop computes layouts itself, so the `def` backend writes no sizes. The `jvm` backend must
write `MemoryLayout`s, and takes them from two places:

- Records: size, alignment and field offsets come from libclang for the parse target, so
  packing, bit-fields and padding match the compiler.
- Scalars: `CAbi` maps the target triple to a data model.

| Data model | Targets | `long` | pointer | plain `char` | `long double` |
| --- | --- | --- | --- | --- | --- |
| LP64 | Linux, macOS, Android 64-bit | 8 | 8 | unsigned on ARM Linux/Android, signed elsewhere | x87 on x86-64, quad on AArch64 Linux, `double` on Apple ARM |
| LLP64 | Windows (MinGW, MSVC) | 4 | 8 | signed | x87 on MinGW x86, `double` on MSVC and ARM |
| ILP32 | i386, armv7, `arm64_32` | 4 | 4 | unsigned on ARM except Apple | x87 on x86, `double` on ARM |

The model keeps the target triple, so a `.java` file generated for one target is only valid for
that data model. Generate per target when `long` or `long double` appears in the API.

## C++ and Objective-C++

`CppCollector` describes the C++ API as a `CppApi`. `CppBridge` in `:core` turns that into a `Bridge`:
C types and `extern "C"` functions, one per line. `ObjCppCollector` builds a `Bridge` of plain
Objective-C declarations instead. `ClangParser` compiles the bridge with libclang, drops the lines
with errors and repeats until none is left, so a `.def` that is written is known to compile. The
`def` backend puts the bridge after the `---` line.

Three facts about cinterop shape the generated code:

- It binds every function, struct and variable of the body, but no templates. The helper is therefore
  a class template, which keeps it out of the Kotlin package.
- It drops, without a word, a function whose own code names a template. The functions reach the
  helper through an alias, `Natigen`.
- `headerFilter = natigen-shim-only` matches no header, so only the body is bound.

## Limitations

- C++ goes through generated C functions; see [cpp.md](cpp.md) for what they cannot express. The `jvm`
  backend refuses C++ (exit 3).
- Global variables are not in the model. cinterop still binds them from the headers; the `jvm`
  backend does not.
- System typedefs are not in the model. `jvm` knows the `<stdint.h>`/`<stddef.h>` ones by name
  (`int32_t`, `size_t`, `ssize_t`, ...); others such as `time_t` or `FILE` are not bound, and
  `off_t` is taken as pointer-sized, which is wrong on 32-bit targets built with
  `_FILE_OFFSET_BITS=64`.
- `jvm` binds object-like macros only when they are literals; function-like macros and
  expressions are skipped. The `def` backend leaves macros to cinterop.
- An `-I` that points outside the project (an absolute SDK or system path) is written to
  `compilerOpts` as given, so such a `.def` is tied to the machine that wrote it.
- No `mingwX64` build of natigen yet: natigen does not run on Windows. Generating for Windows
  (Win32 headers for Kotlin/Native `mingwX64`) works from macOS and Linux; see [windows.md](windows.md).

## Tests and what they prove

| Kind | What runs | Proves |
| --- | --- | --- |
| Unit | Kotlin/Native test binaries per module | Detection orders with fake file systems for macOS, Linux and Windows layouts; config and settings; ABI tables; literals |
| Golden | `fixtures/<case>/` through the real CLI and libclang | Byte-identical `.def`, `.java`, model dump and stderr, including negative cases (exit 2, 3, 4) |
| End-to-end | `:e2e` | natigen output for zlib, sqlite3 and libcurl goes through cinterop and is called at run time, so does a C++ library, and on macOS an Objective-C framework and an Objective-C++ library built by the test; a second run with `--check` finds nothing to change |

A run counts as passing on a platform only when the test binary ran on that platform. CI runs
unit, golden and e2e tests on macOS arm64 and Linux x64, and the unit and golden test binaries on
a Linux arm64 runner. Building for a target (cross-compiling) proves only that it compiles.
