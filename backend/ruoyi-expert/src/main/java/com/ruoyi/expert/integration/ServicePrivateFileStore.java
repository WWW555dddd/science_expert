package com.ruoyi.expert.integration;

import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.*;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.expert.domain.ServiceDocument;
import com.ruoyi.expert.service.MinioObjectStorageService;
import com.ruoyi.expert.mapper.ServiceDocumentMapper;

/** Persist an upload reservation independently, then link the object in the owner's transaction. */
@Component
public class ServicePrivateFileStore implements ServiceFilePort {
    private static final int MAX_BYTES = 10 * 1024 * 1024;
    private final ServiceDocumentMapper mapper;
    private final JdbcTemplate db;
    private final MinioObjectStorageService objects;
    private final TransactionTemplate independent;

    public ServicePrivateFileStore(ServiceDocumentMapper mapper, JdbcTemplate db, MinioObjectStorageService objects,
            PlatformTransactionManager transactions) {
        this.mapper = mapper;
        this.db = db;
        this.objects = objects;
        this.independent = new TransactionTemplate(transactions);
        this.independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void save(ServiceDocument file, byte[] bytes) {
        saveBytes(file.fileId(), bytes);
        mapper.insert(file);
    }

    void saveBytes(String id, byte[] bytes) {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("File metadata requires an owning transaction");
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_BYTES)
            throw new ServiceException("文件不能为空且不能超过 10 MB");
        String key = "service-files/" + UUID.fromString(id);
        String bucket = objects.bucketName();
        String owner = UUID.randomUUID().toString();
        independent.executeWithoutResult(tx -> db.update("""
                insert into expert_service_private_object(file_id,bucket_name,object_key,upload_owner,state,content_hash,checked_at)
                values(?,?,?,?,'PENDING',?,?)
                """, id, bucket, key, owner, hash(bytes), LocalDateTime.now()));
        // This update holds the row lock through the PUT and the business commit.
        if (db.update("update expert_service_private_object set state='LINKED' where file_id=? and state='PENDING'", id) != 1)
            throw new ServiceException("上传预留已失效，请重新提交");
        objects.putServiceFile(key, owner, bytes);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK)
                    clean(id);
            }
        });
    }

    public byte[] readBytes(String id) {
        var rows = db.query("""
                select bucket_name,object_key,content_hash from expert_service_private_object
                where file_id=? and state='LINKED'
                """, (r,n) -> new String[] {r.getString(1), r.getString(2), r.getString(3)}, id);
        if (rows.isEmpty())
            throw new ServiceException("此文件没有已提交的私有 MinIO 记录", 404);
        var row = rows.getFirst();
        byte[] bytes = objects.readServiceFile(row[0], row[1], MAX_BYTES);
        if (!hash(bytes).equals(row[2]))
            throw new ServiceException("私有文件完整性校验失败，请联系管理员");
        return bytes;
    }

    // Also recovers interrupted PUTs, abandoned reservations and failed rollback deletions.
    @Scheduled(initialDelayString = "PT2M", fixedDelayString = "PT10M")
    public void retryOrphans() {
        var ids = db.queryForList("""
                select file_id from expert_service_private_object where state='PENDING' and checked_at<?
                order by checked_at,file_id limit 50
                """, String.class, LocalDateTime.now().minusHours(1));
        ids.forEach(this::clean);
    }

    private void clean(String id) {
        try {
            independent.executeWithoutResult(tx -> {
                var rows = db.query("""
                        select bucket_name,object_key,upload_owner from expert_service_private_object
                        where file_id=? and state='PENDING' for update
                        """, (r,n) -> new String[] {r.getString(1), r.getString(2), r.getString(3)}, id);
                if (rows.isEmpty())
                    return;
                var row = rows.getFirst();
                try {
                    objects.deleteOwnedServiceFile(row[0], row[1], row[2]);
                    db.update("delete from expert_service_private_object where file_id=? and state='PENDING'", id);
                } catch (RuntimeException ex) {
                    db.update("update expert_service_private_object set checked_at=? where file_id=?",
                            LocalDateTime.now(), id);
                    LoggerFactory.getLogger(getClass()).warn("Private MinIO cleanup pending for {}", id);
                }
            });
        } catch (RuntimeException ex) {
            LoggerFactory.getLogger(getClass()).warn("Private file reservation cleanup deferred for {}", id);
        }
    }

    public static String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void verify(String id, String version, String hash, String orderId, Long userId) {
        if (orderId == null || orderId.isBlank() || userId == null)
            throw new ServiceException("无权引用该文件版本", 403);
        var file = mapper.find(id);
        if (file == null || !Objects.equals(orderId, file.orderId()) || !Objects.equals(userId, file.uploadedBy())
                || !Objects.equals(version, file.fileVersion()) || !Objects.equals(hash, file.contentHash()))
            throw new ServiceException("无权引用该文件版本", 403);
        // Validate the referenced immutable bytes as well as the caller's metadata.
        if (!hash.equals(hash(readBytes(id))))
            throw new ServiceException("引用的文件版本校验失败");
    }
}
