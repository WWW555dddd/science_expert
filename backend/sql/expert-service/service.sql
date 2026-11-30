-- Expert service schema. Run rebuild.py --apply to install into an empty database.
create table if not exists expert_service_document (
    beneficiary_member_id bigint,
    file_id varchar(36) primary key,
    order_id varchar(36),
    group_id varchar(36) not null,
    previous_file_id varchar(36),
    revision_no int not null,
    purpose varchar(24) not null,
    node_code varchar(40),
    file_name varchar(200) not null,
    file_version varchar(40) not null,
    content_hash varchar(64) not null,
    file_size bigint not null,
    uploaded_by bigint not null,
    uploaded_time timestamp not null,
    unique (group_id,revision_no),
    unique (previous_file_id),
    index idx_document_order(order_id,uploaded_time)
);

create table if not exists expert_service_private_object (
    file_id varchar(36) primary key,
    bucket_name varchar(128) not null,
    object_key varchar(255) not null,
    upload_owner varchar(36) not null,
    state varchar(12) not null,
    content_hash char(64) not null,
    checked_at datetime not null,
    unique (bucket_name, object_key),
    index idx_private_object_cleanup (state, checked_at)
);

create table if not exists expert_service_order (
    termination_issue varchar(36),
    termination_note varchar(1000),
    material_disposition varchar(1000),
    terminated_by varchar(64),
    terminated_at datetime,
    order_id varchar(36) primary key,
    work_order_no varchar(40) not null unique,
    source_event_id varchar(64) not null unique,
    event_fingerprint varchar(64) not null,
    task_id varchar(64) not null,
    dispatch_id varchar(64) not null,
    schedule_id varchar(64) not null,
    division_version varchar(64) not null,
    organization_id bigint not null,
    service_type varchar(40) not null,
    service_scope varchar(1000) not null,
    service_location varchar(255),
    planned_start datetime not null,
    planned_end datetime not null,
    approved_budget decimal(16,2) not null,
    execution_status varchar(30) not null,
    report_status varchar(30) not null,
    expense_status varchar(30) not null,
    evaluation_status varchar(30) not null,
    version int not null,
    create_by varchar(64) not null,
    create_time datetime not null,
    update_time datetime not null,
    unique (dispatch_id, schedule_id)
);

create table if not exists expert_service_member (
    evaluation_reason varchar(1000),
    registered_by bigint,
    registered_at datetime,
    member_id bigint auto_increment primary key,
    order_id varchar(36) not null,
    user_id bigint not null,
    expert_id varchar(64),
    responsibility varchar(30) not null,
    member_status varchar(20) not null,
    division_version varchar(64) not null,
    joined_time datetime not null,
    confirmed_time datetime null,
    index idx_service_member_user (user_id, member_status),
    unique (order_id, user_id, responsibility, division_version)
);

create table if not exists expert_service_node (
    cancel_reason varchar(1000),
    cancelled_by bigint,
    cancelled_at datetime,
    activity_time datetime,
    node_id bigint auto_increment primary key,
    order_id varchar(36) not null,
    node_code varchar(40) not null,
    node_name varchar(120) not null,
    responsible_user_id bigint not null,
    planned_end datetime not null,
    progress_percent int not null,
    node_status varchar(20) not null,
    latest_summary varchar(1000),
    version int not null,
    unique (order_id, node_code)
);

create table if not exists expert_service_coordination (
    original_member_id bigint,
    case_id varchar(36) primary key,
    order_id varchar(36) not null,
    node_code varchar(40) not null,
    original_user_id bigint not null,
    reason varchar(40) not null,
    contact varchar(1000) not null,
    facts varchar(1000) not null,
    completed_work varchar(1000) not null,
    remaining_work varchar(1000) not null,
    case_status varchar(20) not null,
    decision varchar(1000),
    request_payload mediumtext,
    plan_id varchar(64),
    division_version varchar(64),
    successor_user_id bigint,
    successor_expert_id varchar(64),
    attempts int not null default 0,
    delivery_note varchar(255),
    verified_by bigint not null,
    created_time datetime not null default current_timestamp,
    revised_end datetime,
    index idx_service_coordination_order (order_id, created_time),
    constraint fk_service_coordination_order foreign key (order_id) references expert_service_order(order_id)
);

