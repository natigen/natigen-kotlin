# C++ and Objective-C++

cinterop binds C and Objective-C only. For C++ headers natigen writes C functions that call the C++
API and puts them into the body of the `.def` file, which cinterop compiles. There is no separate
source file to build: the `.def`, the headers and the library are enough.

## C++

```sh
echo '{"contract_version":1,"base_dir":"/path/to/project","name":"shapes","output":"gen","platforms":{"linux":{"driver":"c","headers":["shapes.hpp"],"compiler_options":["-std=c++17"]}}}' \
  | natigen-kotlin --worker
```

`.hpp`, `.hh` and `.hxx` headers are C++. For a `.h` header, add `"-x","c++"` to `compiler_options`.
A C++ header that only declares `extern "C"` functions needs no wrappers and gives a plain `.def`.
`"wrapper": "off"` refuses C++ with exit 3 instead.

| C++ | C name and shape |
| --- | --- |
| `ui::Widget` | Opaque handle `ui_Widget *` |
| `Widget` in the global namespace | `cpp_Widget *`: C++ already owns the plain name |
| Constructor, destructor | `ui_Widget_new(...)`, `ui_Widget_free(self)` |
| Method, static method | `ui_Widget_size(self)`, `ui_Widget_create()` |
| Overloads | Parameter types as a suffix: `ui_scale_int`, `ui_scale_double`; `_const` for a const twin |
| Public field, global or static variable | `ui_Widget_get_x(self)`, `ui_Widget_set_x(self, value)` |
| Base class | `ui_Button_as_ui_Widget(self)`; virtual calls reach the derived class |
| Plain struct (`struct Point { double x, y; }`) | The same struct in C, passed by pointer; a result goes to the last parameter, `result` |
| `enum class` | Kotlin enum `ui_Mode`, constants `ui_Mode_Fast` |
| `std::string`, `std::string_view` | `const char *` in, a new `char *` out |
| `std::unique_ptr<T>` | `T *` that changes its owner |
| `using IntBox = Box<int>;`, `using Ints = std::vector<int>;` | A class named after the alias |

Inline namespaces are not part of the names.

### Ownership

- `_new`, a class returned by value and a returned `std::unique_ptr` give a new object: free it with
  its `_free`.
- A returned pointer or reference is borrowed. Do not free it.
- A returned string is a copy: free it with `natigen_free`. It ends at the first zero byte.
- An object passed as `std::unique_ptr` belongs to C++ from then on, also when the call fails.
- An object passed by value is copied.
- References cannot be null in C++. Passing `null` for one is undefined behaviour, as it is there.

### Exceptions

No exception reaches Kotlin. A call that throws returns zero or `null`, and `natigen_last_error()`
gives the message, once. The error belongs to the thread, and later calls clear it, so read it at once:

```kotlin
val square = shapes_Square_new_double(-1.0)
    ?: error(natigen_last_error()?.toKString() ?: "no error")
```

### What is left out

natigen compiles the functions it wrote with libclang and drops the ones that do not compile. Each
declaration left out is named in a warning:

- templates without a `using Name = Template<Arguments>;` in a header;
- operators, move constructors and functions with variable arguments;
- types with no C form, such as `std::function`, `std::shared_ptr`, `std::ostream`, and a container
  without an alias;
- pointers to pointers of classes, and `std::string *`.

To bind one of these, declare a function around it in a header of your own and pass that header too.

Kotlin cannot subclass a C++ class or override its virtual methods.

## Objective-C++

The `objc` driver reads `.hh` and `.hpp` headers as Objective-C++, and a `.h` header with
`"-x","objective-c++"` in `compiler_options`. cinterop cannot parse such headers, so natigen repeats
their Objective-C declarations in the `.def` with C types in place of the C++ ones. The result is two
files:

| File | Package | Holds |
| --- | --- | --- |
| `kit.def` | `kit` | Classes, protocols, categories, C functions, constants |
| `kit_cpp.def` | `kit.cpp` | C++ from headers without Objective-C, bound as above |

Create a cinterop for each. The second file is missing when there is no such C++. Both use the same
handle types, so an object from one goes into the other:

```kotlin
val engine = demo_Engine_new(5)   // kit.cpp
val garage = Garage(engine)       // kit: - (instancetype)initWithEngine:(const demo::Engine &)engine;
demo_Engine_free(engine)
```

- A pointer or reference to a C++ class is a handle. A reference that is not marked nullable is
  `_Nonnull`, though cinterop types every C pointer as nullable.
- A C++ enum is an integer: compare it with `demo_Mode.demo_Mode_Fast.value`.
- Members that take or return a C++ class by value (`std::vector<int>`, `std::unique_ptr<T>`) are
  left out with a warning, because Objective-C cannot declare them.
- C++ functions and classes declared in a header that also has Objective-C are left out with a
  warning. Move them to a header of their own.
- An exception from an Objective-C++ method is not caught.

## Limitations

- The `jvm` backend refuses C++ and Objective-C++ with exit 3.
- The headers are part of the build: cinterop needs them at the paths in `compilerOpts`.
- Members of standard containers depend on the C++ library. Generate for a platform on that platform
  when you bind them.
