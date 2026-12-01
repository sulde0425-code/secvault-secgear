set(PREFIX FileCrypto)
set(CMAKE_CXX_STANDARD 11)
set(PEM Enclave_private.pem)
# sign_tool：源码布局在 tools/sign_tool/，rpm 安装直接在 /usr/bin
if(EXISTS "${LOCAL_ROOT_PATH}/tools/sign_tool/sign_tool.sh")
    set(SIGN_TOOL ${LOCAL_ROOT_PATH}/tools/sign_tool/sign_tool.sh)
elseif(EXISTS "/usr/bin/sign_tool.sh")
    set(SIGN_TOOL /usr/bin/sign_tool.sh)
else()
    set(SIGN_TOOL sign_tool.sh)
endif()
message(STATUS "SIGN_TOOL=${SIGN_TOOL}")
set(SOURCE_FILES ${CMAKE_CURRENT_SOURCE_DIR}/Enclave.cpp)
set(PRINT_LEVEL 3)
add_definitions(-DPRINT_LEVEL=${PRINT_LEVEL})

if(CC_GP)
    set(OUTPUT ${UUID}.sec)
    set(DEVICEPEM ${CMAKE_CURRENT_SOURCE_DIR}/rsa_public_key_cloud.pem)
    set(WHITE_LIST_0 /vendor/bin/FileCrypto)
    set(WHITE_LIST_OWNER root)
    set(WHITE_LIST_1 /vendor/bin/secgear_filecli)
    set(WHITELIST WHITE_LIST_0 WHITE_LIST_1)

    set(AUTO_FILES ${CMAKE_CURRENT_BINARY_DIR}/${PREFIX}_t.h
                   ${CMAKE_CURRENT_BINARY_DIR}/${PREFIX}_t.c
                   ${CMAKE_CURRENT_BINARY_DIR}/${PREFIX}_args.h)
    add_custom_command(OUTPUT ${AUTO_FILES}
        DEPENDS ${CURRENT_ROOT_PATH}/${EDL_FILE}
        COMMAND ${CODEGEN} --${CODETYPE} --trusted ${CURRENT_ROOT_PATH}/${EDL_FILE}
                --search-path ${LOCAL_ROOT_PATH}/inc/host_inc/gp)
endif()

if(CC_SGX)
    set(OUTPUT enclave.signed.so)
    set(AUTO_FILES ${CMAKE_CURRENT_BINARY_DIR}/${PREFIX}_t.h
                   ${CMAKE_CURRENT_BINARY_DIR}/${PREFIX}_t.c)
    add_custom_command(OUTPUT ${AUTO_FILES}
        DEPENDS ${CURRENT_ROOT_PATH}/${EDL_FILE}
        COMMAND ${CODEGEN} --${CODETYPE} --trusted ${CURRENT_ROOT_PATH}/${EDL_FILE}
                --search-path ${SECGEAR_INC_COMMON} --search-path ${SECGEAR_INC} --search-path ${SGXSDK}/include)
endif()

# -nostdinc -nodefaultlibs：enclave 内不能链接宿主标准库，只能用 SGX 提供的静态库
set(COMMON_C_FLAGS "-W -Wall -fno-short-enums -fno-omit-frame-pointer -fstack-protector \
    -Wstack-protector --param ssp-buffer-size=4 -Wextra -nostdinc -nodefaultlibs \
    -Wno-main -Wno-error=unused-parameter -Wno-error=unused-but-set-variable")
set(COMMON_C_LINK_FLAGS "-Wl,-z,now -Wl,-z,relro -Wl,-z,noexecstack -Wl,-nostdlib -nodefaultlibs -nostartfiles")

if(CC_GP)
    configure_file("${CMAKE_CURRENT_SOURCE_DIR}/manifest.txt.in" "${CMAKE_CURRENT_SOURCE_DIR}/manifest.txt")
    set(CMAKE_C_FLAGS "${COMMON_C_FLAGS} -march=armv8-a")
    set(CMAKE_C_FLAGS_RELEASE "${CMAKE_C_FLAGS} -s -fPIC")
    set(CMAKE_SHARED_LINKER_FLAGS "${COMMON_C_LINK_FLAGS} -Wl,-s")
    set(ITRUSTEE_TEEDIR ${iTrusteeSDK}/)
    set(ITRUSTEE_LIBC ${iTrusteeSDK}/thirdparty/open_source/musl/libc)

    add_library(${PREFIX} SHARED ${SOURCE_FILES} ${AUTO_FILES})
    target_include_directories(${PREFIX} PRIVATE
        ${CMAKE_CURRENT_BINARY_DIR}
        ${LOCAL_ROOT_PATH}/inc/host_inc
        ${LOCAL_ROOT_PATH}/inc/host_inc/gp
        ${LOCAL_ROOT_PATH}/inc/enclave_inc
        ${LOCAL_ROOT_PATH}/inc/enclave_inc/gp
        ${ITRUSTEE_TEEDIR}/include/TA
        ${ITRUSTEE_TEEDIR}/include/TA/huawei_ext
        ${ITRUSTEE_LIBC}/arch/aarch64
        ${ITRUSTEE_LIBC}/
        ${ITRUSTEE_LIBC}/arch/arm/bits
        ${ITRUSTEE_LIBC}/arch/generic
        ${ITRUSTEE_LIBC}/arch/arm
        ${LOCAL_ROOT_PATH}/inc/enclave_inc/gp/itrustee)

    foreach(WHITE_LIST ${WHITELIST})
        add_definitions(-D${WHITE_LIST}="${${WHITE_LIST}}")
    endforeach(WHITE_LIST)
    add_definitions(-DWHITE_LIST_OWNER="${WHITE_LIST_OWNER}")

    target_link_libraries(${PREFIX} -lsecgear_tee)
