# JVM backend

The `jvm` backend writes Java source with JVM bindings for a C API, from the same `ApiModel`
as the `def` backend. It uses the Foreign Function & Memory API (`java.lang.foreign`, final
since JDK 22; the generated code also uses `SymbolLookup.findOrThrow`, added in JDK 23).

```sh
natigen include/mylib -I include --backend jvm -o gen/org/example/Mylib.java \
    --package org.example --class-name Mylib --library mylib
```

## Why FFM and not JNI

| | FFM (`java.lang.foreign`) | JNI |
| --- | --- | --- |
| Generated artefacts | One Java file | Java `native` methods **plus** a C file with a JNI wrapper per function |
| Build for users | `javac` only | `javac`, a C compiler, and a shared library per platform |
| Backend purity | Pure text generation | Pure too, but the output is no longer pure Java |
| Structs | `MemoryLayout` describes the C layout directly | Manual field access through `Get<Type>Field`, or copies in C glue |
| Callbacks | Upcall stubs (`Linker.upcallStub`) | Needs C trampolines that call back into the JVM |
| Runtime | JDK 23+, `--enable-native-access` for the restricted FFM methods | Any JDK |

FFM fits the backend contract better: the backend emits one self-contained source file, and
nothing native has to be compiled or shipped. JNI would add generated C glue, which is exactly
the kind of extra artefact the pluggable backends are meant to avoid. JNI stays an option for
projects pinned to older JDKs; it would be a separate backend (`jvm-jni`).

## Options

| Option | Meaning | Default |
| --- | --- | --- |
| `--package <pkg>` | Java package of the generated class | the output file name, sanitized like the `def` backend |
| `--class-name <name>` | Name of the generated class | the output file name in PascalCase |
| `--library <name>` | Native library to load for symbols; repeatable, searched in the given order | none: symbols come from libraries loaded with `System.loadLibrary` and from the JVM itself |
| `--exclude-function <name>` | Leave a function out | none |

A `--library` value without `.`, `/` or `\` is mapped with `System.mapLibraryName` (`z` becomes
`libz.dylib` on macOS and `libz.so` on Linux); file names and paths are passed to the OS as is.
The lookup order is: the `--library` libraries, `SymbolLookup.loaderLookup()`, then
`Linker.nativeLinker().defaultLookup()`.

## What is generated

All bindings live in one `public final class` with a private constructor.

- **Functions** become `public static` methods that call a lazily created downcall
  `MethodHandle` (`downcall("name", descriptor)` in a holder class per function). A struct or
  union returned by value adds a leading `SegmentAllocator allocator` parameter, as FFM requires.
- **Variadic functions** become a nested invoker class, as in `jextract`:
  `printf.makeInvoker(ValueLayout.JAVA_INT).apply(format, 42)`. FFM needs the layouts of the
  variadic arguments when the downcall is linked.
- **Structs and unions** become nested classes with `layout` (`StructLayout`/`UnionLayout`),
  `allocate(SegmentAllocator)`, `asSlice(array, index)` and getters/setters for scalar and
  pointer fields. Nested members are named with `$` (`size$width`); array fields take one index
  per dimension (`cells(struct, row, column)`).
- **Enums** become integer constants with the carrier of the underlying type. Object-like
  **macros** that are a single literal (integer, floating-point, string, character) become
  constants; expressions are skipped.
- **Function pointers** become nested interfaces, named after the typedef when there is one:
  `allocate(callback, arena)` creates an upcall stub that calls a Java implementation, and
  `invoke(functionPointer, ...)` calls a C function pointer.
- **Typedefs** are resolved to the underlying type, including `size_t`, `uint32_t` and other
  standard typedefs from system headers, which the model names but does not define.

### Types

| C | Java | FFM layout |
| --- | --- | --- |
| `_Bool` | `boolean` | `JAVA_BOOLEAN` |
| `char`, `signed char`, `unsigned char` | `byte` | `JAVA_BYTE` |
| `short`, `unsigned short` | `short` | `JAVA_SHORT` |
| `char16_t` | `char` | `JAVA_CHAR` |
| `int`, `unsigned int`, `char32_t`, `wchar_t` (4 bytes) | `int` | `JAVA_INT` |
| `long`, `unsigned long` | `int` on LLP64/ILP32, `long` on LP64 | matching |
| `long long`, `unsigned long long` | `long` | `JAVA_LONG` |
| `float`, `double` | `float`, `double` | matching |
| any pointer, function pointer | `MemorySegment` | `ADDRESS` |
| struct or union by value | `MemorySegment` | its nested `layout` |

Sizes of `long`, pointers and `wchar_t` come from the target triple in the model (LP64, LLP64,
ILP32). Unsigned values are passed as the signed Java carrier with the same bits.

### Record layouts

The model stores the size and alignment of each record, but not field offsets. The backend
computes offsets with the usual C rules (each field aligned to its alignment, packed records
align to 1, union members overlap) and checks the result against the size and alignment clang
computed. Explicit padding is not written: FFM inserts padding between members the same way C
does. Fields in packed records that are not naturally aligned get accessors with
`.withByteAlignment(1)`, because FFM checks alignment on access.

## Diagnostics

Consistent with the other backends, problems are printed to stderr as `file:line:column: severity: message`.

- C++ classes, templates and other C++ constructs are **errors** (exit code 3); only `def` binds them.
- A function whose result or parameters use `long double` (except on Apple arm64, where it is
  `double`), `__int128`, an unknown typedef, or an incomplete or unreproducible record by value
  is **left out with a warning**.
- A record with bit-fields, or whose computed layout does not match clang's size and alignment,
  is **exposed as a byte sequence of the right size without field accessors**, with a warning.
- Pointers to such records are fine: they are plain `MemorySegment`s.

## Limitations

- Global variables are not in the model, so they are not bound.
- Variadic function pointers are bound as plain `MemorySegment`s without a callback interface.
- Bit-fields have no accessors.
