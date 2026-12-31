cmake_minimum_required(VERSION 3.20)
project(Win32App LANGUAGES CXX)

if(NOT WIN32 OR NOT CMAKE_SYSTEM_PROCESSOR MATCHES "^(AMD64|amd64|x86_64)$")
    message(FATAL_ERROR "Select the Windows x64 toolchain in cmake/windows-x64.cmake.")
endif()

add_executable(Win32App WIN32 main.cpp)
target_compile_features(Win32App PRIVATE cxx_std_17)
target_compile_definitions(Win32App PRIVATE UNICODE _UNICODE)
target_link_libraries(Win32App PRIVATE user32 gdi32)
if(MINGW)
    target_link_options(Win32App PRIVATE -municode -static)
endif()
