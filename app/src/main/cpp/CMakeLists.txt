cmake_minimum_required(VERSION 3.22.1)
project(mclauncher C)

add_executable(mclauncher launcher.c)
set_target_properties(mclauncher PROPERTIES
    OUTPUT_NAME "mclauncher"
    PREFIX "lib"
    SUFFIX ".so"
    RUNTIME_OUTPUT_DIRECTORY "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}"
    RUNTIME_OUTPUT_DIRECTORY_DEBUG "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}"
    RUNTIME_OUTPUT_DIRECTORY_RELEASE "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}"
)

target_link_libraries(mclauncher dl log)
