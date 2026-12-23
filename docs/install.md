# Install natigen

natigen's release is one native executable. You do not need a JVM, Gradle, or a C compiler to
install or run it. You do need libclang when natigen reads headers. The archives do not contain
libclang: a bundled LLVM is large, tied to one LLVM build, and would hide a library the binary
already loads with `dlopen`.

Lookup order, the same one the binary uses: `--libclang`, `LIBCLANG_PATH`, `llvm-config --libdir`,
Homebrew `llvm` (then `llvm@N`, newest first), apt `libclang-N`, then Xcode.

| System | libclang |
| --- | --- |
| macOS Apple Silicon | `brew install llvm` |
| Debian / Ubuntu | `sudo apt-get install libclang-18-dev` |

`llvm` from Homebrew is keg-only. natigen looks in `/opt/homebrew/opt/llvm/lib` (and
`/usr/local/opt/llvm/lib`) and in versioned `llvm@N` kegs, so a separate `LIBCLANG_PATH` is only
needed when the library lives somewhere else.

## Platform matrix

| Platform | Archive triple | How the release is tested |
| --- | --- | --- |
| macOS Apple Silicon | `aarch64-apple-darwin` | The archive is installed and run on `macos-15` |
| Linux x86_64 | `x86_64-unknown-linux-gnu` | The archive is installed and run on `ubuntu-24.04`, including a clean Ubuntu container that has no libclang until `libclang-18-dev` is installed |
| Linux arm64 | `aarch64-unknown-linux-gnu` | The binary is cross-compiled on Linux x86_64, then installed and run on `ubuntu-24.04-arm`. The cross-compile itself is not a pass |
| macOS Intel | not built | Intel macOS is not supported |
| Windows | not built | `mingwX64` is later |

Each archive contains a single file named `natigen`. `SHA256SUMS` in the same release lists the
archives. The tag workflow also publishes a GitHub artifact attestation for each archive. A
release is created only after every target's smoke test, the checksums, and the attestations
succeed. The commit that is built is the commit the tag points at, and the tag's version is the
`VERSION` file (`v0.2.0` is version `0.2.0`).

## Install script

```sh
curl -fsSL https://github.com/natigen/natigen-kotlin/releases/latest/download/install.sh | sh
```

A specific version, using the script from that release:

```sh
curl -fsSL https://github.com/natigen/natigen-kotlin/releases/download/v0.2.0/install.sh | sh
```

The script:

- selects the archive from `uname` (override with `NATIGEN_OS` and `NATIGEN_ARCH` for tests)
- refuses Intel macOS and any other platform that has no archive
- downloads into a temporary directory and rejects an empty or truncated body
- requires one matching line in `SHA256SUMS` and does not replace an existing binary when the hash,
  the archive, or `natigen --version` is wrong
- installs by renaming a temporary file in the destination directory, which is atomic on the same filesystem
- writes to `~/.local/bin` unless `NATIGEN_INSTALL_DIR` is set
- does not call sudo; a directory you cannot write is an error
- runs a one-line header through the installed binary and, when libclang is missing, exits 5 and
  prints the package to install. The binary is left in place

```sh
install.sh install     # latest, or NATIGEN_VERSION
install.sh upgrade     # same as install
install.sh uninstall   # removes the binary and the recorded version
```

`upgrade` and `install` both verify the download before the rename. Uninstall is safe to repeat.

## Homebrew

The release attaches `natigen.rb`. It depends on `llvm` and pins the checksum of each archive:

```sh
brew install https://github.com/natigen/natigen-kotlin/releases/latest/download/natigen.rb
```

That file is the formula for a tap. A tap repository `github.com/natigen/homebrew-natigen` would
carry it at `Formula/natigen.rb`; the template in this repo is
`packaging/homebrew/natigen.rb.tmpl`, filled in when the release is staged. Intel macOS is
rejected with `depends_on arch: :arm64` inside the macOS block. Linux x86_64 and arm64 both have
URLs.

## mise

Asset names are rust target triples, which mise's GitHub backend selects on its own. mise checks
the release checksum and, on public GitHub, the artifact attestation.

```sh
brew install llvm          # or apt-get install libclang-18-dev
mise use -g github:natigen/natigen-kotlin@0.2.0
```

libclang is not a mise dependency of that install. Install it yourself; natigen will say so if
it is missing.

## Check an archive yourself

```sh
curl -fsSL -O https://github.com/natigen/natigen-kotlin/releases/download/v0.2.0/SHA256SUMS
curl -fsSL -O https://github.com/natigen/natigen-kotlin/releases/download/v0.2.0/natigen-0.2.0-aarch64-apple-darwin.tar.gz
sha256sum -c SHA256SUMS --ignore-missing
tar -xzf natigen-0.2.0-aarch64-apple-darwin.tar.gz
./natigen --version
```

On macOS, `shasum -a 256 -c SHA256SUMS` checks the same file. `gh attestation verify` checks the
signature GitHub recorded for that archive:

```sh
gh attestation verify natigen-0.2.0-aarch64-apple-darwin.tar.gz --repo natigen/natigen-kotlin
```
