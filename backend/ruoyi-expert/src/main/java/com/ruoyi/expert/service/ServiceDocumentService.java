package com.ruoyi.expert.service;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.expert.domain.*;
import com.ruoyi.expert.integration.ServicePrivateFileStore;
import com.ruoyi.expert.mapper.*;

@Service
public class ServiceDocumentService {
    @org.springframework.beans.factory.annotation.Autowired
    private WorkflowStore workflowStore;
    private final ServiceTaskService tasks;
    private final ServiceTaskMapper taskMapper;
    private final ServiceDocumentMapper mapper;
    private final ServiceOperator operator;
    private final ServicePrivateFileStore store;
    private final ServiceReportService reports;

    public ServiceDocumentService(ServiceTaskService tasks, ServiceTaskMapper taskMapper,
            ServiceDocumentMapper mapper, ServiceOperator operator, ServicePrivateFileStore store,
            ServiceReportService reports) {
        this.tasks = tasks;
        this.taskMapper = taskMapper;
        this.mapper = mapper;
        this.operator = operator;
        this.store = store;
        this.reports = reports;
    }

    @Transactional
    public ServiceDocument upload(String order, String purpose, String nodeCode, MultipartFile input)
            throws IOException {
        return upload(order, purpose, nodeCode, null, null, input);
    }

    @Transactional
    public ServiceDocument upload(String order, String purpose, String nodeCode, Long settlementId,
            MultipartFile input) throws IOException {
        return upload(order, purpose, nodeCode, settlementId, null, input);
    }

