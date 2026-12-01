set(PREFIX FileCrypto)
set(OUTPUT secgear_filecli)
set(SOURCE_FILE ${CMAKE_CURRENT_SOURCE_DIR}/main.cpp)
set(CMAKE_CXX_STANDARD 11)

if(CC_GP)
    set(AUTO_FILES ${CMAKE_CURRENT_BINARY_DIR}/${PREFIX}_u.h
                   ${CMAKE_CURRENT_BINARY_DIR}/${PREFIX}_u.c
                   ${CMAKE_CURRENT_BINARY_DIR}/${PREFIX}_args.h)
    add_custom_command(OUTPUT ${AUTO_FILES}
        DEPENDS ${CURRENT_ROOT_PATH}/${EDL_FILE}
        COMMAND ${CODEGEN} --${CODETYPE} --untrusted ${CURRENT_ROOT_PATH}/${EDL_FILE}
                --search-path ${LOCAL_ROOT_PATH}/inc/host_inc/gp)
endif()

if(CC_SGX)
    set(AUTO_FILES ${CMAKE_CURRENT_BINARY_DIR}/${PREFIX}_u.h
                   ${CMAKE_CURRENT_BINARY_DIR}/${PREFIX}_u.c)
    add_custom_command(OUTPUT ${AUTO_FILES}
        DEPENDS ${CURRENT_ROOT_PATH}/${EDL_FILE}
        COMMAND ${CODEGEN} --${CODETYPE} --untrusted ${CURRENT_ROOT_PATH}/${EDL_FILE}
                --search-path ${SECGEAR_INC_COMMON} --search-path ${SECGEAR_INC} --search-path ${SGXSDK}/include)
endif()

set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -fPIE -fstack-protector-all")
set(CMAKE_CXX_FLAGS "${CMAKE_C_FLAGS} -fPIE")
set(CMAKE_C_FLAGS_RELEASE "${CMAKE_C_FLAGS} -s")
set(CMAKE_EXE_LINKER_FLAGS "-Wl,-z,relro -Wl,-z,now -Wl,-z,noexecstack")

if(CC_GP)
    add_executable(${OUTPUT} ${SOURCE_FILE} ${AUTO_FILES})
    target_include_directories(${OUTPUT} PRIVATE
        ${LOCAL_ROOT_PATH}/inc/host_inc
        ${LOCAL_ROOT_PATH}/inc/host_inc/gp
        ${CMAKE_CURRENT_BINARY_DIR})
    target_link_directories(${OUTPUT} PRIVATE ${SECGEAR_INSTALL_PATH})
    target_link_libraries(${OUTPUT} secgear)
    install(TARGETS ${OUTPUT} RUNTIME DESTINATION /vendor/bin/
        PERMISSIONS OWNER_EXECUTE OWNER_WRITE OWNER_READ)
endif()

if(CC_SGX)
    # 模拟模式按官方示例链接 secgearsim（在 secGear-sim 包），硬件模式链接 secgear。
    # secgearsim 内部已封装 sgx_urts_sim，无需再单独链接 urts。
    # sgx_log.c 仅在源码安装布局存在；rpm 安装由库提供，无需单独编译。
    set(SGX_LOG_SRC "")
    if(EXISTS "${LOCAL_ROOT_PATH}/src/host_src/sgx/sgx_log.c")
        set(SGX_LOG_SRC "${LOCAL_ROOT_PATH}/src/host_src/sgx/sgx_log.c")
    endif()
    add_executable(${OUTPUT} ${SOURCE_FILE} ${AUTO_FILES} ${SGX_LOG_SRC})
    target_include_directories(${OUTPUT} PRIVATE
        ${SECGEAR_INC_COMMON}
        ${SECGEAR_INC}
        ${SGXSDK}/include
        ${CMAKE_CURRENT_BINARY_DIR})
    target_link_directories(${OUTPUT} PRIVATE ${SECGEAR_INSTALL_PATH} ${SGXSDK}/lib64)
    if(CC_SIM)
        target_link_libraries(${OUTPUT} secgearsim pthread)
    else()
        target_link_libraries(${OUTPUT} secgear pthread)
    endif()
    install(TARGETS ${OUTPUT} RUNTIME DESTINATION /usr/local/bin/
        PERMISSIONS OWNER_EXECUTE OWNER_WRITE OWNER_READ)
endif()

set_target_properties(${OUTPUT} PROPERTIES SKIP_BUILD_RPATH TRUE)
