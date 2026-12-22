#pragma once
#include "ggml.h"

#ifdef __ANDROID__
#include <android/log.h>
#else
// Lets the bridge be built and tried out on a computer.
#include <cstdio>
enum { ANDROID_LOG_DEFAULT, ANDROID_LOG_DEBUG, ANDROID_LOG_INFO, ANDROID_LOG_WARN, ANDROID_LOG_ERROR };
#define __android_log_print(prio, tag, ...) ((prio) >= ANDROID_LOG_WARN ? (fprintf(stderr, __VA_ARGS__), fputc('\n', stderr)) : 0)
#define __android_log_write(prio, tag, text) ((prio) >= ANDROID_LOG_ERROR ? fputs(text, stderr) : 0)
#endif

#ifndef LOG_TAG
#define LOG_TAG "personalai_llama"
#endif

#define LOGd(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)
#define LOGi(...) __android_log_print(ANDROID_LOG_INFO,  LOG_TAG, __VA_ARGS__)
#define LOGw(...) __android_log_print(ANDROID_LOG_WARN,  LOG_TAG, __VA_ARGS__)
#define LOGe(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static inline int android_log_prio_from_ggml(enum ggml_log_level level) {
    switch (level) {
        case GGML_LOG_LEVEL_ERROR: return ANDROID_LOG_ERROR;
        case GGML_LOG_LEVEL_WARN:  return ANDROID_LOG_WARN;
        case GGML_LOG_LEVEL_INFO:  return ANDROID_LOG_INFO;
        case GGML_LOG_LEVEL_DEBUG: return ANDROID_LOG_DEBUG;
        default:                   return ANDROID_LOG_DEFAULT;
    }
}

static inline void personalai_android_log_callback(enum ggml_log_level level,
                                                     const char *text,
                                                     void * /*user*/) {
    __android_log_write(android_log_prio_from_ggml(level), LOG_TAG, text);
}