    @Transactional
    public ServiceDocument upload(String order, String purpose, String nodeCode, Long settlementId,
            String previousFileId, MultipartFile input) throws IOException {
        taskMapper.lockOrder(order);
        var task = "VOUCHER".equals(purpose) ? tasks.settlementTask(order) : tasks.authorizedTask(order);
        boolean expert = tasks.hasDuty(task, "LEAD_EXPERT", "COLLABORATOR");
        boolean voucher = "VOUCHER".equals(purpose) && (task.isSettlementOnly()
                || (tasks.hasDuty(task, "BUSINESS") && (operator.permissions().contains("*:*:*")
                        || operator.permissions().contains("expert:service:expense:delegate")))
                || (expert && workflowStore != null && workflowStore.terminated(order)));
        boolean handoff = "HANDOFF".equals(purpose) && "TERMINATED".equals(task.getExecutionStatus())
                && (expert || tasks.hasDuty(task, "BUSINESS"));
        if ("HANDOFF".equals(purpose) && !handoff)
            throw new ServiceException("仅办理终止交接时可以补交材料", 403);
        if (!voucher && !handoff && (!expert || taskMapper.confirmed(order, operator.userId()) == 0))
            throw new ServiceException("请由已确认任务的专家本人提交文件", 403);
        if (Set.of("ARCHIVED", "TERMINATED_ARCHIVED").contains(task.getExecutionStatus())
                || ("TERMINATED".equals(task.getExecutionStatus()) && !"VOUCHER".equals(purpose) && !handoff))
            throw new ServiceException("已归档工单不能上传");
        if (purpose == null
                || !Set.of("PROCESS", "VOUCHER", "REPORT_PART", "REPORT_FINAL", "HANDOFF").contains(purpose))
            throw new ServiceException("文件用途无效");
        if ("PROCESS".equals(purpose)) {
            tasks.requireServingExpert(task);
            if (workflowStore != null) {
                workflowStore.guardNode(order, nodeCode, true);
                workflowStore.activity(order, nodeCode);
            }
            var node = taskMapper.selectNode(order, nodeCode);
            if (node == null || (!Objects.equals(node.getResponsibleUserId(), operator.userId())
                    && task.getNodes().stream().noneMatch(n -> Objects.equals(n.getNodeCode(), node.getNodeCode())
                            && n.getParticipantUserIds().contains(operator.userId()))))
                throw new ServiceException("只能提交本人参与节点的过程材料", 403);
        } else if (handoff) {
            if (nodeCode != null && !nodeCode.isBlank()) {
                var node = taskMapper.selectNode(order, nodeCode);
                if (node == null || (!tasks.hasDuty(task, "BUSINESS")
                        && !Objects.equals(node.getResponsibleUserId(), operator.userId())))
                    throw new ServiceException("只能交接本人节点的材料", 403);
            } else
                nodeCode = null;
        } else
            nodeCode = null;
        if (purpose.startsWith("REPORT"))
            reports.checkUpload(task, purpose);
        Long batch = null;
        if ("VOUCHER".equals(purpose) && workflowStore != null) {
            boolean delegate = tasks.hasDuty(task, "BUSINESS") && (operator.permissions().contains("*:*:*")
                    || operator.permissions().contains("expert:service:expense:delegate"));
            var candidates = task.getMembers().stream()
                    .filter(m -> m.getExpertId() != null
                            && (m.getUserId().equals(operator.userId()) || (delegate && settlementId != null)))
                    .filter(m -> settlementId == null || settlementId.equals(m.getMemberId()))
                    .filter(m -> !workflowStore.exists(
                            "select count(*) from expert_service_claim_member l join expert_service_expense c on c.claim_id=l.claim_id where l.member_id=? and c.status<>'REJECTED'",
                            m.getMemberId()))
                    .toList();
            if (candidates.size() != 1)
                throw new ServiceException("请选择可申报的任职批次", 403);
            batch = candidates.getFirst().getMemberId();
        }
        var upload = checkedUpload(input);
        String name = upload.name();
        byte[] bytes = upload.bytes();
        if (previousFileId != null && !"PROCESS".equals(purpose))
            throw new ServiceException("只有过程文档支持选择上一版");
        String fileId = UUID.randomUUID().toString();
        String group = fileId;
        int revision = 1;
        if (previousFileId != null) {
            var previous = readable(order, previousFileId);
            if (!"PROCESS".equals(previous.purpose()) || !Objects.equals(nodeCode, previous.nodeCode()))
                throw new ServiceException("所选上一版不属于当前节点的过程文档");
            if (mapper.hasSuccessor(previousFileId) != 0)
                throw new ServiceException("该文档已有更新版本，请刷新后选择最新版", 409);
            group = previous.documentGroupId();
            revision = previous.revision() + 1;
        }
        long version = "PROCESS".equals(purpose) ? revision : mapper.list(order).stream()
                .filter(f -> f.purpose().equals(purpose) && f.uploadedBy().equals(operator.userId())).count() + 1;
        var file = new ServiceDocument(fileId, order, purpose, nodeCode, name, Long.toString(version),
                upload.hash(), bytes.length, operator.userId(), LocalDateTime.now(), group, previousFileId, revision);
        store.save(file, bytes);
        if ("REPORT_PART".equals(purpose))
            reports.recordPart(task, file);
        if (batch != null)
            workflowStore.db.update("update expert_service_document set beneficiary_member_id=? where file_id=?", batch, file.fileId());
        if ("PROCESS".equals(purpose)) {
            var material = new ServiceMaterialReference();
            material.setOrderId(order);
            material.setNodeCode(nodeCode);
            material.setFileId(file.fileId());
            material.setFileVersion(file.fileVersion());
            material.setContentHash(file.contentHash());
            material.setSubmittedBy(operator.userId());
            material.setSubmittedTime(file.uploadedTime());
            taskMapper.insertMaterial(material);
        }
        var fileNode = nodeCode == null ? null : taskMapper.selectNode(order, nodeCode);
        String fileGroup = fileNode != null ? "节点：" + fileNode.getNodeName()
                : purpose.startsWith("REPORT") ? "报告成果" : "VOUCHER".equals(purpose) ? "费用凭证" : "交接材料";
        taskMapper.insertTimeline(order, purpose.startsWith("REPORT") ? "REPORT" : "EXECUTION",
                "DOCUMENT_UPLOADED", "【" + fileGroup + "】已提交文件：" + name + "（版本 " + file.fileVersion() + "）",
                operator.userId(), operator.username());
        return file;
    }

