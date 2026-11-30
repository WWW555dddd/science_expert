-- 在当前 RuoYi 数据库执行。仅授予服务工单所需的菜单和权限。
drop procedure if exists install_expert_service_access;
delimiter $$
create procedure install_expert_service_access()
begin
    declare exit handler for sqlexception
    begin
        rollback;
        drop temporary table if exists service_roles;
        resignal;
    end;
    start transaction;
    create temporary table service_roles (id bigint primary key, name varchar(30), code varchar(100));
    insert into service_roles values
        (1003, '业务经办人员', 'business_operator'),
        (74104, '预算与费用初审人员', 'service_finance'),
        (74108, '高级财务复审人员', 'service_finance_senior'),
        (74109, '财务系统接口', 'service_finance_integration'),
        (74105, '需求方', 'service_customer'),
        (74106, '评价与信用管理人员', 'service_credit'),
        (74107, '报告审核人员', 'service_report');
    if not exists (select 1 from sys_role where role_id = 1001 and role_key = 'expert' and del_flag = '0')
        or exists (select 1 from sys_role r join service_roles s on r.role_id = s.id or BINARY r.role_key = BINARY s.code
                   where r.role_id <> s.id or BINARY r.role_key <> BINARY s.code
                      or (coalesce(r.create_by,'') <> 'service-install' and r.role_id <> 1003))
        or exists (select 1 from sys_menu where menu_id in (74500,74501,74503,74504,74505,74506,74507,74508,74510,74511,74512,74513)
                   and coalesce(create_by,'') <> 'service-install') then
        signal sqlstate '45000' set message_text = 'Service roles or menus conflict with an existing installation';
    end if;
    insert into sys_role(role_id,role_name,role_key,role_sort,data_scope,status,del_flag,create_by,create_time)
        select s.id,s.name,s.code,20,'5','0','0','service-install',now() from service_roles s
        where not exists (select 1 from sys_role r where r.role_id=s.id);
    insert ignore into sys_menu(menu_id,menu_name,parent_id,order_num,path,component,route_name,menu_type,perms,icon,create_by,create_time)
        values (74500,'服务管理',0,8,'service-center',null,'ServiceCenter','M','','list','service-install',now()),
               (74501,'服务工单',74500,1,'tasks','expert/service-tasks/index','ServiceTasks','C','expert:service:view','form','service-install',now()),
               (74503,'读取信用汇总',74501,2,'',null,'','F','expert:service:credit:read','#','service-install',now()),
               (74504,'维护费用标准版本',74501,3,'',null,'','F','expert:service:standard:manage','#','service-install',now()),
               (74505,'维护评价规则版本',74501,4,'',null,'','F','expert:service:rule:manage','#','service-install',now()),
               (74506,'代报任职费用',74501,5,'',null,'','F','expert:service:expense:delegate','#','service-install',now()),
               (74507,'同步外部报告事件',74501,6,'',null,'','F','expert:service:report:sync','#','service-install',now()),
               (74508,'同步生效派单',74501,7,'',null,'','F','expert:service:assignment:sync','#','service-install',now()),
               (74510,'费用逐项初审',74501,9,'',null,'','F','expert:service:expense:first','#','service-install',now()),
               (74511,'费用逐项复审',74501,10,'',null,'','F','expert:service:expense:final','#','service-install',now()),
               (74512,'财务查询与回执',74501,11,'',null,'','F','expert:service:finance:sync','#','service-install',now()),
               (74513,'读取工单画像评价',74501,12,'',null,'','F','expert:service:profile:read','#','service-install',now());
    insert into service_roles values (1001,'专家','expert');
    insert ignore into sys_role_menu(role_id,menu_id)
        select s.id,m.menu_id from service_roles s cross join sys_menu m where m.menu_id in (74500,74501) and s.id<>74109;
    insert ignore into sys_role_menu(role_id,menu_id) values (74106,74503),(74104,74504),(74104,74510),(74108,74511),(74109,74512),(74106,74505),(1003,74506);
    drop temporary table service_roles;
    commit;
end$$
delimiter ;
call install_expert_service_access();
drop procedure install_expert_service_access;
