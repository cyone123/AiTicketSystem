package com.smartticket.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.smartticket.entity.SourceDocument;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/**
 * <p>
 *  Mapper 接口
 * </p>
 *
 * @author zsh
 * @since 2025-11-26
 */
@Mapper
public interface SourceDocumentMapper extends BaseMapper<SourceDocument> {
    @Select("select * from source_document where id = #{id} for update")
    SourceDocument selectByIdForUpdate(Long id);


    @Select("select * from source_document")
    Page<SourceDocument> pageQuery(IPage<SourceDocument> page);
}
