package com.ruoyi.expert.domain;

import java.time.LocalDateTime;

/** 私有文件目录中的不可变版本；存储路径不返回浏览器。 */
public record ServiceDocument(String fileId, String orderId, String purpose, String nodeCode,
        String fileName, String fileVersion, String contentHash, long fileSize, Long uploadedBy,
        LocalDateTime uploadedTime, String documentGroupId, String previousFileId, int revision) {
    /** Demand materials and signatures have an owning business record before any work order exists. */
    public static ServiceDocument unattached(String id, String purpose, String name, String version, String hash,
            long size, Long user, LocalDateTime time) {
        return new ServiceDocument(id, null, purpose, null, name, version, hash, size, user, time, id, null, 1);
    }
}
