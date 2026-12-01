package com.example.securefile.mapper;

import com.example.securefile.pojo.FileMeta;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface FileMetaMapper {

    @Insert("INSERT INTO file_meta(user_id, original_name, display_name, compressed, cipher_name, " +
            "size, content_type, iv, tag, sha256, algorithm, storage_path) VALUES(" +
            "#{userId}, #{originalName}, #{displayName}, #{compressed}, #{cipherName}, " +
            "#{size}, #{contentType}, #{iv}, #{tag}, #{sha256}, #{algorithm}, #{storagePath})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(FileMeta fileMeta);

    @Select("SELECT * FROM file_meta WHERE id = #{id} AND user_id = #{userId}")
    FileMeta findById(@Param("id") Long id, @Param("userId") Long userId);

    @Select("SELECT * FROM file_meta WHERE user_id = #{userId} ORDER BY upload_time DESC")
    List<FileMeta> listByUser(Long userId);

    @Delete("DELETE FROM file_meta WHERE id = #{id} AND user_id = #{userId}")
    int delete(@Param("id") Long id, @Param("userId") Long userId);

    @Select("SELECT COUNT(*) FROM file_meta WHERE user_id = #{userId}")
    long countByUser(Long userId);

    @Select("SELECT COALESCE(SUM(size),0) FROM file_meta WHERE user_id = #{userId}")
    long sumSizeByUser(Long userId);
}
