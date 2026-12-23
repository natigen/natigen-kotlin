---
status: in progress
priority: P1
complexity: 5
readiness: 100%
agent: Claude Code
---

# T5. C++ and Objective-C++

cinterop binds C and Objective-C only, so a C++ header is refused with exit code 3 and an
Objective-C++ header does not even parse. This is Phase 2 of `PLAN.md`, without a separate static
library: cinterop compiles the body of a `.def`, so the `extern "C"` shim lives there.

Done means: `driver: c` binds classes, inheritance, virtual calls, overloads, constructors and
destructors, namespaces, enums, value structs, strings and named template instantiations;
`driver: objc` binds Objective-C++ headers; exceptions never reach Kotlin; whatever cannot be bridged
is named in a diagnostic; `wrapper: off` keeps the old refusal.

Plan:

1. `core`: `CppApi` (records, enums, functions, variables) and `CppBridge`, which turns it into C
   types and functions. Pure, so it is unit-tested without libclang.
2. `clang`: collect the C++ API; compile the generated shim with libclang and drop, by name, every
   function that does not compile, so a written `.def` is known to build.
3. `backend-def`: `.def` body, C++ options per platform.
4. Objective-C++: redeclare the Objective-C classes with C types for their C++ parameters, and put
   the C++ API of the headers into a second `.def`; both share the opaque handle types.
5. `cli`: `wrapper: auto|off`, Objective-C++ detection.
6. Golden fixtures, unit and worker tests, e2e calls from Kotlin on macOS and Linux, docs.

Check: `gradle macosArm64Test` passes, including e2e tests that call C++ and Objective-C++ through
the generated `.def` files.
