package com.ruoyi.expert.service;

import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.expert.config.ExpertStorageProperties;

/**
 * 使用 S3 Path-Style API 和 AWS Signature V4 访问 MinIO。
 *
 * 不依赖 MinIO SDK，避免将文件访问绑定到单一客户端版本。
 */
@Service
public class MinioObjectStorageService implements ExpertObjectStorage
{
    private static final DateTimeFormatter AMZ_DATE = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");
    private static final DateTimeFormatter DATE_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final ExpertStorageProperties properties;

    public MinioObjectStorageService(ExpertStorageProperties properties)
    {
        this.properties = properties;
    }

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    @Override
    public boolean isConfigured()
    {
        return properties.isMinioConfigured();
    }

    @Override
    public String upload(Long userId, String originalFilename, String contentType, long size, InputStream input)
    {
        requireConfigured();
        try
        {
            byte[] bytes = input.readAllBytes();
            ensureBucket();
            String safeName = sanitizeFilename(originalFilename);
            String objectKey = "experts/" + userId + "/" + ZonedDateTime.now().format(DATE_STAMP)
                    + "/" + UUID.randomUUID() + "-" + safeName;
            HttpResponse<String> response = signedRequest("PUT", objectKey, bytes,
                    contentType == null ? "application/octet-stream" : contentType);
            if (response.statusCode() / 100 != 2)
            {
                throw storageError("MinIO上传失败", response);
            }
            return "minio://" + properties.getBucket() + "/" + objectKey;
        }
        catch (ServiceException ex)
        {
            throw ex;
        }
        catch (Exception ex)
        {
            throw new ServiceException("MinIO上传失败：" + ex.getMessage());
        }
    }

    @Override
    public byte[] download(String objectUri)
    {
        requireConfigured();
        try
        {
            String objectKey = parseObjectKey(objectUri);
            HttpResponse<byte[]> response = signedByteRequest("GET", objectKey, new byte[0], null);
            if (response.statusCode() / 100 != 2)
            {
                throw new ServiceException("MinIO读取失败，状态码：" + response.statusCode());
            }
            return response.body();
        }
        catch (ServiceException ex)
        {
            throw ex;
        }
        catch (Exception ex)
        {
            throw new ServiceException("MinIO读取失败：" + ex.getMessage());
        }
    }

    @Override
    public void delete(String objectUri)
    {
        requireConfigured();
        try
        {
            String objectKey = parseObjectKey(objectUri);
            HttpResponse<String> response = signedRequest("DELETE", objectKey, new byte[0], null);
            if (response.statusCode() / 100 != 2 && response.statusCode() != 404)
            {
                throw storageError("MinIO删除失败", response);
            }
        }
        catch (ServiceException ex)
        {
            throw ex;
        }
        catch (Exception ex)
        {
            throw new ServiceException("MinIO删除失败：" + ex.getMessage());
        }
    }

    public String bucketName()
    {
        requireConfigured();
        return properties.getBucket();
    }

    /** Write one immutable revision. MinIO uses the bucket policy for private access. */
    public void putServiceFile(String key, String owner, byte[] bytes)
    {
        requireConfigured();
        ensureBucket();
        Map<String, String> headers = Map.of("if-none-match", "*", "x-amz-meta-upload-owner", owner);
        var response = execute("PUT", objectPath(properties.getBucket(), key), "", bytes,
                "application/octet-stream", headers, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() == 412 || response.statusCode() == 409)
        {
            throw new ServiceException("文件版本已存在，请重新上传");
        }
        if (response.statusCode() == 403)
        {
            String error = response.body();
            if (error.contains("<Code>InvalidAccessKeyId</Code>"))
            {
                throw new ServiceException("当前 MinIO 实例不识别项目配置的访问账号，请核对存储地址和 Access Key");
            }
            if (error.contains("<Code>SignatureDoesNotMatch</Code>"))
            {
                throw new ServiceException("MinIO 请求签名不匹配，请核对项目配置的签名密钥和存储地址");
            }
            if (error.contains("<Code>AccessDenied</Code>"))
            {
                throw new ServiceException("MinIO 拒绝写入工单附件，请核对项目账号对附件目录的写入权限");
            }
        }
        if (response.statusCode() / 100 != 2)
        {
            throw new ServiceException("MinIO 写入工单附件失败，状态码：" + response.statusCode());
        }
    }

