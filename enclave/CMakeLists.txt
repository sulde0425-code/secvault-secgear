# Copyright (c) Huawei Technologies Co., Ltd. 2020. All rights reserved.
# secGear is licensed under the Mulan PSL v2.
# 本文件参照 openEuler 官方 secGear 开发指南的 CMake 模板改造。
#
# 编译方式（在 x86 openEuler 上，先 source /opt/intel/sgxsdk/environment 与 secgear environment）：
#   SGX 模拟模式(推荐，无需真机): cmake -DCC_SGX=ON -DCC_SIM=ON .. && make
#   SGX 硬件模式(需支持 SGX 的 CPU): cmake -DCC_SGX=ON .. && make
#   iTrustee(鲲鹏裸金属+证书): cmake -DCC_GP=ON .. && make && make install

cmake_minimum_required(VERSION 3.12 FATAL_ERROR)
project(FileCrypto C CXX)

set(CMAKE_C_STANDARD 99)
set(CMAKE_CXX_STANDARD 11)
set(CURRENT_ROOT_PATH ${CMAKE_CURRENT_SOURCE_DIR})
set(EDL_FILE FileCrypto.edl)

# 关键：LOCAL_ROOT_PATH 来自 secGear 安装后 environment 脚本设置的 CC_SDK
set(LOCAL_ROOT_PATH "$ENV{CC_SDK}")
set(SECGEAR_INSTALL_PATH /lib64/)

# ---- 兼容 secGear 两种安装布局 ----
# 源码安装：CC_SDK 指向 secGear 源码树，头文件分层在 inc/host_inc[/sgx]
# rpm 安装(dnf install secGear-devel)：头文件平铺在 /usr/include/secGear，工具在 /usr/bin
set(SECGEAR_LAYOUT "unknown")
set(SECGEAR_INC "")
set(SECGEAR_INC_COMMON "")
if(EXISTS "${LOCAL_ROOT_PATH}/inc/host_inc/sgx")
    set(SECGEAR_LAYOUT "source")
    set(SECGEAR_INC "${LOCAL_ROOT_PATH}/inc/host_inc/sgx")
    set(SECGEAR_INC_COMMON "${LOCAL_ROOT_PATH}/inc/host_inc")
elseif(IS_DIRECTORY "/usr/include/secGear")
    set(SECGEAR_LAYOUT "rpm")
    set(LOCAL_ROOT_PATH "/usr")
    set(SECGEAR_INC "/usr/include/secGear")
    set(SECGEAR_INC_COMMON "/usr/include/secGear")
endif()
message(STATUS "SECGEAR_LAYOUT=${SECGEAR_LAYOUT}")
message(STATUS "SECGEAR_INC=${SECGEAR_INC}")

# SGX SDK 路径：优先用 -DSGXSDK= 传入，其次读环境变量 SGX_SDK，最后用默认路径
if(NOT DEFINED SGXSDK OR "${SGXSDK}" STREQUAL "")
    if(NOT "$ENV{SGX_SDK}" STREQUAL "")
        set(SGXSDK "$ENV{SGX_SDK}")
    else()
        set(SGXSDK "/opt/intel/sgxsdk")
    endif()
endif()
message(STATUS "CC_SDK=${LOCAL_ROOT_PATH}")
message(STATUS "SGXSDK=${SGXSDK}")

# 统一库输出目录，供安全侧签名与 host 链接共用
set(CMAKE_LIBRARY_OUTPUT_DIRECTORY ${CMAKE_BINARY_DIR}/lib)

if(CC_GP)
    set(CODETYPE trustzone)
    set(CODEGEN codegen_arm64)
    execute_process(COMMAND uuidgen -r OUTPUT_VARIABLE UUID)
    string(REPLACE "\n" "" UUID ${UUID})
    add_definitions(-DPATH="/data/${UUID}.sec")
endif()

if(CC_SGX)
    set(CODETYPE sgx)
    # codegen_x86_64 是源码安装布局；rpm 安装的叫 codegen，放在 /usr/bin
    if(DEFINED CODEGEN AND NOT "${CODEGEN}" STREQUAL "")
        # 已由外部 -DCODEGEN= 指定
    elseif(EXISTS "${LOCAL_ROOT_PATH}/bin/codegen_x86_64")
        set(CODEGEN "${LOCAL_ROOT_PATH}/bin/codegen_x86_64")
    elseif(EXISTS "/usr/bin/codegen_x86_64")
        set(CODEGEN "/usr/bin/codegen_x86_64")
    elseif(EXISTS "/usr/bin/codegen")
        set(CODEGEN "/usr/bin/codegen")
    else()
        set(CODEGEN "codegen_x86_64")
    endif()
    message(STATUS "CODEGEN=${CODEGEN}")
    set(SECVAULT_SGX_IMAGE "${CMAKE_BINARY_DIR}/enclave/enclave.signed.so"
        CACHE FILEPATH "Signed SGX enclave loaded by the host")
    add_definitions(-DPATH="${SECVAULT_SGX_IMAGE}")
endif()

add_subdirectory(${CURRENT_ROOT_PATH}/enclave)
add_subdirectory(${CURRENT_ROOT_PATH}/host)
