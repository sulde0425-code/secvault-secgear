# -*- coding: utf-8 -*-
"""端到端接口测试：登录 -> 上传 -> 列表 -> 下载 -> 一致性校验 -> 审计"""
import json
import urllib.request
import urllib.error
import os

BASE = "http://127.0.0.1:18080/api"


def request(path, method="GET", data=None, token=None, raw=False):
    headers = {}
    body = None
    if data is not None:
        body = json.dumps(data).encode("utf-8")
        headers["Content-Type"] = "application/json"
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(BASE + path, data=body, headers=headers, method=method)
    with urllib.request.urlopen(req, timeout=30) as resp:
        content = resp.read()
        return content if raw else json.loads(content.decode("utf-8"))


def upload_file(path, token):
    boundary = "----SecVaultBoundary"
    filename = os.path.basename(path)
    with open(path, "rb") as f:
        filedata = f.read()
    body = b""
    body += ("--" + boundary + "\r\n").encode()
    body += ('Content-Disposition: form-data; name="file"; filename="%s"\r\n' % filename).encode()
    body += b"Content-Type: application/octet-stream\r\n\r\n"
    body += filedata + b"\r\n"
    body += ("--" + boundary + "--\r\n").encode()
    req = urllib.request.Request(
        BASE + "/file/upload", data=body, method="POST",
        headers={"Authorization": "Bearer " + token,
                 "Content-Type": "multipart/form-data; boundary=" + boundary})
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.loads(resp.read().decode("utf-8"))


def main():
    print("=== 1. 登录 ===")
    login = request("/auth/login", "POST", {"username": "demo", "password": "123456"})
    print(json.dumps(login, ensure_ascii=False))
    token = login["data"]["token"]
    print("TOKEN 前缀:", token[:30], "...")

    print("\n=== 2. 上传测试文件 ===")
    src = "/tmp/test-secret.txt"
    with open(src, "wb") as f:
        f.write("机密计算 SecGear 文件加密存储测试内容\nHello Confidential Computing!\n".encode("utf-8"))
    up = upload_file(src, token)
    print(json.dumps(up, ensure_ascii=False))

    print("\n=== 3. 文件列表 ===")
    print(json.dumps(request("/file/list", token=token), ensure_ascii=False))

    print("\n=== 4. 统计 ===")
    print(json.dumps(request("/file/stats", token=token), ensure_ascii=False))

    print("\n=== 5. 下载解密并比对 ===")
    files = request("/file/list", token=token)["data"]
    fid = files[0]["id"]
    downloaded = request("/file/download/%s" % fid, token=token, raw=True)
    original = open(src, "rb").read()
    print("下载字节数:", len(downloaded), "原始字节数:", len(original))
    print("一致性:", "PASS - 解密后与原文件完全一致" if downloaded == original else "FAIL - 内容不一致")
    print("下载内容:")
    print(downloaded.decode("utf-8", errors="replace"))

    print("\n=== 6. 审计日志 ===")
    print(json.dumps(request("/audit/recent", token=token), ensure_ascii=False))

    print("\n=== 7. 磁盘密文文件抽样（应为乱码）===")
    cipher_dir = "D:/Courses/机密计算机/securefile/backend/data/cipher"
    for name in os.listdir(cipher_dir):
        with open(os.path.join(cipher_dir, name), "rb") as f:
            print(name, "->", f.read(40).hex())
        break


if __name__ == "__main__":
    main()