create table if not exists expert_service_report_version (
    version_key varchar(64) primary key,
    submission_seq bigint not null auto_increment unique,
    order_id varchar(36) not null, report_id varchar(80) not null, version_label varchar(100) not null,
    version_kind varchar(10) not null default 'FINAL', authority varchar(16) not null,
    file_id varchar(64), artifact_ref varchar(500), author_member_id bigint,
    unique(order_id,report_id,authority,version_kind,version_label), unique(order_id,version_key),
    unique(order_id,version_key,author_member_id), unique(file_id),
    foreign key(order_id) references expert_service_order(order_id),
    foreign key(author_member_id) references expert_service_member(member_id),
    check(version_kind in ('PART','FINAL'))
);

create table if not exists expert_service_report_contribution (
    contribution_id bigint auto_increment primary key,
    order_id varchar(36) not null, version_key varchar(64) not null,
    contribution_kind varchar(12) not null, expert_id varchar(100) not null,
    member_id bigint, part_version_key varchar(64),
    single_expert varchar(100) generated always as (case when part_version_key is null then expert_id end) stored,
    unique(version_key,part_version_key), unique(version_key,contribution_kind,single_expert),
    foreign key(order_id,version_key) references expert_service_report_version(order_id,version_key),
    foreign key(order_id,part_version_key,member_id) references expert_service_report_version(order_id,version_key,author_member_id),
    foreign key(member_id) references expert_service_member(member_id),
    check ((contribution_kind='PART' and part_version_key is not null and member_id is not null)
        or (contribution_kind='AUTHOR' and part_version_key is null and member_id is not null)
        or (contribution_kind='EXTERNAL' and part_version_key is null))
);

create table if not exists expert_service_report_decision (
    sequence_id bigint auto_increment primary key,
    order_id varchar(36) not null, event_id varchar(100) not null unique, decision_type varchar(10) not null,
    report_id varchar(80), report_version varchar(64) not null, decision varchar(30) not null,
    event_source varchar(24) not null, source_name varchar(200), occurred_at datetime, operator_id bigint,
    reason varchar(1000), received_time datetime not null default current_timestamp,
    target_member_id bigint, part_seq_at_return bigint,
    index idx_service_report_order (order_id,decision_type,sequence_id),
    foreign key(order_id,report_version) references expert_service_report_version(order_id,version_key),
    foreign key(target_member_id) references expert_service_member(member_id),
    check(decision_type in ('REPORT','RESULT'))
);

create or replace view expert_service_report_event as
select sequence_id,order_id,event_id,report_id,report_version,decision as report_status,event_source,
       received_time,source_name,occurred_at,operator_id,reason
from expert_service_report_decision where decision_type='REPORT';

create or replace view expert_service_result_decision as
select sequence_id as decision_id,order_id,decision,reason as grounds,operator_id as actor,received_time as created_time
from expert_service_report_decision where decision_type='RESULT';

create or replace view expert_service_report_return as
select event_id,target_member_id,part_seq_at_return from expert_service_report_decision where target_member_id is not null;

create or replace view expert_service_report_part as
select submission_seq as part_seq, order_id,file_id,author_member_id as member_id
from expert_service_report_version where version_kind='PART';

create or replace view expert_service_report_part_link as
select version_key,part_version_key as file_id from expert_service_report_contribution where contribution_kind='PART';

create or replace view expert_service_report_contributor as
select distinct version_key as file_id,expert_id from expert_service_report_contribution;

-- 课设初始费率。已有制度版本的服务类型沿用原配置；业务测算优先选择已生效的自定义版本。
create table if not exists expert_service_fee_standard (
    standard_version varchar(40) not null,
    service_type varchar(32) not null,
    grade varchar(32) not null,
    billing_unit varchar(16) not null,
    unit_rate decimal(12,2) not null,
    travel_per_person decimal(12,2) not null,
    is_demo tinyint not null,
    enabled tinyint not null,
    effective_at datetime not null,
    primary key (standard_version, service_type, grade, billing_unit),
    check (unit_rate >= 0 and travel_per_person >= 0)
);

