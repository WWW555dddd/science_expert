package com.ruoyi.expert.service;

import java.io.ByteArrayOutputStream;
import java.awt.Color;
import java.awt.BasicStroke;
import java.awt.image.BufferedImage;
import java.util.*;
import javax.imageio.ImageIO;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.alibaba.fastjson2.JSON;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.expert.domain.ServicePreparation.Attachment;
import com.ruoyi.expert.integration.ServicePrivateFileStore;

/** An evidence key binds an authenticated recipient, invitation terms, source materials and agreement edition. */
@Service
public class ServiceInvitationConsent {
    static final String EDITION = "CONFIDENTIALITY-1";
    static final String AGREEMENT = "本人承诺仅为办理本次服务查阅和使用需求及相关材料，承担保密义务，未经授权不向第三方转交、披露或另作他用。本人确认此手写签名用于本次邀请及所列需求版本。";
    private final JdbcTemplate db;
    private final ServiceOperator actor;
    private final WorkflowStore store;
    private final ServicePrivateFileStore files;

    public ServiceInvitationConsent(JdbcTemplate db, ServiceOperator actor, WorkflowStore store,
            ServicePrivateFileStore files) {
        this.db = db;
        this.actor = actor;
        this.store = store;
        this.files = files;
    }

    public record Point(int x, int y) {
    }

    public record Signature(String evidenceKey, List<List<Point>> strokes) {
    }

    public record Packet(String version, Map<String, Object> demand, List<Attachment> attachments) {
    }

    public record FileContent(String name, byte[] bytes) {
    }

    record Context(String kind, String id, String owner, Long user, String key, Packet packet) {
    }

    public enum Kind {
        INITIAL, REPLACEMENT, EXTERNAL
    }

    private Map<String, Object> one(String query, Object... args) {
        var rows = db.queryForList(query, args);
        if (rows.isEmpty())
            throw new ServiceException("邀请已失效或无权访问", 403);
        return rows.getFirst();
    }

    private Context context(Kind kind, String id, long user, boolean currentAction) {
        String roleQuery = "select count(*) " + ServicePreparationService.DISPATCH_EXPERT_USERS + " and u.user_id=?";
        int eligible = kind == Kind.INITIAL
                ? db.queryForObject(roleQuery, Integer.class, user)
                : db.queryForObject(roleQuery + " and u.dept_id=?", Integer.class, user, actor.organizationId());
        if (eligible == 0)
            throw new ServiceException("仅有效的受邀专家可查阅", 403);
        Object terms;
        String prep = null, order = null;
        if (kind == Kind.INITIAL) {
            var r = one(
                    """
                    select i.snapshot,i.reply_status,p.preparation_id,p.status,p.order_id from expert_service_preparation_invitation i
                    join expert_service_preparation p on p.preparation_id=i.preparation_id
                    where i.invitation_id=? and i.user_id=? and i.cancelled_at is null
                    and i.reply_status in ('PENDING','ACCEPTED') and p.status in ('APPROVED','CREATED') for update
                    """,
                    id, user);
            prep = r.get("preparation_id").toString();
            order = (String) r.get("order_id");
            terms = r.get("snapshot");
            if (currentAction && "PENDING".equals(r.get("reply_status")))
                ServiceSchedule.active(JSON.parseObject(terms.toString()).getLocalDateTime("plannedEnd"),
                        store.now());
            if (currentAction && order != null)
                activeMember(order, user);
        } else if (kind == Kind.REPLACEMENT) {
            var r = one(
                    """
                    select i.order_id,i.request_id,i.responsibility,i.remaining_work,i.effective_at,i.reply_status,
                       o.service_scope,o.planned_end,o.service_location,o.division_version,c.case_status
                    from expert_service_replacement_invitation i join expert_service_order o on o.order_id=i.order_id
                    join expert_service_coordination c on c.case_id=i.case_id
                    where i.invitation_id=? and i.user_id=? and o.organization_id=? and i.cancelled_at is null
                    and (i.reply_status='ACCEPTED' and c.case_status in ('PROPOSED','CONFIRMING','HANDED_OVER')
                      or i.reply_status='PENDING' and c.case_status='INVITED' and i.expires_at>? and o.execution_status in ('WAIT_CONFIRM','IN_PROGRESS')) for update
                    """,
                    id, user, actor.organizationId(), store.now());
            order = r.get("order_id").toString();
            if (currentAction && r.get("effective_at") != null)
                activeMember(order, user);
            terms = Arrays.asList(r.get("request_id"), r.get("responsibility"), r.get("remaining_work"),
                    r.get("service_scope"), r.get("service_location"), r.get("planned_end"));
        } else {
            var r = one(
                    """
                    select a.order_id,o.event_fingerprint from expert_service_assignment_confirmation a
                    join expert_service_order o on o.order_id=a.order_id where a.invitation_id=? and a.user_id=? and o.organization_id=?
                    and o.execution_status in ('WAIT_CONFIRM','IN_PROGRESS') for update
                    """,
                    id, user, actor.organizationId());
            order = r.get("order_id").toString();
            terms = r.get("event_fingerprint");
        }
        if (prep == null)
            prep = db.queryForList("select preparation_id from expert_service_preparation where order_id=?",
                    String.class, order).stream().findFirst().orElse(null);
        Packet packet;
        if (prep != null) {
            var row = one(
                    "select version,demand from expert_service_demand_version where preparation_id=? order by version desc limit 1",
                    prep);
            var attachments = db.query(
                    "select file_id,file_name,content_hash,file_size,uploaded_version from expert_service_demand_attachment where preparation_id=? and version=? order by file_id",
                    (r, n) -> new Attachment(r.getString(1), r.getString(2), r.getString(3), r.getLong(4),
                            r.getInt(5)),
                    prep, row.get("version"));
            var demand = JSON.parseObject(row.get("demand").toString());
            // Only service content is shared. Internal budget reasons and amount belong to the financial review.
            demand.remove("budgetReason");
            demand.remove("requestedBudget");
            packet = new Packet(row.get("version").toString(), demand, attachments);
        } else {
            var r = one(
                    "select service_scope,service_type,service_location,division_version,planned_start,planned_end from expert_service_order where order_id=?",
                    order);
            var demand = new LinkedHashMap<String, Object>();
            demand.put("serviceScope", r.get("service_scope"));
            demand.put("serviceType", r.get("service_type"));
            demand.put("serviceLocation", r.get("service_location"));
            demand.put("expectedStart", r.get("planned_start"));
            demand.put("expectedEnd", r.get("planned_end"));
            String version = r.get("division_version").toString();
            if (kind == Kind.EXTERNAL) {
                var attachment = one(
                        "select demand_content,demand_version from expert_service_assignment_confirmation where invitation_id=? and user_id=?",
                        id, user);
                demand.put("demandContent", attachment.get("demand_content"));
                version = attachment.get("demand_version").toString();
            }
            packet = new Packet(version, demand, List.of());
        }
        String owner = prep == null ? order : prep;
        String key = ServiceTaskService
                .fingerprint(List.of(kind, id, user, owner, terms, packet, EDITION, AGREEMENT));
        return new Context(kind.name(), id, owner, user, key, packet);
    }

