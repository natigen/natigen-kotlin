#pragma once

#include <string>

namespace demo {

enum class Mode { Slow, Fast = 3 };

class Engine {
public:
    explicit Engine(int power) : power_(power) {}
    int power() const { return power_; }
    void boost(int by) { power_ += by; }
    std::string name() const { return "engine"; }

private:
    int power_;
};

}
