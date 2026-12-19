cmake_minimum_required(VERSION 3.22)
project(tabby LANGUAGES CXX)

add_library(concord_jni SHARED concord_jni.cpp)
target_compile_options(concord_jni PRIVATE -Wall -Wextra -Werror -fno-exceptions -fno-rtti)
target_include_directories(concord_jni PRIVATE "${CONCORD_DIR}/include")
# Gradle packages the verified binaries via jniLibs.
target_link_directories(concord_jni PRIVATE "${CONCORD_DIR}/jniLibs/${ANDROID_ABI}")
target_link_libraries(concord_jni PRIVATE concord)
