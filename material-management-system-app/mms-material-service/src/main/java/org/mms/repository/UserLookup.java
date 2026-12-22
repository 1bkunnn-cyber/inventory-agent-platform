package org.mms.repository;

import org.mms.pojo.entity.User;
import org.springframework.data.repository.Repository;
import java.util.Optional;

public interface UserLookup extends Repository<User, Long> {
    Optional<User> findById(Long id);
}
