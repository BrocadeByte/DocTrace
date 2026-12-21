package com.doctrace.rag.auth.config;

import com.doctrace.rag.auth.service.PasswordHasher;
import com.doctrace.rag.common.enums.SystemRole;
import com.doctrace.rag.common.enums.UserStatus;
import com.doctrace.rag.user.mapper.UserMapper;
import com.doctrace.rag.user.model.entity.User;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 仅在 dev 环境显式配置了管理员密码时才初始化管理员。
 * <p>
 * 通过 {@code argus.rag.dev-admin.*} 配置项自定义账号信息。
 */
@Slf4j
@Component
@Profile("dev")
public class DevAdminInitializer implements ApplicationRunner {

    private final UserMapper userMapper;
    private final PasswordHasher passwordHasher;
    private final String username;
    private final String email;
    private final String displayName;
    private final String password;
    private final String userCode;

    public DevAdminInitializer(
            UserMapper userMapper,
            PasswordHasher passwordHasher,
            @Value("${argus.rag.dev-admin.username:admin}") String username,
            @Value("${argus.rag.dev-admin.email:admin@local.argus-rag.test}") String email,
            @Value("${argus.rag.dev-admin.display-name:开发环境管理员}") String displayName,
            @Value("${argus.rag.dev-admin.password:}") String password,
            @Value("${argus.rag.dev-admin.user-code:admin}") String userCode
    ) {
        this.userMapper = userMapper;
        this.passwordHasher = passwordHasher;
        this.username = username.trim();
        this.email = email.trim();
        this.displayName = displayName.trim();
        this.password = password;
        this.userCode = userCode.trim();
    }

    /** 只创建新管理员，避免启动时覆盖已有账号或提升普通用户的权限。 */
    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (password == null || password.isBlank()) return;
        User existing = userMapper.selectOne(
                new LambdaQueryWrapper<User>()
                        .eq(User::getUsername, username)
                        .last("order by id limit 1")
        );
        if (existing == null) {
            User user = new User();
            user.setUserCode(userCode);
            user.setUsername(username);
            user.setEmail(email);
            user.setDisplayName(displayName);
            user.setPasswordHash(passwordHasher.hash(password));
            user.setSystemRole(SystemRole.ADMIN);
            user.setStatus(UserStatus.ACTIVE);
            user.setMustChangePassword(false);
            userMapper.insert(user);
            log.info("Dev admin initialized. username={}", username);
        }
    }
}
