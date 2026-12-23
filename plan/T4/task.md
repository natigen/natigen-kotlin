---
status: in progress
priority: P1
complexity: 4
readiness: 100%
agent: Claude Code
---

# T4. Objective-C driver

The worker refuses `driver: objc`, so Apple frameworks cannot be bound. cinterop already maps
blocks, protocols, ownership and nullability once the `.def` says `language = Objective-C`; what is
missing is parsing Objective-C headers, naming framework headers the way cinterop does, linking the
frameworks, and reporting what cinterop loses without a word.

Done means: `driver: objc` works for `platforms.macos` and `platforms.ios`; every other platform is
refused by name; members cinterop drops and APIs newer than the deployment target are reported.

Plan:

1. `core`: `Language.OBJC`, `ObjCDeclaration` with members and availability, block and object types,
   `FrameworkHeader` for `Foo.framework/Headers/Bar.h` -> `Foo/Bar.h`.
2. `clang`: collect classes, protocols, categories, methods, properties and availability.
3. `backend-def`: `language`, `-framework` linker options, diagnostics.
4. `cli`: worker driver, Kotlin/Native's default deployment targets, platform check.
5. Golden fixtures, unit and worker tests, an e2e framework called from Kotlin, docs.

Check: `gradle macosArm64Test` passes, including the e2e test that calls Objective-C through the
generated `.def`; a worker request for an SDK framework binds for macOS and iOS.
