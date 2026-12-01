package com.example.securefile.secgear;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 通过 ProcessBuilder 调用 SecGear Enclave CLI（沿用 SRTP 参考程序的调用模式）。
 * CLI 由 enclave/ 目录的 C++ 工程编译得到，部署路径见 secgear.executable。
 *
 * 关键点：文件密文等大数据通过 stdin 传给 CLI，而不是作为命令行参数。
 * Linux 对单个命令行参数有 128KB 硬上限（MAX_ARG_STRLEN），
 * 把整个文件的 Base64 当参数传会触发 "Argument list too long / error=7"。
 */
@Component
@Profile({"prod", "sgx"})
public class SecGearClient {

    @Value("${secgear.executable}")
    private String executable;

    Process startStream(String operation, String key) throws java.io.IOException {
        return new ProcessBuilder(executable, operation, key)
                .redirectError(ProcessBuilder.Redirect.INHERIT)
                .start();
    }

    /** 无 stdin 的调用（如 genkey），仅适合短参数 */
    public List<String> execute(String... args) {
        return executeWithInput(null, args);
    }

    /**
     * 带 stdin 的调用。先写完并关闭 stdin（CLI 读到 EOF 才处理），再读 stdout，
     * 避免大数据量下管道缓冲区互等导致死锁。
     *
     * @param stdinData 写入 CLI 标准输入的数据（可为 null）
     */
    public List<String> executeWithInput(String stdinData, String... args) {
        List<String> command = new ArrayList<>();
        command.add(executable);
        command.addAll(Arrays.asList(args));
        try {
            ProcessBuilder pb = new ProcessBuilder(command);
            pb.redirectErrorStream(true);
            Process process = pb.start();
            try (OutputStream os = process.getOutputStream()) {
                if (stdinData != null) {
                    os.write(stdinData.getBytes(StandardCharsets.UTF_8));
                    os.flush();
                }
            }
            List<String> lines = new ArrayList<>();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) lines.add(line);
            }
            int code = process.waitFor();
            if (code != 0) throw new RuntimeException("SecGear CLI 失败(code=" + code + "): " + lines);
            return lines;
        } catch (Exception e) {
            throw new RuntimeException("调用 SecGear Enclave 失败", e);
        }
    }
}
