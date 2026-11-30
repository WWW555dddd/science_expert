-- Insert a new version for changes to the execution sequence. An order keeps its selected version.
create table if not exists expert_service_node_template (
    template_version varchar(40) not null,
    step_no int not null,
    node_code varchar(40) not null,
    node_name varchar(100) not null,
    required_step boolean not null,
    primary key (template_version, node_code),
    unique (template_version, step_no)
);

insert ignore into expert_service_node_template values
    ('EXECUTION-1', 10, 'MATERIAL_REVIEW', '资料核对', false),
    ('EXECUTION-1', 20, 'SITE_CHECK', '现场核查', false),
    ('EXECUTION-1', 30, 'SUPPLEMENT_CHECK', '补充核验', false),
    ('EXECUTION-1', 40, 'ANALYSIS_RESULT', '专业分析与成果提交', true);

create table if not exists expert_service_node_plan (
 order_id varchar(36) primary key, template_version varchar(40) not null, plan_status varchar(24) not null,
 selected_nodes text, confirmed_by bigint, confirmed_at datetime, division_version varchar(64)
);
create table if not exists expert_service_invite_evidence (
 invitation_id varchar(64) not null, evidence_hash char(64) not null, user_id bigint not null,
 invitation_kind varchar(20) not null, owner_id varchar(64) not null, demand_version varchar(80) not null,
 agreement_version varchar(40) not null, agreement_hash char(64) not null, signature_id varchar(36) not null,
 signature_hash char(64) not null, signed_at datetime not null, viewed_at datetime, accepted_at datetime,
 primary key(invitation_id,evidence_hash,user_id)
);
create table if not exists expert_service_assignment_confirmation (
 invitation_id varchar(36) primary key, order_id varchar(36) not null, user_id bigint not null,
 demand_version varchar(80) not null, demand_content text not null, confirmed_at datetime, authority_receipt text,
 unique key uk_external_confirm(order_id,user_id)
);

create table if not exists expert_service_node_assignment (
    assignment_id bigint auto_increment primary key,
    order_id varchar(36) not null, node_code varchar(40) not null, member_id bigint not null,
    duty varchar(16) not null, started_at datetime(6) not null, ended_at datetime(6), handoff_id varchar(36),
    index idx_service_assignment_node(order_id,node_code,ended_at),
    index idx_service_assignment_member(member_id,ended_at)
);