create table if not exists expert_service_budget (
    quote_id varchar(36),
    previous_approved decimal(16,2),
    difference decimal(16,2),
    budget_id varchar(36) primary key,
    order_id varchar(36),
    estimate_id varchar(36),
    preparation_id varchar(36), budget_round int, kind varchar(16),
    unique (preparation_id,budget_round),
    requested decimal(16,2) not null,
    applicant bigint not null,
    source_role varchar(24) not null,
    reason varchar(1000) not null,
    status varchar(20),
    approved decimal(16,2),
    reviewer bigint,
    review_note varchar(1000),
    create_time datetime(6) not null default current_timestamp(6),
    review_time datetime(6),
    check ((order_id is null) <> (preparation_id is null)),
    index idx_service_budget_order (order_id, create_time),
    foreign key (order_id) references expert_service_order(order_id)
);

create table if not exists expert_service_expense (
    expected_payment_at datetime(6),
    member_id bigint,
    settlement_kind varchar(24),
    service_facts text,
    report_reference varchar(240),
    report_file_id varchar(100),
    sequence_id bigint auto_increment primary key,
    claim_id varchar(36) not null unique,
    order_id varchar(36) not null,
    beneficiary bigint not null,
    applicant bigint not null,
    standard_version varchar(40) not null,
    waiver boolean not null,
    reason varchar(500) not null,
    items text not null,
    submitted decimal(16,2) not null,
    approved decimal(16,2),
    file_id varchar(100),
    file_version varchar(40),
    content_hash varchar(64),
    status varchar(24) not null,
    first_reviewer bigint,
    final_reviewer bigint,
    batch_no varchar(80),
    receipt_amount decimal(16,2),
    create_time datetime not null default current_timestamp,
    index idx_service_expense_order (order_id, beneficiary, sequence_id),
    foreign key (order_id) references expert_service_order(order_id)
);

create table if not exists expert_service_expense_line (
    claim_id varchar(36) not null,
    line_index int not null,
    code varchar(30) not null,
    amount decimal(16,2) not null,
    basis varchar(200) not null,
    primary key(claim_id,line_index),
    foreign key (claim_id) references expert_service_expense(claim_id),
    check (line_index >= 0 and amount > 0)
);

create table if not exists expert_service_expense_review (
    claim_id varchar(36) not null,
    review_stage varchar(10) not null,
    reviewer bigint not null,
    decision varchar(10) not null,
    amount decimal(16,2),
    note varchar(500),
    expected_payment_at datetime(6),
    reviewed_at datetime(6) not null default current_timestamp(6),
    primary key(claim_id,review_stage),
    foreign key (claim_id) references expert_service_expense(claim_id),
    check (review_stage in ('FIRST','FINAL') and decision in ('APPROVE','REJECT'))
);

create table if not exists expert_service_expense_line_review (
    claim_id varchar(36) not null,
    review_stage varchar(10) not null,
    line_index int not null,
    amount decimal(16,2) not null,
    evidence varchar(500) not null,
    primary key(claim_id,review_stage,line_index),
    foreign key (claim_id,review_stage) references expert_service_expense_review(claim_id,review_stage),
    foreign key (claim_id,line_index) references expert_service_expense_line(claim_id,line_index),
    check (amount >= 0)
);

