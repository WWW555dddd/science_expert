package com.ruoyi.expert.mapper;

import java.util.List;
import org.apache.ibatis.annotations.*;
import com.ruoyi.expert.domain.ServiceDocument;

public interface ServiceDocumentMapper {
    String COLUMNS = "file_id,order_id,purpose,node_code,file_name,file_version,content_hash,file_size,uploaded_by,uploaded_time,group_id,previous_file_id,revision_no";
    String SELECT_VERSION = """
            select file_id,order_id,purpose,node_code,file_name,file_version,content_hash,file_size,uploaded_by,
                   uploaded_time,group_id as document_group_id,previous_file_id,revision_no as revision
            from expert_service_document
            """;

    @Select(SELECT_VERSION + " where file_id=#{id}")
    ServiceDocument find(String id);

    @Select(SELECT_VERSION + " where order_id=#{order} order by uploaded_time,file_id")
    List<ServiceDocument> list(String order);

    @Insert("insert into expert_service_document (" + COLUMNS
            + ") values (#{fileId},#{orderId},#{purpose},#{nodeCode},#{fileName},#{fileVersion},#{contentHash},"
            + "#{fileSize},#{uploadedBy},#{uploadedTime},#{documentGroupId},#{previousFileId},#{revision})")
    int insert(ServiceDocument file);

    @Select("select count(*) from expert_service_document where previous_file_id=#{id}")
    int hasSuccessor(String id);

    @Select("select count(*) from expert_service_expense where order_id=#{order} and file_id=#{file}")
    int claimed(@Param("order") String order, @Param("file") String file);

    @Select("select count(*) from expert_service_expense where order_id=#{order} and service_facts is not null and report_file_id=#{file}")
    int claimReport(@Param("order") String order, @Param("file") String file);

    @Select("select report_version from expert_service_report_event where order_id=#{order} "
            + "and report_status in ('APPROVED','ARCHIVED') order by sequence_id desc limit 1")
    String approvedReportFile(String order);
}