    public byte[] readServiceFile(String bucket, String key, int maxBytes)
    {
        requireConfigured();
        var response = execute("GET", objectPath(bucket, key), "", new byte[0], null, Map.of(),
                HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream stream = response.body())
        {
            if (response.statusCode() / 100 != 2)
            {
                throw new ServiceException("MinIO 读取工单附件失败，状态码：" + response.statusCode());
            }
            byte[] bytes = stream.readNBytes(maxBytes + 1);
            if (bytes.length > maxBytes)
            {
                throw new ServiceException("存储中的文件超过大小限制");
            }
            return bytes;
        }
        catch (java.io.IOException ex)
        {
            throw new ServiceException("MinIO 文件内容读取失败，请稍后重试");
        }
    }

    /** Only clean the object created by this reservation, including its exact version in a versioned bucket. */
    public void deleteOwnedServiceFile(String bucket, String key, String owner)
    {
        requireConfigured();
        String path = objectPath(bucket, key);
        var head = execute("HEAD", path, "", new byte[0], null, Map.of(), HttpResponse.BodyHandlers.discarding());
        if (head.statusCode() == 404)
        {
            return;
        }
        if (head.statusCode() / 100 != 2)
        {
            throw new ServiceException("MinIO 无法核对待清理文件，状态码：" + head.statusCode());
        }
        if (head.headers().firstValue("x-amz-meta-upload-owner").filter(owner::equals).isEmpty())
        {
            return;
        }
        String etag = head.headers().firstValue("ETag")
                .orElseThrow(() -> new ServiceException("MinIO 未返回对象标识，稍后重试清理"));
        String query = head.headers().firstValue("x-amz-version-id")
                .map(v -> "versionId=" + encodeSegment(v)).orElse("");
        var result = execute("DELETE", path, query, new byte[0], null, Map.of("if-match", etag),
                HttpResponse.BodyHandlers.discarding());
        if (result.statusCode() / 100 != 2 && result.statusCode() != 404)
        {
            throw new ServiceException("MinIO 清理附件失败，状态码：" + result.statusCode());
        }
    }

    private String objectPath(String bucket, String key)
    {
        return "/" + encodeSegment(bucket) + "/" + encodeObjectKey(key);
    }

