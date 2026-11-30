-- 仅用于本地演示。遇到已有同名账号或 ID 冲突，整批事务回滚。
drop procedure if exists install_expert_service_demo;
delimiter $$
create procedure install_expert_service_demo()
begin
    declare exit handler for sqlexception
    begin
        rollback;
        drop temporary table if exists service_users;
        resignal;
    end;
    start transaction;
    create temporary table service_users (id bigint primary key, login varchar(30), name varchar(30), role_id bigint);
    insert into service_users values
        (74001, 'business_operator', '业务经办人员', 1003),
        (74002, 'expert', '专家', 1001),
        (74003, 'collab', '专家', 1001),
        (74004, 'finance', '预算与费用审核人员', 74104),
        (74005, 'customer', '需求方', 74105),
        (74006, 'credit_manager', '评价与信用管理人员', 74106),
        (74007, 'report_reviewer', '报告审核人员', 74107),
        (74008, 'replacement', '专家', 1001),
        (74009, 'finance_review', '预算与费用审核人员', 74104);
    if exists (select 1 from service_users s left join sys_role r on r.role_id=s.role_id
               where r.role_id is null or r.status <> '0' or r.del_flag <> '0') then
        signal sqlstate '45000' set message_text = 'Install service access before demo accounts';
    end if;
    if exists (select 1 from service_users s join sys_user u on u.user_id=s.id or u.user_name=s.login
                   where u.user_id<>s.id or u.user_name<>s.login or coalesce(u.create_by,'')<>'service-demo') then
        signal sqlstate '45000' set message_text = 'Install access first and check demo user ID/name conflicts';
    end if;
    insert into sys_user(user_id,dept_id,user_name,nick_name,password,status,del_flag,pwd_update_date,create_by,create_time)
        select s.id,103,s.login,s.name,'$2b$12$VlRGfVYgX0fzPSlGWXczbOIISW/LVae4WBNXd24EzU/1W1EGPPN8K','0','0',now(),'service-demo',now()
        from service_users s where not exists (select 1 from sys_user u where u.user_id=s.id);
    insert ignore into sys_user_role(user_id,role_id) select id,role_id from service_users;
    drop temporary table service_users;
    commit;
end$$
delimiter ;
call install_expert_service_demo();
drop procedure install_expert_service_demo;
