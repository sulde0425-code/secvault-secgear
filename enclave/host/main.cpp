/*
 * host/main.cpp —— SecGear 文件加密 CLI（REE 非安全侧）
 * 参照 SRTP 参考程序 host/main.cpp 结构：
 *   cc_enclave_create -> 调用 EDL trusted 函数 -> printf 结果 -> cc_enclave_destroy
 *
 * Java 后端通过 ProcessBuilder 调用本程序：
 *   secgear_filecli genkey <salt>            （无 stdin）
 *   secgear_filecli encrypt <sealedKeyHex>   （stdin: 明文 Base64）
 *   secgear_filecli decrypt <sealedKeyHex>   （stdin: ivHex:tagHex:cipherHex）
 *
 * 重要：明文/密文体通过 stdin 传入，不能放命令行参数。
 * Linux 单参数上限 128KB（MAX_ARG_STRLEN），大文件当参数会报 error=7
 * "Argument list too long"，进程根本起不来。
 */
#include <stdio.h>
#include <stdint.h>
#include <string.h>
#include <stdlib.h>
#include <string>
#include <vector>
#include "enclave.h"
#include "FileCrypto_u.h"

#define MAX_LEN 262144   /* 支持最大约 192KB 的单次明文（Base64 后） */

using namespace std;

static const char hexChars[] = "0123456789abcdef";

static int dec(char ch) {
    if ('0' <= ch && ch <= '9') return ch - '0';
    if ('a' <= ch && ch <= 'f') return ch - 'a' + 10;
    if ('A' <= ch && ch <= 'F') return ch - 'A' + 10;
    return -1;
}

static int from_hex(const char *src, unsigned char *out, size_t cap) {
    size_t n = strlen(src) / 2;
    if (n > cap) return -1;
    for (size_t i = 0; i < n; i++) {
        int h = dec(src[i * 2]), l = dec(src[i * 2 + 1]);
        if (h < 0 || l < 0) return -1;
        out[i] = (unsigned char)((h << 4) | l);
    }
    return (int)n;
}

static const char B64[] =
    "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

static string b64_encode(const unsigned char *data, size_t len) {
    string out;
    for (size_t i = 0; i < len; i += 3) {
        unsigned int v = data[i] << 16;
        if (i + 1 < len) v |= data[i + 1] << 8;
        if (i + 2 < len) v |= data[i + 2];
        out += B64[(v >> 18) & 63];
        out += B64[(v >> 12) & 63];
        out += (i + 1 < len) ? B64[(v >> 6) & 63] : '=';
        out += (i + 2 < len) ? B64[v & 63] : '=';
    }
    return out;
}

static int b64val(char c) {
    if (c >= 'A' && c <= 'Z') return c - 'A';
    if (c >= 'a' && c <= 'z') return c - 'a' + 26;
    if (c >= '0' && c <= '9') return c - '0' + 52;
    if (c == '+') return 62;
    if (c == '/') return 63;
    return -1;
}

static vector<unsigned char> b64_decode(const char *src) {
    vector<unsigned char> out;
    size_t len = strlen(src);
    for (size_t i = 0; i < len; i += 4) {
        int a = b64val(src[i]);
        if (a < 0) break;
        int b = (i + 1 < len) ? b64val(src[i + 1]) : -1;
        int c = (i + 2 < len && src[i + 2] != '=') ? b64val(src[i + 2]) : -1;
        int d = (i + 3 < len && src[i + 3] != '=') ? b64val(src[i + 3]) : -1;
        unsigned int v = (a << 18) | ((b < 0 ? 0 : b) << 12) |
                         ((c < 0 ? 0 : c) << 6) | (d < 0 ? 0 : d);
        out.push_back((unsigned char)((v >> 16) & 0xFF));
        if (c >= 0) out.push_back((unsigned char)((v >> 8) & 0xFF));
        if (d >= 0) out.push_back((unsigned char)(v & 0xFF));
    }
    return out;
}

/* 从 stdin 读取全部数据，去掉末尾换行（Java 写入时不带换行，但保险起见） */
static string read_all_stdin() {
    string out;
    char chunk[8192];
    size_t n;
    while ((n = fread(chunk, 1, sizeof(chunk), stdin)) > 0) out.append(chunk, n);
    while (!out.empty() && (out.back() == '\n' || out.back() == '\r')) out.pop_back();
    return out;
}

// Frames use a big-endian uint32 length. Zero ends the session.
static bool write_frame(const void *data, uint32_t size) {
    unsigned char header[] = {
        (unsigned char)(size >> 24), (unsigned char)(size >> 16),
        (unsigned char)(size >> 8), (unsigned char)size
    };
    return fwrite(header, 1, sizeof(header), stdout) == sizeof(header)
        && (!size || fwrite(data, 1, size, stdout) == size)
        && fflush(stdout) == 0;
}