    private void ensureBucket()
    {
        String path = "/" + encodeSegment(properties.getBucket());
        var head = execute("HEAD", path, "", new byte[0], null, Map.of(), HttpResponse.BodyHandlers.discarding());
        // Bucket listing may be denied even when the caller may write objects under the service prefix.
        if (head.statusCode() / 100 == 2 || head.statusCode() == 403)
        {
            return;
        }
        if (head.statusCode() != 404)
        {
            throw new ServiceException("MinIO 存储桶检查失败，状态码：" + head.statusCode());
        }
        var create = execute("PUT", path, "", new byte[0], null, Map.of(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (create.statusCode() / 100 != 2 && create.statusCode() != 409)
        {
            throw storageError("MinIO 存储桶创建失败", create);
        }
    }

    private HttpResponse<String> signedRequest(String method, String objectKey, byte[] body, String contentType)
    {
        String canonicalUri = objectPath(properties.getBucket(), objectKey);
        return execute(method, canonicalUri, "", body, contentType, Map.of(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<byte[]> signedByteRequest(String method, String objectKey, byte[] body,
            String contentType)
    {
        String canonicalUri = objectPath(properties.getBucket(), objectKey);
        return execute(method, canonicalUri, "", body, contentType, Map.of(),
                HttpResponse.BodyHandlers.ofByteArray());
    }

    private <T> HttpResponse<T> execute(String method, String canonicalUri, String query, byte[] body, String contentType,
            Map<String, String> extraHeaders, HttpResponse.BodyHandler<T> bodyHandler)
    {
        URI endpoint = URI.create(properties.getEndpoint());
        URI target = URI.create(properties.getEndpoint().replaceAll("/+$", "") + canonicalUri
                + (query.isEmpty() ? "" : "?" + query));
        ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
        String amzDate = now.format(AMZ_DATE);
        String dateStamp = now.format(DATE_STAMP);
        String payloadHash = sha256Hex(body);
        String host = endpoint.getAuthority();
        var headers = new TreeMap<>(extraHeaders);
        headers.put("host", host);
        headers.put("x-amz-content-sha256", payloadHash);
        headers.put("x-amz-date", amzDate);
        StringBuilder canonicalHeaders = new StringBuilder();
        headers.forEach((name, value) -> canonicalHeaders.append(name).append(':').append(value).append('\n'));
        String signedHeaders = String.join(";", headers.keySet());
        String canonicalRequest = method + "\n" + canonicalUri + "\n" + query + "\n" + canonicalHeaders + "\n"
                + signedHeaders + "\n" + payloadHash;
        String scope = dateStamp + "/" + properties.getRegion() + "/s3/aws4_request";
        String stringToSign = "AWS4-HMAC-SHA256\n" + amzDate + "\n" + scope + "\n"
                + sha256Hex(canonicalRequest.getBytes(StandardCharsets.UTF_8));
        String signature = HexFormat.of().formatHex(hmac(signingKey(dateStamp), stringToSign));
        String authorization = "AWS4-HMAC-SHA256 Credential=" + properties.getAccessKey() + "/" + scope
                + ", SignedHeaders=" + signedHeaders + ", Signature=" + signature;

        HttpRequest.Builder builder = HttpRequest.newBuilder(target)
                .timeout(Duration.ofSeconds(60))
                .header("x-amz-date", amzDate)
                .header("x-amz-content-sha256", payloadHash)
                .header("Authorization", authorization);
        extraHeaders.forEach(builder::header);
        if (contentType != null)
        {
            builder.header("Content-Type", contentType);
        }
        if ("GET".equals(method) || "HEAD".equals(method) || "DELETE".equals(method))
        {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        else
        {
            builder.method(method, HttpRequest.BodyPublishers.ofByteArray(body));
        }
        try
        {
            return client.send(builder.build(), bodyHandler);
        }
        catch (InterruptedException ex)
        {
            Thread.currentThread().interrupt();
            throw new ServiceException("MinIO 请求被中断");
        }
        catch (java.io.IOException ex)
        {
            throw new ServiceException("无法连接 MinIO，请检查对象存储地址与服务状态");
        }
    }

    private byte[] signingKey(String dateStamp)
    {
        byte[] dateKey = hmac(("AWS4" + properties.getSecretKey()).getBytes(StandardCharsets.UTF_8), dateStamp);
        byte[] regionKey = hmac(dateKey, properties.getRegion());
        byte[] serviceKey = hmac(regionKey, "s3");
        return hmac(serviceKey, "aws4_request");
    }

    private static byte[] hmac(byte[] key, String value)
    {
        try
        {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
        }
        catch (Exception ex)
        {
            throw new IllegalStateException("HMAC签名失败", ex);
        }
    }

    private static String sha256Hex(byte[] value)
    {
        try
        {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value));
        }
        catch (Exception ex)
        {
            throw new IllegalStateException("SHA-256计算失败", ex);
        }
    }

    private String parseObjectKey(String objectUri)
    {
        String prefix = "minio://" + properties.getBucket() + "/";
        if (objectUri == null || !objectUri.startsWith(prefix))
        {
            throw new ServiceException("无效的MinIO对象地址");
        }
        return objectUri.substring(prefix.length());
    }

    private String encodeObjectKey(String objectKey)
    {
        String[] segments = objectKey.split("/");
        StringBuilder encoded = new StringBuilder();
        for (String segment : segments)
        {
            if (encoded.length() > 0)
            {
                encoded.append('/');
            }
            encoded.append(encodeSegment(segment));
        }
        return encoded.toString();
    }

    private static String encodeSegment(String value)
    {
        return URLEncoder.encode(value, StandardCharsets.UTF_8)
                .replace("+", "%20")
                .replace("%7E", "~");
    }

    private static String sanitizeFilename(String filename)
    {
        if (filename == null || filename.isBlank())
        {
            return "material.bin";
        }
        String normalized = filename.replace('\\', '/');
        normalized = normalized.substring(normalized.lastIndexOf('/') + 1);
        String safe = normalized.replaceAll("[^A-Za-z0-9._-]", "_");
        return safe.length() > 120 ? safe.substring(safe.length() - 120) : safe;
    }

    private void requireConfigured()
    {
        if (!properties.isMinioConfigured())
        {
            throw new ServiceException("MinIO尚未配置，请设置 MINIO_ENDPOINT、MINIO_ACCESS_KEY、MINIO_SECRET_KEY 和 MINIO_BUCKET");
        }
    }

    private static ServiceException storageError(String prefix, HttpResponse<String> response)
    {
        String detail = response.body() == null ? "" : response.body();
        if (detail.length() > 500)
        {
            detail = detail.substring(0, 500);
        }
        return new ServiceException(prefix + "，状态码：" + response.statusCode() + " " + detail);
    }
}
