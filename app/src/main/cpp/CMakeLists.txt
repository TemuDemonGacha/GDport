cmake_minimum_required(VERSION 3.22.1)
project(gdport_runtime C CXX ASM)

if(ANDROID)
    set(CMAKE_OBJC_COMPILER "${CMAKE_C_COMPILER}" CACHE FILEPATH "" FORCE)
    set(CMAKE_OBJCXX_COMPILER "${CMAKE_CXX_COMPILER}" CACHE FILEPATH "" FORCE)
    set(CMAKE_OBJC_FLAGS "${CMAKE_C_FLAGS}" CACHE STRING "" FORCE)
    set(CMAKE_OBJCXX_FLAGS "${CMAKE_CXX_FLAGS}" CACHE STRING "" FORCE)
    if(CMAKE_C_COMPILER_TARGET)
        set(CMAKE_OBJC_COMPILER_TARGET "${CMAKE_C_COMPILER_TARGET}" CACHE STRING "" FORCE)
    endif()
    if(CMAKE_CXX_COMPILER_TARGET)
        set(CMAKE_OBJCXX_COMPILER_TARGET "${CMAKE_CXX_COMPILER_TARGET}" CACHE STRING "" FORCE)
    endif()
endif()
enable_language(OBJC OBJCXX)

include(FetchContent)

set(BUILD_SHARED_LIBOBJC ON CACHE BOOL "" FORCE)
set(BUILD_STATIC_LIBOBJC OFF CACHE BOOL "" FORCE)
set(TESTS OFF CACHE BOOL "" FORCE)
set(OLDABI_COMPAT ON CACHE BOOL "" FORCE)
set(STRICT_APPLE_COMPATIBILITY ON CACHE BOOL "" FORCE)
set(LEGACY_COMPAT OFF CACHE BOOL "" FORCE)

FetchContent_Declare(
    gnustep_objc_runtime
    GIT_REPOSITORY https://github.com/gnustep/libobjc2.git
    GIT_TAG e877e782fb965c4e870d2ecf6aff58dddc6290ae
    GIT_SHALLOW FALSE
)
FetchContent_GetProperties(gnustep_objc_runtime)
if(NOT gnustep_objc_runtime_POPULATED)
    FetchContent_Populate(gnustep_objc_runtime)
endif()

set(OBJC_RUNTIME_CMAKE "${gnustep_objc_runtime_SOURCE_DIR}/CMakeLists.txt")
file(READ "${OBJC_RUNTIME_CMAKE}" OBJC_RUNTIME_CMAKE_CONTENTS)
string(REPLACE [[${CMAKE_SOURCE_DIR}]] [[${CMAKE_CURRENT_SOURCE_DIR}]] OBJC_RUNTIME_CMAKE_CONTENTS "${OBJC_RUNTIME_CMAKE_CONTENTS}")
string(REPLACE [[${CMAKE_BINARY_DIR}]] [[${CMAKE_CURRENT_BINARY_DIR}]] OBJC_RUNTIME_CMAKE_CONTENTS "${OBJC_RUNTIME_CMAKE_CONTENTS}")
file(WRITE "${OBJC_RUNTIME_CMAKE}" "${OBJC_RUNTIME_CMAKE_CONTENTS}")
add_subdirectory("${gnustep_objc_runtime_SOURCE_DIR}" "${gnustep_objc_runtime_BINARY_DIR}")

set_target_properties(objc PROPERTIES VERSION "" SOVERSION "" OUTPUT_NAME "objc")

add_library(gdloader SHARED loader.cpp mac_compat.cpp launch_guard.cpp)
set_source_files_properties(loader.cpp PROPERTIES
    COMPILE_DEFINITIONS "Java_com_gdport_MainActivity_launch=gdport_launch_unchecked")
target_link_libraries(gdloader PRIVATE ${CMAKE_DL_LIBS})
