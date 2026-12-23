# T5. C++ and Objective-C++

Done in the pull request of the branch `t5-cpp-driver`, on top of T4.

- `driver: c` binds C++ headers through `extern "C"` functions in the body of the `.def`: classes,
  inheritance, virtual calls, overloads, namespaces, enums, plain structs, strings, `unique_ptr`, and
  templates a header instantiates by name. Exceptions stop in the generated function.
- `driver: objc` binds Objective-C++ headers. The C++ behind them goes to a second file,
  `<name>_cpp.def`.
- The generated code is compiled with libclang before it is returned. What does not compile, or has
  no C form, is left out and named in a warning.
- `wrapper: off` keeps the old refusal. The `jvm` driver still refuses C++.
- `docs/cpp.md` describes the mapping, ownership and limitations.

Checked:

- `gradle macosArm64Test`: 190 tests pass. `gradle :e2e:macosArm64Test`: 22 tests pass; nine call a
  C++ library and three an Objective-C++ library from Kotlin.
- Linux arm64 in a container with libclang 18: the 46 tests of `:cli` pass. The nine C++ tests pass
  there too, built by hand with cinterop and `kotlinc-native`. The `linuxX64` run is left to CI.
- snappy, re2, double-conversion, fmt and binaryen headers give a `.def` that cinterop accepts for
  macOS. Their functions were not called. glog needs its own compiler definitions and was not bound.
- Not tried at run time: iOS, and a plain C++ struct passed through an Objective-C++ method.
