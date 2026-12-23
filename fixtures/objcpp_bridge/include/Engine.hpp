#pragma once

namespace demo {

enum class Mode { Slow, Fast = 3 };

class Engine {
public:
    explicit Engine(int power);
    int power() const;
};

}