    private void activeMember(String order, long user) {
        one("select member_id from expert_service_member where order_id=? and user_id=? and member_status='ACTIVE' and responsibility in ('LEAD_EXPERT','COLLABORATOR')",
                order, user);
    }

    private List<Map<String, Object>> evidence(Context c) {
        return db.queryForList(
                "select signed_at,viewed_at,accepted_at from expert_service_invite_evidence where invitation_id=? and evidence_hash=? and user_id=?",
                c.id(), c.key(), c.user());
    }

    @Transactional
    public Map<String, Object> summary(Kind kind, String id) {
        var c = context(kind, id, actor.userId(), true);
        var rows = evidence(c);
        return Map.of("agreement", AGREEMENT, "agreementVersion", EDITION, "evidenceKey", c.key(), "demandVersion",
                c.packet().version(),
                "signed", !rows.isEmpty(), "viewed", !rows.isEmpty() && rows.getFirst().get("viewed_at") != null);
    }

    static byte[] render(List<List<Point>> strokes) {
        if (strokes == null || strokes.isEmpty() || strokes.size() > 128)
            throw new ServiceException("请在签名框内手写签名");
        int points = 0;
        double length = 0;
        var image = new BufferedImage(640, 200, BufferedImage.TYPE_INT_RGB);
        var pen = image.createGraphics();
        try {
            pen.setColor(Color.WHITE);
            pen.fillRect(0, 0, 640, 200);
            pen.setColor(Color.BLACK);
            pen.setStroke(new BasicStroke(2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            for (var stroke : strokes) {
                if (stroke == null || (points += stroke.size()) > 12000)
                    throw new ServiceException("签名数据过长");
                Point prev = null;
                for (var p : stroke) {
                    if (p == null || p.x() < 0 || p.x() >= 640 || p.y() < 0 || p.y() >= 200)
                        throw new ServiceException("签名笔迹超出范围");
                    if (prev != null) {
                        length += Math.hypot(p.x() - prev.x(), p.y() - prev.y());
                        pen.drawLine(prev.x(), prev.y(), p.x(), p.y());
                    }
                    prev = p;
                }
            }
            if (length < 20 || points < 4)
                throw new ServiceException("请完整手写签名");
            var output = new ByteArrayOutputStream();
            ImageIO.write(image, "png", output);
            return output.toByteArray();
        } catch (java.io.IOException ex) {
            throw new ServiceException("签名生成失败");
        } finally {
            pen.dispose();
        }
    }

    @Transactional
    public void sign(Kind kind, String id, Signature signature) {
        var c = context(kind, id, actor.userId(), true);
        if (signature == null || !c.key().equals(signature.evidenceKey()))
            throw new ServiceException("材料或邀请已变化，请重新核对协议");
        if (!evidence(c).isEmpty())
            return;
        byte[] image = render(signature.strokes());
        String file = UUID.randomUUID().toString();
        String signatureHash = ServicePrivateFileStore.hash(image);
        var document = com.ruoyi.expert.domain.ServiceDocument.unattached(file, "SIGNATURE", "保密协议签名.png", "1",
                signatureHash, image.length, c.user(), store.now());
        files.save(document, image);
        db.update(
                """
                insert into expert_service_invite_evidence(invitation_id,evidence_hash,user_id,invitation_kind,owner_id,demand_version,
                    agreement_version,agreement_hash,signature_id,signature_hash,signed_at) values(?,?,?,?,?,?,?,?,?,?,?)
                """,
                id, c.key(), c.user(), c.kind(), c.owner(), c.packet().version(), EDITION,
                ServicePrivateFileStore.hash(AGREEMENT.getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                file, signatureHash, document.uploadedTime());
    }

    @Transactional
    public Packet open(Kind kind, String id) {
        var c = context(kind, id, actor.userId(), true);
        if (evidence(c).isEmpty())
            throw new ServiceException("请先签署当前版本保密协议", 403);
        db.update(
                "update expert_service_invite_evidence set viewed_at=coalesce(viewed_at,?) where invitation_id=? and evidence_hash=? and user_id=?",
                store.now(), id, c.key(), c.user());
        return c.packet();
    }

    @Transactional
    public FileContent attachment(Kind kind, String id, String file) {
        var c = context(kind, id, actor.userId(), true);
        if (evidence(c).isEmpty())
            throw new ServiceException("请先签署当前版本保密协议", 403);
        var f = c.packet().attachments().stream().filter(a -> a.fileId().equals(file)).findFirst()
                .orElseThrow(() -> new ServiceException("附件不存在", 404));
        byte[] bytes = files.readBytes(file);
        if (!ServicePrivateFileStore.hash(bytes).equals(f.contentHash()))
            throw new ServiceException("附件内容不符，请联系经办");
        return new FileContent(f.fileName(), bytes);
    }

    void accept(Kind kind, String id) {
        var c = context(kind, id, actor.userId(), true);
        if (evidence(c).stream().noneMatch(e -> e.get("viewed_at") != null))
            throw new ServiceException("请先签署保密协议并打开当前版本需求材料");
        db.update(
                "update expert_service_invite_evidence set accepted_at=coalesce(accepted_at,?) where invitation_id=? and evidence_hash=? and user_id=?",
                store.now(), id, c.key(), c.user());
    }

    void verifyAccepted(Kind kind, String id, long user) {
        var c = context(kind, id, user, false);
        if (evidence(c).stream().noneMatch(e -> e.get("accepted_at") != null))
            throw new ServiceException("请先由受邀专家签署并查阅当前需求版本后确认");
    }

    public List<Map<String, Object>> externalPending() {
        return db.queryForList(
                """
                select a.invitation_id,a.order_id,o.work_order_no source_ref,o.service_type,o.planned_start,o.planned_end,m.responsibility
                from expert_service_assignment_confirmation a join expert_service_order o on o.order_id=a.order_id
                join expert_service_member m on m.order_id=a.order_id and m.user_id=a.user_id and m.member_status='AWAIT_SIGNATURE'
                where a.user_id=? and o.organization_id=? and a.confirmed_at is null and o.execution_status in ('WAIT_CONFIRM','IN_PROGRESS')
                """,
                actor.userId(), actor.organizationId());
    }

    @Transactional
    public void confirmExternal(String id) {
        accept(Kind.EXTERNAL, id);
        var row = one(
                "select order_id from expert_service_assignment_confirmation where invitation_id=? and user_id=?",
                id, actor.userId());
        db.update(
                "update expert_service_assignment_confirmation set confirmed_at=coalesce(confirmed_at,?) where invitation_id=?",
                store.now(), id);
        db.update(
                "update expert_service_member set member_status='ACTIVE' where order_id=? and user_id=? and member_status='AWAIT_SIGNATURE'",
                row.get("order_id"), actor.userId());
    }
}
