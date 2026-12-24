# natigen-kotlin

natigen-kotlin is a natigen backend. It reads C, C++, Objective-C and Objective-C++ headers,
parses them with libclang, and generates Kotlin/Native
[`cinterop`](https://kotlinlang.org/docs/native-definition-file.html) `.def` files or Java FFM
bindings. It is a native binary with no JVM at runtime, and it has **no command line of its own**:
[natigen-cli](https://github.com/natigen/natigen-cli) is the only natigen CLI and starts it as a
worker.

```sh
natigen-cli generate --backend kotlin --config natigen.json
```

## Worker mode

natigen-cli runs `natigen-kotlin --worker`, writes one JSON request to stdin and reads one JSON
response from stdout. Any other argument list is refused with exit code 2. The contract (request
and response schemas, path rules, exit codes) is defined once in natigen-cli's
[`docs/contract.md`](https://github.com/natigen/natigen-cli/blob/main/docs/contract.md). This
repository vendors the schemas byte for byte in [`contract/`](contract/) (hashes in
`contract/SHA256SUMS`), and `WorkerTest` checks that the worker accepts exactly the fields and
drivers the vendored schema defines.

How the shared request maps onto natigen-kotlin:

| Request | natigen-kotlin |
| --- | --- |
| `platforms.<p>.driver: c` | `def` backend: `<output>/<p>/<name>.def` (package: `name`) |
| `platforms.<p>.driver: objc` (`macos` and `ios` only) | `def` backend for Objective-C headers: `<output>/<p>/<name>.def` with `language = Objective-C`; see [docs/objective-c.md](docs/objective-c.md) |
| C++ headers with driver `c`, Objective-C++ headers with driver `objc` | C functions around the C++ API in the body of the `.def`; Objective-C++ also gives `<name>_cpp.def`; see [docs/cpp.md](docs/cpp.md) |
| `platforms.<p>.wrapper` | `auto` (default); `off` refuses C++ with exit 3; `only`, and any value with driver `jvm`, exit 3 |
| `platforms.<p>.driver: jvm` | `jvm` backend: Java FFM bindings of the same C headers, `<output>/<p>/<name>.java` |
| `headers`, `sysroot`, `framework_paths` (`-F`), `compiler_options` | Parsed with libclang; relative paths are resolved against `base_dir` |
| driver `objc` on any other platform | exit 3 |
| drivers `swift`, `winmd`, `dts`, `dbus` | exit 3, the diagnostic names the driver |
| `include`, `deps`, `inherit`, `xml`, `compile_sdk`, `module`, `sources`, `kotlin`, `build` | exit 3, the diagnostic names the field |
| `facade`, `fixups`, `verify` | exit 3, the diagnostic names the field |
| unknown fields, wrong `contract_version`, invalid JSON, BOM | exit 2 |

A `windows` platform is parsed for Kotlin/Native's `mingwX64` (`x86_64-w64-mingw32`) against
Kotlin/Native's own MinGW-w64 sysroot, so Win32 API headers generate from any host; see
[docs/windows.md](docs/windows.md) for how it works, how to enable or disable it, tests and limitations.

The worker writes no files; it returns them in the response and natigen-cli writes them.
Exit codes: 0 ok, 2 bad request, 3 unsupported, 4 parse error, 5 libclang missing, 6 I/O,
7 environment (sysroot, pkg-config), 70 internal error.

Try it by hand:

```sh
echo '{"contract_version":1,"base_dir":"/path/to/project","name":"z","output":"gen","platforms":{"linux":{"driver":"c","headers":["include/z.h"]}}}' \
  | natigen-kotlin --worker
```

The sections below describe the generator itself. The command-line options they mention
(`--package`, `--linker-opt`, `natigen.toml`, ...) are no longer reachable from outside: the shared
request schema has no fields for them yet (see the pull request for the open decision).


## What it writes

| Key | Where it comes from |
| --- | --- |
| `language` | `Objective-C` for Objective-C headers; left out for C |
| `headers` | The input headers, in command-line order, spelled as in `#include <...>` |
| `headerFilter` | Every header of the library that the inputs include; libc, the SDK and other libraries are left out |
| `package` | `--package`, or the output file name |
| `compilerOpts` | `--compiler-opt`, `-I`, `-D`, plus an `-I` for inputs that no include directory covers |
| `compilerOpts.<platform>`, `linkerOpts.<platform>` | `--platform-compiler-opt=osx:FLAG`, `--platform-linker-opt=linux:FLAG` |
| `linkerOpts`, `staticLibraries`, `libraryPaths` | `--linker-opt`, `--static-library`, `--library-path` |
| `excludedFunctions` | `--exclude-function`, plus functions that use types cinterop cannot bind (`long double`, `__int128`), with a warning |
| `strictEnums` / `nonStrictEnums` | Named enums; flag sets (`1, 2, 4, ...`) become non-strict so they can be OR-ed |

Output is deterministic: fixed key order, sorted set-like lists. Order-sensitive lists
(`headers`, flags, library paths) keep the order you gave.

A "library header" is an input, a header under an input directory, or a header next to an input
in a directory that is not a system include root, any `usr/include`, or a shared prefix such as
`/opt/homebrew/include`. So `curl/curl.h` brings in `curl/easy.h`, but `zlib.h` does not bring
in `stdio.h`, and `png.h` from Homebrew does not bring in Homebrew's `zlib.h`.

## Install

The release is a native binary. Installing it does not need a JVM, Gradle, or a C compiler.
libclang is still required at run time and is not inside the archive: Homebrew `llvm` (or
`llvm@N`), apt `libclang-18-dev`, or Xcode's `libclang.dylib`. The full platform matrix,
Homebrew formula, mise, upgrade, and uninstall steps are in [docs/install.md](docs/install.md).

```sh
curl -fsSL https://github.com/natigen/natigen-kotlin/releases/latest/download/install.sh | sh
```

The script installs into `~/.local/bin` without sudo. It checks `SHA256SUMS` before replacing
an existing binary and exits if libclang cannot be loaded.

### Build from source

[mise](https://mise.jdx.dev) installs the JDK and Gradle used to compile natigen. The resulting
binary is the same kind of executable the release ships.

```sh
mise install
gradle :cli:linkReleaseExecutableMacosArm64   # or linkReleaseExecutableLinuxX64 / LinuxArm64
cp cli/build/bin/macosArm64/releaseExecutable/natigen.kexe ~/.local/bin/natigen
```

The build needs the `clang-c` headers. They are found through `-Pnatigen.llvmIncludeDir`,
`LLVM_INCLUDE_DIR`, `llvm-config --includedir`, or the Homebrew/apt defaults.

Targets: `macosArm64`, `linuxX64`, `linuxArm64` (all cross-compile from macOS; `mingwX64` later).

## Use

> natigen-kotlin has no command line any more: the options and the natigen.toml file described
> in this section belong to the generator's internal CLI layer, which is not reachable from main
> (see Worker mode above). The only extra argument of the binary is --version, used by the
> installer and the Homebrew formula.

Use [documented bindings](docs/header-documentation.md) to expose header comments as KDoc in
a separate Kotlin source facade, or JavaDoc in the JVM backend.

```text
natigen <headers-or-dirs...> -o <out.def> [options]
natigen --config natigen.toml [options]
natigen --doctor [options]

  --backend=<id>                 output backend (default: def)
  --package=<pkg>                Kotlin package (default: output file name)
  -I, --include-dir=<dir>        include directory
  -D, --define=<macro>           macro definition
  --compiler-opt=<flag>          any clang flag; also written to compilerOpts
  --linker-opt=<flag>            linkerOpts
  --platform-compiler-opt=<p:f>  compilerOpts.<p>, e.g. osx:-DMAC
  --platform-linker-opt=<p:f>    linkerOpts.<p>, e.g. linux:-ldl
  --static-library=<file>        staticLibraries
  --library-path=<dir>           libraryPaths
  --exclude-function=<name>      excludedFunctions
  --documentation=<format>      def: kotlin / markdown; jvm: javadoc; default: off
  --class-name=<name>            jvm: name of the generated Java class
  --library=<name>               jvm: native library to load for symbols
  --target=<triple>              parse for this clang target (default: host)
  --sysroot=<dir>                system headers to parse against (default: chosen for the target)
  --pkg-config=<name>            use an installed library's pkg-config flags; repeatable
  --language=c|c++|objective-c|objective-c++   default: C++ only for .hpp/.hh/.hxx inputs
  --include=<glob> --exclude=<glob>   filter headers found in input directories
  --libclang=<path>              libclang file or directory
  --check                        do not write; exit 1 if the output is missing or stale
  --doctor                       show libclang, sysroot, config and pkg-config as natigen sees them
  --config=<file> / --no-config  natigen.toml to read (default: ./natigen.toml if it exists)
  --version
```

Run `natigen --help` for the full list. Directories are scanned recursively for `*.h`, `*.hh`,
`*.hpp`, `*.hxx` unless `--include` says otherwise.

### natigen.toml

A binding can live in a `natigen.toml` next to the headers, so the command line shrinks to
`natigen`. Settings come from the command line first, then the file, then defaults; unknown
keys and wrong types are errors with `file:line` and a suggestion. See
[`docs/config.md`](docs/config.md) and the configs for zlib, sqlite3 and libcurl in
[`examples/`](examples).

```toml
inputs = ["include/acme"]
include-dir = ["include"]

[def]
package = "org.acme"
linker-opt = ["-lacme"]
```

### What natigen finds on its own

| What | Order |
| --- | --- |
| libclang | `--libclang`, `LIBCLANG_PATH`, `llvm-config --libdir`, then Homebrew `llvm` and `llvm@N`, Xcode and the Command Line Tools on macOS; `llvm-N`, Fedora `llvmN` and system dirs on Linux; LLVM and MSYS2 on Windows. Newest version first |
| Sysroot | `--sysroot`, `-isysroot` in the flags, `SDKROOT` or `xcrun` for Apple targets, the Kotlin/Native sysroot for other Linux targets, else the host |
| Library flags | Only with `--pkg-config NAME`; written as `compilerOpts.<host>` / `linkerOpts.<host>` |

An explicit `--libclang`, `LIBCLANG_PATH` or `--sysroot` that does not work is an error. A
detected libclang that does not load is skipped and the next one tried. `natigen --doctor`
prints every choice and why, with a fix for whatever failed:

```text
natigen 0.2.0
host: macos aarch64
config: none (pass --config FILE or create natigen.toml)
backend: def (available: def, jvm)
target: host
libclang: /opt/homebrew/opt/llvm/lib/libclang.dylib (Homebrew llvm)
  version: Homebrew clang version 23.1.5
  resource directory: /opt/homebrew/opt/llvm/lib/clang/23
sysroot: /Library/Developer/CommandLineTools/SDKs/MacOSX.sdk (xcrun)
pkg-config: not requested
inputs: none given
result: ok
```

Use `--check` in CI to make sure committed `.def` files are regenerated. It names the first line
that differs:

```sh
natigen include/mylib -I include -o src/nativeInterop/cinterop/mylib.def --check
```

### Exit codes

| Code | Meaning |
| --- | --- |
| 0 | success |
| 1 | `--check` found a missing or out-of-date output file |
| 2 | invalid command line or `natigen.toml` |
| 3 | the headers use constructs the backend cannot express (e.g. C++ classes with the `jvm` backend) |
| 4 | clang could not parse the headers |
| 5 | libclang could not be found or loaded |
| 6 | an input could not be read or an output could not be written |
| 7 | the sysroot or a pkg-config package that was asked for is not available |

Diagnostics are printed to stderr as `file:line:column: error: message`.

## Test

```sh
gradle macosArm64Test           # or linuxX64Test: unit and golden tests
gradle :e2e:macosArm64Test      # zlib, sqlite3, libcurl, C++, Objective-C and Objective-C++: worker request -> .def -> cinterop -> calls from Kotlin
```

Golden fixtures live in `fixtures/<case>/`: the headers, an `args` file and the expected
`expected.def`, `expected.api` (the parsed model) and `expected.stderr`. Regenerate them with
`NATIGEN_UPDATE_GOLDEN=1 gradle macosArm64Test` and review the diff.

The end-to-end tests on Linux need `zlib1g-dev`, `libsqlite3-dev` and `libcurl4-openssl-dev`.

## Design

A fixed core (header discovery, libclang parsing, a language-neutral `ApiModel`) and pluggable
backends that turn the model into files. Backends are pure: no file I/O, no libclang. Modules:
`:core`, `:clang`, `:backend-def`, `:backend-jvm`, `:cli`, plus `:e2e`. See
[`docs/architecture.md`](docs/architecture.md) (pipeline, detection, ABI, limitations),
[`docs/audit.md`](docs/audit.md), `PLAN.md` and [`docs/parser-choice.md`](docs/parser-choice.md).

## Limitations

- C++ is bound through generated C functions, so Kotlin sees functions and handles, not classes. What
  has no C form (operators, templates nobody instantiates, `std::function`) is named in a warning;
  see [`docs/cpp.md`](docs/cpp.md). For a `.hpp` whose C++ parts sit behind `#ifdef __cplusplus`,
  pass `--language c`.
- Backends: `def` (default, cinterop `.def` files) and `jvm` (Java source with JVM bindings through the
  Foreign Function & Memory API, see [`docs/jvm-backend.md`](docs/jvm-backend.md)). `kotlin` is
  planned.
- Global variables are not part of the model; cinterop still binds them from the headers.
- An `-I` outside the project (an SDK or system path) is written to `compilerOpts` as an
  absolute path, which ties that `.def` to the machine.
- natigen does not add the host's `/usr/include` to `compilerOpts.linux`. Kotlin/Native uses its
  own sysroot on Linux, so headers and libraries from apt usually need
  `--platform-compiler-opt=linux:-I/usr/include`,
  `--platform-linker-opt=linux:-L/usr/lib/x86_64-linux-gnu` and, when host libraries need a
  newer glibc than the Kotlin/Native sysroot, `--platform-linker-opt=linux:--allow-shlib-undefined`.
  The configs in `examples/` show the set for Debian and Ubuntu.
- Kotlin/Native already ships some libraries as platform libraries (`platform.zlib`); cinterop
  then reuses those declarations instead of generating new ones.
- No `mingwX64` target yet.
