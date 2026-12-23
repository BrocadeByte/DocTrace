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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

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
    private final String passwordFile;
    private final String userCode;

    public DevAdminInitializer(
            UserMapper userMapper,
            PasswordHasher passwordHasher,
            @Value("${argus.rag.dev-admin.username:admin}") String username,
            @Value("${argus.rag.dev-admin.email:admin@local.argus-rag.test}") String email,
            @Value("${argus.rag.dev-admin.display-name:开发环境管理员}") String displayName,
            @Value("${argus.rag.dev-admin.password:}") String password,
            @Value("${argus.rag.dev-admin.password-file:}") String passwordFile,
            @Value("${argus.rag.dev-admin.user-code:admin}") String userCode
    ) {
        this.userMapper = userMapper;
        this.passwordHasher = passwordHasher;
        this.username = username.trim();
        this.email = email.trim();
        this.displayName = displayName.trim();
        this.password = password;
        this.passwordFile = passwordFile;
        this.userCode = userCode.trim();
    }

    /** 只创建新管理员，避免启动时覆盖已有账号或提升普通用户的权限。 */
    @Override
    @Transactional
    public void run(ApplicationArguments args) throws IOException {
        String initialPassword = password;
        if (!passwordFile.isBlank()) {
            Path path = Path.of(passwordFile);
            if (Files.notExists(path)) return;
            initialPassword = Files.readString(path);
        }
        if (initialPassword == null || initialPassword.isBlank()) return;
        if (userMapper.exists(new LambdaQueryWrapper<User>().eq(User::getSystemRole, SystemRole.ADMIN))) {
            return;
        }
        if (userMapper.exists(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, username).or().eq(User::getEmail, email))) {
            log.warn("管理员用户名或邮箱已被占用，跳过初始化");
            return;
        }
        User user = new User();
        user.setUserCode(userCode);
        user.setUsername(username);
        user.setEmail(email);
        user.setDisplayName(displayName);
        user.setPasswordHash(passwordHasher.hash(initialPassword));
        user.setSystemRole(SystemRole.ADMIN);
        user.setStatus(UserStatus.ACTIVE);
        user.setMustChangePassword(false);
        userMapper.insert(user);
        log.info("系统管理员初始化完成. username={}", username);
    }
}