-- Append-only incoming settlement facts. Actual timestamps use Asia/Shanghai local time.
create table if not exists expert_service_finance_receipt (
    sequence_id bigint auto_increment primary key,
    organization_id bigint not null,
    order_id varchar(36) not null,
    claim_id varchar(36) not null,
    beneficiary bigint not null,
    receipt_no varchar(80) character set utf8mb4 collate utf8mb4_bin not null,
    kind varchar(20) not null,
    amount decimal(16,2) not null,
    currency char(3) not null default 'CNY',
    occurred_at datetime(6) not null,
    original_receipt_no varchar(80) character set utf8mb4 collate utf8mb4_bin,
    note varchar(500),
    received_by bigint not null,
    received_at datetime(6) not null default current_timestamp(6),
    unique key uk_service_receipt_org (organization_id,receipt_no),
    index idx_service_receipt_claim (claim_id,sequence_id),
    index idx_service_receipt_original (organization_id,original_receipt_no),
    foreign key (claim_id) references expert_service_expense(claim_id),
    foreign key (organization_id,original_receipt_no) references expert_service_finance_receipt(organization_id,receipt_no),
    check (currency='CNY' and amount >= 0 and kind in ('CREDIT','FINAL_CREDIT','REVERSAL','FAILURE'))
);

-- 课设初始规则；已维护制度版本的库沿用原配置。
create table if not exists expert_service_credit_rule (
    rule_version varchar(80) primary key,
    neutral_score int not null,
    low_threshold int not null,
    is_demo tinyint not null,
    enabled tinyint not null,
    check (neutral_score between 1 and 5 and low_threshold between 1 and 5)
);
insert into expert_service_credit_rule (rule_version,neutral_score,low_threshold,is_demo,enabled)
select 'BASE-CREDIT-V1',3,2,0,1
where not exists (select 1 from expert_service_credit_rule where is_demo=0);

create table if not exists expert_service_evaluation (
    member_id bigint not null,
    foreign key(member_id) references expert_service_member(member_id),
    rating_id varchar(36) primary key,
    order_id varchar(36) not null,
    expert_id varchar(64) not null,
    target_user bigint not null,
    evaluator bigint not null,
    duty varchar(30) not null,
    first_score int not null,
    second_score int not null,
    first_dimension varchar(40) not null,
    second_dimension varchar(40) not null,
    first_dimension_code varchar(40),
    second_dimension_code varchar(40),
    grounds varchar(1000) not null,
    rule_version varchar(80) not null,
    neutral_score int not null,
    low_threshold int not null,
    rating_status varchar(24) not null,
    created_time datetime not null default current_timestamp,
    index idx_service_feedback_order (order_id, expert_id),
    foreign key (order_id) references expert_service_order(order_id),
    foreign key (rule_version) references expert_service_credit_rule(rule_version),
    check (first_score between 1 and 5 and second_score between 1 and 5)
);

create table if not exists expert_service_credit_entry (
    event_id bigint auto_increment primary key,
    original_entry_id bigint,
    rating_id varchar(36) not null,
    kind varchar(30) not null,
    grounds varchar(1000) not null,
    delta int not null,
    warning varchar(20),
    actor bigint not null,
    created_time datetime not null default current_timestamp,
    unique (rating_id,event_id),
    foreign key (rating_id,original_entry_id) references expert_service_credit_entry(rating_id,event_id),
    foreign key (rating_id) references expert_service_evaluation(rating_id)
);

create table if not exists expert_service_issue (
 issue_id varchar(36) primary key, order_id varchar(36) not null, member_id bigint not null,
 applicant_id bigint not null, applicant_name varchar(64) not null, kind varchar(32) not null,
 node_code varchar(40) not null, issue_status varchar(32) not null, reason varchar(1000) not null,
 requested_end datetime, completed_work varchar(1000), remaining_work varchar(1000),
 case_id varchar(36), request_id varchar(100), created_time datetime not null, decided int not null default 0,
 unique(order_id,applicant_id,request_id), index idx_issue_order(order_id,issue_status)
);

create table if not exists expert_service_issue_node (
 issue_id varchar(36) not null, node_code varchar(40) not null, primary key(issue_id,node_code)
);

