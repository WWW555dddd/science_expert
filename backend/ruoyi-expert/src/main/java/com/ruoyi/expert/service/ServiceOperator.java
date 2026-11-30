package com.ruoyi.expert.service;

import java.util.Set;
import org.springframework.stereotype.Component;
import com.ruoyi.common.utils.SecurityUtils;

/**
 * 统一从登录态读取服务业务操作者，避免信任请求体传入的身份。
 */
public interface ServiceOperator
{
    Long userId();

    Long organizationId();

    String username();

    Set<String> permissions();
}

@Component
class AuthenticatedServiceOperator implements ServiceOperator
{
    private final com.ruoyi.expert.mapper.ServiceTaskMapper mapper;

    AuthenticatedServiceOperator(com.ruoyi.expert.mapper.ServiceTaskMapper mapper)
    {
        this.mapper = mapper;
    }
    @Override
    public Long userId()
    {
        return SecurityUtils.getUserId();
    }

    @Override
    public Long organizationId()
    {
        // 主干登录查询只读取用户和角色，工单组织按当前有效用户单独查询。
        return mapper.selectOrganizationId(userId());
    }

    @Override
    public String username()
    {
        return SecurityUtils.getUsername();
    }

    @Override
    public Set<String> permissions()
    {
        return SecurityUtils.getLoginUser().getPermissions();
    }
}
