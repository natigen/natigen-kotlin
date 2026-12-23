# natigen plan

natigen is a Kotlin/Native command-line tool. It takes C/C++ header files as input, parses them with libclang, and writes `.def` files for Kotlin/Native `cinterop`.

## Architecture: shared core, pluggable backends

The generator is split into a fixed core and swappable output backends.

- Core (same for every backend): libclang parsing, header discovery, and type mapping into a language-neutral model (`ApiModel`: functions, structs, unions, enums, typedefs, macros, and later classes and templates, each with source location and target triple).
- Backend: turns the `ApiModel` into output files in one target format. The core never knows which format is produced.

Backend contract (in `:core`):

```kotlin
interface Backend {
    val id: String                      // "def", "kotlin", ...
    fun options(): List<BackendOption>  // backend-specific CLI/config options
    fun validate(model: ApiModel, config: BackendConfig): List<Diagnostic>
    fun generate(model: ApiModel, config: BackendConfig): List<GeneratedFile> // path + content
}
```

- Input: the parsed, type-mapped `ApiModel` plus that backend's config. Output: generated files in the target format, plus diagnostics for anything it cannot express.
- Backends are pure: no file I/O and no libclang calls; the CLI writes files, which keeps backends easy to golden-test.
- Backends register in a `BackendRegistry` and are chosen with `--backend <id>` (default `def`).
- Initial backend: `.def` files for `cinterop`. Planned: direct Kotlin/Native binding generation (`kotlin`) and other formats. The C layer for C++ from Phase 2 is part of `def`.
- Modules: `:core`, `:clang`, `:backend-def` (later `:backend-kotlin`), `:cli`.

## 1. Kotlin/Native project and CLI entry point
- Kotlin Multiplatform Gradle build with native targets only: macosArm64, linuxX64, linuxArm64 (mingwX64 later).
- One executable (`binaries.executable { entryPoint = "io.github.pyrlyn.natigen.main" }`); no JVM at runtime.
- Tools pinned in `mise.toml`; modules `:core` (model + writer), `:clang` (libclang bindings), `:cli`.

## 2. libclang integration
- Requirement: do not write a C/C++ parser from scratch. Evaluate existing mature parsers first and build on the best fit; record the decision in `docs/parser-choice.md`.
- Primary option: libclang (stable C API, full C and C++ semantics, macros, target triples). Kotlin/Native's own `cinterop` uses it too, so results match what `cinterop` sees.
- Also evaluated:
  - CastXML: dumps clang's AST as XML; useful as an out-of-process fallback.
  - tree-sitter-c / tree-sitter-cpp: fast and robust but syntax-only (no types, no preprocessor), so only for quick scans.
  - Prior art to borrow from (not dependencies): Rust `bindgen` and Java `jextract` (both libclang-based), and the Kotlin/Native interop indexer.
- Kotlin/Native bindings to the libclang C API (`clang-c/Index.h`) via `cinterop` with a hand-written `libclang.def`. JNI is not used: it only applies to the JVM.
- libclang lookup order: `--libclang`, `LIBCLANG_PATH`, `llvm-config --libdir`, then Homebrew/apt defaults.
- A thin safe wrapper over `CXIndex`, `CXTranslationUnit` and cursors with explicit disposal.

## 3. Header discovery and parsing
- Accept header files and directories (recursive, with include/exclude globs).
- Parse each header with `clang_parseTranslationUnit` using the given `-I`/`-D`/`-std` flags and target triple.
- Follow `#include`s (`clang_getInclusions`) and separate project headers from system headers.
- Collect public declarations (functions, structs, enums, typedefs, macros) to derive `headerFilter` and exclusions.

## 4. `.def` generation (initial backend)
- Implemented as the `def` backend against the contract above.
- Write `headers`, `headerFilter`, `package`, `compilerOpts`, `linkerOpts`, plus optional `staticLibraries`, `libraryPaths`, `excludedFunctions`.
- Per-platform keys (`compilerOpts.osx`, `linkerOpts.linux`) when flags differ.
- Deterministic output: stable key order and sorted lists.

## 5. CLI arguments
- `natigen <headers-path...> -o <out.def> [--package <pkg>] [--compiler-opt <flag>]... [--linker-opt <flag>]... [--target <triple>]`
- `--check`: compare against an existing `.def` and exit non-zero on drift (for CI).
- `--help`, clear error messages and documented exit codes.

## 6. Testing with real C/C++ headers
- Comprehensive unit tests, one fixture header plus golden `.def` per case:
  - simple functions (void, scalar args, variadic);
  - structs and unions, including anonymous and packed;
  - enums (plain, typed, flag-style) and their strict/non-strict mapping;
  - macros (constants, expressions, function-like macros that must be skipped);
  - pointers, const pointers, pointer-to-pointer, opaque handles;
  - fixed-size and flexible arrays;
  - function pointers and callback typedefs;
  - nested types (structs inside structs, typedef chains);
  - C++ classes behind `extern "C"` wrappers, C++ through generated wrappers, plus clear diagnostics for C++ that cannot be bound;
  - templates: detected and reported as unsupported;
  - include guards and `#pragma once` (no duplicate headers);
  - multiple headers with cross-includes, `headerFilter` correctness, and system-header exclusion.
- Golden tests: fixture headers (plain C, nested includes, macros, enums, C++ `extern "C"`) and expected `.def` files.
- Real libraries: zlib, sqlite3, libcurl. Generate the `.def`, run `cinterop`, and compile and run a small Kotlin/Native program against it.
- CI on macOS arm64 and Linux x64/arm64 with a pinned libclang.

## Phase 2: C bindings for C++ and Objective-C++

`cinterop` understands only C and Objective-C, so natigen generates `extern "C"` functions around a C++ API. They go into the body of the `.def`, which `cinterop` compiles; a separate static library is not needed. `docs/cpp.md` is the reference.

- Classes: opaque handles. Plain structs are C structs whose layout is checked against the original.
- Methods: free functions with `self` as the first argument, e.g. `int Foo_size(const Foo *self)`. Overloads get the parameter types as a suffix (`Foo_add_int`, `Foo_add_double`).
- Virtual methods: called on the C++ object, so overrides in derived classes dispatch correctly.
- Constructors and destructors: `Foo_new(...)` and `Foo_free(self)`.
- Templates: never bound generically. An instantiation is bound where a header names it (`using IntBox = Box<int>;`).
- Exceptions: caught in the generated function; the message is in `natigen_last_error()`; nothing unwinds into Kotlin.
- Objective-C++: the Objective-C declarations are repeated with C types, and the C++ behind them gets a second `.def`.
- Tests: golden tests, a check that every generated function compiles, and end-to-end calls from Kotlin/Native.