create table if not exists expert_service_change_request (
 request_id varchar(36) primary key, issue_id varchar(36) not null, order_id varchar(36) not null, organization_id bigint not null,
 task_id varchar(64) not null, base_version varchar(64) not null, node_code varchar(40) not null, requested_end datetime not null,
 state varchar(24) not null, index idx_service_change_order(order_id,state)
);
create table if not exists expert_service_member_activity (
 order_id varchar(36) not null, node_code varchar(40) not null,member_id bigint not null,activity_time datetime not null,
 primary key(order_id,node_code,member_id)
);

create table if not exists expert_service_node_handoff (
 order_id varchar(36) not null,node_code varchar(40) not null,case_id varchar(36) not null,
 member_id bigint not null,accepted_time datetime not null,primary key(order_id,node_code,case_id),
 index idx_service_node_handoff(order_id,node_code,member_id,accepted_time)
);
-- 编号预览只读；计数与幂等记录仅在保存事务中创建。
create table if not exists expert_service_preparation_number (
 organization_id bigint primary key, last_number bigint not null
);
create table if not exists expert_service_preparation_submit (
 organization_id bigint not null, user_id bigint not null, request_id varchar(64) not null,
 preparation_id varchar(36) not null, payload text not null,
 primary key(organization_id,user_id,request_id)
);

create table if not exists expert_service_invitation (
    invitation_id varchar(36) primary key, preparation_id varchar(36), case_id varchar(36),
    request_id varchar(36) unique, order_id varchar(36), user_id bigint not null, expert_id varchar(64),
    responsibility varchar(30) not null, invitation_version int, snapshot text, remaining_work varchar(1000),
    invited_by bigint not null, invited_at datetime not null, expires_at datetime, reply_status varchar(20) not null,
    replied_at datetime, reply_note varchar(1000), cancelled_at datetime, cancelled_by bigint,
    cancel_note varchar(1000), effective_at datetime,
    check ((preparation_id is null) <> (case_id is null)),
    unique (preparation_id,user_id,invitation_version), index idx_service_invite_user(user_id,reply_status,cancelled_at)
);
create or replace view expert_service_preparation_invitation as
select invitation_id,preparation_id,user_id,responsibility,invitation_version,snapshot,invited_by,
       invited_at,reply_status,replied_at,reply_note,cancelled_at,cancelled_by,cancel_note
from expert_service_invitation where preparation_id is not null with check option;
create or replace view expert_service_replacement_invitation as
select invitation_id,case_id,request_id,order_id,user_id,expert_id,responsibility,remaining_work,
       invited_by,invited_at,expires_at,reply_status,replied_at,reply_note,cancelled_at,effective_at
from expert_service_invitation where case_id is not null with check option;
create table if not exists expert_service_preparation (
 preparation_id varchar(36) primary key, organization_id bigint not null,
 source_system varchar(100) not null, source_ref varchar(150) not null, audit_fact varchar(1000) not null,
 customer_id bigint not null, business_operator_id bigint not null, status varchar(20) not null,
 budget_round int not null default 0, applicant_id bigint, approved_budget decimal(14,2),
 arrangement text, order_id varchar(36) unique, created_at timestamp default current_timestamp,
 unique(organization_id,source_system,source_ref)
);
create or replace view expert_service_preparation_budget as
select preparation_id,budget_round,applicant as applicant_id,requested as amount,reason,
       create_time as submitted_at,reviewer as reviewer_id,review_time as reviewed_at,
       status as decision,review_note,kind,source_role,previous_approved,approved as approved_amount
from expert_service_budget where preparation_id is not null with check option;
create table if not exists expert_service_preparation_revision (
 preparation_id varchar(36) not null, revision int not null, author_id bigint not null,
 saved_at timestamp default current_timestamp, primary key(preparation_id,revision)
);

create table if not exists expert_service_material_grant (
 order_id varchar(36) not null,case_id varchar(36) not null,
 document_id varchar(36) not null,member_id bigint not null,
 primary key(case_id,document_id,member_id)
);