endif()

if(CC_SGX)
    set(SGX_DIR ${SGXSDK})
    set(CMAKE_C_FLAGS "${COMMON_C_FLAGS} -m64 -fvisibility=hidden")
    set(CMAKE_CXX_FLAGS "${CMAKE_C_FLAGS} -std=c++11 -nostdinc++")
    set(CMAKE_C_FLAGS_RELEASE "${CMAKE_C_FLAGS} -s")
    set(LINK_LIBRARY_PATH ${SGX_DIR}/lib64)

    if(CC_SIM)
        set(Trts_Library_Name sgx_trts_sim)
        set(Service_Library_Name sgx_tservice_sim)
    else()
        set(Trts_Library_Name sgx_trts)
        set(Service_Library_Name sgx_tservice)
    endif()
    set(Crypto_Library_Name sgx_tcrypto)

    set(CMAKE_SHARED_LINKER_FLAGS "${COMMON_C_LINK_FLAGS} -Wl,-z,defs -Wl,-pie -Bstatic -Bsymbolic \
        -eenclave_entry -Wl,--export-dynamic -Wl,--defsym,__ImageBase=0 \
        -Wl,--gc-sections -Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/Enclave.lds")

    add_library(${PREFIX} SHARED ${SOURCE_FILES} ${AUTO_FILES})
    target_include_directories(${PREFIX} PRIVATE
        ${CMAKE_CURRENT_BINARY_DIR}
        ${SGX_DIR}/include/tlibc
        ${SGX_DIR}/include/libcxx
        ${SGX_DIR}/include
        ${SECGEAR_INC_COMMON}
        ${SECGEAR_INC})
    target_link_directories(${PREFIX} PRIVATE ${LINK_LIBRARY_PATH} ${SECGEAR_INSTALL_PATH} /usr/lib64)
    # secGear 的 seal/unseal/random 实现在 libsecgear_tee.a，用到了就必须链
    target_link_libraries(${PREFIX} -Wl,--whole-archive ${Trts_Library_Name}
        -Wl,--no-whole-archive -Wl,--start-group sgx_tstdc sgx_tcxx
        ${Crypto_Library_Name} ${Service_Library_Name} secgear_tee -Wl,--end-group)

    # 关键（原实现缺失）：生成 RSA 密钥并对安全侧动态库签名，产出 enclave.signed.so
    # sign_tool.sh 内部调用 sgx_sign（位于 ${SGXSDK}/bin/x64），需在 PATH 中，
    # 否则报 "sgx_sign: command not found"。用 cmake -E env 显式注入，
    # 这样即使没有 source /opt/intel/sgxsdk/environment 也能签名成功。
    add_custom_command(TARGET ${PREFIX} POST_BUILD
        COMMAND umask 0177
        COMMAND openssl genrsa -3 -out ${PEM} 3072
        COMMAND ${CMAKE_COMMAND} -E env "PATH=${SGXSDK}/bin/x64:${SGXSDK}/bin:$ENV{PATH}"
            bash ${SIGN_TOOL} -d sign -x sgx
            -i ${CMAKE_LIBRARY_OUTPUT_DIRECTORY}/lib${PREFIX}.so
            -k ${PEM} -o ${CMAKE_CURRENT_BINARY_DIR}/${OUTPUT}
            -c ${CMAKE_CURRENT_SOURCE_DIR}/Enclave.config.xml)
endif()

set_target_properties(${PREFIX} PROPERTIES SKIP_BUILD_RPATH TRUE)

if(CC_GP)
    install(FILES ${CMAKE_CURRENT_BINARY_DIR}/${OUTPUT}
        DESTINATION /data PERMISSIONS OWNER_EXECUTE OWNER_WRITE OWNER_READ GROUP_READ GROUP_EXECUTE WORLD_READ WORLD_EXECUTE)
endif()
if(CC_SGX)
    install(FILES ${CMAKE_CURRENT_BINARY_DIR}/${OUTPUT}
        DESTINATION /opt/secgear_enclave PERMISSIONS OWNER_READ OWNER_WRITE GROUP_READ WORLD_READ)
endif()