    record CheckedUpload(String name, byte[] bytes, String hash) {
    }

    static CheckedUpload checkedUpload(MultipartFile input) {
        String name = input == null ? null : input.getOriginalFilename();
        if (input == null || input.isEmpty())
            throw new ServiceException("所选文件为空，请选择有内容的文件");
        if (input.getSize() > 10 * 1024 * 1024)
            throw new ServiceException("单个文件超过 10 MB，请压缩或拆分后上传");
        if (name == null || name.isBlank() || name.length() > 200 || name.contains("/") || name.contains("\\")
                || name.chars().anyMatch(c -> c < 32))
            throw new ServiceException("文件名无效，请使用不超过 200 个字符的文件名");
        String ext = ServiceDocumentComparison.extension(name);
        if (!Set.of("pdf", "doc", "docx", "txt", "md", "markdown", "jpg", "jpeg", "png").contains(ext))
            throw new ServiceException("不支持此扩展名，请选择 PDF、Word、TXT、Markdown、JPG 或 PNG");
        byte[] bytes;
        try {
            bytes = input.getBytes();
        } catch (IOException ex) {
            throw new ServiceException("文件读取失败，请重新选择");
        }
        if (!validContent(ext, bytes))
            throw new ServiceException(Set.of("txt","md","markdown").contains(ext)
                    ? "文本内容无效，请保存为 UTF-8 编码的纯文本后重试"
                    : "文件内容与扩展名不符或文件已损坏，请重新导出后上传");
        return new CheckedUpload(name, bytes, ServicePrivateFileStore.hash(bytes));
    }

    static boolean validContent(String ext, byte[] b) {
        if (b.length == 0)
            return false;
        return switch (ext) {
        case "pdf" ->
            b.length >= 5 && new String(b, 0, 5, java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-");
        case "png" -> b.length >= 8
                && Arrays.equals(Arrays.copyOf(b, 8), new byte[] { (byte) 137, 80, 78, 71, 13, 10, 26, 10 });
        case "jpg", "jpeg" -> b.length >= 3 && (b[0] & 255) == 255 && (b[1] & 255) == 216 && (b[2] & 255) == 255;
        case "doc" -> b.length >= 8 && Arrays.equals(Arrays.copyOf(b, 8),
                new byte[] { (byte) 208, (byte) 207, 17, (byte) 224, (byte) 161, (byte) 177, 26, (byte) 225 });
        case "docx" -> validDocx(b);
        default -> {
            try {
                java.nio.charset.StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(b));
                yield !new String(b, java.nio.charset.StandardCharsets.UTF_8).contains("\u0000");
            } catch (java.nio.charset.CharacterCodingException e) {
                yield false;
            }
        }
        };
    }

