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

    @Override
    public User register(UserRegisterRequest request) {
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
        return userRepository.save(user);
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
