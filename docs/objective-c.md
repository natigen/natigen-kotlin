# Objective-C

The `objc` driver turns Objective-C headers into a cinterop `.def` file with
`language = Objective-C`. cinterop itself understands the language, so natigen does not wrap
anything: it finds the headers, names them the way the framework expects, links the framework, and
reports what cinterop would otherwise leave out without a word.

## Request

```sh
echo '{"contract_version":1,"base_dir":"/path/to/project","name":"kit","output":"gen","platforms":{"macos":{"driver":"objc","headers":["Kit.framework/Headers/Kit.h"]}}}' \
  | natigen-kotlin --worker
```

The driver runs for the platforms `macos` and `ios`; any other platform is refused with exit 3. The
answer holds `gen/macos/kit.def`:

```properties
language = Objective-C
headers = Kit/Kit.h
headerFilter = Kit/Kit.h Kit/KitTypes.h
package = kit
compilerOpts = -F/path/to/project
linkerOpts = -F/path/to/project -framework Kit
```

- A header inside `Foo.framework` is included as `Foo/Bar.h`. A nested framework is included by its
  own name and linked through the outer one, as Apple's linker requires.
- `-F` is written only for frameworks outside the SDK. It is an absolute path, so such a `.def` is
  tied to the machine that wrote it.
- `headerFilter` covers the headers of that framework only. Types of other frameworks come from
  Kotlin/Native's platform libraries (`platform.Foundation`, `platform.AppKit`, ...).
- Headers are parsed for `arm64-apple-macos12.0` and `arm64-apple-ios15.0`, the oldest systems
  Kotlin/Native 2.5.0 builds for. A `--target` in `compiler_options` replaces that.

Kotlin/Native already ships most SDK frameworks. When cinterop finds the declarations of a header in
a platform library it reuses them, and the new library comes out empty. Generate bindings for your
own frameworks and for SDK frameworks that Kotlin/Native leaves out (InputMethodKit and
DiscRecording on macOS, for example).

## How the language maps

| Objective-C | Kotlin |
| --- | --- |
| Class, protocol | Class, interface `<Name>Protocol`; Kotlin classes may subclass and implement them |
| Category | Extension functions |
| Optional protocol method | A method the implementation may leave out |
| Block | Function type; a `typedef`ed block comes out nullable |
| `nullable`, `nonnull`, `NS_ASSUME_NONNULL_BEGIN` | `T?`, `T`; without an annotation, `T?` |
| ARC ownership (`NS_RETURNS_RETAINED`, `init`, `new`, `copy`) | Handled by cinterop; objects are released by the Kotlin garbage collector |
| Core Foundation results | Plain `CPointer`s: `CF_RETURNS_RETAINED` is not acted on, the caller must call `CFRelease` |
| Lightweight generics (`NSArray<NSString *>`) | `List<*>`: type arguments are erased |
| `simd` vectors of 16 bytes (`simd_float4`, `simd_float3`) | `Vector128` |

Nullability and ownership are not in natigen's model on purpose: cinterop reads them from the headers
again, and a copy in the `.def` could only disagree with it.

## Diagnostics

One diagnostic per declaration, with at most five names:

| Severity | Meaning |
| --- | --- |
| warning: drops members | cinterop has no type for a parameter or result (`long double`, `__int128`, `simd_float2`, `simd_double4`), so it leaves out the member without telling |
| warning: newer than the deployment target | The API exists only on a later system. The binding carries no mark, and calling it on an older system crashes; check the OS version first |
| note: deprecated | The binding carries no deprecation mark |

A C function with such a type goes to `excludedFunctions`, as for C. Members marked unavailable are
left out by cinterop and not reported.

## Limitations

- Availability and deprecation are reported, not written into the bindings: a `.def` file has no
  place for them.
- A block that takes or returns a type cinterop cannot bind is typed `Any?`.
- Objective-C++ headers work differently; see [cpp.md](cpp.md).
- The `jvm` backend does not bind Objective-C.
