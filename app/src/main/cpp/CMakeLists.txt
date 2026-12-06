cmake_minimum_required(VERSION 3.22.1)
project("privateaichat" C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)  # static llama libs go into our shared lib

# llama.cpp is pinned to a tested release and downloaded once at build time
# (no git submodule needed). Override with -DLLAMA_SRC_DIR=/path/to/llama.cpp to use a local copy.
set(LLAMA_CPP_TAG "b13035")
set(LLAMA_SRC_DIR "" CACHE PATH "Local llama.cpp checkout (optional)")

set(LLAMA_BUILD_COMMON   ON  CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS    OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS    OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER   OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP      OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL        OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE          OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE       OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS    OFF CACHE BOOL "" FORCE)
# CPU only for now. GPU (Vulkan/OpenCL) support on Android phones is uneven.
set(GGML_VULKAN          OFF CACHE BOOL "" FORCE)
set(GGML_OPENCL          OFF CACHE BOOL "" FORCE)

set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    # Dot-product instructions: on every Arm phone CPU since about 2018 (Cortex-A55/A75 and newer).
    # Needed for fast 4-bit inference. KleidiAI is left off to keep the build self-contained.
    set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod" CACHE STRING "" FORCE)
    set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
endif()

if(LLAMA_SRC_DIR)
    add_subdirectory(${LLAMA_SRC_DIR} llama-build)
else()
    include(FetchContent)
    # (No DOWNLOAD_EXTRACT_TIMESTAMP: that option needs CMake 3.24, the Android SDK ships 3.22.)
    FetchContent_Declare(llama_cpp
        URL https://github.com/ggml-org/llama.cpp/archive/refs/tags/${LLAMA_CPP_TAG}.tar.gz)
    FetchContent_MakeAvailable(llama_cpp)
endif()

add_library(privateaichat SHARED llama_jni.cpp)
target_link_libraries(privateaichat PRIVATE llama llama-common)
if(ANDROID)
    target_link_libraries(privateaichat PRIVATE android log)
endif()
