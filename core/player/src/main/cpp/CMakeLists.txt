cmake_minimum_required(VERSION 3.22.1)
project(flox_dovi LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(
    flox_dovi
    SHARED
    flox_dovi_native.cpp
)

target_compile_options(
    flox_dovi
    PRIVATE
    -O3
    -fvisibility=hidden
    -Wall
    -Wextra
)

find_library(log-lib log)

target_link_libraries(
    flox_dovi
    ${log-lib}
)
