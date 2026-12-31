set(CMAKE_SYSTEM_NAME Windows)
set(CMAKE_SYSTEM_PROCESSOR x86_64)

find_program(WINDOWS_X64_CXX
    NAMES x86_64-w64-mingw32-clang++ x86_64-w64-mingw32-g++
    DOC "Windows x64 cross compiler"
)
if(NOT WINDOWS_X64_CXX)
    message(FATAL_ERROR "Install llvm-mingw-w64 in Termux or put a Windows x64 MinGW-w64 compiler on PATH.")
endif()
set(CMAKE_CXX_COMPILER "${WINDOWS_X64_CXX}")
