# natigen.toml

One `natigen.toml` describes one binding: the headers to read, how to parse them and what the
backend writes. Every key has a command-line twin, so a config is a saved command line.

```toml
inputs = ["include/acme"]
include-dir = ["include"]
define = ["ACME_STATIC=1"]
exclude = ["**/internal_*.h"]

[def]
package = "org.acme"
linker-opt = ["-lacme"]
platform-linker-opt = ["linux:-ldl"]

[jvm]
library = ["acme"]
```

`examples/zlib`, `examples/sqlite3` and `examples/curl` hold configs for real libraries; the
end-to-end tests use them.

## Which file is read

| Command line | File |
| --- | --- |
| `--config FILE` | `FILE`; an error when it does not exist |
| nothing | `./natigen.toml` when it exists, otherwise none |
| `--no-config` | none (together with `--config` it is a usage error) |

## Precedence

For each key: the command line, then `natigen.toml`, then the default. A list given on the
command line replaces the list from the config; the two are not merged. So
`natigen --config examples/zlib/natigen.toml /usr/include/zlib.h -o zlib.def --package=z`
takes the inputs, output and package from the command line and everything else from the file.

## Top-level keys

| Key | Type | Option | Meaning |
| --- | --- | --- | --- |
| `inputs` | list | `<headers>` | Header files or directories |
| `output` | string | `-o` | File to write |
| `backend` | string | `--backend` | `def` (default) or `jvm` |
| `target` | string | `--target` | clang target triple; default: the host |
| `sysroot` | string | `--sysroot` | System headers to parse against |
| `libclang` | string | `--libclang` | libclang file or directory |
| `language` | string | `--language` | `c`, `c++` or `objective-c` |
| `include-dir` | list | `-I` | Include directories |
| `define` | list | `-D` | Macro definitions, `NAME` or `NAME=VALUE` |
| `compiler-opt` | list | `--compiler-opt` | Any clang flag; also written to `compilerOpts` |
| `include` | list | `--include` | Globs of headers to take from input directories |
| `exclude` | list | `--exclude` | Globs of headers to skip |
| `pkg-config` | list | `--pkg-config` | Packages whose flags are used, see below |

`inputs`, `output`, `include-dir`, `sysroot` and `libclang` are paths. A relative path is
relative to the directory of `natigen.toml`, not to where natigen runs; a path given on the
command line stays relative to the working directory.

## Backend tables

A table named after a backend holds that backend's options, with the option name as key: a
string for single options, a list for repeatable ones. Only the table of the selected backend
is used; the others are still checked, so a typo is found before you switch backends.

| Backend | Keys |
| --- | --- |
| `def` | `package`, `linker-opt`, `platform-compiler-opt`, `platform-linker-opt`, `static-library`, `library-path`, `exclude-function`, `documentation` |
| `jvm` | `package`, `class-name`, `library`, `exclude-function`, `documentation` |

Backend values are written as given; natigen does not resolve them against the config's
directory.

`platform-compiler-opt` and `platform-linker-opt` take `platform:flag`. The platform is a
cinterop family (`osx`, `linux`, `mingw`, `ios`, ...) or a Kotlin/Native target name
(`linux_x64`, `macos_arm64`, ...). An unknown platform is a warning with a suggestion,
because cinterop would silently ignore its flags.

## pkg-config

`pkg-config = ["libcurl"]` (or `--pkg-config libcurl`) runs `pkg-config --cflags` and
`--libs` for each package. The flags are used for parsing and written as
`compilerOpts.<host>` and `linkerOpts.<host>`, because they describe this machine's
installation. Nothing is asked of pkg-config unless a package is named. Package names may
only contain letters, digits and `_ . + @ -`; anything else is rejected before a shell sees it.
A missing pkg-config or package exits with code 7 and says how to install it or how to set
`PKG_CONFIG_PATH`. With a `target` for another operating system natigen warns, since the host's
flags do not fit that target.

## Errors

Every problem in the file is reported at once, as `file:line: error: message`, and natigen exits
with code 2:

```text
natigen.toml:2: error: unknown key 'include-dirs' (did you mean 'include-dir'?)
natigen.toml:3: error: 'target' expects a string
natigen.toml:6: error: unknown key 'linker-opts' in [def] (did you mean 'linker-opt'?)
natigen.toml:8: error: unknown table [kotlin]; tables are named after a backend: def, jvm
```

Invalid TOML is reported with the parser's message. `backend` and `language` values are
checked as well.
