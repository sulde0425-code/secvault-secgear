package com.example.securefile.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

@Configuration
public class StorageConfig {

    @Value("${app.storage-dir}")
    private String storageDir;

    @Bean
    public Path cipherDir() throws Exception {
        Path path = Paths.get(storageDir).toAbsolutePath().normalize();
        Files.createDirectories(path);
        return path;
    }
}
