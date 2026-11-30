package com.ruoyi.expert.controller;

import java.nio.charset.StandardCharsets;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.expert.service.ServiceDocumentComparison;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.expert.service.ServiceDocumentService;

@RestController
@RequestMapping("/expert/service/tasks/{order}/documents")
@PreAuthorize("@ss.hasPermi('expert:service:view')")
public class ServiceDocumentController {
    private final ServiceDocumentService files;

    public ServiceDocumentController(ServiceDocumentService files) {
        this.files = files;
    }

    @GetMapping
    public AjaxResult list(@PathVariable String order) {
        return AjaxResult.success(files.list(order));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public AjaxResult upload(@PathVariable String order, @RequestParam String purpose,
            @RequestParam(required = false) String nodeCode, @RequestParam(required = false) Long settlementId,
            @RequestParam(required = false) String previousFileId, @RequestParam MultipartFile file) throws java.io.IOException {
        return AjaxResult.success(files.upload(order, purpose, nodeCode, settlementId, previousFileId, file));
    }

    @GetMapping("/compare")
    public AjaxResult compare(@PathVariable String order, @RequestParam String before, @RequestParam String after) {
        return AjaxResult.success(files.compare(order, before, after));
    }

    @GetMapping("/{id}/preview")
    public ResponseEntity<byte[]> preview(@PathVariable String order, @PathVariable String id) {
        var file = files.readable(order, id);
        String type = ServiceDocumentComparison.previewType(file.fileName());
        if (type == null)
            throw new ServiceException("此格式请下载查看", 415);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(type))
                .header("X-Content-Type-Options", "nosniff").header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename(file.fileName(),
                        StandardCharsets.UTF_8).build().toString())
                .body(files.bytes(file));
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<byte[]> download(@PathVariable String order, @PathVariable String id) {
        var file = files.readable(order, id);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(file.fileName(), StandardCharsets.UTF_8).build()
                                .toString())
                .header("X-Content-Type-Options", "nosniff").header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(files.bytes(file));
    }
}
