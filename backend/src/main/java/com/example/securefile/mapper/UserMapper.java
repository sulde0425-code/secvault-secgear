package com.example.securefile.mapper;

import com.example.securefile.pojo.AdminUserView;
import com.example.securefile.pojo.User;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface UserMapper {

    @Select("SELECT * FROM sys_user WHERE username = #{username}")
    User findByUsername(String username);

    @Select("SELECT * FROM sys_user WHERE id = #{id}")
    User findById(Long id);

    @Select("SELECT * FROM sys_user WHERE id = #{id} FOR UPDATE")
    User lockById(Long id);

    @Insert("INSERT INTO sys_user(username, password_hash, salt, sealed_key, role) " +
            "VALUES(#{username}, #{passwordHash}, #{salt}, #{sealedKey}, #{role})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(User user);

    @Update("UPDATE sys_user SET role = #{role} WHERE id = #{id}")
    int updateRole(@Param("id") Long id, @Param("role") String role);

    @Update("UPDATE sys_user SET sealed_key = #{sealedKey} WHERE id = #{id}")
    int updateSealedKey(@Param("id") Long id, @Param("sealedKey") String sealedKey);

    @Update("UPDATE sys_user SET quota_bytes = #{quotaBytes} WHERE id = #{id}")
    int updateQuota(@Param("id") Long id, @Param("quotaBytes") long quotaBytes);

    /** 管理员视图：用户列表 + 用量统计（LEFT JOIN 保证无文件用户也出现） */
    @Select("SELECT u.id, u.username, u.role, u.quota_bytes AS quotaBytes, " +
            "COALESCE(SUM(f.size), 0) AS usedBytes, COUNT(f.id) AS fileCount, " +
            "u.created_at AS createdAt FROM sys_user u " +
            "LEFT JOIN file_meta f ON f.user_id = u.id " +
            "GROUP BY u.id, u.username, u.role, u.quota_bytes, u.created_at " +
            "ORDER BY u.id")
    List<AdminUserView> listWithUsage();
}
