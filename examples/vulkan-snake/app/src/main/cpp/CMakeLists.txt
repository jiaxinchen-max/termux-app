cmake_minimum_required(VERSION 3.22.1)
project(rainbow_snake LANGUAGES C CXX)
add_library(snake SHARED snake.c vulkan_renderer.cpp)
target_compile_features(snake PRIVATE cxx_std_17)
target_compile_definitions(snake PRIVATE VK_USE_PLATFORM_ANDROID_KHR)
target_compile_options(snake PRIVATE -Wall -Wextra $<$<COMPILE_LANGUAGE:CXX>:-fno-exceptions;-fno-rtti>)
target_link_libraries(snake android log vulkan m)

target_include_directories(snake PRIVATE vendor)
