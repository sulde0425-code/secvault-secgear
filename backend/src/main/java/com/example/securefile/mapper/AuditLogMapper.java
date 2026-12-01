package com.example.securefile.mapper;

import com.example.securefile.pojo.AuditLog;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface AuditLogMapper {

    @Insert("INSERT INTO audit_log(user_id, username, operation, file_name, detail, ip, cost_ms) " +
            "VALUES(#{userId}, #{username}, #{operation}, #{fileName}, #{detail}, #{ip}, #{costMs})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(AuditLog log);

    @Select("SELECT * FROM audit_log ORDER BY created_at DESC LIMIT 100")
    List<AuditLog> recent();
}
