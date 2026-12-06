cmake_minimum_required(VERSION 3.20)
project(TermuxGtkApp LANGUAGES C)
set(CMAKE_EXPORT_COMPILE_COMMANDS ON)
find_package(PkgConfig REQUIRED)
pkg_check_modules(GTK3 REQUIRED IMPORTED_TARGET gtk+-3.0)
find_program(GLIB_COMPILE_RESOURCES glib-compile-resources REQUIRED)
set(UI_RESOURCE "${CMAKE_CURRENT_BINARY_DIR}/ui-resources.c")
add_custom_command(OUTPUT "${UI_RESOURCE}"
    COMMAND "${GLIB_COMPILE_RESOURCES}" "${CMAKE_CURRENT_SOURCE_DIR}/resources.xml"
        --sourcedir "${CMAKE_CURRENT_SOURCE_DIR}" --generate-source --target "${UI_RESOURCE}"
    DEPENDS resources.xml main.ui VERBATIM)
add_executable(app main.c "${UI_RESOURCE}")
target_link_libraries(app PRIVATE PkgConfig::GTK3)
target_compile_features(app PRIVATE c_std_11)
