-- 课题四字典类型。只补缺项，管理员维护的名称、顺序和状态继续有效。

insert into sys_dict_type (dict_name,dict_type,status,create_by,create_time)
select '专家服务·服务类型','service_service_type','0','service-install',now()
where not exists (select 1 from sys_dict_type where dict_type='service_service_type');

insert into sys_dict_type (dict_name,dict_type,status,create_by,create_time)
select '专家服务·费用地区','service_region','0','service-install',now()
where not exists (select 1 from sys_dict_type where dict_type='service_region');

insert into sys_dict_type (dict_name,dict_type,status,create_by,create_time)
select '专家服务·服务地点层级','service_location_level','0','service-install',now()
where not exists (select 1 from sys_dict_type where dict_type='service_location_level');

insert into sys_dict_type (dict_name,dict_type,status,create_by,create_time)
select '专家服务·专家计价档位','service_grade','0','service-install',now()
where not exists (select 1 from sys_dict_type where dict_type='service_grade');

insert into sys_dict_type (dict_name,dict_type,status,create_by,create_time)
select '专家服务·计价单位','service_unit','0','service-install',now()
where not exists (select 1 from sys_dict_type where dict_type='service_unit');

insert into sys_dict_type (dict_name,dict_type,status,create_by,create_time)
select '专家服务·专家职称计价映射','service_title_grade','0','service-install',now()
where not exists (select 1 from sys_dict_type where dict_type='service_title_grade');

insert into sys_dict_type (dict_name,dict_type,status,create_by,create_time)
select '专家服务·无职称档案计价档位','service_expert_grade','0','service-install',now()
where not exists (select 1 from sys_dict_type where dict_type='service_expert_grade');

-- 字典条目按原顺序单条补入，重复安装时保留已有编码。

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_service_type','SURVEY','现场查勘',1,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_service_type' and dict_value='SURVEY');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_service_type','CONSULTATION','咨询服务',2,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_service_type' and dict_value='CONSULTATION');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_region','LOCAL','本地',1,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_region' and dict_value='LOCAL');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_region','TRAVEL','异地',2,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_region' and dict_value='TRAVEL');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_location_level','COUNTRY','全国',1,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_location_level' and dict_value='COUNTRY');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_location_level','PROVINCE','省级',2,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_location_level' and dict_value='PROVINCE');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_location_level','CITY','市级',3,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_location_level' and dict_value='CITY');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_location_level','COUNTY','县区',4,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_location_level' and dict_value='COUNTY');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_location_level','TOWN','乡镇街道',5,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_location_level' and dict_value='TOWN');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_location_level','VILLAGE','行政村或社区',6,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_location_level' and dict_value='VILLAGE');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_location_level','ADDRESS','具体地址',7,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_location_level' and dict_value='ADDRESS');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_grade','GENERAL','一般专业人员',1,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_grade' and dict_value='GENERAL');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_grade','ASSOCIATE','副高级',2,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_grade' and dict_value='ASSOCIATE');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_grade','SENIOR','正高级',3,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_grade' and dict_value='SENIOR');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_unit','DAY','天',1,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_unit' and dict_value='DAY');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_title_grade','教授','SENIOR',1,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_title_grade' and dict_value='教授');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_title_grade','研究员','SENIOR',2,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_title_grade' and dict_value='研究员');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_title_grade','正高级工程师','SENIOR',3,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_title_grade' and dict_value='正高级工程师');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_title_grade','正高','SENIOR',4,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_title_grade' and dict_value='正高');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_title_grade','副教授','ASSOCIATE',5,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_title_grade' and dict_value='副教授');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_title_grade','副研究员','ASSOCIATE',6,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_title_grade' and dict_value='副研究员');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_title_grade','高级工程师','ASSOCIATE',7,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_title_grade' and dict_value='高级工程师');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_title_grade','副高','ASSOCIATE',8,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_title_grade' and dict_value='副高');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_title_grade','工程师','GENERAL',9,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_title_grade' and dict_value='工程师');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_title_grade','讲师','GENERAL',10,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_title_grade' and dict_value='讲师');

insert into sys_dict_data (dict_type,dict_value,dict_label,dict_sort,status,create_by,create_time)
select 'service_title_grade','助理工程师','GENERAL',11,'0','service-install',now()
where not exists (select 1 from sys_dict_data where dict_type='service_title_grade' and dict_value='助理工程师');

-- Retire per-visit pricing on existing installations; frozen quotes keep their original units.
delete from sys_dict_data where dict_type='service_unit' and dict_value='VISIT';
delete from expert_service_fee_standard where billing_unit='VISIT' and is_demo=1;
update expert_service_fee_standard set enabled=0 where billing_unit='VISIT' and enabled=1;

-- Teaching rates, superseded by an enabled institutional version for the exact same dimensions.
insert ignore into expert_service_fee_standard
    (standard_version,service_type,grade,billing_unit,unit_rate,travel_per_person,is_demo,enabled,effective_at)
select 'DEMO-CNY-V2',t.service_type,g.grade,'DAY',round(t.amount*g.factor,2),300,1,1,'2020-01-01'
from (select 'SURVEY' service_type,800 amount union all select 'CONSULTATION',600) t
cross join (select 'GENERAL' grade,1 factor union all select 'ASSOCIATE',1.25 union all select 'SENIOR',1.5) g;
