#pragma once

extern "C" int widgets_count(void);

class Widget {
public:
    Widget();
    int size() const;
};

struct Point {
    int x;
    int y;
    int length() const;
};

template <typename T>
struct Box {
    T value;
};

template <typename T>
T identity(T value);

namespace ui {
int scale(int value);
}

enum class Mode { Fast, Slow };

int cpp_only(int value);
