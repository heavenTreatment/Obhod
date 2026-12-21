cmake_minimum_required(VERSION 3.22)
project(obhod_native C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_CXX_STANDARD 17)
set(HARDENING_COMPILE_FLAGS "-fstack-protector-strong -D_FORTIFY_SOURCE=2")
set(HARDENING_LINK_FLAGS "-Wl,-z,relro,-z,now" "-Wl,-z,noexecstack")
set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} ${HARDENING_COMPILE_FLAGS}")
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} ${HARDENING_COMPILE_FLAGS}")

set(HEV_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../third_party/hev-socks5-tunnel")
if(NOT EXISTS "${HEV_DIR}/CMakeLists.txt" AND NOT EXISTS "${HEV_DIR}/Makefile")
    message(FATAL_ERROR
        "ByeByeDPI VPN requires hev-socks5-tunnel. Run: git submodule update --init --recursive")
endif()

set(BYEDPI_DIR "${CMAKE_CURRENT_SOURCE_DIR}/src/byedpi")

include(ExternalProject)
set(HEV_SRC_DIR "${CMAKE_CURRENT_BINARY_DIR}/hev-src/${ANDROID_ABI}")
set(HEV_BUILD_DIR "${CMAKE_CURRENT_BINARY_DIR}/hev-build/${ANDROID_ABI}")
set(HEV_LIB "${HEV_BUILD_DIR}/bin/libhev-socks5-tunnel.a")
set(HEV_YAML_LIB "${HEV_BUILD_DIR}/third-part/yaml/bin/libyaml.a")
set(HEV_LWIP_LIB "${HEV_BUILD_DIR}/third-part/lwip/bin/liblwip.a")
set(HEV_TASK_LIB "${HEV_BUILD_DIR}/third-part/hev-task-system/bin/libhev-task-system.a")
get_filename_component(ANDROID_TOOLCHAIN_BIN "${CMAKE_C_COMPILER}" DIRECTORY)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(HEV_CC "${ANDROID_TOOLCHAIN_BIN}/aarch64-linux-android30-clang")
elseif(ANDROID_ABI STREQUAL "armeabi-v7a")
    set(HEV_CC "${ANDROID_TOOLCHAIN_BIN}/armv7a-linux-androideabi30-clang")
elseif(ANDROID_ABI STREQUAL "x86_64")
    set(HEV_CC "${ANDROID_TOOLCHAIN_BIN}/x86_64-linux-android30-clang")
else()
    message(FATAL_ERROR "Unsupported Android ABI: ${ANDROID_ABI}")
endif()
ExternalProject_Add(
    hev_socks5_tunnel_ext
    SOURCE_DIR "${HEV_DIR}"
    DOWNLOAD_COMMAND ""
    PATCH_COMMAND ${CMAKE_COMMAND} -E rm -rf "${HEV_SRC_DIR}"
        COMMAND ${CMAKE_COMMAND} -E copy_directory "${HEV_DIR}" "${HEV_SRC_DIR}"
        COMMAND ${CMAKE_COMMAND} -E rm -rf "${HEV_SRC_DIR}/.git"
        COMMAND ${CMAKE_COMMAND} -E rm -rf "${HEV_SRC_DIR}/src/core/.git"
        COMMAND ${CMAKE_COMMAND} -E rm -rf "${HEV_SRC_DIR}/third-part/hev-task-system/.git"
        COMMAND ${CMAKE_COMMAND} -E rm -rf "${HEV_SRC_DIR}/third-part/lwip/.git"
        COMMAND ${CMAKE_COMMAND} -E rm -rf "${HEV_SRC_DIR}/third-part/yaml/.git"
    CONFIGURE_COMMAND ""
    BUILD_COMMAND
        make -C "${HEV_SRC_DIR}"
        "CC=${HEV_CC}"
        "PP=${HEV_CC}"
        "AR=${CMAKE_AR}"
        "STRIP=${CMAKE_STRIP}"
        "CFLAGS=${CMAKE_C_FLAGS} -fPIC -DFD_SET_DEFINED -Wno-unused-command-line-argument -Os"
        clean
        COMMAND
        make -C "${HEV_SRC_DIR}"
        "CC=${HEV_CC}"
        "PP=${HEV_CC}"
        "AR=${CMAKE_AR}"
        "STRIP=${CMAKE_STRIP}"
        "CFLAGS=${CMAKE_C_FLAGS} -fPIC -DFD_SET_DEFINED -Wno-unused-command-line-argument -Os"
        static
    BUILD_IN_SOURCE 0
    INSTALL_COMMAND
        ${CMAKE_COMMAND} -E copy_directory "${HEV_SRC_DIR}/bin" "${HEV_BUILD_DIR}/bin"
        COMMAND ${CMAKE_COMMAND} -E copy_directory "${HEV_SRC_DIR}/third-part/yaml/bin" "${HEV_BUILD_DIR}/third-part/yaml/bin"
        COMMAND ${CMAKE_COMMAND} -E copy_directory "${HEV_SRC_DIR}/third-part/lwip/bin" "${HEV_BUILD_DIR}/third-part/lwip/bin"
        COMMAND ${CMAKE_COMMAND} -E copy_directory "${HEV_SRC_DIR}/third-part/hev-task-system/bin" "${HEV_BUILD_DIR}/third-part/hev-task-system/bin"
    BUILD_BYPRODUCTS "${HEV_LIB}" "${HEV_YAML_LIB}" "${HEV_LWIP_LIB}" "${HEV_TASK_LIB}"
)
add_library(hev_socks5_tunnel_static STATIC IMPORTED)
set_target_properties(hev_socks5_tunnel_static PROPERTIES IMPORTED_LOCATION "${HEV_LIB}")
add_dependencies(hev_socks5_tunnel_static hev_socks5_tunnel_ext)

add_library(telegram_proxy SHARED src/jni/telegram_proxy_jni.c)
target_compile_options(telegram_proxy PRIVATE -Os)
target_link_libraries(telegram_proxy PRIVATE dl)
target_link_options(telegram_proxy PRIVATE ${HARDENING_LINK_FLAGS})

add_library(hev_tunnel SHARED src/jni/tun2socks_bridge.cpp)
target_compile_options(hev_tunnel PRIVATE -Os)
target_include_directories(hev_tunnel PRIVATE "${HEV_SRC_DIR}/src")
add_dependencies(hev_tunnel hev_socks5_tunnel_ext)
target_link_libraries(hev_tunnel PRIVATE
    hev_socks5_tunnel_static
    "${HEV_YAML_LIB}"
    "${HEV_LWIP_LIB}"
    "${HEV_TASK_LIB}"
    log android
)
target_link_options(hev_tunnel PRIVATE ${HARDENING_LINK_FLAGS})

add_library(byedpi SHARED
    "${BYEDPI_DIR}/conev.c"
    "${BYEDPI_DIR}/desync.c"
    "${BYEDPI_DIR}/extend.c"
    "${BYEDPI_DIR}/main.c"
    "${BYEDPI_DIR}/mpool.c"
    "${BYEDPI_DIR}/packets.c"
    "${BYEDPI_DIR}/proxy.c"
    src/jni/byedpi_jni.c
)
target_include_directories(byedpi PRIVATE "${BYEDPI_DIR}")
target_compile_definitions(byedpi PRIVATE ANDROID_APP)
target_compile_options(byedpi PRIVATE -std=c99 -Os -Wall -Wextra -Wno-unused-parameter -Wno-unused)
target_link_libraries(byedpi PRIVATE android log dl)
target_link_options(byedpi PRIVATE "-Wl,--wrap=__android_log_print")
target_link_options(byedpi PRIVATE ${HARDENING_LINK_FLAGS})


