# Tama's core (the sibling checkout ~/tama, `tama.dir` in local.properties) and its host adapter, with a
# thin JNI layer (tama_jni.cpp) for app.olauncher.tama.TamaNative.
# A second copy, libtama_exp.so, is built from the experimental checkout (`tama.exp.dir`) when it's there
# (TAMA_EXP_DIR): the same JNI sources, loaded only by the :tamaexp process.
cmake_minimum_required(VERSION 3.22.1)
project(tama CXX)

if(NOT TAMA_DIR)
    message(FATAL_ERROR "TAMA_DIR is not set (tama.dir in local.properties)")
endif()

function(tama_core_library name dir)
    # Every core source except the desktop's ctypes bridge; plus embed/bridge.cpp
    file(GLOB sources CONFIGURE_DEPENDS "${dir}/core/*.cpp")
    list(FILTER sources EXCLUDE REGEX ".*/desktop_bridge\\.cpp$")

    add_library(${name} SHARED ${sources} "${dir}/embed/bridge.cpp" tama_jni.cpp tama_overrides_jni.cpp)
    # The Editor swaps sprites, animations and sounds while the pet runs (core/overrides.h)
    target_compile_definitions(${name} PRIVATE TAMA_RUNTIME_OVERRIDES)
    # tama_jni.cpp checks its buffers against the core's sizes (tama_core.h)
    target_include_directories(${name} PRIVATE "${dir}/core")
    # The core's event hook (core/events.h) on: Tools > Log keeps the live pet's events (tama_jni.cpp's sink)
    target_compile_definitions(${name} PRIVATE TAMA_EDITOR_TRACE)
    set_target_properties(${name} PROPERTIES CXX_STANDARD 11 CXX_STANDARD_REQUIRED ON CXX_EXTENSIONS OFF
        CXX_VISIBILITY_PRESET hidden VISIBILITY_INLINES_HIDDEN ON)
    # Small and fast in every variant (the debug build too: the game loop runs every frame)
    target_compile_options(${name} PRIVATE -Os -fno-exceptions -fno-rtti -ffunction-sections -fdata-sections)
    target_link_options(${name} PRIVATE -Wl,--gc-sections -Wl,-z,max-page-size=16384)
endfunction()

tama_core_library(tama "${TAMA_DIR}")
if(TAMA_EXP_DIR)
    tama_core_library(tama_exp "${TAMA_EXP_DIR}")
endif()
