/*
 * Copyright (c) Huawei Technologies Co., Ltd. 2020. All rights reserved.
 * secGear is licensed under the Mulan PSL v2.
 *
 * Enclave.cpp —— 文件加密存储的安全侧实现（SGX 模拟/硬件模式版本）
 * 职责：
 *   1. gen_sealed_key : 在 TEE 内生成 128-bit AES 密钥，用 cc_enclave_seal_data 密封后输出 hex
 *   2. encrypt_buffer : unseal 密钥 -> AES-128-GCM 加密 -> 输出 iv:tag:cipher
 *   3. decrypt_buffer : unseal 密钥 -> 校验 tag -> AES-GCM 解密
 *   4. get_random     : 调用 cc_enclave_generate_random 产生真随机数
 *
 * 重要：SGX enclave 使用 -nostdlib 编译，不能链接宿主的 mbedTLS/OpenSSL 动态库。
 *       本实现改用 Intel SGX SDK 自带的 sgx_tcrypto（静态链入 enclave），
 *       其 AES-GCM 接口固定 128-bit 密钥（sgx_aes_gcm_128bit_key_t）。
 */
#include "FileCrypto_t.h"
#include <secgear_dataseal.h>
#include <secgear_urts.h>
#include <secgear_random.h>
#include <sgx_tcrypto.h>
#include <string.h>
#include <stdio.h>
#include <stdlib.h>

#define MAX_KEY_LEN 4096
#define AES_KEY_LEN 16      /* sgx_tcrypto AES-GCM 固定 128-bit 密钥 */
#define IV_LEN 12
#define TAG_LEN 16
#define BUF_LEN 16384

static const char hexChars[] = "0123456789abcdef";

static int hexval(char c) {
    if (c >= '0' && c <= '9') return c - '0';
    if (c >= 'a' && c <= 'f') return c - 'a' + 10;
    if (c >= 'A' && c <= 'F') return c - 'A' + 10;
    return -1;
}

static void to_hex(const unsigned char *in, size_t len, char *out) {
    for (size_t i = 0; i < len; i++) {
        out[i * 2]     = hexChars[(in[i] >> 4) & 0x0F];
        out[i * 2 + 1] = hexChars[in[i] & 0x0F];
    }
    out[len * 2] = '\0';
}

static int from_hex(const char *in, unsigned char *out, size_t out_len) {
    size_t n = strlen(in) / 2;
    if (n > out_len) return -1;
    for (size_t i = 0; i < n; i++) {
        int h = hexval(in[i * 2]), l = hexval(in[i * 2 + 1]);
        if (h < 0 || l < 0) return -1;
        out[i] = (unsigned char)((h << 4) | l);
    }
    return (int)n;
}

/* ------------------------------------------------------------------ */
/* EDL 生成的 FileCrypto_t.c 是 C 代码，按 C 符号名调用这些 ecall 实现，
 * 必须用 extern "C" 防止 C++ 名字改编，否则链接报 undefined reference。
 * 注意：函数签名必须与 codegen 生成的 FileCrypto_t.h 完全一致（包括 const），
 *       否则 C 链接下会报 conflicting declaration。EDL 的 [in]/[out] 参数
 *       生成的是非 const 指针，因此这里不能加 const。 */
