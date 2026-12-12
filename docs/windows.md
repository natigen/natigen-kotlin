# Windows SDK target (Win32 API)

natigen-kotlin generates Kotlin/Native cinterop `.def` files for Win32 API headers (`windows.h`,
`tlhelp32.h`, `psapi.h`, ...) for Kotlin/Native's `mingwX64` target, from any host. This is the
Windows counterpart of the macOS path that produced
[natigen-macos-kotlin](https://github.com/natigen/natigen-macos-kotlin), and it feeds
[natigen-windows-kotlin](https://github.com/natigen/natigen-windows-kotlin).

## How it works

1. A request with a `platforms.windows` entry (driver `c`) is parsed for the clang target
   `x86_64-w64-mingw32`, the triple of Kotlin/Native's `mingwX64`. Before this change every
   platform was parsed for the host, so on macOS `windows.h` hit `Only Win32 target is supported!`.
2. `SysrootResolver` picks the sysroot. With no `sysroot` in the request and no `--sysroot` /
   `-isysroot` in `compiler_options`, a Windows target that is not the host uses the MinGW-w64
   sysroot that Kotlin/Native itself downloads for `mingwX64`:
   `~/.konan/dependencies/msys2-mingw-w64-x86_64-*` (or `$KONAN_DATA_DIR/dependencies`), newest
   first. That is the same set of Win32 headers cinterop later compiles against, so the parse and
   the KLIB agree.
3. clang gets that sysroot as `--sysroot=`: its MinGW toolchain ignores `-isysroot` for header search.
4. `<sysroot>/<triple>/include` and `<sysroot>/include` count as system include directories. A
   Win32 header given as input is therefore the only header in `headerFilter`; `windows.h`, the
   CRT and the other Win32 headers it pulls in stay out, like `headerFilter = winhttp.h` in
   Kotlin/Native's own `platform.winhttp`.

Most Win32 headers need `windows.h` first. Force it in with `-include windows.h` in
`compiler_options`. The `def` backend turns every forced include into a leading `headers` entry
(cinterop for `mingw_x64` aborts on `-include` in `compilerOpts`), so cinterop reads the same
translation unit and `windows.h` stays out of `headerFilter`:

```json
{
  "contract_version": 1,
  "base_dir": "/work/natigen-windows-kotlin",
  "name": "toolhelp",
  "output": "gen",
  "platforms": {
    "windows": {
      "driver": "c",
      "headers": ["/Users/me/.konan/dependencies/msys2-mingw-w64-x86_64-2/x86_64-w64-mingw32/include/tlhelp32.h"],
      "compiler_options": ["-include", "windows.h", "-DUNICODE"]
    }
  }
}
```

writes `gen/windows/toolhelp.def`:

```
headers = windows.h tlhelp32.h
headerFilter = tlhelp32.h
package = toolhelp
compilerOpts = -DUNICODE
```

cinterop resolves against Kotlin/Native's platform libraries by default, so types that
`platform.windows` already has (`HANDLE`, `DWORD`, `BOOL`) are reused rather than duplicated, the way
natigen-macos-kotlin reuses `platform.CoreFoundation`.

## Enable and disable

- Enable: add a `platforms.windows` entry with `driver: c` (or `jvm` for Java FFM bindings of the
  same headers). Build any Kotlin/Native `mingwX64` target once so the sysroot exists, or pass
  `sysroot` in the request (an MSYS2 `clang64`/`mingw64` tree also works).
- Use another target: put `--target=...` (or `-target ...`) in `compiler_options`; an explicit
  target wins and the default `x86_64-w64-mingw32` is not added.
- Disable: drop the `platforms.windows` entry. No other platform changes behaviour: `macos`,
  `linux` and the rest are still parsed for the host target exactly as before.

## Test

```sh
mise install
gradle :core:macosArm64Test :clang:macosArm64Test :cli:macosArm64Test
```

- `SysrootLayoutTest`: MinGW include directories and `headerFilter` roles (pure, every host).
- `SysrootResolverTest`: newest `msys2-mingw-w64-x86_64-*` wins, missing sysroot and ARM64
  Windows give a warning with a fix, a Windows host keeps its own headers (fake file systems).
- `DefBackendTest.forcedIncludesBecomeLeadingHeadersOutsideTheFilter`: `-include` handling.
- `WorkerTest.windowsIsParsedForKotlinNativeMingwX64UnlessTheOptionsNameATarget`: request mapping.
- `WorkerTest.realWindowsGenerationWithTheKotlinNativeMingwSysroot`: real libclang parse of
  `tlhelp32.h`. It runs only when the MinGW-w64 sysroot is in `~/.konan/dependencies` and prints
  `skipped: ...` otherwise; CI does not build `mingwX64`, so there it is skipped.

## Limitations

- x86_64 only. Kotlin/Native has no Windows ARM64 target; `aarch64-*-mingw32` gets a warning and
  needs an explicit `sysroot`.
- MinGW-w64 headers, not the Microsoft Windows SDK. Kotlin/Native links `mingwX64` against
  MinGW-w64 import libraries, so these are the headers that match; APIs missing from MinGW-w64
  (newer than its release, Kotlin/Native ships 7.0.0 headers) cannot be generated this way.
- MSVC (`x86_64-pc-windows-msvc`) parsing works only with an explicit target and a Windows SDK
  sysroot you provide; Kotlin/Native cannot link MSVC objects, so no binding is tested that way.
- WinMD metadata (WinRT, the `winmd` driver) and COM interfaces as classes are not supported;
  COM headers parse as C structs of function pointers.
- The request schema has no `linker_opts` yet: libraries outside Kotlin/Native's defaults
  (`-lpsapi`, `-lversion`, ...) go into the consuming Gradle cinterop configuration.
- Generation and cross-linking run on macOS and Linux; running the result needs Windows.