    private static boolean validDocx(byte[] bytes) {
        try (var zip = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(bytes))) {
            int entries = 0;
            long total = 0;
            boolean content = false, document = false;
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (++entries > 1000)
                    return false;
                content |= "[Content_Types].xml".equals(entry.getName());
                document |= "word/document.xml".equals(entry.getName());
                byte[] buffer = new byte[8192];
                int n;
                while ((n = zip.read(buffer)) != -1) {
                    total += n;
                    if (total > 50 * 1024 * 1024)
                        return false;
                }
            }
            return content && document;
        } catch (IOException e) {
            return false;
        }
    }

    public List<ServiceDocument> list(String order) {
        var task = tasks.settlementTask(order);
        if (tasks.customerResultOnly(task)) {
            if (!tasks.reportReady(task))
                return List.of();
            var fileId = mapper.approvedReportFile(order);
            var f = fileId == null ? null : mapper.find(fileId);
            if (f == null || !"REPORT_FINAL".equals(f.purpose()) || !order.equals(f.orderId()))
                return List.of();
            return List.of(new ServiceDocument(f.fileId(), order, f.purpose(), null, f.fileName(), f.fileVersion(),
                    f.contentHash(), f.fileSize(), null, null, f.fileId(), null, 1));
        }
        var revisionSources = reports.revisionSources(task);
        return mapper.list(order).stream().filter(f -> revisionSources.contains(f.fileId()) || visible(task, f))
                .toList();
    }

    private boolean visible(ServiceTask task, ServiceDocument file) {
        if (task.isSettlementOnly())
            return "VOUCHER".equals(file.purpose()) && (file.uploadedBy().equals(operator.userId())
                    || workflowStore.exists(
                            "select count(*) from expert_service_document v join expert_service_member m on m.member_id=v.beneficiary_member_id where v.file_id=? and m.user_id=?",
                            file.fileId(), operator.userId())
                    || workflowStore.exists(
                            "select count(*) from expert_service_expense where order_id=? and beneficiary=? and file_id=?",
                            task.getOrderId(), operator.userId(), file.fileId()));
        if (workflowStore != null && workflowStore.exists(
                "select count(*) from expert_service_material_grant g join expert_service_member m on m.member_id=g.member_id where g.order_id=? and g.document_id=? and m.user_id=? and m.member_status='ACTIVE'",
                task.getOrderId(), file.fileId(), operator.userId()))
            return true;
        if (tasks.hasDuty(task, "BUSINESS") || file.uploadedBy().equals(operator.userId()))
            return true;
        return switch (file.purpose()) {
        case "PROCESS" ->
            (tasks.hasDuty(task, "REPORT_REVIEWER") && !"NOT_SUBMITTED".equals(task.getReportStatus()))
                    || task.getNodes().stream().anyMatch(n -> Objects.equals(n.getNodeCode(), file.nodeCode())
                            && Objects.equals(n.getResponsibleUserId(), operator.userId()));
        case "VOUCHER" -> (tasks.hasDuty(task, "FINANCE_REVIEWER")
                && mapper.claimed(task.getOrderId(), file.fileId()) > 0)
                || (workflowStore != null && workflowStore.exists(
                        "select count(*) from expert_service_document v join expert_service_member m on m.member_id=v.beneficiary_member_id where v.file_id=? and m.user_id=?",
                        file.fileId(), operator.userId()));
        case "REPORT_PART" -> tasks.hasDuty(task, "LEAD_EXPERT")
                || (tasks.hasDuty(task, "REPORT_REVIEWER") && reports.linkedPart(task.getOrderId(), file.fileId()));
        case "REPORT_FINAL" -> (tasks.hasDuty(task, "REPORT_REVIEWER", "LEAD_EXPERT")
                && reports.submittedFile(task.getOrderId(), file.fileId()))
                || (tasks.hasDuty(task, "FINANCE_REVIEWER")
                        && mapper.claimReport(task.getOrderId(), file.fileId()) > 0)
                || (tasks.hasDuty(task, "CUSTOMER") && tasks.reportReady(task)
                        && file.fileId().equals(mapper.approvedReportFile(task.getOrderId())));
        default -> false;
        };
    }

    public ServiceDocument readable(String order, String id) {
        return list(order).stream().filter(f -> f.fileId().equals(id)).findFirst()
                .orElseThrow(() -> new ServiceException("无权读取该文件", 403));
    }

    public byte[] bytes(ServiceDocument file) {
        return store.readBytes(file.fileId());
    }

    public ServiceDocumentComparison.Result compare(String order, String before, String after) {
        var accessible = list(order);
        var left = accessible.stream().filter(f -> f.fileId().equals(before)).findFirst();
        var right = accessible.stream().filter(f -> f.fileId().equals(after)).findFirst();
        if (left.isEmpty() || right.isEmpty())
            throw new ServiceException("无权对比所选文件", 403);
        var a = left.get();
        var b = right.get();
        if (!"PROCESS".equals(a.purpose()) || !"PROCESS".equals(b.purpose()) || before.equals(after)
                || !a.documentGroupId().equals(b.documentGroupId()))
            throw new ServiceException("请选择同一过程文档的两个不同版本");
        return ServiceDocumentComparison.compare(a, b, this::bytes);
    }
}
