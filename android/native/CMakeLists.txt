cmake_minimum_required(VERSION 3.22)
project(oruto_android_jni C)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)

option(ORUTO_ENABLE_NATIVE_ACTIVITY "Build optional ANativeActivity_onCreate shim" OFF)
set(ORUTO_APP_LIB "" CACHE FILEPATH "Optional path to liboruto_app.so or liboruto_app.a")

add_library(oruto_android_jni SHARED src/oruto_android_jni.c)
target_include_directories(oruto_android_jni PUBLIC include)
target_compile_options(oruto_android_jni PRIVATE -Wall -Wextra -Werror)

if(ORUTO_ENABLE_NATIVE_ACTIVITY)
    target_compile_definitions(oruto_android_jni PRIVATE ORUTO_ENABLE_NATIVE_ACTIVITY=1)
endif()

find_library(ANDROID_LIB android REQUIRED)
find_library(LOG_LIB log REQUIRED)

if(ORUTO_APP_LIB)
    target_link_libraries(oruto_android_jni PRIVATE "${ORUTO_APP_LIB}" "${ANDROID_LIB}" "${LOG_LIB}")
else()
    target_link_libraries(oruto_android_jni PRIVATE "${ANDROID_LIB}" "${LOG_LIB}")
    target_link_options(oruto_android_jni PRIVATE "-Wl,--allow-shlib-undefined")
endif()
