package org.mms.service.impl;

import org.mms.security.CurrentUser;

import org.mms.exception.BusinessException;
import org.mms.pojo.entity.User;
import org.mms.pojo.request.UserLoginRequest;
import org.mms.pojo.request.UserRegisterRequest;
import org.mms.pojo.request.UserUpdateRequest;
import org.mms.repository.UserRepository;
import org.mms.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.List;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserServiceImpl implements UserService {
    @Autowired
    private CurrentUser actor;

    @Autowired
    private UserRepository userRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;

    @Override
    public User login(UserLoginRequest request) {
        User user = userRepository.findByUsername(request.getUsername());
        if (user == null) {
            throw new BusinessException("用户名或密码错误");
        }
        String storedPassword = user.getPassword();
        String inputPassword = request.getPassword();
        if (storedPassword == null || inputPassword == null) {
            throw new BusinessException("用户名或密码错误");
        }
        if (!passwordEncoder.matches(inputPassword, storedPassword)) {
            throw new BusinessException("用户名或密码错误");
        }
        return user;
    }

    @Autowired
    private JdbcTemplate db;

    @Value("${FLOW_DEMO_REGISTRATION:false}")
    private boolean demoRegistration;

    private static final String INVALID_INVITE = "邀请码无效、已使用或已过期，请联系部署管理员";

    private static byte[] sha256(String code) {
        try {
            return java.security.MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.US_ASCII));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private String lockInvite(String code) {
        // A demo configuration must never open registration on an empty trial volume.
        if (demoRegistration && Boolean.TRUE.equals(db.queryForObject(
                "SELECT COUNT(*) > 0 FROM flow_tenant WHERE id=1", Boolean.class))) return null;
        if (code == null || !code.matches("[a-f0-9]{64}")) throw new BusinessException(INVALID_INVITE);
        String digest = HexFormat.of().formatHex(
            sha256(code));
        if (db.queryForList("""
            SELECT digest FROM flow_registration_invite WHERE digest=? AND consumedBy IS NULL
            AND revokedAt IS NULL AND expiresAt>CURRENT_TIMESTAMP FOR UPDATE
            """, String.class, digest).isEmpty()) throw new BusinessException(INVALID_INVITE);
        return digest;
    }

    @Override
    @Transactional
    public User register(UserRegisterRequest request) {
        if (request.getUsername() == null || request.getUsername().isBlank())
            throw new BusinessException("用户名不能为空");
        String digest = lockInvite(request.getInviteCode());
        User existingUser = userRepository.findByUsername(request.getUsername());
        if (existingUser != null) {
            throw new BusinessException("用户名已存在");
        }
        if (request.getPassword() == null || request.getPassword().isBlank()) {
            throw new BusinessException("密码不能为空");
        }
        if (request.getPosition() == null || request.getPosition().isBlank()) {
            throw new BusinessException("岗位不能为空");
        }
        User user = new User();
        user.setUsername(request.getUsername());
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setPosition(request.getPosition());
        user.setRole("EMPLOYEE");
        User saved = userRepository.save(user);
        if (digest != null && db.update("""
                UPDATE flow_registration_invite SET consumedBy=?, consumedAt=CURRENT_TIMESTAMP
                WHERE digest=? AND consumedBy IS NULL AND revokedAt IS NULL AND expiresAt>CURRENT_TIMESTAMP
                """, saved.getId(), digest) != 1) throw new BusinessException(INVALID_INVITE);
        return saved;
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public User updatePassword(UserUpdateRequest request) {
        User user = actor.user();
        actor.check(request.getId() == null || user.getId().equals(request.getId()));
        if (request.getOldPassword() == null || !passwordEncoder.matches(request.getOldPassword(), user.getPassword())) {
            throw new BusinessException("原密码错误");
        }
        if (request.getPassword() == null || request.getPassword().isBlank()) {
            throw new BusinessException("密码不能为空");
        }
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        return userRepository.save(user);
    }

    @Override
    public User getById(Long id) {
        actor.check(actor.id().equals(id) || actor.has("/employee-manage"));
        return userRepository.findById(id)
                .orElseThrow(() -> new BusinessException("用户不存在"));
    }

    @Override
    public List<User> getAll() {
        actor.check(actor.has("/employee-manage") || actor.has("/permission-manage"));
        return userRepository.findAll();
    }
}
