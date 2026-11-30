package com.ruoyi.expert.service;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import com.alibaba.fastjson2.JSON;
import com.ruoyi.expert.domain.ServiceTaskRequests.ConfirmedAssignment;
import com.ruoyi.expert.domain.ServiceTaskRequests.Member;

/** Accept an upstream attestation only when the configured arranging authority signed this exact assignment. */
@Component
class ExternalConsentVerifier {
    private final PublicKey authority;

    ExternalConsentVerifier(@Value("${expert.service.agreement-authority-key:}") String encoded) throws Exception {
        authority = encoded == null || encoded.isBlank() ? null
                : KeyFactory.getInstance("RSA").generatePublic(
                        new X509EncodedKeySpec(Base64.getDecoder().decode(encoded.trim())));
    }

    boolean verified(ConfirmedAssignment order, Member member, LocalDateTime now) {
        var proof = member.getConsentReceipt();
        if (authority == null || proof == null || proof.payload() == null || proof.signature() == null
                || proof.payload().length() > 8192 || proof.signature().length() > 1024)
            return false;
        try {
            byte[] bytes = Base64.getDecoder().decode(proof.payload());
            var verifier = Signature.getInstance("SHA256withRSA");
            verifier.initVerify(authority);
            verifier.update(bytes);
            if (!verifier.verify(Base64.getDecoder().decode(proof.signature())))
                return false;
            var data = JSON.parseObject(new String(bytes, StandardCharsets.UTF_8));
            var signed = data.getLocalDateTime("signedAt");
            var viewed = data.getLocalDateTime("viewedAt");
            var accepted = data.getLocalDateTime("acceptedAt");
            String content = Objects.requireNonNullElse(order.getDemandContent(), order.getServiceScope());
            String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(content.getBytes(StandardCharsets.UTF_8)));
            String terms = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(ServiceInvitationConsent.AGREEMENT.getBytes(StandardCharsets.UTF_8)));
            return signed != null && viewed != null && accepted != null && !viewed.isBefore(signed)
                    && !accepted.isBefore(viewed) && !accepted.isAfter(now)
                    && Objects.equals(order.getOrganizationId(), data.getLong("organizationId"))
                    && Objects.equals(order.getDispatchId(), data.getString("dispatchId"))
                    && Objects.equals(order.getDivisionVersion(), data.getString("divisionVersion"))
                    && Objects.equals(member.getUserId(), data.getLong("userId"))
                    && Objects.equals(member.getResponsibility(), data.getString("responsibility"))
                    && Objects.equals(order.getServiceType(), data.getString("serviceType"))
                    && Objects.equals(order.getServiceLocation(), data.getString("serviceLocation"))
                    && Objects.equals(order.getPlannedStart(), data.getLocalDateTime("plannedStart"))
                    && Objects.equals(order.getPlannedEnd(), data.getLocalDateTime("plannedEnd"))
                    && Objects.equals(
                            Objects.requireNonNullElse(order.getDemandVersion(), order.getDivisionVersion()),
                            data.getString("demandVersion"))
                    && digest.equals(data.getString("demandHash")) && terms.equals(data.getString("agreementHash"))
                    && ServiceInvitationConsent.EDITION.equals(data.getString("agreementVersion"))
                    && Objects.toString(data.getString("signatureHash"), "").matches("[0-9a-f]{64}");
        } catch (java.security.GeneralSecurityException | RuntimeException invalid) {
            return false;
        }
    }
}
