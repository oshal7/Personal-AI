cmake_minimum_required(VERSION 3.22)

project("personalai_llama" LANGUAGES C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED true)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED true)

set(LLAMA_SRC ${CMAKE_CURRENT_LIST_DIR}/third_party/llama.cpp)
add_subdirectory(${LLAMA_SRC} build-llama)

# Image input. Only the library: its command-line tools aren't needed.
set(MTMD_VIDEO OFF CACHE BOOL "" FORCE)
set(LLAMA_INSTALL_VERSION 0.0.0) # Only labels the library; llama.cpp sets it out of reach of this file.
add_subdirectory(${LLAMA_SRC}/tools/mtmd build-mtmd EXCLUDE_FROM_ALL)

add_library(${CMAKE_PROJECT_NAME} SHARED
        llama_jni.cpp)

target_include_directories(${CMAKE_PROJECT_NAME} PRIVATE
        ${LLAMA_SRC}
        ${LLAMA_SRC}/common
        ${LLAMA_SRC}/include
        ${LLAMA_SRC}/ggml/include)

target_link_libraries(${CMAKE_PROJECT_NAME}
        llama
        llama-common
        mtmd)

if (ANDROID)
    target_link_libraries(${CMAKE_PROJECT_NAME} android log)
endif ()
