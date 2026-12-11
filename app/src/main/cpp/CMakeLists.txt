# Tama's core (the sibling checkout ~/tama, `tama.dir` in local.properties) and its host adapter, with a
# thin JNI layer (tama_jni.cpp) for app.olauncher.tama.TamaNative.
cmake_minimum_required(VERSION 3.22.1)
project(tama CXX)

if(NOT TAMA_DIR)
    message(FATAL_ERROR "TAMA_DIR is not set (tama.dir in local.properties)")
endif()

# Every core source except the desktop's ctypes bridge; plus embed/bridge.cpp
file(GLOB TAMA_CORE_SOURCES CONFIGURE_DEPENDS "${TAMA_DIR}/core/*.cpp")
list(FILTER TAMA_CORE_SOURCES EXCLUDE REGEX ".*/desktop_bridge\\.cpp$")
file(GLOB_RECURSE TAMA_HEADERS CONFIGURE_DEPENDS "${TAMA_DIR}/core/*.h" "${TAMA_DIR}/resources/*.h")

add_library(tama SHARED ${TAMA_CORE_SOURCES} "${TAMA_DIR}/embed/bridge.cpp" tama_jni.cpp tama_overrides_jni.cpp)
# The Editor swaps sprites, animations and sounds while the pet runs (core/overrides.h)
target_compile_definitions(tama PRIVATE TAMA_RUNTIME_OVERRIDES)
# tama_jni.cpp checks its buffers against the core's sizes (tama_core.h)
target_include_directories(tama PRIVATE "${TAMA_DIR}/core")
# The core's event hook (core/events.h) on: Tools > Log keeps the live pet's events (tama_jni.cpp's sink)
target_compile_definitions(tama PRIVATE TAMA_EDITOR_TRACE)
set_target_properties(tama PROPERTIES CXX_STANDARD 11 CXX_STANDARD_REQUIRED ON CXX_EXTENSIONS OFF
    CXX_VISIBILITY_PRESET hidden VISIBILITY_INLINES_HIDDEN ON)
# Small and fast in every variant (the debug build too: the game loop runs every frame)
target_compile_options(tama PRIVATE -Os -fno-exceptions -fno-rtti -ffunction-sections -fdata-sections)
target_link_options(tama PRIVATE -Wl,--gc-sections -Wl,-z,max-page-size=16384)
