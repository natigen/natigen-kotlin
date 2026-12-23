# Roadmap

In this order, after T3:

- `mingwX64` target with a binary that actually runs on Windows (libclang through
  `LoadLibrary`, Windows paths, a Windows CI run); a cross-compiled binary alone does not count.
- `kotlin` backend: generate Kotlin/Native bindings directly instead of a `.def`.