extern "C" {
void gen_sealed_key(char *salt, size_t len, char *out, size_t out_len) {
    (void)len;
    unsigned char key[AES_KEY_LEN];
    cc_enclave_result_t ret = cc_enclave_generate_random(key, AES_KEY_LEN);
    if (ret != CC_SUCCESS) { snprintf(out, out_len, "ERR_RANDOM"); return; }

    /* 用 salt 作为 additional_text 参与密封，绑定用户身份 */
    uint32_t sealed_size = cc_enclave_get_sealed_data_size((uint32_t)strlen(salt), AES_KEY_LEN);
    if (sealed_size == 0 || sealed_size > MAX_KEY_LEN) {
        snprintf(out, out_len, "ERR_SEAL_SIZE"); return;
    }
    unsigned char sealed[MAX_KEY_LEN];
    ret = cc_enclave_seal_data(key, AES_KEY_LEN,
                               (cc_enclave_sealed_data_t *)sealed, sealed_size,
                               (uint8_t *)salt, (uint32_t)strlen(salt));
    if (ret != CC_SUCCESS) { snprintf(out, out_len, "ERR_SEAL"); return; }
    if ((size_t)sealed_size * 2 + 1 > out_len) { snprintf(out, out_len, "ERR_BUF"); return; }
    to_hex(sealed, sealed_size, out);
}

/* ------------------------------------------------------------------ */
static int unseal_key(const char *sealed_hex, unsigned char *key, size_t key_cap) {
    unsigned char sealed[MAX_KEY_LEN];
    int sealed_len = from_hex(sealed_hex, sealed, sizeof(sealed));
    if (sealed_len <= 0) return -1;

    uint32_t key_len = (uint32_t)key_cap;
    unsigned char add_text[MAX_KEY_LEN];
    uint32_t add_len = (uint32_t)sizeof(add_text);
    cc_enclave_result_t ret = cc_enclave_unseal_data(
        (cc_enclave_sealed_data_t *)sealed, key, &key_len, add_text, &add_len);
    return ret == CC_SUCCESS ? (int)key_len : -1;
}

void encrypt_buffer(char *sealed_key, size_t key_len,
                    unsigned char *plain, size_t plain_len,
                    char *out, size_t out_len) {
    (void)key_len;
    unsigned char key[AES_KEY_LEN];
    if (unseal_key(sealed_key, key, sizeof(key)) != AES_KEY_LEN) {
        snprintf(out, out_len, "ERR_UNSEAL"); return;
    }

    unsigned char iv[IV_LEN];
    if (cc_enclave_generate_random(iv, IV_LEN) != CC_SUCCESS) {
        snprintf(out, out_len, "ERR_RANDOM"); return;
    }

    unsigned char *cipher = (unsigned char *)malloc(plain_len + 16);
    if (!cipher) { snprintf(out, out_len, "ERR_OOM"); return; }

    sgx_aes_gcm_128bit_key_t gcm_key;
    memcpy(&gcm_key, key, AES_KEY_LEN);
    sgx_aes_gcm_128bit_tag_t tag;
    sgx_status_t st = sgx_rijndael128GCM_encrypt(
        &gcm_key, plain, (uint32_t)plain_len, cipher,
        iv, IV_LEN, NULL, 0, &tag);
    if (st != SGX_SUCCESS) { free(cipher); snprintf(out, out_len, "ERR_AES"); return; }

    /* 输出格式：ivHex:tagHex:cipherHex */
    size_t need = IV_LEN * 2 + 1 + TAG_LEN * 2 + 1 + plain_len * 2 + 1;
    if (need > out_len) { free(cipher); snprintf(out, out_len, "ERR_BUF"); return; }
    char *p = out;
    to_hex(iv, IV_LEN, p); p += IV_LEN * 2; *p++ = ':';
    to_hex((const unsigned char *)&tag, TAG_LEN, p); p += TAG_LEN * 2; *p++ = ':';
    to_hex(cipher, plain_len, p);
    free(cipher);
}

/* ------------------------------------------------------------------ */
void decrypt_buffer(char *sealed_key, size_t key_len,
                    char *payload, size_t payload_len,
                    unsigned char *out, size_t out_len, size_t *out_size) {
    (void)key_len; (void)payload_len; *out_size = 0;
    unsigned char key[AES_KEY_LEN];
    if (unseal_key(sealed_key, key, sizeof(key)) != AES_KEY_LEN) return;

    /* payload 是 EDL [in] 缓冲，已被复制进 enclave 地址空间，可原地写入分隔符。
     * 不再用固定栈缓冲（原 BUF_LEN*3 会在大文件时溢出/截断）。 */
    char *c1 = strchr(payload, ':');
    if (!c1) return;
    *c1 = 0;
    char *c2 = strchr(c1 + 1, ':');
    if (!c2) return;
    *c2 = 0;

    unsigned char iv[IV_LEN];
    unsigned char tag_bytes[TAG_LEN];
    if (from_hex(payload, iv, sizeof(iv)) != IV_LEN) return;
    if (from_hex(c1 + 1, tag_bytes, sizeof(tag_bytes)) != TAG_LEN) return;

    size_t cipher_hex_len = strlen(c2 + 1);
    size_t cipher_len = cipher_hex_len / 2;
    if (cipher_len > out_len) return;
    if (from_hex(c2 + 1, out, cipher_len) != (int)cipher_len) return;

    sgx_aes_gcm_128bit_key_t gcm_key;
    memcpy(&gcm_key, key, AES_KEY_LEN);
    sgx_aes_gcm_128bit_tag_t tag;
    memcpy(&tag, tag_bytes, TAG_LEN);
    sgx_status_t st = sgx_rijndael128GCM_decrypt(
        &gcm_key, out, (uint32_t)cipher_len, out,
        iv, IV_LEN, NULL, 0, &tag);
    if (st != SGX_SUCCESS) { *out_size = 0; return; }  /* tag 校验失败 */
    *out_size = cipher_len;
}

/* ------------------------------------------------------------------ */
void get_random(unsigned char *buf, size_t len) {
    cc_enclave_generate_random(buf, len);
}

}  /* extern "C" */