static bool run_stream(cc_enclave_t *eid, char *key, bool encrypt) {
    const uint32_t chunk_size = 65536;
    const uint32_t max_payload = chunk_size * 2 + 58;
    vector<unsigned char> input(max_payload + 1);
    vector<unsigned char> plain(chunk_size);
    vector<char> cipher(max_payload + 1);
    size_t key_size = strlen(key) + 1;
    for (;;) {
        unsigned char header[4];
        if (fread(header, 1, sizeof(header), stdin) != sizeof(header)) return false;
        uint32_t size = ((uint32_t)header[0] << 24) | ((uint32_t)header[1] << 16)
                      | ((uint32_t)header[2] << 8) | header[3];
        if (!size) return write_frame(NULL, 0);
        if (size > (encrypt ? chunk_size : max_payload)) return false;
        if (fread(input.data(), 1, size, stdin) != size) return false;
        input[size] = 0;
        if (encrypt) {
            if (encrypt_buffer(eid, key, key_size, input.data(), size,
                               cipher.data(), cipher.size()) != CC_SUCCESS) return false;
            if (strlen(cipher.data()) != size * 2 + 58) return false;
            if (!write_frame(cipher.data(), size * 2 + 58)) return false;
        } else {
            size_t out_size = 0;
            if (decrypt_buffer(eid, key, key_size, (char *)input.data(), size + 1,
                               plain.data(), plain.size(), &out_size) != CC_SUCCESS) return false;
            if (!out_size || out_size > chunk_size) return false;
            if (!write_frame(plain.data(), (uint32_t)out_size)) return false;
        }
    }
}

int main(int argc, char *argv[]) {
    cc_enclave_t eid;
    memset(&eid, 0, sizeof(eid));  /* 不能用 = {0}：首成员是 enum，C++ 下 int->enum 需强制转换 */
    cc_enclave_result_t ret = cc_enclave_create(
        (const char *)PATH, AUTO_ENCLAVE_TYPE, 0, SECGEAR_DEBUG_FLAG, NULL, 0, &eid);
    if (ret != CC_SUCCESS) {
        fprintf(stderr, "ERR: %#x, failed to create enclave.\n", ret);
        return -1;
    }

    if (argc == 3 && (!strcmp(argv[1], "encrypt-stream") || !strcmp(argv[1], "decrypt-stream"))) {
        bool ok = run_stream(&eid, argv[2], !strcmp(argv[1], "encrypt-stream"));
        if (cc_enclave_destroy(&eid) != CC_SUCCESS) return 1;
        if (!ok) fprintf(stderr, "SecGear stream failed\n");
        return ok ? 0 : 1;
    }

    char buffer[MAX_LEN];
    if (argc < 2) {
        printf("ERR: usage: secgear_filecli <genkey|encrypt|decrypt> <sealedKeyHex> [stdin:data]\n");
    } else if (strcmp(argv[1], "genkey") == 0 && argc >= 3) {
        memset(buffer, 0, sizeof(buffer));
        gen_sealed_key(&eid, argv[2], strlen(argv[2]) + 1, buffer, MAX_LEN);
        printf("%s\n", buffer);
    } else if (strcmp(argv[1], "encrypt") == 0 && argc >= 3) {
        string b64 = read_all_stdin();
        vector<unsigned char> plain = b64_decode(b64.c_str());
        memset(buffer, 0, sizeof(buffer));
        encrypt_buffer(&eid, argv[2], strlen(argv[2]) + 1,
                       plain.empty() ? (unsigned char *)"" : plain.data(),
                       plain.size(), buffer, MAX_LEN);
        printf("%s\n", buffer);
    } else if (strcmp(argv[1], "decrypt") == 0 && argc >= 3) {
        string payload = read_all_stdin();
        size_t cap = payload.size() / 2 + 16;
        vector<unsigned char> plain(cap + 1, 0);
        size_t out_size = 0;
        decrypt_buffer(&eid, argv[2], strlen(argv[2]) + 1,
                       (char *)payload.c_str(), payload.size() + 1,
                       plain.data(), cap, &out_size);
        if (out_size == 0) {
            printf("ERR: decrypt failed (bad key or tampered ciphertext)\n");
        } else {
            printf("%s\n", b64_encode(plain.data(), out_size).c_str());
        }
    } else {
        printf("ERR: unknown command or missing arguments\n");
    }

    if (CC_SUCCESS != cc_enclave_destroy(&eid)) return -1;
    return 0;
}
