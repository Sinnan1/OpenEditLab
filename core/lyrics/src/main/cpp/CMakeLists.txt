cmake_minimum_required(VERSION 3.22.1)

set(WHISPER_VARIANT "baseline" CACHE STRING "Build variant: baseline or v82")
if(WHISPER_VARIANT STREQUAL "v82")
    set(JNI_TARGET_NAME "whisper_jni_v82")
    set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)
    set(VARIANT_ARCH_FLAG "-march=armv8.2-a+dotprod+fp16")
else()
    set(JNI_TARGET_NAME "whisper_jni")
    set(GGML_CPU_ARM_ARCH "armv8-a" CACHE STRING "" FORCE)
    set(VARIANT_ARCH_FLAG "-march=armv8-a")
endif()

project(${JNI_TARGET_NAME} LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Always optimize native whisper.cpp kernels even in debug APK builds
add_compile_options(-O3 ${VARIANT_ARCH_FLAG})

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(WHISPER_CURL OFF CACHE BOOL "" FORCE)
set(WHISPER_SDL2 OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)

message(STATUS "Building ${JNI_TARGET_NAME} (WHISPER_VARIANT=${WHISPER_VARIANT}, GGML_CPU_ARM_ARCH=${GGML_CPU_ARM_ARCH})")

# Resolve repository root -> third_party/whisper.cpp
set(WHISPER_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../../../third_party/whisper.cpp")
if(NOT EXISTS "${WHISPER_ROOT}/include/whisper.h")
    message(FATAL_ERROR
        "whisper.cpp not found at ${WHISPER_ROOT}. "
        "Clone it with: git clone --depth 1 --branch v1.9.6 "
        "https://github.com/ggml-org/whisper.cpp.git third_party/whisper.cpp")
endif()

add_subdirectory("${WHISPER_ROOT}" "${CMAKE_BINARY_DIR}/whisper_build")

add_library(${JNI_TARGET_NAME} SHARED whisper_jni.cpp)

target_include_directories(${JNI_TARGET_NAME} PRIVATE
    "${WHISPER_ROOT}/include"
    "${WHISPER_ROOT}/ggml/include"
)

find_library(LOG_LIB log)
find_library(ANDROID_LIB android)

target_link_libraries(${JNI_TARGET_NAME} PRIVATE
    whisper
    ${LOG_LIB}
    ${ANDROID_LIB}
)
