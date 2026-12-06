#include <iostream>
#include <string>

int main() {
    std::cout << "Your name: " << std::flush;
    std::string name;
    if (!std::getline(std::cin, name)) return 1;
    std::cout << "Hello, " << name << "!\n";
    return 0;
}
