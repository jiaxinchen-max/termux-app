#include "practice.hpp"
#include <cstring>
#include <unistd.h>

int main(int argc, char **argv) {
    if (argc == 2 && std::strcmp(argv[1], "--case") == 0) {
        try {
            json input; std::cin >> input;
            if (!input.is_array()) throw std::runtime_error("参数必须是 JSON 数组");
            std::cout << "@ALGORITHM_READY@" << std::endl;
            json answer = run_case(input);
            std::cout << "\n@ALGORITHM_RESULT@" << answer.dump() << std::endl;
            return 0;
        } catch (const std::exception& error) {
            std::cerr << error.what() << std::endl;
            return 1;
        }
    }
    execlp("python3", "python3", "practice/judge.py", argv[0], (char *)nullptr);
    std::perror("需要 Python 3，请在偏好设置中准备工具链");
    return 2;
}
