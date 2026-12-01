package com.example.securefile;

import com.example.securefile.mapper.UserMapper;
import com.example.securefile.pojo.User;
import com.example.securefile.util.PasswordUtil;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class SecureFileApplication {

    public static void main(String[] args) {
        SpringApplication.run(SecureFileApplication.class, args);
    }

    /** 初始化演示账号 demo / 123456 */
    @Bean
    CommandLineRunner initDemoUser(UserMapper userMapper) {
        return args -> {
            if (userMapper.findByUsername("demo") == null) {
                User u = new User();
                u.setUsername("demo");
                u.setSalt("ZGVtby1zYWx0LTEyMzQ=");
                u.setPasswordHash(PasswordUtil.hash("123456", u.getSalt()));
                u.setRole("ADMIN");  // 演示账号作为管理员，便于查看引擎状态与全局审计
                userMapper.insert(u);
            }
        };
    }
}
