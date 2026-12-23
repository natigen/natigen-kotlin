#pragma once

#include <cstddef>
#include <cstdint>
#include <memory>
#include <ostream>
#include <stdexcept>
#include <string>
#include <vector>

#define SHAPES_LIMIT 12
#define SHAPES_NAME "shapes"

enum Color { Red, Green = 5 };
enum { SHAPES_A = 3, SHAPES_B = 4 };

extern "C" {
typedef struct Plain { int a; double b; } Plain;
typedef int (*Callback)(int value, void *context);
int shapes_each(Callback callback, void *context);
int shapes_plain(const Plain *plain) noexcept;
Plain shapes_plain_make(int a);
}

int version();

namespace shapes {

enum class Mode : uint8_t { Fast, Slow = 7 };
enum Flags { FlagA = 1, FlagB = 2, FlagC = 4 };
using Id = unsigned long long;

struct Node;
struct Point { double x; double y; Mode mode; Node *owner; int tags[4]; double length() const; };
struct Node { Point origin; int value; };
struct Packed { char c; int bits : 3; };

inline namespace v2 {
int scale(int value);
int scale(double value);
int scale(int value, int times);
}

class Shape {
public:
    virtual ~Shape() = default;
    virtual double area() const = 0;
    virtual std::string name() const { return "shape"; }
    Id id = 1;
};

class Square : public Shape {
public:
    explicit Square(double side);
    Square(const Square &other) = default;
    double area() const override;
    std::string name() const override;
    double &side();
    const double &side() const;
    void rename(const std::string &name);
    void moveName(std::string &&name);
    const std::string &label() const;
    bool operator==(const Square &other) const;
    static Square unit();
    static int count;
    std::string title;
    const int version = 2;

    class Corner {
    public:
        int index = 0;
    };
    Corner corner;
    enum Kind { Flat, Raised };
    Kind kind() const;

private:
    double side_;
    std::string name_;
};

class Locked {
public:
    static Locked &instance();
    Locked(const Locked &) = delete;
    int value() const noexcept;

private:
    Locked() = default;
    ~Locked() = default;
};

template <typename T>
class Box {
public:
    explicit Box(T value) : value_(value) {}
    const T &get() const { return value_; }
    void set(const T &value) { value_ = value; }
    Box<T> twice() const { return Box<T>(value_ + value_); }
    T extra{};

private:
    T value_;
};

using IntBox = Box<int>;
using IntVector = std::vector<int>;

IntBox boxed(int value);
int total(const std::vector<int> &values);
std::unique_ptr<Shape> make(double side);
double consume(std::unique_ptr<Shape> shape);
Point translate(Point point, double dx, double dy);
Mode flip(Mode mode);
Square grow(Square square);
void fail(const char *message);
void print(std::ostream &out);
int log(const char *format, ...);
extern int counter;

template <typename T>
T identity(T value);

}
