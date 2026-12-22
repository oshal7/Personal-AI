cmake_minimum_required(VERSION 3.22)

project("personalai_whisper" LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED true)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# whisper.cpp and llama.cpp each vendor their own ggml. The :llama module already ships
# libggml*.so, so this module links its copy statically and exports nothing but the JNI
# functions. Otherwise the two ggml versions would collide in the APK and at runtime.
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)

if (ANDROID)
    # Dot-product and half-float instructions make a large difference for quantized models.
    # WhisperEngine.isSupported() checks for them before this library is loaded.
    set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)
endif ()

set(WHISPER_SRC ${CMAKE_CURRENT_LIST_DIR}/third_party/whisper.cpp)
add_subdirectory(${WHISPER_SRC} build-whisper)

add_library(${CMAKE_PROJECT_NAME} SHARED whisper_jni.cpp)

set_target_properties(${CMAKE_PROJECT_NAME} PROPERTIES
        CXX_VISIBILITY_PRESET hidden
        VISIBILITY_INLINES_HIDDEN ON)

target_link_libraries(${CMAKE_PROJECT_NAME} PRIVATE whisper)
target_link_options(${CMAKE_PROJECT_NAME} PRIVATE -Wl,--exclude-libs,ALL -Wl,-Bsymbolic)

if (ANDROID)
    target_link_libraries(${CMAKE_PROJECT_NAME} PRIVATE log)
endif ()