-- 待办、结果通知及扫描周期记录共用同一收件表。
create table if not exists expert_service_notice (
 notice_id varchar(36) primary key, event_key varchar(200) not null, organization_id bigint not null,
 subject_type varchar(20) not null, subject_id varchar(36) not null, user_id bigint not null,
 notice_kind varchar(16) not null, stage varchar(40) not null, record_id varchar(100),
 title varchar(200) not null, description varchar(1000) not null, section varchar(24) not null,
 button_label varchar(60), due_time datetime, created_time datetime not null,
 is_read int not null default 0, state varchar(20) not null default 'OPEN',
 closed_time datetime, closed_reason varchar(500),
 member_id bigint, node_code varchar(40), watch_kind varchar(32), cycle_key varchar(100),
 unique(subject_id,member_id,node_code,watch_kind,cycle_key),
 unique(event_key,user_id,notice_kind), index idx_service_notice_user(user_id,state,is_read)
);

create table if not exists expert_service_demand_version (
    budget_round int,
    previous_approved decimal(14,2),
    returned_by bigint,
    returned_at datetime,
    reason varchar(1000),
    decision varchar(16),
    note varchar(1000),
    reviewer_id bigint,
    reviewed_at datetime,
 preparation_id varchar(36) not null, version int not null, demand text not null,
 submitted_by bigint not null, submitted_at datetime not null,
 primary key(preparation_id,version)
);

create table if not exists expert_service_demand_location (
    preparation_id varchar(36) not null,
    version int not null,
    line_no int not null,
    level_code varchar(24) not null,
    area_path json not null,
    address varchar(255) not null,
    longitude decimal(10,6),
    latitude decimal(9,6),
    coordinate_system varchar(16),
    primary key (preparation_id,version,line_no),
    foreign key (preparation_id,version) references expert_service_demand_version(preparation_id,version)
);

-- 测算草稿只读。首次预算各轮及正式派单分别冻结人天、费率依据和当时的总额。
create table if not exists expert_service_preparation_quote (
 quote_id varchar(36) primary key, preparation_id varchar(36) not null, budget_round int not null,
 stage varchar(16) not null, standard_version varchar(40) not null, service_type varchar(32) not null,
 region varchar(20) not null, person_days int not null, expert_count int not null, expert_days text not null,
 items text not null, total decimal(16,2) not null, created_at timestamp default current_timestamp,
 unique(preparation_id,budget_round,stage),
 foreign key(preparation_id) references expert_service_preparation(preparation_id)
);

create table if not exists expert_service_preparation_staff_log (
 preparation_id varchar(36) not null, version int not null, changed_by bigint not null,
 changed_at datetime not null, reason varchar(1000) not null,
 first_finance_id bigint, second_finance_id bigint, report_id bigint, credit_id bigint,
 primary key(preparation_id,version)
);

-- Each link belongs to exactly one node or one submitted demand version.
create table if not exists expert_service_file_ref (
    ref_id bigint auto_increment primary key,
    file_id varchar(36) not null,
    order_id varchar(36),
    node_code varchar(40),
    preparation_id varchar(36),
    demand_version int,
    linked_by bigint not null,
    linked_at datetime not null,
    unique (order_id,node_code,file_id),
    unique (preparation_id,demand_version,file_id),
    foreign key(file_id) references expert_service_document(file_id),
    foreign key(order_id,node_code) references expert_service_node(order_id,node_code),
    foreign key(preparation_id,demand_version) references expert_service_demand_version(preparation_id,version),
    check ((order_id is not null and node_code is not null and preparation_id is null and demand_version is null)
        or (preparation_id is not null and demand_version is not null and order_id is null and node_code is null))
);

create or replace view expert_service_demand_attachment as
select r.preparation_id,r.demand_version as version,r.file_id,d.file_name,d.content_hash,d.file_size,
       cast(d.file_version as decimal(10,0)) as uploaded_version
from expert_service_file_ref r join expert_service_document d on d.file_id=r.file_id
where r.preparation_id is not null and d.purpose='DEMAND';

create or replace view expert_service_material_ref as
select r.ref_id as material_ref_id,r.order_id,r.node_code,r.file_id,d.file_version,d.content_hash,
       r.linked_by as submitted_by,r.linked_at as submitted_time
