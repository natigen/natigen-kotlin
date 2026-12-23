#include "shapes.hpp"

#include <cmath>

extern "C" {
int shapes_each(Callback callback, void *context) { return callback(1, context) + callback(2, context); }
int shapes_plain(const Plain *plain) noexcept { return plain->a; }
Plain shapes_plain_make(int a) { return Plain{a, a / 2.0}; }
}

int version() { return 7; }

namespace shapes {

double Point::length() const { return std::sqrt(x * x + y * y); }

inline namespace v2 {
int scale(int value) { return value * 2; }
int scale(double value) { return static_cast<int>(value * 10); }
int scale(int value, int times) { return value * times; }
}

int Square::count = 0;
int counter = 5;

Square::Square(double side) : side_(side), name_("square") {
    if (side < 0) throw std::invalid_argument("negative side");
    ++count;
}
double Square::area() const { return side_ * side_; }
std::string Square::name() const { return name_; }
double &Square::side() { return side_; }
const double &Square::side() const { return side_; }
void Square::rename(const std::string &name) { name_ = name; }
void Square::moveName(std::string &&name) { name_ = std::move(name); }
const std::string &Square::label() const { return name_; }
bool Square::operator==(const Square &other) const { return side_ == other.side_; }
Square Square::unit() { return Square(1); }
Square::Kind Square::kind() const { return side_ > 1 ? Raised : Flat; }

Locked &Locked::instance() {
    static Locked locked;
    return locked;
}
int Locked::value() const noexcept { return 11; }

IntBox boxed(int value) { return IntBox(value); }
int total(const std::vector<int> &values) {
    int sum = 0;
    for (int value : values) sum += value;
    return sum;
}
std::unique_ptr<Shape> make(double side) { return std::unique_ptr<Shape>(new Square(side)); }
double consume(std::unique_ptr<Shape> shape) { return shape->area(); }
Point translate(Point point, double dx, double dy) {
    point.x += dx;
    point.y += dy;
    return point;
}
Mode flip(Mode mode) { return mode == Mode::Fast ? Mode::Slow : Mode::Fast; }
Square grow(Square square) {
    square.side() *= 2;
    return square;
}
void fail(const char *message) { throw std::runtime_error(message); }
void print(std::ostream &out) { out << "shapes"; }
int log(const char *, ...) { return 0; }

}
