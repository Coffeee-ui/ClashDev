cmake_minimum_required(VERSION 3.22)
project(clashdev_core LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

option(CLASHDEV_BUILD_TESTS "Build GoogleTest unit tests" ON)
option(CLASHDEV_BUILD_CLI "Build prototype simulation CLI" ON)
option(CLASHDEV_BUILD_SHARED "Build libclashdev_core as shared library" OFF)

set(CLASHDEV_CORE_SOURCES
    src/tables.cpp
    src/config.cpp
    src/state.cpp
    src/save_codec.cpp
    src/economy.cpp
    src/builder_queue.cpp
    src/army.cpp
    src/pathfinding.cpp
    src/wave_director.cpp
    src/campaign.cpp
    src/snapshot.cpp
    src/battle.cpp
    src/offline.cpp
    src/engine.cpp
)

if(ANDROID)
    list(APPEND CLASHDEV_CORE_SOURCES src/jni_bridge.cpp)
    set(CLASHDEV_BUILD_TESTS OFF CACHE BOOL "" FORCE)
    set(CLASHDEV_BUILD_CLI OFF CACHE BOOL "" FORCE)
endif()

if(CLASHDEV_BUILD_SHARED OR ANDROID)
    add_library(clashdev_core SHARED ${CLASHDEV_CORE_SOURCES})
else()
    add_library(clashdev_core STATIC ${CLASHDEV_CORE_SOURCES})
endif()

if(ANDROID)
    target_link_libraries(clashdev_core PRIVATE z)
endif()

target_include_directories(clashdev_core
    PUBLIC
        ${CMAKE_CURRENT_SOURCE_DIR}/include
)
target_include_directories(clashdev_core SYSTEM
    PUBLIC
        ${CMAKE_CURRENT_SOURCE_DIR}/third_party
)

if(MSVC)
    target_compile_options(clashdev_core PRIVATE /W4 /WX /w14244 /utf-8 /GR-)
else()
    target_compile_options(clashdev_core PRIVATE -Wall -Wextra -Wconversion -Werror -fno-rtti)
endif()

if(CLASHDEV_BUILD_TESTS)
    set(gtest_force_shared_crt ON CACHE BOOL "" FORCE)
    set(CLASHDEV_LOCAL_GTEST_DIR "")
    foreach(candidate
        "${CMAKE_CURRENT_SOURCE_DIR}/third_party/googletest"
        "${CMAKE_CURRENT_SOURCE_DIR}/build/gtest-src/googletest-1.15.2"
        "${CMAKE_CURRENT_SOURCE_DIR}/build/_deps/googletest-src"
    )
        if(EXISTS "${candidate}/CMakeLists.txt")
            set(CLASHDEV_LOCAL_GTEST_DIR "${candidate}")
            break()
        endif()
    endforeach()

    if(CLASHDEV_LOCAL_GTEST_DIR)
        message(STATUS "Using local GoogleTest from ${CLASHDEV_LOCAL_GTEST_DIR}")
        add_subdirectory("${CLASHDEV_LOCAL_GTEST_DIR}" "${CMAKE_CURRENT_BINARY_DIR}/googletest-build" EXCLUDE_FROM_ALL)
    else()
        include(FetchContent)
        FetchContent_Declare(
            googletest
            URL https://github.com/google/googletest/archive/refs/tags/v1.15.2.zip
            DOWNLOAD_EXTRACT_TIMESTAMP TRUE
        )
        FetchContent_MakeAvailable(googletest)
    endif()

    enable_testing()

    add_executable(clashdev_tests
        tests/math_and_offline_test.cpp
        tests/builder_queue_test.cpp
        tests/save_and_migration_test.cpp
        tests/render_buffer_test.cpp
        tests/army_test.cpp
        tests/pathfinding_and_battle_test.cpp
        tests/wave_director_test.cpp
        tests/campaign_layout_test.cpp
        tests/campaign_loot_and_stars_test.cpp
        tests/veteran_xp_and_casualties_test.cpp
        tests/campaign_golden_hash_test.cpp
        tests/lan_snapshot_and_verify_test.cpp
    )
    target_link_libraries(clashdev_tests PRIVATE clashdev_core GTest::gtest_main)
    target_compile_definitions(clashdev_tests PRIVATE
        CLASHDEV_ASSETS_DIR="${CMAKE_CURRENT_SOURCE_DIR}/../app/src/main/assets"
    )
    if(MSVC)
        target_compile_options(clashdev_tests PRIVATE /W4 /WX /w14244 /utf-8)
    else()
        target_compile_options(clashdev_tests PRIVATE -Wall -Wextra -Wconversion -Werror)
    endif()

    include(GoogleTest)
    gtest_discover_tests(clashdev_tests)
endif()

if(CLASHDEV_BUILD_CLI)
    add_executable(clashdev_sim_cli
        ${CMAKE_CURRENT_SOURCE_DIR}/../tools/sim_cli.cpp
    )
    target_link_libraries(clashdev_sim_cli PRIVATE clashdev_core)
    if(MSVC)
        target_compile_options(clashdev_sim_cli PRIVATE /W4 /WX /utf-8 /GR-)
    else()
        target_compile_options(clashdev_sim_cli PRIVATE -Wall -Wextra -Wconversion -Werror -fno-rtti)
    endif()
endif()