from expert_service_file_ref r join expert_service_document d on d.file_id=r.file_id
where r.node_code is not null and d.purpose='PROCESS';

create table if not exists expert_service_exchange (
    sequence_id bigint auto_increment unique,
    received_at datetime not null default current_timestamp,
    source_kind varchar(24) not null, event_id varchar(100) not null, order_id varchar(36) not null,
    case_id varchar(36), request_id varchar(36), issue_id varchar(36), payload_hash char(64), payload text,
    primary key (source_kind,event_id)
);

create or replace view expert_service_demand_intake as
select preparation_id,version,decision,note,reviewer_id,reviewed_at from expert_service_demand_version where decision is not null;

create or replace view expert_service_demand_return as
select preparation_id,version,budget_round,previous_approved,returned_by,returned_at,reason from expert_service_demand_version where returned_by is not null;

create or replace view expert_service_preparation_budget_fact as
select preparation_id,budget_round,kind,source_role,previous_approved,approved_amount from expert_service_preparation_budget where kind is not null;

create or replace view expert_service_handoff_origin as
select case_id,original_member_id as member_id from expert_service_coordination where original_member_id is not null;

create or replace view expert_service_claim_member as
select claim_id,member_id,settlement_kind from expert_service_expense where member_id is not null;

create or replace view expert_service_termination as
select order_id,termination_issue as issue_id,termination_note as note,material_disposition,terminated_by as operator_name,terminated_at as event_time from expert_service_order where terminated_at is not null;

create or replace view expert_service_preparation_staff as
select s.preparation_id,s.version,s.first_finance_id,s.second_finance_id,s.report_id,s.credit_id
from expert_service_preparation_staff_log s
where not exists(select 1 from expert_service_preparation_staff_log later
    where later.preparation_id=s.preparation_id and later.version>s.version);

create table if not exists expert_service_evidence (
    evidence_id bigint auto_increment primary key,
    source_event_id varchar(128) not null,
    expert_user_id bigint not null,
    evidence_type varchar(32) not null,
    external_task_id varchar(128),
    source_system varchar(128) not null,
    source_kind varchar(32) not null default 'MANUAL_IMPORT',
    occurred_at datetime not null,
    title varchar(255),
    summary varchar(2000),
    raw_payload mediumtext,
    source_digest varchar(128),
    processing_status varchar(32) not null default 'RECEIVED',
    received_by varchar(64),
    create_by varchar(64) default '',
    create_time datetime,
    update_by varchar(64) default '',
    update_time datetime,
    unique key uk_service_evidence_source_event (source_event_id),
    index idx_service_evidence_expert_time (expert_user_id, occurred_at),
    index idx_service_evidence_type_status (evidence_type, processing_status),
    foreign key (expert_user_id) references expert_profile(user_id) on delete cascade
);

create table if not exists expert_service_workflow_event (
    event_id bigint auto_increment primary key,
    order_id varchar(36), issue_id varchar(36), claim_id varchar(36),
    stage_code varchar(30), event_type varchar(40) not null, note varchar(3000) not null,
    operator_id bigint, operator_name varchar(64), amount decimal(16,2),
    event_time datetime not null default current_timestamp, channel varchar(80), reply_deadline datetime,
    check ((order_id is not null) + (issue_id is not null) + (claim_id is not null) = 1),
    index idx_workflow_order(order_id,event_id), index idx_workflow_issue(issue_id,event_id),
    index idx_workflow_expense(claim_id,event_id)
);

create or replace view expert_service_timeline as
select event_id as timeline_id,order_id,stage_code,event_type,note as event_summary,
       operator_id as operator_user_id,operator_name,event_time
from expert_service_workflow_event where order_id is not null with check option;

create or replace view expert_service_issue_event as
select event_id,issue_id,event_type,note,operator_name,event_time,channel,reply_deadline
from expert_service_workflow_event where issue_id is not null with check option;

create or replace view expert_service_expense_event as
select event_id,claim_id,event_type,operator_id,amount,note,event_time
from expert_service_workflow_event where claim_id is not null with check option;
