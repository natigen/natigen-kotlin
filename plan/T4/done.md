# T4. Objective-C driver

Done in the pull request of the branch `t4-objc-driver`.

- `driver: objc` works for `platforms.macos` and `platforms.ios` and writes a cinterop `.def` with
  `language = Objective-C`, framework header names and `-framework` linker options. Other platforms
  are refused with exit 3.
- The model holds classes, protocols, categories, their members and availability. Nullability and
  ownership are left to cinterop, which reads them from the headers itself.
- Members cinterop drops, APIs newer than the deployment target and deprecated APIs are reported.
- `docs/objective-c.md` describes the mapping and the limitations.

Checked:

- `gradle macosArm64Test`: 170 tests pass. Seven of them call an Objective-C framework from Kotlin
  through the generated `.def`: blocks, protocols, optional methods, nullability, release of
  objects, enums, categories.
- InputMethodKit and DiscRecording (macOS) and SharedWithYou (iOS simulator), which Kotlin/Native
  does not ship, go through the worker and cinterop. Their KLIBs hold the classes; they were not
  called at run time.
- The list of dropped types was compared with what cinterop leaves out of a KLIB.
- The Linux test binary links; it was not run.
